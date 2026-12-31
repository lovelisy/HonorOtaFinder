package github.lovelisy.honorotafinder.data

import android.app.Application
import android.net.Uri
import android.os.Build
import android.os.Environment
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicReference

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
    private val snack: (String) -> Unit,
) {
    var state by mutableStateOf(ExState()); private set
    var sheetOpen by mutableStateOf(false)

    private var job: Job? = null
    private var parsed: ParsedPayload? = null
    private var sourceFactory: (() -> PayloadSource)? = null
    private var openedKey: String? = null
    private var versionTag = "firmware"

    /** 有可展示/可继续的解析结果。 */
    val hasContent: Boolean
        get() = state.phase == ExPhase.PARSING || state.phase == ExPhase.RUNNING ||
            (state.phase != ExPhase.IDLE && state.partitions.isNotEmpty())

    fun open(file: File, version: String) {
        openWith(file.absolutePath, file.name, file.length(), version) { FileSource(file) }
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
    fun openUrl(rawUrl: String, version: String?) {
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
        openWith(url, name, 0L, ver, remote = true) { HttpSource.open(url) }
    }

    private fun openWith(key: String, name: String, size: Long, version: String, remote: Boolean = false, factory: () -> PayloadSource) {
        if (openedKey == key && parsed != null && state.phase != ExPhase.IDLE && state.phase != ExPhase.FAILED) {
            refreshOutDir()
        } else {
            prepare(key, name, size, version, remote, factory)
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

    private fun prepare(key: String, name: String, size: Long, version: String, remote: Boolean, factory: () -> PayloadSource) {
        job?.cancel()
        openedKey = key
        sourceFactory = factory
        parsed = null
        versionTag = sanitize(version)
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
                val def = pickDefault(parts)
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
                    selected = def,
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

    private fun pickDefault(parts: List<ExPart>): Set<String> {
        val preferred = listOf("boot", "init_boot", "vendor_boot", "dtbo")
        val sel = parts.filter { it.supported && it.name in preferred }.map { it.name }.toSet()
        if (sel.isNotEmpty()) return sel
        val first = parts.firstOrNull { it.supported } ?: return emptySet()
        return setOf(first.name)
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

    fun selectBoot() {
        if (state.phase != ExPhase.READY) return
        state = state.copy(selected = pickDefault(state.partitions))
    }

    /** 免 root 保存到公共 Download 需要「所有文件访问」权限（Android 11+），授权后刷新输出目录。 */
    fun refreshOutDir() {
        if (state.phase == ExPhase.RUNNING || state.phase == ExPhase.IDLE || state.phase == ExPhase.PARSING) return
        val (dir, pub) = resolveOutDir(versionTag)
        if (dir.absolutePath != state.outDir || pub != state.publicOut) {
            state = state.copy(outDir = dir.absolutePath, publicOut = pub)
        }
    }

    /** 批量提取当前勾选的分区。 */
    fun start() {
        if (state.phase != ExPhase.READY) return
        val sel = state.selectedParts
        if (sel.isEmpty()) {
            snack("先选择要提取的分区")
            return
        }
        launchExtract(sel)
    }

    /** 单分区提取（PayloadDumper-Flux 式的行内「提取」按钮），不改动当前勾选。 */
    fun startSingle(name: String) {
        if (state.phase != ExPhase.READY) return
        val part = state.partitions.firstOrNull { it.name == name && it.supported } ?: return
        launchExtract(listOf(part))
    }

    private fun launchExtract(sel: List<ExPart>) {
        val p = parsed ?: return
        val factory = sourceFactory ?: return
        val dir = File(state.outDir)
        val total = sel.sumOf { it.size }.coerceAtLeast(1L)
        state = state.copy(
            phase = ExPhase.RUNNING, error = null,
            current = null, partProgress = 0f, overall = 0f, bytesDone = 0, bytesTotal = total,
        )
        job = scope.launch {
            val done = ArrayList<ExDone>()
            try {
                if (!dir.isDirectory && !dir.mkdirs()) throw java.io.IOException("无法创建输出目录：${dir.absolutePath}")
                factory().use { src ->
                    val extractor = PayloadExtractor()
                    var base = 0L
                    for (part in sel) {
                        val pu = p.partitions.first { it.name == part.name }
                        val prog = AtomicReference(0f)
                        state = state.copy(current = part.name, partProgress = 0f)
                        val ticker = launch {
                            while (isActive) {
                                delay(180)
                                val pf = prog.get()
                                state = state.copy(
                                    partProgress = pf,
                                    overall = ((base + pf * part.size) / total).coerceIn(0f, 1f),
                                    bytesDone = (base + (pf * part.size).toLong()).coerceAtMost(total),
                                )
                            }
                        }
                        val res = try {
                            extractor.extractPartition(p, src, pu, dir, verify = true) { prog.set(it) }
                        } finally {
                            ticker.cancel()
                        }
                        done.removeAll { it.name == part.name }
                        done.add(ExDone(part.name, part.size, res.verified, res.outputFile.absolutePath))
                        state = state.copy(
                            results = done.toList(),
                            overall = ((base + part.size).toFloat() / total).coerceIn(0f, 1f),
                            bytesDone = (base + part.size).coerceAtMost(total),
                            partProgress = 1f,
                        )
                        base += part.size
                    }
                }
                state = state.copy(phase = ExPhase.DONE, current = null, overall = 1f, bytesDone = total)
            } catch (e: CancellationException) {
                state = state.copy(phase = ExPhase.READY, current = null, partProgress = 0f, overall = 0f, results = done.toList())
                throw e
            } catch (e: Exception) {
                state = state.copy(
                    phase = ExPhase.FAILED, current = null,
                    error = e.message ?: e.javaClass.simpleName, results = done.toList(),
                )
            }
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
        snack("已取消提取（已完成的操作会保留，可继续）")
    }

    fun backToReady() {
        if (state.phase == ExPhase.DONE || state.phase == ExPhase.FAILED) {
            state = state.copy(phase = ExPhase.READY, error = null, current = null, partProgress = 0f, overall = 0f)
        }
    }

    fun resultOf(name: String): ExDone? = state.results.lastOrNull { it.name == name }

    private fun sanitize(s: String): String = s.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "firmware" }

    private fun isPublicWritable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

    private fun resolveOutDir(version: String): Pair<File, Boolean> =
        if (isPublicWritable()) {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "HonorOtaFinder/$version") to true
        } else {
            File(app.getExternalFilesDir(null) ?: app.filesDir, "HonorOtaFinder/$version") to false
        }

    /** 测试 / 截图用：直接设置状态。 */
    fun setStateForTest(s: ExState) {
        state = s
    }

    fun close() {
        sheetOpen = false
    }
}
