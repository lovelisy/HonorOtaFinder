package github.lovelisy.honorotafinder.data

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

enum class DlStatus { PROBING, RUNNING, PAUSED, DONE, FAILED }

/** 已下载到 ota 目录的 OTA 包。 */
data class DlFile(
    val file: File,
    val name: String,
    val size: Long,
    val mtime: Long,
    val version: String,
)

/** 下载目录解析结果：期望目录不可写时回退到应用私有目录，并保留期望路径用于提示。 */
data class DlDir(
    val dir: File,
    val path: String,
    val wantPath: String,
    val custom: Boolean,
    val fallback: Boolean,
)

/** 应用内下载任务（单任务模型：同一时间只保留一个下载）。 */
data class DlTask(
    val vid: Int,
    val version: String,
    val fileName: String,
    val url: String,
    val file: File,
    val total: Long = -1L,
    val done: Long = 0L,
    val status: DlStatus = DlStatus.PROBING,
    val error: String? = null,
    val speed: Long = 0L,
    val connections: Int = 0,
    val resumed: Boolean = false,
) {
    val percent: Float get() = if (total > 0) (done.toDouble() / total).toFloat().coerceIn(0f, 1f) else 0f
}

/**
 * 应用内多连接下载器（参考 gopeed 的 HTTP 下载方案）：
 *  - 先探测总大小与 Range 支持；
 *  - 把文件切成固定大小的块（默认 1–4 MiB，随文件大小自适应），固定数量的连接从共享队列领块
 *    下载（先完成的连接继续领下一块，即工作窃取），写入预分配的 .part 文件；
 *  - 每块完成状态写入同名 .json 侧车文件，暂停/退出后按块续传；
 *  - 每块失败按 0.5s→8s 指数退避重试 5 次；
 *  - 连接渐进建立（第 i 个连接延迟 i×120ms），避免瞬间打满服务器。
 */
class DlController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val onShow: () -> Unit = {},
    private val snack: (String) -> Unit,
    private val onDownloaded: (File, String) -> Unit = { _, _ -> },
) {
    var task by mutableStateOf<DlTask?>(null); private set
    var sheetOpen by mutableStateOf(false)

    /** 本次下载完成后是否自动解析全量包（用户在确认框里选「下载并解析」）。 */
    var parseAfter by mutableStateOf(false); private set

    private val prefs = app.getSharedPreferences("honor", Context.MODE_PRIVATE)

    /** 用户自定义的下载目录；空串表示默认公共 Download 目录。 */
    var customDir by mutableStateOf(prefs.getString("dl.dir", "") ?: ""); private set

    /** 当前解析出的下载目录（实际目录 + 是否回退）。 */
    var dirInfo by mutableStateOf(computeDir(prefs.getString("dl.dir", "") ?: "")); private set

    /** 下载线程数（并发连接数），1–256 可调，持久化到 SharedPreferences。 */
    var conns by mutableStateOf(prefs.getInt("dl.conns", DEFAULT_CONNECTIONS).coerceIn(1, MAX_CONNECTIONS)); private set

    /** 设置线程数：运行中立即按新值增减连接，已完成的分块不会重下。 */
    fun setThreads(n: Int) {
        val v = n.coerceIn(1, MAX_CONNECTIONS)
        if (v == conns) return
        conns = v
        prefs.edit().putInt("dl.conns", v).apply()
        runner?.target?.set(v)
    }

    /** 下载目录下已完成的包（只认本应用命名的 `版本_数字.zip`，避免误伤公共目录里的其它压缩包）。 */
    var files by mutableStateOf<List<DlFile>>(emptyList()); private set

    /** 刷新已下载文件列表。 */
    fun refreshFiles() {
        val d = dir()
        files = (d.listFiles { f -> f.isFile && OWN_ZIP.matches(f.name) } ?: emptyArray()).map { f ->
            DlFile(f, f.name, f.length(), f.lastModified(), versionOf(f.name))
        }.sortedByDescending { it.mtime }
    }

    /** 从 `版本_versionID.zip` 里还原版本名；不符合命名的回退到去掉扩展名的文件名。 */
    fun versionOf(name: String): String {
        val base = name.removeSuffix(".zip")
        val idx = base.lastIndexOf('_')
        return if (idx > 0 && base.substring(idx + 1).toIntOrNull() != null) base.substring(0, idx) else base
    }

    fun deleteFile(f: DlFile): Boolean {
        val ok = runCatching { f.file.delete() }.getOrDefault(false)
        if (task?.file?.absolutePath == f.file.absolutePath) task = null
        refreshFiles()
        if (ok) snack("已删除 ${f.name}")
        return ok
    }

    private var job: Job? = null
    private var runner: Runner? = null
    private var userCanceled = false

    private class Probe(val total: Long, val ranges: Boolean)

    private inner class Runner(val t0: DlTask) {
        val finalFile: File = t0.file
        val partFile: File = File(t0.file.parentFile, t0.fileName + ".part")
        val metaFile: File = File(t0.file.parentFile, t0.fileName + ".json")

        val done: MutableSet<Int> = ConcurrentHashMap.newKeySet()
        val bytes = AtomicLong(0)
        val openConns: MutableSet<HttpURLConnection> = ConcurrentHashMap.newKeySet()
        var total = t0.total
        var chunk = 0L
        var count = 0
        var connections = 1
        var ranges = true
        var resumedFlag = false
        val target = AtomicInteger(this@DlController.conns)

        fun chunkLen(idx: Int): Long = min(chunk, total - idx * chunk)
        fun committed(): Long = done.sumOf { chunkLen(it) }

        fun abort() {
            for (c in openConns) runCatching { c.disconnect() }
            openConns.clear()
        }

        fun saveMeta() = runCatching {
            if (total <= 0 || chunk <= 0) return@runCatching
            val o = JSONObject()
            o.put("url", t0.url)
            o.put("total", total)
            o.put("chunk", chunk)
            o.put("done", JSONArray(done.toList().sorted()))
            val tmp = File(metaFile.parentFile, metaFile.name + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(metaFile)) {
                metaFile.writeText(o.toString())
                tmp.delete()
            }
        }

        fun loadMeta(): Boolean {
            if (!metaFile.isFile || !partFile.isFile) return false
            val o = runCatching { JSONObject(metaFile.readText()) }.getOrNull() ?: return false
            if (o.optString("url") != t0.url) return false
            val t = o.optLong("total", -1)
            val c = o.optLong("chunk", 0)
            if (t <= 0 || c <= 0) return false
            total = t
            chunk = c
            count = ceil(total.toDouble() / chunk).toInt()
            val arr = o.optJSONArray("done") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val idx = arr.optInt(i, -1)
                if (idx in 0 until count) done.add(idx)
            }
            bytes.set(committed())
            return true
        }

        fun publish(status: DlStatus, speed: Long = 0L, error: String? = null, doneBytes: Long = bytes.get()) {
            task = t0.copy(
                file = finalFile,
                total = total,
                done = doneBytes,
                status = status,
                error = error,
                speed = speed,
                connections = connections,
                resumed = resumedFlag,
            )
        }
    }

    private fun dir(): File = dirInfo.dir

    /** 解析目录：默认公共 Download → 自定义目录；不可写时回退到应用私有 Download/ota。 */
    private fun computeDir(custom: String): DlDir {
        val want = custom.ifEmpty { StoragePaths.defaultDownloadDir() }
        if (StoragePaths.isWritable(want)) {
            return DlDir(File(want), StoragePaths.display(want), StoragePaths.display(want), custom.isNotEmpty(), false)
        }
        val fb = File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: app.filesDir, "ota").apply { mkdirs() }
        return DlDir(fb, StoragePaths.display(fb.absolutePath), StoragePaths.display(want), custom.isNotEmpty(), true)
    }

    /** 设置自定义下载目录；成功返回 null，失败返回错误文案（不改变当前目录）。 */
    fun setDir(raw: String): String? {
        val p = StoragePaths.normalize(raw) ?: return "路径格式不正确：需以 / 开头，且不能包含 .."
        if (!StoragePaths.isWritable(p)) return "无法写入该目录，请检查路径是否存在，或先授予「所有文件访问」权限"
        customDir = p
        prefs.edit().putString("dl.dir", p).apply()
        dirInfo = computeDir(p)
        refreshFiles()
        return null
    }

    /** 恢复默认下载目录（/storage/emulated/0/Download/）。 */
    fun resetDir() {
        customDir = ""
        prefs.edit().remove("dl.dir").apply()
        dirInfo = computeDir("")
        refreshFiles()
    }

    /** 授权或存储挂载变化后重新解析目录；返回实际目录或回退状态是否改变。 */
    fun refreshDir(): Boolean {
        val next = computeDir(customDir)
        val changed = next.dir.absolutePath != dirInfo.dir.absolutePath || next.fallback != dirInfo.fallback
        dirInfo = next
        if (changed) refreshFiles()
        return changed
    }

    private fun sanitize(s: String): String = s.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "ota" }

    fun fileFor(p: Pkg): File {
        val d = dir()
        if (!d.isDirectory) d.mkdirs()
        return File(d, "${sanitize(p.verText)}_${p.vid}.zip")
    }

    /** 点击「下载」：同一包继续/展示已有任务，否则新建。parseAfter=true 时完成后自动进入解析页。 */
    fun start(p: Pkg, parseAfter: Boolean = false) {
        val cur = task
        if (cur != null && cur.vid == p.vid && cur.url == p.url) {
            sheetOpen = true
            onShow()
            when (cur.status) {
                DlStatus.DONE -> if (parseAfter) onDownloaded(cur.file, cur.version)
                DlStatus.PAUSED, DlStatus.FAILED -> {
                    this.parseAfter = this.parseAfter || parseAfter
                    resume()
                }
                else -> {}
            }
            return
        }
        if (cur != null && (cur.status == DlStatus.RUNNING || cur.status == DlStatus.PROBING)) {
            snack("已有下载任务：${cur.version}")
            sheetOpen = true
            onShow()
            return
        }
        val f = fileFor(p)
        if (f.isFile && f.length() > 0) {
            task = DlTask(p.vid, p.verText, f.name, p.url, f, total = f.length(), done = f.length(), status = DlStatus.DONE)
            sheetOpen = true
            refreshFiles()
            onShow()
            if (parseAfter) onDownloaded(f, p.verText)
            return
        }
        this.parseAfter = parseAfter
        begin(DlTask(vid = p.vid, version = p.verText, fileName = f.name, url = p.url, file = f, status = DlStatus.PROBING))
        sheetOpen = true
        onShow()
    }

    fun resume() {
        val t = task ?: return
        if (t.status == DlStatus.PAUSED || t.status == DlStatus.FAILED) {
            begin(t.copy(status = DlStatus.PROBING, error = null, speed = 0, done = t.done))
        }
    }

    fun pause() {
        val t = task ?: return
        if (t.status == DlStatus.RUNNING || t.status == DlStatus.PROBING) {
            val r = runner
            r?.saveMeta()
            job?.cancel()
            r?.abort()
            task = t.copy(status = DlStatus.PAUSED, speed = 0, done = r?.committed() ?: t.done)
        }
    }

    fun togglePause() {
        val s = task?.status ?: return
        if (s == DlStatus.RUNNING || s == DlStatus.PROBING) pause() else resume()
    }

    fun cancel() {
        val t = task ?: return
        userCanceled = true
        job?.cancel()
        runner?.abort()
        runCatching {
            File(t.file.parentFile, t.fileName + ".part").delete()
            File(t.file.parentFile, t.fileName + ".json").delete()
        }
        task = null
        sheetOpen = false
        parseAfter = false
        snack("已取消下载")
    }

    /** 删除已完成 / 失败任务的文件并清空任务。 */
    fun deleteFiles() {
        val t = task ?: return
        userCanceled = true
        job?.cancel()
        runner?.abort()
        runCatching {
            t.file.delete()
            File(t.file.parentFile, t.fileName + ".part").delete()
            File(t.file.parentFile, t.fileName + ".json").delete()
        }
        task = null
        sheetOpen = false
        parseAfter = false
        refreshFiles()
    }

    /** 启动时恢复上次未完成的下载（暂停态，可继续）。 */
    fun restore() {
        refreshFiles()
        val d = dir()
        val parts = d.listFiles { f -> f.isFile && f.name.endsWith(".part") && OWN_ZIP.matches(f.name.removeSuffix(".part")) } ?: return
        val part = parts.maxByOrNull { it.lastModified() } ?: return
        val name = part.name.removeSuffix(".part")
        val meta = runCatching { JSONObject(File(d, "$name.json").readText()) }.getOrNull() ?: return
        val url = meta.optString("url")
        val total = meta.optLong("total", -1)
        if (url.isEmpty() || total <= 0) return
        val vid = name.substringAfterLast('_').substringBefore('.').toIntOrNull() ?: return
        val version = name.substringBefore('_')
        val doneSet = meta.optJSONArray("done")
        val chunk = meta.optLong("chunk", 0)
        var doneBytes = 0L
        if (doneSet != null && chunk > 0) for (i in 0 until doneSet.length()) doneBytes += min(chunk, total - doneSet.optInt(i) * chunk)
        task = DlTask(
            vid, version, name, url, File(d, name), total = total,
            done = doneBytes.coerceIn(0, total), status = DlStatus.PAUSED, connections = 0, resumed = doneBytes > 0,
        )
    }

    private fun begin(t0: DlTask) {
        job?.cancel()
        runner?.abort()
        userCanceled = false
        val r = Runner(t0)
        runner = r
        task = t0.copy(status = DlStatus.PROBING, speed = 0, error = null)
        job = scope.launch {
            try {
                r.run()
                if (parseAfter) {
                    parseAfter = false
                    onDownloaded(r.finalFile, t0.version)
                }
            } catch (ce: CancellationException) {
                if (userCanceled) throw ce
                runCatching { r.saveMeta() }
                task = t0.copy(
                    file = r.finalFile, total = r.total, done = r.committed(), status = DlStatus.PAUSED,
                    speed = 0, connections = 0, resumed = r.resumedFlag,
                )
            } catch (e: Exception) {
                runCatching { r.saveMeta() }
                task = t0.copy(
                    file = r.finalFile, total = r.total, done = r.committed(), status = DlStatus.FAILED,
                    error = e.message ?: e.javaClass.simpleName, speed = 0, connections = 0, resumed = r.resumedFlag,
                )
            }
        }
    }

    private suspend fun Runner.run() = withContext(Dispatchers.IO) {
        resumedFlag = loadMeta()
        if (total <= 0) {
            val pr = probe(t0.url)
            total = pr.total
            ranges = pr.ranges
        }
        if (total <= 0) throw IOException("服务器没有返回文件大小")
        if (!ranges) {
            chunk = total
            count = 1
            done.clear()
            bytes.set(0)
            partFile.delete()
            connections = 1
            target.set(1)
        } else {
            if (chunk <= 0) {
                chunk = chooseChunk(total)
                count = ceil(total.toDouble() / chunk).toInt()
            }
            connections = target.get().coerceIn(1, MAX_CONNECTIONS).coerceAtMost(count)
            target.set(connections)
        }

        publish(DlStatus.RUNNING)
        saveMeta()

        val startDone = bytes.get()
        var prevBytes = startDone
        var prevTime = System.nanoTime()
        RandomAccessFile(partFile, "rw").use { raf ->
            if (raf.length() != total) {
                raf.setLength(0)
                raf.setLength(total)
            }
            val channel = raf.channel
            val next = AtomicInteger(0)
            val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
            val workers = ConcurrentHashMap<Int, Job>()
            try {
                coroutineScope {
                    val scope = this
                    fun spawn(id: Int) {
                        workers[id] = scope.launch {
                            try {
                                if (id > 0) delay(60L * id.coerceAtMost(8))
                                while (isActive) {
                                    val want = target.get().coerceIn(1, MAX_CONNECTIONS)
                                    if (id >= want) break
                                    val idx = next.getAndIncrement()
                                    if (idx >= count) break
                                    if (done.contains(idx)) continue
                                    fetchChunk(this@run, idx, channel)
                                    done.add(idx)
                                    ensureActive()
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                failure.compareAndSet(null, e)
                            } finally {
                                // 只移除自己这个 job，避免与同编号的新连接竞争
                                workers.remove(id, coroutineContext[Job])
                            }
                        }
                    }
                    val desired0 = target.get().coerceIn(1, MAX_CONNECTIONS).coerceAtMost(count)
                    for (i in 0 until desired0) spawn(i)
                    try {
                        while (workers.isNotEmpty() || next.get() < count) {
                            delay(250)
                            if (failure.get() != null) {
                                workers.values.forEach { it.cancel() }
                                break
                            }
                            val now = System.nanoTime()
                            val cur = bytes.get()
                            val dt = (now - prevTime) / 1e9
                            val sp = if (dt > 0) ((cur - prevBytes) / dt).toLong() else 0L
                            prevBytes = cur
                            prevTime = now
                            val want = target.get().coerceIn(1, MAX_CONNECTIONS).coerceAtMost(count)
                            connections = want
                            // 线程数调高时补开新连接；调低时超出编号的连接在完成当前分块后退出
                            if (next.get() < count) for (i in 0 until want) if (workers[i] == null) spawn(i)
                            publish(DlStatus.RUNNING, speed = max(0L, sp))
                            saveMeta()
                        }
                        workers.values.toList().forEach { it.join() }
                    } finally {
                        if (!isActive) workers.values.forEach { it.cancel() }
                    }
                }
                failure.get()?.let { throw it }
            } finally {
                runCatching { channel.force(true) }
            }
        }
        if (committed() < total) throw IOException("下载不完整：${committed()} / $total 字节")
        if (finalFile.exists()) finalFile.delete()
        if (!partFile.renameTo(finalFile)) throw IOException("重命名下载文件失败")
        runCatching { metaFile.delete() }
        task = t0.copy(
            file = finalFile, total = total, done = total, status = DlStatus.DONE,
            speed = 0, connections = connections, resumed = resumedFlag,
        )
        refreshFiles()
    }

    private fun chooseChunk(total: Long): Long = max(MIN_CHUNK, min(MAX_CHUNK, total / 32))

    private fun probe(url: String): Probe {
        var conn: HttpURLConnection? = null
        try {
            conn = open(url, "bytes=0-0")
            val code = conn.responseCode
            return when (code) {
                HttpURLConnection.HTTP_PARTIAL -> {
                    val cr = conn.getHeaderField("Content-Range") ?: ""
                    val total = parseTotalFromContentRange(cr)
                    if (total <= 0) throw IOException("服务器 Range 响应缺少总大小：$cr")
                    Probe(total, true)
                }
                HttpURLConnection.HTTP_OK -> Probe(conn.contentLengthLong, false)
                else -> throw IOException("服务器返回 HTTP $code")
            }
        } finally {
            conn?.disconnect()
        }
    }

    private fun open(url: String, range: String?): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = true
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Encoding", "identity")
        if (range != null) c.setRequestProperty("Range", range)
        return c
    }

    private suspend fun fetchChunk(r: Runner, idx: Int, channel: FileChannel) {
        val start = idx * r.chunk
        val len = r.chunkLen(idx)
        val end = start + len - 1
        var lastErr: Exception? = null
        for (attempt in 0 until MAX_RETRIES) {
            coroutineContext.ensureActive()
            var conn: HttpURLConnection? = null
            var read: Long = 0
            try {
                conn = open(r.t0.url, if (r.ranges) "bytes=$start-$end" else null)
                r.openConns.add(conn)
                val code = conn.responseCode
                val ok = code == HttpURLConnection.HTTP_PARTIAL || (code == HttpURLConnection.HTTP_OK && !r.ranges)
                if (!ok) throw IOException("HTTP $code")
                conn.inputStream.use { input ->
                    val buf = ByteArray(IO_BUF)
                    var pos = start
                    var remaining = len
                    while (remaining > 0) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf, 0, min(remaining, buf.size.toLong()).toInt())
                        if (n < 0) throw IOException("连接提前结束（还差 $remaining 字节）")
                        val bb = ByteBuffer.wrap(buf, 0, n)
                        var p = pos
                        while (bb.hasRemaining()) {
                            val w = channel.write(bb, p)
                            if (w <= 0) throw IOException("写入 .part 文件失败")
                            p += w
                        }
                        pos += n
                        remaining -= n
                        read += n
                        r.bytes.addAndGet(n.toLong())
                    }
                }
                r.openConns.remove(conn)
                conn.disconnect()
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { conn?.disconnect() }
                if (conn != null) r.openConns.remove(conn)
                if (read > 0) r.bytes.addAndGet(-read) // 本块重试时从头重下，回滚已计进度
                lastErr = e
                coroutineContext.ensureActive()
                if (attempt < MAX_RETRIES - 1) delay(500L shl attempt)
            }
        }
        throw lastErr ?: IOException("下载失败")
    }

    companion object {
        const val MIN_CHUNK = 1L * 1024 * 1024
        const val MAX_CHUNK = 4L * 1024 * 1024
        const val MAX_CONNECTIONS = 256
        const val DEFAULT_CONNECTIONS = 8
        const val MAX_RETRIES = 5
        const val IO_BUF = 64 * 1024
        const val UA = "HonorOtaFinder/2.2 (Android)"
        val OWN_ZIP = Regex("^.+_\\d+\\.zip$")

        fun parseTotalFromContentRange(v: String): Long {
            val slash = v.lastIndexOf('/')
            if (slash < 0) return -1
            return v.substring(slash + 1).trim().toLongOrNull() ?: -1
        }
    }

    /** 测试 / 截图用：直接设置任务状态。 */
    fun setTaskForTest(t: DlTask?) {
        task = t
    }

    /** 测试 / 截图用：直接设置已下载文件列表。 */
    fun setFilesForTest(list: List<DlFile>) {
        files = list
    }
}
