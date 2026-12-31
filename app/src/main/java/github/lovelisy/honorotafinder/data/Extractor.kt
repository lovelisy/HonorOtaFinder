package github.lovelisy.honorotafinder.data

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import github.lovelisy.honorotafinder.payload.FileSource
import github.lovelisy.honorotafinder.payload.FirmwareFields
import github.lovelisy.honorotafinder.payload.FirmwareMetadata
import github.lovelisy.honorotafinder.payload.HttpSource
import github.lovelisy.honorotafinder.payload.OpType
import github.lovelisy.honorotafinder.payload.ParsedPayload
import github.lovelisy.honorotafinder.payload.PayloadExtractor
import github.lovelisy.honorotafinder.payload.PayloadParser
import github.lovelisy.honorotafinder.payload.PayloadSource
import github.lovelisy.honorotafinder.payload.UriSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ExPhase { IDLE, PARSING, READY, RUNNING, DONE, FAILED }

/** 解析面板里的一个分区行。 */
data class ExPart(
    val name: String,
    val size: Long,
    val ops: Int,
    val opSummary: String,
    val supported: Boolean,
    val reason: String?,
    val hasHash: Boolean,
)

data class ExDone(val name: String, val size: Long, val verified: Boolean?, val path: String, val error: String? = null)

data class ExState(
    val phase: ExPhase = ExPhase.IDLE,
    val error: String? = null,
    val fileName: String = "",
    val fileSize: Long = 0L,
    val androidVersion: String = "",
    val securityPatch: String = "",
    val fingerprint: String = "",
    val blockSize: Int = 0,
    val payloadVersion: Long = 0L,
    val manifestSize: Long = 0L,
    val partitions: List<ExPart> = emptyList(),
    val selected: Set<String> = emptySet(),
    val outDir: String = "",
    val publicOut: Boolean = false,
    /** 来源是远程链接（只读清单 + 只下载所选分区），不是本地文件。 */
    val remote: Boolean = false,
    val current: String? = null,
    val partProgress: Float = 0f,
    val overall: Float = 0f,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
    val results: List<ExDone> = emptyList(),
    /** 所选分区打包成的单个 ZIP 路径（DONE 后有效）。 */
    val zipPath: String = "",
) {
    val selectedParts: List<ExPart> get() = partitions.filter { it.supported && it.name in selected }
    val selectedBytes: Long get() = selectedParts.sumOf { it.size }
    val supportedCount: Int get() = partitions.count { it.supported }
}

/**
 * payload 解析与分区提取状态机（下载页 / 解析页面使用）。
 * 支持本地 SAF 文件与已下载文件；解析结果来自 [PayloadParser]，
 * 固件信息来自 OTA 内 metadata（[FirmwareMetadata]），
 * 提取由 [PayloadExtractor] 完成（断点续提、SHA-256 校验）。
 */
class ExController(
    private val app: Application,
    private val scope: CoroutineScope,
    private val onShow: () -> Unit = {},
    /** 分区打包成 ZIP 完成后回调（用于把它加入下载页的已下载记录）。 */
    private val onExtracted: (File) -> Unit = {},
    private val snack: (String) -> Unit,
) {
    var state by mutableStateOf(ExState()); private set
    var sheetOpen by mutableStateOf(false)

    private var job: Job? = null
    private var parsed: ParsedPayload? = null
    private var sourceFactory: (() -> PayloadSource)? = null
    private var openedKey: String? = null
    private var versionTag = "firmware"
    private var modelTag = ""
    private var kernelTag = ""

    /** 有可展示/可继续的解析结果。 */
    val hasContent: Boolean
        get() = state.phase == ExPhase.PARSING || state.phase == ExPhase.RUNNING ||
            (state.phase != ExPhase.IDLE && state.partitions.isNotEmpty())

    fun open(file: File, version: String, model: String = "", kernel: String = "") {
        openWith(file.absolutePath, file.name, file.length(), version, model = model, kernel = kernel) { FileSource(file) }
    }

    /** 从系统文件选择器选中的文档直接解析（不复制文件）。 */
    fun openUri(uri: Uri) {
        val key = uri.toString()
        var name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "payload.bin"
        var size = 0L
        runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        if (!c.isNull(0)) name = c.getString(0)
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
        }
        val base = name.substringBeforeLast('.', name).ifBlank { "firmware" }
        openWith(key, name, size, base) { UriSource.open(app, uri) }
    }

    /**
     * 直接解析 OTA 全量包直链：按 HTTP Range 只读 ZIP 目录 / payload 清单，
     * 解析后可勾选分区单独提取（仅下载所选分区，不必先下载整包）。
     */
    fun openUrl(rawUrl: String, version: String?, model: String = "", kernel: String = "") {
        val url = rawUrl.trim()
        if (url.isEmpty()) {
            snack("请先填写 OTA 直链")
            return
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            snack("链接需要以 http:// 或 https:// 开头")
            return
        }
        val name = runCatching { java.net.URL(url).path.substringAfterLast('/') }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: "payload.bin"
        val ver = version?.takeIf { it.isNotBlank() }
            ?: name.substringBeforeLast('.', name).ifBlank { "firmware" }
        openWith(url, name, 0L, ver, remote = true, model = model, kernel = kernel) { HttpSource.open(url) }
    }

    internal fun openWith(
        key: String,
        name: String,
        size: Long,
        version: String,
        remote: Boolean = false,
        model: String = "",
        kernel: String = "",
        factory: () -> PayloadSource,
    ) {
        if (openedKey == key && parsed != null && state.phase != ExPhase.IDLE && state.phase != ExPhase.FAILED) {
            refreshOutDir()
        } else {
            prepare(key, name, size, version, remote, model, kernel, factory)
        }
        sheetOpen = true
        onShow()
    }

    fun closeSheet() {
        sheetOpen = false
    }

    fun dismiss() {
        sheetOpen = false
        if (state.phase != ExPhase.RUNNING) {
            job?.cancel()
            state = ExState()
            parsed = null
            sourceFactory = null
            openedKey = null
        }
    }

    private fun prepare(
        key: String,
        name: String,
        size: Long,
        version: String,
        remote: Boolean,
        model: String,
        kernel: String,
        factory: () -> PayloadSource,
    ) {
        job?.cancel()
        openedKey = key
        sourceFactory = factory
        parsed = null
        versionTag = sanitize(version)
        modelTag = ZipNaming.clean(model)
        kernelTag = ZipNaming.kernelShort(kernel)
        val (dir, pub) = resolveOutDir(versionTag)
        state = ExState(
            phase = ExPhase.PARSING,
            fileName = name,
            fileSize = size,
            outDir = dir.absolutePath,
            publicOut = pub,
            remote = remote,
        )
        job = scope.launch {
            try {
                val (p, meta) = withContext(Dispatchers.IO) {
                    factory().use { src ->
                        val p = PayloadParser.parse(src)
                        val meta = runCatching { FirmwareMetadata.readFromArchive(src, p.manifest) }
                            .getOrDefault(FirmwareFields())
                        p to meta
                    }
                }
                parsed = p
                val parts = p.partitions.map { toExPart(it, p.blockSize) }
                state = state.copy(
                    phase = ExPhase.READY,
                    fileSize = maxOf(state.fileSize, p.archiveSize),
                    androidVersion = meta.androidVersion,
                    securityPatch = meta.securityPatchLevel,
                    fingerprint = meta.fingerprint,
                    blockSize = p.blockSize,
                    payloadVersion = p.formatVersion,
                    manifestSize = p.manifestSize,
                    partitions = parts,
                    selected = emptySet(),
                    results = emptyList(),
                    zipPath = "",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(phase = ExPhase.FAILED, error = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun toExPart(part: github.lovelisy.honorotafinder.payload.PartitionUpdate, blockSize: Int): ExPart {
        var alloc = 0L
        for (op in part.operations) for (e in op.dstExtents) alloc = maxOf(alloc, (e.startBlock + e.numBlocks) * blockSize)
        val size = if (part.hasNewPartitionInfo && part.newSize > 0) part.newSize else alloc
        val counts = LinkedHashMap<String, Int>()
        for (op in part.operations) {
            val n = OpType.name(op.type)
            counts[n] = (counts[n] ?: 0) + 1
        }
        val unsupported = part.operations.firstNotNullOfOrNull { op ->
            PayloadExtractor.unsupportedReason(op)?.let { "${OpType.name(op.type)}：$it" }
        }
        return ExPart(
            name = part.name,
            size = size,
            ops = part.operations.size,
            opSummary = counts.entries.joinToString(" · ") { "${it.key}×${it.value}" },
            supported = unsupported == null && part.operations.isNotEmpty(),
            reason = unsupported ?: if (part.operations.isEmpty()) "没有可提取的操作" else null,
            hasHash = part.newHash.size == 32,
        )
    }

    fun toggle(name: String) {
        if (state.phase != ExPhase.READY) return
        val p = state.partitions.firstOrNull { it.name == name } ?: return
        if (!p.supported) return
        state = state.copy(selected = if (name in state.selected) state.selected - name else state.selected + name)
    }

    fun selectAll() {
        if (state.phase != ExPhase.READY) return
        state = state.copy(selected = state.partitions.filter { it.supported }.map { it.name }.toSet())
    }

    fun selectNone() {
        if (state.phase != ExPhase.READY) return
        state = state.copy(selected = emptySet())
    }

    /** 免 root 保存到公共 Download 需要「所有文件访问」权限（Android 11+），授权后刷新输出目录。 */
    fun refreshOutDir() {
        if (state.phase == ExPhase.RUNNING || state.phase == ExPhase.IDLE || state.phase == ExPhase.PARSING) return
        val (dir, pub) = resolveOutDir(versionTag)
        if (dir.absolutePath != state.outDir || pub != state.publicOut) {
            state = state.copy(outDir = dir.absolutePath, publicOut = pub)
        }
    }

    /**
     * 下载并提取当前勾选的分区：所有分区统一打包进一个 ZIP 保存到
     * `Download/HonorOtaFinder/<版本>/<版本>_<分区名>.zip`，不再分散生成多个文件。
     */
    fun start() {
        if (state.phase != ExPhase.READY) return
        val sel = state.selectedParts
        if (sel.isEmpty()) {
            snack("先勾选要下载的分区")
            return
        }
        launchExtract(sel)
    }

    private fun launchExtract(sel: List<ExPart>) {
        val p = parsed ?: return
        val factory = sourceFactory ?: return
        val outDir = File(state.outDir)
        val total = sel.sumOf { it.size }.coerceAtLeast(1L)
        val zipFile = File(outDir, ZipNaming.partitionZipName(modelTag, kernelTag, versionTag, sel.map { it.name }))
        val outputs = sel.associate { it.name to "${it.name}.img" }
        state = state.copy(
            phase = ExPhase.RUNNING, error = null,
            current = null, partProgress = 0f, overall = 0f, bytesDone = 0, bytesTotal = total,
            results = emptyList(), zipPath = "",
        )
        job = scope.launch {
            val tmpDir = File(outDir, ".pack_${System.nanoTime()}")
            try {
                // 建目录 + 打开固件源（远程链接会发起 HTTP Range 探测）必须在 IO 线程，
                // 否则会在主线程触发 NetworkOnMainThreadException。
                val src: PayloadSource = withContext(Dispatchers.IO) {
                    if (!outDir.isDirectory && !outDir.mkdirs()) throw IOException("无法创建输出目录：${outDir.absolutePath}")
                    if (!tmpDir.isDirectory && !tmpDir.mkdirs()) throw IOException("无法创建临时目录：${tmpDir.absolutePath}")
                    factory()
                }
                // 2) 提取到临时目录（校验 SHA-256），进度占 0–93%
                try {
                    val extractor = PayloadExtractor()
                    var base = 0L
                    for (part in sel) {
                        val pu = p.partitions.first { it.name == part.name }
                        val prog = AtomicReference(0f)
                        state = state.copy(current = part.name, partProgress = 0f)
                        val ticker = launch {
                            while (isActive) {
                                delay(160)
                                val pf = prog.get()
                                val frac = ((base + pf * part.size) / total).coerceIn(0f, 1f)
                                state = state.copy(
                                    partProgress = pf,
                                    overall = frac * EXTRACT_WEIGHT,
                                    bytesDone = (base + (pf * part.size).toLong()).coerceAtMost(total),
                                )
                            }
                        }
                        try {
                            extractor.extractPartition(p, src, pu, tmpDir, verify = true) { prog.set(it) }
                        } finally {
                            ticker.cancel()
                        }
                        base += part.size
                        state = state.copy(
                            overall = (base.toFloat() / total).coerceIn(0f, 1f) * EXTRACT_WEIGHT,
                            bytesDone = base.coerceAtMost(total),
                            partProgress = 1f,
                        )
                    }
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) { runCatching { src.close() } }
                }
                // 3) 把临时镜像统一打进一个 ZIP（ZIP64 自动启用），进度占 93–100%
                state = state.copy(current = "打包 ZIP", partProgress = 0f)
                val zipDone = AtomicLong(0)
                val zipTicker = launch {
                    while (isActive) {
                        delay(160)
                        val frac = (zipDone.get().toDouble() / total.coerceAtLeast(1L)).coerceIn(0.0, 1.0).toFloat()
                        state = state.copy(
                            partProgress = frac,
                            overall = EXTRACT_WEIGHT + (1f - EXTRACT_WEIGHT) * frac,
                            bytesDone = (frac * total).toLong().coerceAtMost(total),
                        )
                    }
                }
                try {
                    withContext(Dispatchers.IO) {
                        packZip(tmpDir, zipFile, sel.map { it.name }, outputs, total) { delta ->
                            zipDone.addAndGet(delta)
                        }
                    }
                } finally {
                    zipTicker.cancel()
                }
                withContext(NonCancellable + Dispatchers.IO) { deleteRecursively(tmpDir) }
                val results = sel.map { part ->
                    ExDone(part.name, part.size, true, zipFile.absolutePath)
                }
                state = state.copy(
                    phase = ExPhase.DONE, current = null, overall = 1f, partProgress = 1f,
                    bytesDone = total, results = results, zipPath = zipFile.absolutePath,
                )
                runCatching { onExtracted(zipFile) }
            } catch (e: CancellationException) {
                withContext(NonCancellable + Dispatchers.IO) {
                    deleteRecursively(tmpDir)
                    runCatching { if (zipFile.exists()) zipFile.delete() }
                }
                state = state.copy(
                    phase = ExPhase.READY, current = null, partProgress = 0f, overall = 0f,
                    results = emptyList(), zipPath = "",
                )
                throw e
            } catch (e: Exception) {
                withContext(NonCancellable + Dispatchers.IO) {
                    deleteRecursively(tmpDir)
                    runCatching { if (zipFile.exists()) zipFile.delete() }
                }
                state = state.copy(
                    phase = ExPhase.FAILED, current = null,
                    error = e.message ?: e.javaClass.simpleName,
                    results = emptyList(), zipPath = "",
                )
            }
        }
    }

    /** 把临时目录里的分区镜像写入同一个 ZIP（单文件输出，不保留散落的 .img）。 */
    private fun packZip(
        tmpDir: File,
        zipFile: File,
        names: List<String>,
        outputs: Map<String, String>,
        total: Long,
        onBytes: (Long) -> Unit,
    ) {
        val parent = zipFile.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) throw IOException("无法创建输出目录：${parent.absolutePath}")
        val tmpZip = File(zipFile.parentFile, zipFile.name + ".part")
        runCatching { if (tmpZip.exists()) tmpZip.delete() }
        val buffer = ByteArray(256 * 1024)
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tmpZip))).use { zos ->
                zos.setLevel(Deflater.BEST_SPEED)
                for (name in names) {
                    val file = File(tmpDir, outputs[name] ?: "$name.img")
                    if (!file.isFile) throw IOException("找不到提取出的镜像：$name")
                    zos.putNextEntry(ZipEntry("$name.img"))
                    file.inputStream().use { input ->
                        while (true) {
                            if (Thread.currentThread().isInterrupted) throw CancellationException("打包被中断")
                            val n = input.read(buffer)
                            if (n <= 0) break
                            zos.write(buffer, 0, n)
                            onBytes(n.toLong())
                        }
                    }
                    zos.closeEntry()
                }
            }
            if (zipFile.exists()) zipFile.delete()
            if (!tmpZip.renameTo(zipFile)) throw IOException("保存 ZIP 失败：${zipFile.absolutePath}")
        } catch (e: Throwable) {
            runCatching { tmpZip.delete() }
            throw e
        }
    }

    private fun deleteRecursively(f: File) {
        runCatching {
            if (f.isDirectory) f.listFiles()?.forEach { deleteRecursively(it) }
            f.delete()
        }
    }

    fun cancel() {
        if (state.phase != ExPhase.RUNNING) return
        job?.cancel()
        job = scope.launch {
            delay(400)
            if (state.phase == ExPhase.READY || state.phase == ExPhase.RUNNING) {
                state = state.copy(phase = ExPhase.READY, current = null, partProgress = 0f, overall = 0f)
            }
        }
        snack("已取消下载，未完成的临时文件已清理")
    }

    fun backToReady() {
        if (state.phase == ExPhase.DONE || state.phase == ExPhase.FAILED) {
            state = state.copy(
                phase = ExPhase.READY, error = null, current = null, partProgress = 0f, overall = 0f,
                results = emptyList(), zipPath = "",
            )
        }
    }

    fun resultOf(name: String): ExDone? = state.results.lastOrNull { it.name == name }

    private fun sanitize(s: String): String = s.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "firmware" }

    private fun resolveOutDir(version: String): Pair<File, Boolean> = StoragePaths.versionDir(app, version)

    companion object {
        /** 提取阶段在总进度里的占比，剩下的留给打包 ZIP。 */
        private const val EXTRACT_WEIGHT = 0.93f

        /** 输出 ZIP 文件名：`<机型>-<内核简写>_<分区名>.zip`，未知型号内核或过长时安全退化。 */
        fun zipFileName(version: String, names: List<String>): String =
            ZipNaming.partitionZipName("", "", version, names)
    }

    /** 测试 / 截图用：直接设置状态。 */
    fun setStateForTest(s: ExState) {
        state = s
    }

    fun close() {
        sheetOpen = false
    }
}

/**
 * 应用生成的 ZIP 命名规则：
 *  - 分区提取包：`<机型>-<内核简写>_<分区名连接>.zip`，例如 `LGN-AN00-6.12.38-android16_boot-vendor.zip`
 *  - 整包下载：`<机型>-<内核简写>_<版本>_<versionID>.zip`
 *  - 机型或内核缺任一项（如本地文件选择器、旧记录）时回退 `<版本>_<分区名>.zip`，保持旧命名兼容。
 * 内核版本只取 `主版本-androidX`（如 `6.12.38-android16`），避免文件名过长。
 */
object ZipNaming {
    private val KERNEL_RE = Regex("^(\\d+\\.\\d+(?:\\.\\d+)?)(?:-(android\\d+))?")
    private val BAD = Regex("[^A-Za-z0-9._-]")

    fun kernelShort(kernel: String): String {
        val k = kernel.trim().removePrefix("Linux version").trim()
        if (k.isEmpty()) return ""
        val m = KERNEL_RE.find(k) ?: return ""
        val main = m.groupValues[1]
        val android = m.groupValues.getOrNull(2).orEmpty()
        return if (android.isNotEmpty()) "$main-$android" else main
    }

    fun clean(s: String): String = s.trim().replace(BAD, "_").trim('_').take(64)

    /** 机型与内核都已知时才生成「机型-内核简写」前缀；缺一个就回退旧命名，避免半截名字。 */
    fun prefix(model: String, kernel: String): String {
        val m = clean(model)
        val k = clean(kernelShort(kernel))
        if (m.isEmpty() || k.isEmpty()) return ""
        return "$m-$k".take(80)
    }

    private val PREFIXED = Regex("^.+-\\d+\\.\\d+(?:\\.\\d+)?(?:-android\\d+)?_.+\\.zip$")

    /** 是否为新命名规则的分区包（`<机型>-<内核简写>_<分区>.zip`）。 */
    fun isPrefixedZip(name: String): Boolean = PREFIXED.matches(name)

    /** 新命名拆出的三段：机型、内核简写、剩余部分（分区列表或版本_vid），用于界面分行显示。 */
    data class NameParts(val model: String, val kernel: String, val tail: String)

    private val NAMED = Regex("^(.+?)-(\\d+\\.\\d+(?:\\.\\d+)?(?:-android\\d+)?)_(.+)$")

    /** 把 `<机型>-<内核简写>_<剩余>.zip` 拆成三段；旧命名或无法识别时返回 null。 */
    fun splitName(name: String): NameParts? {
        val zipped = name.endsWith(".zip", ignoreCase = true)
        val stem = if (zipped) name.dropLast(4) else name
        val m = NAMED.matchEntire(stem) ?: return null
        val model = m.groupValues[1]
        val kernel = m.groupValues[2]
        val tail = m.groupValues[3]
        if (model.isEmpty() || tail.isEmpty()) return null
        return NameParts(model, kernel, if (zipped) "$tail.zip" else tail)
    }

    fun partitionZipName(model: String, kernel: String, version: String, names: List<String>): String {
        val v = StoragePaths.sanitizeVersion(version)
        val joined = names.joinToString("-")
        val tail = if (joined.length in 1..48) joined else "${names.size}_partitions"
        val pfx = prefix(model, kernel).ifEmpty { v }
        return "${pfx}_${tail}.zip"
    }

    fun packageZipName(model: String, kernel: String, version: String, vid: Int): String {
        val v = StoragePaths.sanitizeVersion(version)
        val pfx = prefix(model, kernel)
        return if (pfx.isEmpty()) "${v}_${vid}.zip" else "${pfx}_${v}_${vid}.zip"
    }

}
