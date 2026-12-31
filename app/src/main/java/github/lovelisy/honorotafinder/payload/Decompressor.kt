package github.lovelisy.honorotafinder.payload

import io.airlift.compress.zstd.ZstdDecompressor
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.ByteArrayInputStream

/**
 * 单个操作数据块的解码：REPLACE（原样）/ REPLACE_BZ / REPLACE_XZ，以及按魔数嗅探的 zstd。
 * 移植自 PayloadDumper-Flux（Apache-2.0）的 Decompressor。
 */
internal object Decompressor {

    private val XZ_MAGIC = byteArrayOf(0xFD.toByte(), '7'.code.toByte(), 'z'.code.toByte(), 'X'.code.toByte(), 'Z'.code.toByte(), 0x00)
    private val BZ2_MAGIC = byteArrayOf('B'.code.toByte(), 'Z'.code.toByte(), 'h'.code.toByte())
    private val ZSTD_MAGIC = byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte())

    private val zstd by lazy { ZstdDecompressor() }

    fun xz(data: ByteArray): ByteArray =
        XZCompressorInputStream(ByteArrayInputStream(data)).use { it.readBytes() }

    fun bz2(data: ByteArray): ByteArray =
        BZip2CompressorInputStream(ByteArrayInputStream(data).buffered()).use { it.readBytes() }

    /** 一次性解码 zstd 到已知输出长度。 */
    fun zstd(data: ByteArray, expectedSize: Int): ByteArray {
        val out = ByteArray(expectedSize)
        val n = zstd.decompress(data, 0, data.size, out, 0, expectedSize)
        return if (n == expectedSize) out else out.copyOf(n)
    }

    /** 未知操作类型时按魔数嗅探（zstd / xz / bz2 / 原样）。 */
    fun sniffAndDecode(data: ByteArray, expectedSize: Int): ByteArray = when {
        data.startsWith(ZSTD_MAGIC) -> zstd(data, expectedSize)
        data.startsWith(XZ_MAGIC) -> xz(data)
        data.startsWith(BZ2_MAGIC) -> bz2(data)
        else -> data
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (size < prefix.size) return false
        for (i in prefix.indices) if (this[i] != prefix[i]) return false
        return true
    }
}
