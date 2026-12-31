package github.lovelisy.honorotafinder.payload

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 读取 ZIP 中央目录，定位 `payload.bin` 的本地文件头与数据起始偏移（不依赖解压）。
 *
 * 移植自 PayloadDumper-Flux（Apache-2.0，github.com/kexi1412/PayloadDumper-Flux）的
 * ZipScanner / ZipLocator，保留 ZIP64（EOCD/locator/extra field）处理，去掉与提取无关的
 * 嵌套包枚举逻辑。
 */
internal data class ZipEntryInfo(
    val name: String,
    val uncompressedSize: Long,
    val compressedSize: Long,
    val method: Int,
    val localHeaderOffset: Long,
    val crc32: Long? = null,
    val flags: Int = 0,
)

internal object ZipScanner {

    private const val ENDHDR = 22
    private const val ZIP64_LOCHDR = 20
    private const val MAX_COMMENT = 0xFFFF
    private const val TAIL = MAX_COMMENT + ENDHDR + ZIP64_LOCHDR
    private const val MAX_CD_SIZE = 1 shl 26
    private const val CENHDR = 46
    private const val LOCHDR = 30

    private const val PK_END = 0x06054b50L
    private const val PK_CENTRAL = 0x02014b50L
    private const val PK_LOCAL = 0x04034b50L
    private const val ZIP64_END = 0x06064b50L
    private const val ZIP64_LOC = 0x07064b50L
    private const val ZIP64_MAGIC = 0xFFFFFFFFL

    private data class CDRegion(val offset: Long, val size: Long)

    fun scanEntries(source: PayloadSource): List<ZipEntryInfo> {
        val region = locateCentralDirectory(source)
        if (region.offset < 0 || region.size <= 0) throw IOException("ZIP 中央目录未找到")
        if (region.offset + region.size > source.size) {
            throw IOException("ZIP 中央目录越界：offset=${region.offset} size=${region.size} file=${source.size}")
        }
        if (region.size > MAX_CD_SIZE) throw IOException("ZIP 中央目录过大：${region.size} 字节")
        val cd = source.readFully(region.offset, region.size.toInt())
        return parseCentralDirectory(cd)
    }

    fun dataOffsetForEntry(source: PayloadSource, entry: ZipEntryInfo): Long {
        if (entry.localHeaderOffset < 0 || entry.localHeaderOffset + LOCHDR > source.size) {
            throw IOException("本地文件头偏移越界：${entry.localHeaderOffset}")
        }
        val want = minOf((LOCHDR + 512).toLong(), source.size - entry.localHeaderOffset).toInt()
        val localHeader = source.readFully(entry.localHeaderOffset, want)
        val bb = ByteBuffer.wrap(localHeader).order(ByteOrder.LITTLE_ENDIAN)
        val sig = bb.int.toLong() and 0xFFFFFFFFL
        if (sig != PK_LOCAL) {
            throw IOException("本地文件头签名错误：0x${sig.toString(16)} @ ${entry.localHeaderOffset}")
        }
        bb.position(26)
        val nameLen = bb.short.toInt() and 0xFFFF
        val extraLen = bb.short.toInt() and 0xFFFF
        return entry.localHeaderOffset + LOCHDR + nameLen + extraLen
    }

    private fun locateCentralDirectory(source: PayloadSource): CDRegion {
        val tailLen = minOf(TAIL.toLong(), source.size).toInt()
        val tailStart = source.size - tailLen
        val tail = source.readFully(tailStart, tailLen)

        val eocdRel = rfind(tail, tailLen, PK_END)
        if (eocdRel < 0) throw IOException("ZIP 结束记录（EOCD）未找到")
        if (eocdRel + ENDHDR > tailLen) throw IOException("ZIP 结束记录不完整")

        val bb = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        val entriesThisDisk = shortAt(bb, eocdRel + 8)
        val entriesTotal = shortAt(bb, eocdRel + 10)
        val cdSize32 = intAt(bb, eocdRel + 12)
        val cdOffset32 = intAt(bb, eocdRel + 16)

        val needsZip64 = entriesThisDisk == 0xFFFF || entriesTotal == 0xFFFF ||
            cdSize32 == ZIP64_MAGIC || cdOffset32 == ZIP64_MAGIC
        if (!needsZip64) return CDRegion(cdOffset32, cdSize32)

        val locRel = rfind(tail, eocdRel, ZIP64_LOC)
        if (locRel < 0) throw IOException("ZIP64 定位记录未找到")
        val z64Offset = longAt(bb, locRel + 8)
        if (z64Offset < 0 || z64Offset + 56 > source.size) {
            throw IOException("ZIP64 结束记录偏移越界：$z64Offset")
        }
        val z64InTail = (z64Offset - tailStart).toInt()
        val z64: ByteArray
        var z64Base = 0
        if (z64InTail >= 0 && z64InTail + 56 <= tailLen) {
            z64 = tail
            z64Base = z64InTail
        } else {
            z64 = source.readFully(z64Offset, 56)
        }
        val zb = ByteBuffer.wrap(z64).order(ByteOrder.LITTLE_ENDIAN)
        val sig = intAt(zb, z64Base)
        if (sig != ZIP64_END) throw IOException("ZIP64 结束记录签名错误：0x${sig.toString(16)}")
        return CDRegion(longAt(zb, z64Base + 48), longAt(zb, z64Base + 40))
    }

    private fun parseCentralDirectory(cd: ByteArray): List<ZipEntryInfo> {
        val entries = mutableListOf<ZipEntryInfo>()
        val bb = ByteBuffer.wrap(cd).order(ByteOrder.LITTLE_ENDIAN)
        while (bb.remaining() >= CENHDR) {
            val entryStart = bb.position()
            val sig = bb.int.toLong() and 0xFFFFFFFFL
            if (sig != PK_CENTRAL) break

            bb.position(entryStart + 10)
            val method = bb.short.toInt() and 0xFFFF

            var compSize = intAt(bb, entryStart + 20)
            var uncompSize = intAt(bb, entryStart + 24)
            val nameLen = shortAt(bb, entryStart + 28)
            val extraLen = shortAt(bb, entryStart + 30)
            val commentLen = shortAt(bb, entryStart + 32)
            var localOffset = intAt(bb, entryStart + 42)

            val nameStart = entryStart + CENHDR
            if (nameStart + nameLen > cd.size) break
            val name = String(cd, nameStart, nameLen, Charsets.UTF_8)

            if (uncompSize == ZIP64_MAGIC || compSize == ZIP64_MAGIC || localOffset == ZIP64_MAGIC) {
                var ep = nameStart + nameLen
                val extraEnd = minOf(ep + extraLen, cd.size)
                while (ep + 4 <= extraEnd) {
                    val id = shortAt(bb, ep)
                    val sz = shortAt(bb, ep + 2)
                    ep += 4
                    if (id == 0x0001) {
                        if (uncompSize == ZIP64_MAGIC && ep + 8 <= extraEnd) { uncompSize = longAt(bb, ep); ep += 8 }
                        if (compSize == ZIP64_MAGIC && ep + 8 <= extraEnd) { compSize = longAt(bb, ep); ep += 8 }
                        if (localOffset == ZIP64_MAGIC && ep + 8 <= extraEnd) { localOffset = longAt(bb, ep); ep += 8 }
                        break
                    }
                    ep += sz
                }
            }

            entries.add(
                ZipEntryInfo(
                    name = name,
                    uncompressedSize = uncompSize,
                    compressedSize = compSize,
                    method = method,
                    localHeaderOffset = localOffset,
                    crc32 = intAt(bb, entryStart + 16),
                    flags = shortAt(bb, entryStart + 8),
                )
            )
            bb.position(nameStart + nameLen + extraLen + commentLen)
        }
        return entries
    }

    private fun shortAt(bb: ByteBuffer, off: Int): Int = bb.getShort(off).toInt() and 0xFFFF
    private fun intAt(bb: ByteBuffer, off: Int): Long = bb.getInt(off).toLong() and 0xFFFFFFFFL
    private fun longAt(bb: ByteBuffer, off: Int): Long = bb.getLong(off)

    private fun rfind(hay: ByteArray, fromExclusive: Int, sig: Long): Int {
        val b0 = (sig and 0xFF).toByte()
        val b1 = ((sig ushr 8) and 0xFF).toByte()
        val b2 = ((sig ushr 16) and 0xFF).toByte()
        val b3 = ((sig ushr 24) and 0xFF).toByte()
        var i = fromExclusive - 4
        while (i >= 0) {
            if (hay[i] == b0 && hay[i + 1] == b1 && hay[i + 2] == b2 && hay[i + 3] == b3) return i
            i--
        }
        return -1
    }
}
