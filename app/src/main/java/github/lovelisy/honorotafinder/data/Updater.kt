package github.lovelisy.honorotafinder.data

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

enum class UpdatePhase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, PROBING, DOWNLOADING, READY, FAILED }

enum class ProbeState { WAITING, TESTING, OK, FAILED }

/** 一个下载源的测速结果。 */
data class MirrorProbe(
    val id: String,
    val label: String,
    val url: String,
    val speed: Long = 0L,
    val latencyMs: Long = 0L,
    val state: ProbeState = ProbeState.WAITING,
    val error: String? = null,
)

data class UpdateInfo(
    val tag: String,
    val version: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long,
    val apkSha256: String = "",
    val releaseUrl: String = "",
)

data class UpdateState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val info: UpdateInfo? = null,
    val error: String? = null,
    val probes: List<MirrorProbe> = emptyList(),
    val chosenId: String = "",
    val progress: Float = 0f,
    val done: Long = 0L,
    val total: Long = 0L,
    val speed: Long = 0L,
    val apkPath: String = "",
) {
    /** 已检测到比当前更新的版本：界面必须显示不可取消的强制更新弹窗。 */
    val mandatory: Boolean
        get() = info != null && phase != UpdatePhase.IDLE && phase != UpdatePhase.CHECKING && phase != UpdatePhase.UP_TO_DATE

    val chosen: MirrorProbe? get() = probes.firstOrNull { it.id == chosenId }
}

/** 更新检测与镜像下载用到的纯函数，方便单元测试。 */
object UpdateUtil {

    fun versionParts(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
            .split('.').map { it.trim().toIntOrNull() ?: 0 }

    fun compareVersions(a: String, b: String): Int {
        val pa = versionParts(a)
        val pb = versionParts(b)
        for (i in 0 until max(pa.size, pb.size)) {
            val d = (pa.getOrNull(i) ?: 0) - (pb.getOrNull(i) ?: 0)
            if (d != 0) return if (d > 0) 1 else -1
        }
        return 0
    }

    fun isNewer(remote: String, current: String): Boolean = compareVersions(remote, current) > 0

    /** 解析 GitHub Releases latest JSON；没有 APK 资产或格式不对返回 null。 */
    fun parseReleaseJson(text: String): UpdateInfo? {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val tag = o.optString("tag_name").trim()
        if (tag.isEmpty()) return null
        val assets = o.optJSONArray("assets") ?: return null
        var apk: JSONObject? = null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val n = a.optString("name")
            if (n.endsWith(".apk", ignoreCase = true) && a.optString("browser_download_url").isNotEmpty()) {
                apk = a
                break
            }
        }
        apk ?: return null
        val version = tag.removePrefix("v").removePrefix("V")
        val digest = apk.optString("digest").removePrefix("sha256:").lowercase(Locale.ROOT)
        return UpdateInfo(
            tag = tag,
            version = version,
            notes = o.optString("body", "").trim(),
            apkUrl = apk.optString("browser_download_url"),
            apkName = apk.optString("name"),
            apkSize = apk.optLong("size", 0L),
            apkSha256 = if (digest.length == 64) digest else "",
            releaseUrl = o.optString("html_url", ""),
        )
    }

    /** 把 GitHub Release 的 Markdown 说明压成手机上易读的纯文本。 */
    fun cleanNotes(raw: String): String {
        if (raw.isBlank()) return ""
        val out = StringBuilder()
        for (line in raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            var l = line.trimEnd()
            l = l.replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
            l = l.replace(Regex("__([^_]+)__"), "$1")
            l = l.replace(Regex("`([^`]+)`"), "$1")
            l = l.replace(Regex("\\[([^\\]]+)]\\(([^)]+)\\)"), "$1")
            l = when {
                l.startsWith("### ") -> "▸ " + l.removePrefix("### ").trim()
                l.startsWith("## ") -> "▸ " + l.removePrefix("## ").trim()
                l.startsWith("# ") -> l.removePrefix("# ").trim()
                l.startsWith("- ") -> "• " + l.removePrefix("- ").trim()
                l.startsWith("* ") -> "• " + l.removePrefix("* ").trim()
                else -> l
            }
            out.append(l).append('\n')
        }
        return out.toString().trim().replace(Regex("\n{3,}"), "\n\n")
    }

    fun fmtSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0) return "—"
        return when {
            bytesPerSec >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / 1048576.0)
            bytesPerSec >= 1024 -> String.format(Locale.US, "%d KB/s", bytesPerSec / 1024)
            else -> "$bytesPerSec B/s"
        }
    }

    fun fmtBytes(n: Long): String {
        if (n <= 0) return "0 B"
        return when {
            n >= 1024 * 1024 -> String.format(Locale.US, "%.2f MB", n / 1048576.0)
            n >= 1024 -> String.format(Locale.US, "%.1f KB", n / 1024.0)
            else -> "$n B"
        }
    }

    fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { String.format("%02x", it) }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { String.format("%02x", it) }
    }
}

/** 下载源：GitHub 直连 + 国内可用的 GitHub 加速镜像。 */
object UpdateSources {
    data class Mirror(val id: String, val label: String, val prefix: String)

    /** 默认镜像模式：自动测速选最快。 */
    const val MIRROR_AUTO = "auto"

    const val REPO_API = "https://api.github.com/repos/lovelisy/HonorOtaFinder/releases/latest"
    const val GH_PROXY = "https://gh-proxy.com/"

    /** GitHub API 候选：直连优先，失败回退镜像。 */
    val API_CANDIDATES = listOf(
        REPO_API,
        GH_PROXY + REPO_API,
    )

    val MIRRORS = listOf(
        Mirror("github", "GitHub 直连", ""),
        Mirror("ghproxy", "gh-proxy 镜像", "https://gh-proxy.com/"),
        Mirror("ghfast", "ghfast 镜像", "https://ghfast.top/"),
        Mirror("ghproxy-net", "ghproxy.net 镜像", "https://ghproxy.net/"),
        Mirror("moeyy", "moeyy 镜像", "https://github.moeyy.xyz/"),
    )

    fun mirrorProbes(original: String, mirrors: List<Mirror> = MIRRORS): List<MirrorProbe> = mirrors.map { m ->
        MirrorProbe(m.id, m.label, if (m.prefix.isEmpty()) original else m.prefix + original)
    }

    /** 按 id 找固定镜像；auto 或未知 id 返回 null（表示自动）。 */
    fun mirrorById(id: String?): Mirror? =
        if (id.isNullOrEmpty() || id == MIRROR_AUTO) null else MIRRORS.firstOrNull { it.id == id }

    fun mirrorLabel(id: String?): String = mirrorById(id)?.label ?: "自动"
}

/**
 * 应用更新控制器：启动检查 + 手动检查 → 强制更新弹窗 → 各下载源测速选最快镜像 →
 * 下载 APK（可校验 SHA-256）→ 由界面调起系统安装器。
 * 所有网络与文件读写都在 IO 线程；状态更新回到主线程。
 */
class UpdateController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val snack: (String) -> Unit = {},
    private val apiCandidates: List<String> = UpdateSources.API_CANDIDATES,
    val currentVersion: String = appVersionName(app),
    private val mirrors: List<UpdateSources.Mirror> = UpdateSources.MIRRORS,
) {
    var state by mutableStateOf(UpdateState()); private set
    private var job: Job? = null
    private val prefs = app.getSharedPreferences("honor", Context.MODE_PRIVATE)

    /** GitHub 镜像模式：auto（默认，自动测速选最快）或固定某个镜像的 id。 */
    var mirrorMode by mutableStateOf(prefs.getString("upd.mirror", UpdateSources.MIRROR_AUTO) ?: UpdateSources.MIRROR_AUTO); private set

    /** 当前镜像设置的显示名：自动 / gh-proxy 镜像 等。 */
    val mirrorLabel: String get() = UpdateSources.mirrorLabel(mirrorMode)

    /** 切换 GitHub 镜像（auto 或 UpdateSources.MIRRORS 中的 id），持久化并影响后续检测与下载。 */
    fun chooseMirror(id: String) {
        val next = if (id == UpdateSources.MIRROR_AUTO || UpdateSources.mirrorById(id) != null) id else UpdateSources.MIRROR_AUTO
        if (next == mirrorMode) return
        mirrorMode = next
        prefs.edit().putString("upd.mirror", next).apply()
        snack(if (next == UpdateSources.MIRROR_AUTO) "镜像已设为自动（测速选最快）" else "镜像已设为 ${UpdateSources.mirrorLabel(next)}")
    }

    /** 检查 GitHub Releases 最新版本；manual=true 时给出「检查中 / 已是最新 / 失败」提示。 */
    fun check(manual: Boolean = false) {
        val cur = state
        if (cur.info != null) {
            if (manual) snack("已检测到新版本 v${cur.info.version}")
            return
        }
        if (cur.phase == UpdatePhase.CHECKING) return
        state = state.copy(phase = UpdatePhase.CHECKING, error = null)
        if (manual) snack("正在检查更新…")
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    var raw: String? = null
                    for (u in candidateApis()) {
                        raw = fetchLatestRaw(u)
                        if (raw != null) break
                    }
                    var found = raw?.let { UpdateUtil.parseReleaseJson(it) }
                    if (found != null) {
                        prefs.edit().putString("upd.info", raw).apply()
                    } else {
                        // 网络或 API 不可用时回退上次成功检测到的版本，避免断网 / 限流绕过强制更新
                        found = prefs.getString("upd.info", null)?.let { UpdateUtil.parseReleaseJson(it) }
                    }
                    found
                }
            }
            val info = res.getOrNull()
            if (info == null) {
                state = state.copy(phase = UpdatePhase.FAILED, error = "无法获取 GitHub 版本信息")
                if (manual) snack("检查更新失败，请检查网络后重试")
                return@launch
            }
            if (!UpdateUtil.isNewer(info.version, currentVersion)) {
                prefs.edit().remove("upd.info").apply()
                state = UpdateState(phase = UpdatePhase.UP_TO_DATE)
                if (manual) snack("已是最新版本 v$currentVersion")
                return@launch
            }
            val cached = withContext(Dispatchers.IO) { cachedApk(info) }
            state = UpdateState(
                phase = if (cached != null) UpdatePhase.READY else UpdatePhase.AVAILABLE,
                info = info,
                apkPath = cached?.absolutePath ?: "",
                total = cached?.length() ?: info.apkSize,
                done = cached?.length() ?: 0L,
                progress = if (cached != null) 1f else 0f,
            )
        }
    }

    /** 开始更新：并发测速所有下载源 → 选最快源下载 → 失败自动切换下一源。 */
    fun startUpdate() {
        val info = state.info ?: return
        if (state.phase == UpdatePhase.PROBING || state.phase == UpdatePhase.DOWNLOADING) return
        if (state.phase == UpdatePhase.READY && state.apkPath.isNotEmpty() && File(state.apkPath).isFile) return
        job?.cancel()
        val all = UpdateSources.mirrorProbes(info.apkUrl, mirrors)
        val fixedId = UpdateSources.mirrorById(mirrorMode)?.id
        state = state.copy(
            phase = UpdatePhase.PROBING, error = null, probes = all, chosenId = "",
            progress = 0f, done = 0L, total = info.apkSize, speed = 0L, apkPath = "",
        )
        job = scope.launch {
            try {
                // 1) 测速：自动模式并发测所有源；固定镜像先单独测它，失败再回退测其余源
                suspend fun measure(list: List<MirrorProbe>) {
                    coroutineScope {
                        for (p in list) launch {
                            state = state.copy(
                                probes = state.probes.map { if (it.id == p.id) it.copy(state = ProbeState.TESTING) else it },
                            )
                            val r = withContext(Dispatchers.IO) { probeMirror(p.url) }
                            val done = p.copy(
                                speed = r.speed,
                                latencyMs = r.latencyMs,
                                state = if (r.ok) ProbeState.OK else ProbeState.FAILED,
                                error = r.error,
                            )
                            state = state.copy(
                                probes = state.probes.map { if (it.id == p.id) done else it },
                            )
                        }
                    }
                }
                val fixedProbe = all.firstOrNull { it.id == fixedId }
                if (fixedProbe != null) {
                    measure(listOf(fixedProbe))
                    if (state.probes.firstOrNull { it.id == fixedId }?.state != ProbeState.OK) {
                        // 固定镜像不可用：自动回退测其余下载源
                        measure(all.filter { it.id != fixedId })
                    }
                } else {
                    measure(all)
                }
                val okSources = state.probes.filter { it.state == ProbeState.OK }.sortedByDescending { it.speed }
                if (okSources.isEmpty()) {
                    state = state.copy(phase = UpdatePhase.FAILED, error = "所有下载源测速失败，请检查网络后重试")
                    return@launch
                }
                // 2) 按测速结果从快到慢依次尝试下载
                for (m in okSources) {
                    state = state.copy(
                        phase = UpdatePhase.DOWNLOADING, chosenId = m.id,
                        progress = 0f, done = 0L, total = info.apkSize, speed = 0L, error = null,
                    )
                    val doneA = AtomicLong(0)
                    val totalA = AtomicLong(info.apkSize)
                    val speedA = AtomicLong(0)
                    val ticker = launch {
                        while (isActive) {
                            delay(160)
                            val d = doneA.get()
                            val t = totalA.get()
                            state = state.copy(
                                done = d,
                                total = if (t > 0) t else d,
                                progress = if (t > 0) (d.toDouble() / t).coerceIn(0.0, 1.0).toFloat() else 0f,
                                speed = speedA.get(),
                            )
                        }
                    }
                    val file = try {
                        withContext(Dispatchers.IO) { downloadFrom(info, m, doneA, totalA, speedA) }
                    } finally {
                        ticker.cancel()
                    }
                    if (file != null) {
                        state = state.copy(
                            phase = UpdatePhase.READY,
                            apkPath = file.absolutePath,
                            done = file.length(),
                            total = file.length(),
                            progress = 1f,
                            speed = 0L,
                        )
                        return@launch
                    }
                }
                state = state.copy(phase = UpdatePhase.FAILED, error = "下载失败，已尝试全部可用下载源")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                state = state.copy(phase = UpdatePhase.FAILED, error = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** GitHub API 候选：设置了固定镜像时先试该镜像，再按默认候选回退。 */
    private fun candidateApis(): List<String> {
        val fixed = mirrors.firstOrNull { it.id == mirrorMode } ?: return apiCandidates
        if (fixed.prefix.isEmpty()) return apiCandidates
        return (listOf(fixed.prefix + UpdateSources.REPO_API) + apiCandidates).distinct()
    }

    private fun fetchLatestRaw(url: String): String? {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 6000
                readTimeout = 10000
                setRequestProperty("User-Agent", DlController.UA)
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                useCaches = false
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return if (UpdateUtil.parseReleaseJson(text) != null) text else null
        } catch (_: Throwable) {
            return null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private data class ProbeResult(val ok: Boolean, val speed: Long, val latencyMs: Long, val error: String? = null)

    /** 对一个下载源做 256KB Range 测速；读满 256KB 或 4 秒即止。 */
    private fun probeMirror(url: String): ProbeResult {
        val want = 256 * 1024
        var conn: HttpURLConnection? = null
        val t0 = System.nanoTime()
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 4000
                readTimeout = 5000
                setRequestProperty("User-Agent", DlController.UA)
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Range", "bytes=0-${want - 1}")
            }
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                return ProbeResult(false, 0L, 0L, "HTTP $code")
            }
            val t1 = System.nanoTime()
            val latency = (t1 - t0) / 1_000_000
            var read = 0L
            conn.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                val deadline = System.nanoTime() + 4_000_000_000L
                while (read < want && System.nanoTime() < deadline) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), want - read).toInt())
                    if (n < 0) break
                    read += n
                }
            }
            if (read < 32 * 1024) return ProbeResult(false, 0L, latency, "数据过少")
            val elapsed = max(1L, System.nanoTime() - t1)
            val speed = (read * 1_000_000_000L) / elapsed
            return ProbeResult(true, speed, latency)
        } catch (e: Exception) {
            return ProbeResult(false, 0L, 0L, e.message ?: "连接失败")
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun downloadFrom(
        info: UpdateInfo,
        mirror: MirrorProbe,
        doneA: AtomicLong,
        totalA: AtomicLong,
        speedA: AtomicLong,
    ): File? {
        val dir = updateDir() ?: return null
        val finalFile = File(dir, apkFileName(info))
        val part = File(dir, finalFile.name + ".part")
        runCatching { if (part.exists()) part.delete() }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(mirror.url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 10_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", DlController.UA)
                setRequestProperty("Accept-Encoding", "identity")
            }
            val code = conn.responseCode
            if (code !in 200..299) return null
            val len = conn.contentLengthLong
            if (len > 0) totalA.set(len)
            var done = 0L
            var windowBytes = 0L
            var windowStart = System.nanoTime()
            conn.inputStream.use { input ->
                FileOutputStream(part).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw CancellationException()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        doneA.set(done)
                        windowBytes += n
                        val now = System.nanoTime()
                        if (now - windowStart >= 400_000_000L) {
                            speedA.set(windowBytes * 1_000_000_000L / max(1L, now - windowStart))
                            windowBytes = 0
                            windowStart = now
                        }
                    }
                }
            }
            if (done <= 0) return null
            if (info.apkSize > 0 && done != info.apkSize) return null
            if (info.apkSha256.isNotEmpty() && UpdateUtil.sha256Hex(part) != info.apkSha256) {
                runCatching { part.delete() }
                return null
            }
            if (finalFile.exists()) finalFile.delete()
            if (!part.renameTo(finalFile)) return null
            return finalFile
        } catch (e: CancellationException) {
            runCatching { part.delete() }
            throw e
        } catch (_: Throwable) {
            runCatching { part.delete() }
            return null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    /** 已下载且校验通过的更新包只复用一次。 */
    private fun cachedApk(info: UpdateInfo): File? {
        val dir = updateDir() ?: return null
        val f = File(dir, apkFileName(info))
        if (!f.isFile || f.length() <= 0) return null
        if (info.apkSize > 0 && f.length() != info.apkSize) {
            runCatching { f.delete() }
            return null
        }
        if (info.apkSha256.isNotEmpty() && UpdateUtil.sha256Hex(f) != info.apkSha256) {
            runCatching { f.delete() }
            return null
        }
        return f
    }

    private fun updateDir(): File? {
        val base = app.getExternalFilesDir("update") ?: File(app.filesDir, "update")
        if (!base.isDirectory && !base.mkdirs()) return null
        return base
    }

    private fun apkFileName(info: UpdateInfo): String {
        val raw = info.apkName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
        return when {
            raw.endsWith(".apk", ignoreCase = true) -> raw
            raw.isNotBlank() -> "$raw.apk"
            else -> "HonorOtaFinder-${info.version}.apk"
        }
    }

    /** 测试 / 截图用：直接注入状态，不触发网络。 */
    fun setStateForTest(s: UpdateState) {
        state = s
    }

    companion object {
        private fun appVersionName(app: Application): String = runCatching {
            val pm = app.packageManager
            @Suppress("DEPRECATION")
            pm.getPackageInfo(app.packageName, 0).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "0.0.0"
    }
}
