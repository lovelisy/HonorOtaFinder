package github.lovelisy.honorotafinder.payload

import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.StandardOpenOption

/**
 * 随机读取源：每次读取都带绝对偏移，不共享游标，天然支持多线程并发提取。
 * 移植自 PayloadDumper-Flux（Apache-2.0）的 PayloadSource / FileSource。
 */
interface PayloadSource : Closeable {
    val size: Long
    fun fileName(): String

    fun readFully(offset: Long, len: Int): ByteArray {
        val buf = ByteArray(len)
        readFully(offset, buf, 0, len)
        return buf
    }

    fun readFully(offset: Long, buffer: ByteArray, bufOffset: Int, len: Int)
}

class FileSource(private val file: File) : PayloadSource {
    private val channel: FileChannel = FileChannel.open(file.toPath(), StandardOpenOption.READ)
    override val size: Long = channel.size()
    override fun fileName(): String = file.name

    override fun readFully(offset: Long, buffer: ByteArray, bufOffset: Int, len: Int) {
        val bb = ByteBuffer.wrap(buffer, bufOffset, len)
        var pos = offset
        while (bb.hasRemaining()) {
            val n = channel.read(bb, pos)
            if (n < 0) throw EOFException("读取越界：$pos（需要 ${offset + len}）")
            pos += n
        }
    }

    override fun close() = channel.close()
}

/** 已解析的 payload（CrAU 头 + manifest + 数据起始偏移）。 */
data class ParsedPayload(
    val fileName: String,
    val manifestBytes: ByteArray,
    val manifest: ArchiveManifest,
    val dataOffset: Long,
    val blockSize: Int,
    val archiveSize: Long,
    val manifestSize: Long,
    val signatureSize: Int,
    val formatVersion: Long,
) {
    val partitions: List<PartitionUpdate> get() = manifest.partitions
}

object PayloadParser {

    private const val MAGIC = "CrAU"
    private const val FORMAT_VERSION = 2L

    /** 解析一个 OTA zip 或裸 payload.bin 文件。 */
    fun parseFile(file: File): ParsedPayload = FileSource(file).use { parse(it) }

    fun parse(source: PayloadSource): ParsedPayload {
        if (source.size < 24) throw IOException("文件太小，不是有效的 payload（不足 24 字节）")
        val payloadOffset = findPayloadOffset(source)
        if (payloadOffset < 0 || payloadOffset > source.size - 24) {
            throw IOException("payload 头部被截断（偏移 $payloadOffset）")
        }
        val header = ByteBuffer.wrap(source.readFully(payloadOffset, 24)).order(java.nio.ByteOrder.BIG_ENDIAN)
        val magic = ByteArray(4).also { header.get(it) }
        if (String(magic, StandardCharsets.US_ASCII) != MAGIC) {
            throw IOException("文件不是有效的 OTA 包：找不到 CrAU 头，也没有 payload.bin")
        }
        val version = header.long
        if (version != FORMAT_VERSION) throw IOException("不支持的 payload 版本：$version")
        val manifestSize = header.long
        val signatureSize = header.int
        var p = payloadOffset + 24
        if (manifestSize <= 0 || manifestSize > 32L * 1024 * 1024) {
            throw IOException("manifest 大小异常：$manifestSize（上限 32 MiB）")
        }
        if (signatureSize < 0 || p > source.size || manifestSize > source.size - p ||
            signatureSize.toLong() > source.size - p - manifestSize
        ) {
            throw IOException("payload 元数据超出文件范围")
        }
        val manifestBytes = source.readFully(p, manifestSize.toInt())
        p += manifestSize
        p += signatureSize
        val manifest = ManifestParser.parse(manifestBytes)
        if (manifest.partitions.isEmpty()) throw IOException("manifest 里没有任何分区")
        return ParsedPayload(
            fileName = source.fileName(),
            manifestBytes = manifestBytes,
            manifest = manifest,
            dataOffset = p,
            blockSize = manifest.blockSize,
            archiveSize = source.size,
            manifestSize = manifestSize,
            signatureSize = signatureSize,
            formatVersion = version,
        )
    }

    /** 裸 payload.bin 返回 0；OTA zip 则定位其中 STORED 的 payload.bin 数据起始位置。 */
    private fun findPayloadOffset(source: PayloadSource): Long {
        val head = source.readFully(0, minOf(4L, source.size).toInt())
        if (head.size >= 4 && head[0] == 'C'.code.toByte() && head[1] == 'r'.code.toByte() &&
            head[2] == 'A'.code.toByte() && head[3] == 'U'.code.toByte()
        ) return 0L

        val entry = ZipScanner.scanEntries(source).firstOrNull { it.name == "payload.bin" }
            ?: throw IOException("压缩包里没有 payload.bin（可能不是 A/B 全量 OTA 包）")
        if (entry.method != 0) throw IOException("payload.bin 在压缩包里不是存储（STORED）方式，无法直接解析")
        return ZipScanner.dataOffsetForEntry(source, entry)
    }
}
