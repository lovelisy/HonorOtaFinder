package github.lovelisy.honorotafinder.payload

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 全量 OTA 分区提取器：先校验整份操作计划（目标范围不重叠、无越界、无增量依赖），
 * 再由固定数量的协程 worker 并发执行「定位读一块 → 解压 → 定位写入 → 校验 → 记录断点」。
 * 移植并改造自 PayloadDumper-Flux（Apache-2.0）的 PayloadExtractor。
 */
class PayloadExtractor(private val workers: Int = defaultWorkers()) {

    init {
        require(workers > 0)
    }

    data class Result(val outputFile: File, val verified: Boolean?, val resumedBytes: Long)

    private data class Range(val position: Long, val length: Long)

    private data class OperationPlan(
        val index: Int,
        val operation: InstallOperation,
        val ranges: List<Range>,
        val decodedSize: Long,
        val blobPosition: Long,
        val blobLength: Int,
    )

    private data class Plan(val operations: List<OperationPlan>, val targetSize: Long, val totalBytes: Long)

    /**
     * 从 [source] 中提取 [partition] 为 `输出目录/<分区名>.img`。
     * 已存在的镜像 + 断点日志（同一 manifest）会跳过已完成的操作继续提取。
     */
    suspend fun extractPartition(
        payload: ParsedPayload,
        source: PayloadSource,
        partition: PartitionUpdate,
        outputDir: File,
        verify: Boolean,
        onProgress: (Float) -> Unit,
    ): Result = withContext(Dispatchers.IO) {
        val plan = runInterruptible { validatePlan(payload, source, partition) }
        if (!outputDir.isDirectory && !outputDir.mkdirs()) throw IOException("无法创建输出目录：${outputDir.absolutePath}")
        val outFile = File(outputDir, "${partition.name}.img")
        val resume = ResumeState(
            sidecar = File(outputDir, "${partition.name}.img.resume"),
            identity = payloadResumeIdentity(payload, partition.name),
            operationCount = plan.operations.size,
            expectedSize = plan.targetSize,
        )
        runInterruptible { resume.load(outFile) }

        var initialDone = 0L
        RandomAccessFile(outFile, "rw").use { raf ->
            runInterruptible {
                if (raf.length() != plan.targetSize) resume.clear()
                if (resume.completedIndices().isEmpty()) raf.setLength(0)
                raf.setLength(plan.targetSize)
            }
            val channel = raf.channel
            initialDone = plan.operations.filter { resume.isDone(it.index) }.sumOf { it.decodedSize }
            val done = AtomicLong(initialDone)
            val next = AtomicInteger(0)
            fun progress(bytes: Long) = (bytes.toDouble() / plan.totalBytes.coerceAtLeast(1L))
                .toFloat().coerceIn(0f, 0.99f)
            onProgress(progress(initialDone))

            coroutineScope {
                List(minOf(workers, plan.operations.size.coerceAtLeast(1))) {
                    launch {
                        while (true) {
                            ensureActive()
                            val i = next.getAndIncrement()
                            if (i >= plan.operations.size) break
                            val op = plan.operations[i]
                            if (resume.isDone(i)) continue
                            val bytes = runInterruptible {
                                val written = processOperation(source, op, channel)
                                checkInterrupted()
                                channel.force(true)
                                resume.mark(i)
                                written
                            }
                            ensureActive()
                            onProgress(progress(done.addAndGet(bytes)))
                        }
                    }
                }.joinAll()
            }
            runInterruptible {
                channel.force(true)
                if (channel.size() != plan.targetSize) throw IOException("提取过程中输出镜像长度发生变化")
            }
        }

        val hash = partition.newHash
        val verified = if (verify && hash.isNotEmpty()) {
            runInterruptible { verifySha256(outFile, plan.targetSize, hash) }
        } else null
        runInterruptible { resume.clear() }
        if (verified != false) onProgress(1f)
        Result(outFile, verified, initialDone)
    }

    private fun validatePlan(payload: ParsedPayload, source: PayloadSource, partition: PartitionUpdate): Plan {
        val name = partition.name
        if (!PARTITION_NAME.matches(name)) throw IOException("分区名非法：'$name'")
        if (payload.blockSize <= 0) throw IOException("payload 块大小非法")
        val blockSize = payload.blockSize.toLong()
        if (partition.operations.size > ResumeState.MAX_OPERATIONS) throw IOException("分区操作数量过多")
        if (source.size < 0 || payload.dataOffset < 0 || payload.dataOffset > source.size) throw IOException("payload 数据边界非法")

        for ((index, op) in partition.operations.withIndex()) {
            checkInterrupted()
            unsupportedReason(op)?.let { reason ->
                throw IOException("分区 '$name' 的第 ${index + 1} 个操作（${OpType.name(op.type)}）：$reason")
            }
        }

        var allocSize = 0L
        var totalBytes = 0L
        val allRanges = ArrayList<Range>()
        val operations = partition.operations.mapIndexed { index, op ->
            checkInterrupted()
            if (op.dstExtents.isEmpty()) throw IOException("操作缺少目标范围（dst_extents）")
            var decodedSize = 0L
            val ranges = op.dstExtents.map { ext ->
                if (ext.startBlock < 0 || ext.numBlocks <= 0) throw IOException("目标范围非法")
                val position = multiply(ext.startBlock, blockSize, "范围起点")
                val length = multiply(ext.numBlocks, blockSize, "范围长度")
                val end = add(position, length, "范围终点")
                allocSize = maxOf(allocSize, end)
                decodedSize = add(decodedSize, length, "解码长度")
                Range(position, length).also { allRanges.add(it) }
            }
            totalBytes = add(totalBytes, decodedSize, "总输出长度")
            if (op.dstLength != null && op.dstLength != decodedSize) throw IOException("目标长度与目标范围不一致")
            if (op.dataOffset < 0 || op.dataLength < 0 || op.dataLength > MAX_OPERATION_BYTES) {
                throw IOException("操作数据块超过 128 MiB 或非法")
            }
            val blobPosition = add(payload.dataOffset, op.dataOffset, "数据块偏移")
            val blobEnd = add(blobPosition, op.dataLength, "数据块终点")
            if (blobPosition > source.size || blobEnd > source.size) throw IOException("操作数据块超出文件范围")
            if (op.dataSha256.isNotEmpty() && op.dataSha256.size != 32) throw IOException("操作 SHA-256 长度非法")
            val noBlob = op.type == OpType.ZERO || op.type == OpType.DISCARD
            if (noBlob) {
                if (op.dataLength != 0L) throw IOException("ZERO/DISCARD 操作不应携带数据块")
                if (op.dataSha256.isNotEmpty() && !MessageDigest.getInstance("SHA-256").digest(byteArrayOf())
                        .contentEquals(op.dataSha256)
                ) throw IOException("空数据块 SHA-256 不匹配")
            } else {
                if (decodedSize > MAX_OPERATION_BYTES) throw IOException("操作解码长度超过 128 MiB")
                if (op.type == OpType.REPLACE && op.dataLength != decodedSize) throw IOException("REPLACE 数据长度与目标范围不一致")
            }
            OperationPlan(index, op, ranges, decodedSize, blobPosition, op.dataLength.toInt())
        }
        val targetSize = if (partition.hasNewPartitionInfo && partition.newSize > 0) {
            partition.newSize
        } else allocSize
        if (targetSize < 0 || allocSize > targetSize) throw IOException("目标范围超出新分区大小")
        val hashSize = partition.newHash.size
        if (hashSize != 0 && hashSize != 32) throw IOException("分区 SHA-256 长度非法")

        var previousEnd = 0L
        for (range in allRanges.sortedBy { it.position }) {
            checkInterrupted()
            if (range.position < previousEnd) throw IOException("目标范围存在重叠")
            previousEnd = add(range.position, range.length, "范围终点")
        }
        return Plan(operations, targetSize, totalBytes)
    }

    private fun processOperation(source: PayloadSource, plan: OperationPlan, channel: FileChannel): Long {
        checkInterrupted()
        val op = plan.operation
        if (op.type == OpType.ZERO || op.type == OpType.DISCARD) {
            for (range in plan.ranges) writeZeros(channel, range.position, range.length)
            return plan.decodedSize
        }
        val blob = source.readFully(plan.blobPosition, plan.blobLength)
        checkInterrupted()
        if (blob.size != plan.blobLength) throw IOException("操作数据块读取不完整")
        if (op.dataSha256.isNotEmpty() && !MessageDigest.getInstance("SHA-256").digest(blob).contentEquals(op.dataSha256)) {
            throw IOException("操作数据块 SHA-256 不匹配")
        }
        val expected = plan.decodedSize.toInt()
        val decoded = when (op.type) {
            OpType.REPLACE -> blob
            OpType.REPLACE_BZ -> decodeBounded(BZip2CompressorInputStream(ByteArrayInputStream(blob), true), expected)
            OpType.REPLACE_XZ -> decodeBounded(XZCompressorInputStream(ByteArrayInputStream(blob), true, 128 * 1024), expected)
            // 未知类型（部分厂商用自定义编号放 zstd 数据）：按魔数嗅探后尝试
            else -> Decompressor.sniffAndDecode(blob, expected)
        }
        if (decoded.size != expected) throw IOException("解码长度 ${decoded.size} 与目标长度 $expected 不一致")
        var offset = 0
        for (range in plan.ranges) {
            writeAt(channel, range.position, decoded, offset, range.length.toInt())
            offset += range.length.toInt()
        }
        return plan.decodedSize
    }

    private fun decodeBounded(input: InputStream, expected: Int): ByteArray = input.use {
        val decoded = ByteArray(expected)
        var offset = 0
        while (offset < expected) {
            checkInterrupted()
            val n = it.read(decoded, offset, minOf(IO_CHUNK, expected - offset))
            if (n <= 0) throw IOException("压缩数据在达到预期长度前结束")
            offset += n
        }
        checkInterrupted()
        if (it.read() != -1) throw IOException("压缩数据超过预期解码长度")
        decoded
    }

    private fun writeAt(channel: FileChannel, position: Long, data: ByteArray, offset: Int, len: Int) {
        val buffer = ByteBuffer.wrap(data, offset, len)
        var pos = position
        while (buffer.hasRemaining()) {
            checkInterrupted()
            val n = channel.write(buffer, pos)
            if (n <= 0) throw IOException("写入输出镜像没有进展")
            pos += n
        }
    }

    private fun writeZeros(channel: FileChannel, position: Long, length: Long) {
        val chunk = ByteArray(minOf(length, IO_CHUNK.toLong()).toInt())
        var remaining = length
        var pos = position
        while (remaining > 0) {
            checkInterrupted()
            val n = minOf(remaining, chunk.size.toLong()).toInt()
            writeAt(channel, pos, chunk, 0, n)
            remaining -= n
            pos += n
        }
    }

    private fun verifySha256(file: File, size: Long, expected: ByteArray): Boolean {
        if (size < 0 || file.length() != size) throw IOException("输出长度与校验长度不一致")
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(IO_CHUNK)
            var remaining = size
            while (remaining > 0) {
                checkInterrupted()
                val n = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                if (n <= 0) throw IOException("SHA-256 校验时输出被截断")
                digest.update(buffer, 0, n)
                remaining -= n
            }
            checkInterrupted()
            if (input.read() != -1) throw IOException("SHA-256 校验时输出变长")
        }
        if (file.length() != size) throw IOException("SHA-256 校验时输出长度变化")
        return digest.digest().contentEquals(expected)
    }

    private fun add(a: Long, b: Long, label: String): Long {
        if (a < 0 || b < 0 || a > Long.MAX_VALUE - b) throw IOException("$label 溢出或非法")
        return a + b
    }

    private fun multiply(a: Long, b: Long, label: String): Long {
        if (a < 0 || b <= 0 || a > Long.MAX_VALUE / b) throw IOException("$label 溢出或非法")
        return a * b
    }

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw CancellationException("提取被中断")
    }

    companion object {
        private const val MAX_OPERATION_BYTES = 128L * 1024 * 1024
        private const val IO_CHUNK = 1 shl 16
        private val PARTITION_NAME = Regex("[A-Za-z0-9_-]+")

        fun defaultWorkers(): Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)

        /**
         * 判断操作是否可独立重建（不依赖旧分区数据）。
         * 支持 REPLACE / REPLACE_BZ / REPLACE_XZ / ZERO / DISCARD 以及未知编号（按魔数嗅探）；
         * 增量（差分）操作与引用 src_extents / src_sha256 的操作一律拒绝。
         */
        fun unsupportedReason(op: InstallOperation): String? {
            if (!op.hasType) return "缺少操作类型"
            if (op.type in OpType.DELTA_TYPES) return "增量（差分）操作，需要旧分区数据"
            if (op.srcExtentsCount != 0) return "引用了旧分区数据（src_extents）"
            if (op.srcSha256Present) return "引用了旧分区数据（src_sha256_hash）"
            return null
        }
    }
}
