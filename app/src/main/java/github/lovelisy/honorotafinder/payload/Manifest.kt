package github.lovelisy.honorotafinder.payload

/**
 * 极简 protobuf wire 格式读取器：只解析 payload manifest 需要的字段，
 * 不依赖 protoc 代码生成，字段定义对应 AOSP update_metadata.proto。
 */
internal class Wire(private val b: ByteArray, private var p: Int = 0, private val end: Int = b.size) {

    val hasMore: Boolean get() = p < end

    fun varint(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            if (p >= end) throw IllegalArgumentException("truncated varint")
            val x = b[p++].toInt() and 0xFF
            result = result or ((x and 0x7F).toLong() shl shift)
            if (x and 0x80 == 0) return result
            shift += 7
            if (shift > 63) throw IllegalArgumentException("varint too long")
        }
    }

    /** 读取字段 tag，返回 (field, wireType)。 */
    fun nextTag(): Pair<Int, Int> {
        val t = varint()
        val wire = (t and 7).toInt()
        val field = (t ushr 3).toInt()
        if (field <= 0) throw IllegalArgumentException("invalid field number")
        return field to wire
    }

    fun bytes(): ByteArray {
        val n = varint().toInt()
        if (n < 0 || n > end - p) throw IllegalArgumentException("invalid length $n")
        val r = b.copyOfRange(p, p + n)
        p += n
        return r
    }

    fun string(): String = String(bytes(), Charsets.UTF_8)

    fun message(): Wire {
        val n = varint().toInt()
        if (n < 0 || n > end - p) throw IllegalArgumentException("invalid message length $n")
        val w = Wire(b, p, p + n)
        p += n
        return w
    }

    fun skip(wire: Int) {
        when (wire) {
            0 -> varint()
            1 -> { need(8); p += 8 }
            2 -> { val n = varint().toInt(); if (n < 0 || n > end - p) throw IllegalArgumentException("invalid skip length"); p += n }
            5 -> { need(4); p += 4 }
            else -> throw IllegalArgumentException("unsupported wire type $wire")
        }
    }

    private fun need(n: Int) {
        if (end - p < n) throw IllegalArgumentException("truncated field")
    }
}

// ---------------------------------------------------------------------------
// Manifest 模型（只保留提取需要的字段）
// ---------------------------------------------------------------------------

data class Extent(val startBlock: Long, val numBlocks: Long)

data class InstallOperation(
    val type: Int,
    val dataOffset: Long,
    val dataLength: Long,
    val dstExtents: List<Extent>,
    val dstLength: Long?,
    val dataSha256: ByteArray,
    val srcExtentsCount: Int,
    val srcSha256Present: Boolean,
) {
    val hasType: Boolean get() = type >= 0
}

data class PartitionUpdate(
    val name: String,
    val hasNewPartitionInfo: Boolean,
    val newSize: Long,
    val newHash: ByteArray,
    val operations: List<InstallOperation>,
)

data class ArchiveManifest(
    val blockSize: Int,
    val minorVersion: Int,
    val partitions: List<PartitionUpdate>,
    val securityPatchLevel: String,
)

/** 操作类型常量（AOSP update_metadata.proto InstallOperation.Type）。 */
object OpType {
    const val REPLACE = 0
    const val REPLACE_BZ = 1
    const val MOVE = 2
    const val BSDIFF = 3
    const val SOURCE_COPY = 4
    const val SOURCE_BSDIFF = 5
    const val ZERO = 6
    const val DISCARD = 7
    const val REPLACE_XZ = 8
    const val PUFFDIFF = 9
    const val BROTLI_BSDIFF = 10
    const val ZUCCHINI = 11
    const val LZ4DIFF_BSDIFF = 12
    const val LZ4DIFF_PUFFDIFF = 13

    fun name(type: Int): String = when (type) {
        REPLACE -> "REPLACE"
        REPLACE_BZ -> "REPLACE_BZ"
        MOVE -> "MOVE"
        BSDIFF -> "BSDIFF"
        SOURCE_COPY -> "SOURCE_COPY"
        SOURCE_BSDIFF -> "SOURCE_BSDIFF"
        ZERO -> "ZERO"
        DISCARD -> "DISCARD"
        REPLACE_XZ -> "REPLACE_XZ"
        PUFFDIFF -> "PUFFDIFF"
        BROTLI_BSDIFF -> "BROTLI_BSDIFF"
        ZUCCHINI -> "ZUCCHINI"
        LZ4DIFF_BSDIFF -> "LZ4DIFF_BSDIFF"
        LZ4DIFF_PUFFDIFF -> "LZ4DIFF_PUFFDIFF"
        else -> "TYPE_$type"
    }

    val DELTA_TYPES = setOf(
        MOVE, BSDIFF, SOURCE_COPY, SOURCE_BSDIFF, PUFFDIFF, BROTLI_BSDIFF,
        ZUCCHINI, LZ4DIFF_BSDIFF, LZ4DIFF_PUFFDIFF,
    )
}

object ManifestParser {

    fun parse(bytes: ByteArray): ArchiveManifest {
        var blockSize = 4096
        var minorVersion = 0
        var patch = ""
        val partitions = ArrayList<PartitionUpdate>(16)
        val w = Wire(bytes)
        while (w.hasMore) {
            val (field, wire) = w.nextTag()
            when {
                field == 3 && wire == 0 -> blockSize = w.varint().toInt()
                field == 12 && wire == 0 -> minorVersion = w.varint().toInt()
                field == 13 && wire == 2 -> partitions.add(parsePartition(w.message()))
                field == 18 && wire == 2 -> patch = w.string()
                else -> w.skip(wire)
            }
        }
        return ArchiveManifest(blockSize, minorVersion, partitions, patch)
    }

    private fun parsePartition(w: Wire): PartitionUpdate {
        var name = ""
        var hasInfo = false
        var size = 0L
        var hash = ByteArray(0)
        val ops = ArrayList<InstallOperation>(64)
        while (w.hasMore) {
            val (field, wire) = w.nextTag()
            when {
                field == 1 && wire == 2 -> name = w.string()
                field == 7 && wire == 2 -> {
                    val pi = w.message()
                    hasInfo = true
                    size = 0L
                    hash = ByteArray(0)
                    while (pi.hasMore) {
                        val (f2, w2) = pi.nextTag()
                        when {
                            f2 == 1 && w2 == 0 -> size = pi.varint()
                            f2 == 2 && w2 == 2 -> hash = pi.bytes()
                            else -> pi.skip(w2)
                        }
                    }
                }
                field == 8 && wire == 2 -> ops.add(parseOperation(w.message()))
                else -> w.skip(wire)
            }
        }
        return PartitionUpdate(name, hasInfo, size, hash, ops)
    }

    private fun parseOperation(w: Wire): InstallOperation {
        var type = -1
        var dataOffset = 0L
        var dataLength = 0L
        var dstLength: Long? = null
        var dataHash = ByteArray(0)
        var srcExtents = 0
        var srcHash = false
        val dst = ArrayList<Extent>(2)
        while (w.hasMore) {
            val (field, wire) = w.nextTag()
            when {
                field == 1 && wire == 0 -> type = w.varint().toInt()
                field == 2 && wire == 0 -> dataOffset = w.varint()
                field == 3 && wire == 0 -> dataLength = w.varint()
                field == 4 && wire == 2 -> { w.message().also { srcExtents++ }; }
                field == 5 && wire == 0 -> w.varint()
                field == 6 && wire == 2 -> dst.add(parseExtent(w.message()))
                field == 7 && wire == 0 -> dstLength = w.varint()
                field == 8 && wire == 2 -> dataHash = w.bytes()
                field == 9 && wire == 2 -> { w.bytes(); srcHash = true }
                else -> w.skip(wire)
            }
        }
        return InstallOperation(type, dataOffset, dataLength, dst, dstLength, dataHash, srcExtents, srcHash)
    }

    private fun parseExtent(w: Wire): Extent {
        var start = 0L
        var num = 0L
        while (w.hasMore) {
            val (field, wire) = w.nextTag()
            when {
                field == 1 && wire == 0 -> start = w.varint()
                field == 2 && wire == 0 -> num = w.varint()
                else -> w.skip(wire)
            }
        }
        return Extent(start, num)
    }
}
