package github.lovelisy.honorotafinder

import io.airlift.compress.zstd.ZstdCompressor
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 测试用：手工编码 protobuf 清单，合成一个含多种操作类型的 OTA zip。 */
object PayloadFixtures {

    class Built(val bytes: ByteArray, val image: ByteArray, val partitions: Map<String, ByteArray>)

    private class Proto {
        private val out = ByteArrayOutputStream()
        fun varint(v: Long) {
            var x = v
            while (x and 0x7FL.inv() != 0L) {
                out.write(((x and 0x7F) or 0x80).toInt())
                x = x ushr 7
            }
            out.write((x and 0x7F).toInt())
        }
        fun tag(field: Int, wire: Int) = varint(((field shl 3) or wire).toLong())
        fun num(field: Int, v: Long) { tag(field, 0); varint(v) }
        fun raw(field: Int, b: ByteArray) { tag(field, 2); varint(b.size.toLong()); out.write(b) }
        fun str(field: Int, s: String) = raw(field, s.toByteArray(Charsets.UTF_8))
        fun append(b: ByteArray) { out.write(b) }
        fun bytes() = out.toByteArray()
    }

    private fun extent(start: Long, num: Long) = Proto().apply { num(1, start); num(2, num) }.bytes()

    private fun operationAt(type: Int, startBlock: Long, blocks: Int, blob: ByteArray?, dataOffset: Long): ByteArray {
        val p = Proto()
        p.num(1, type.toLong())
        if (blob != null) {
            p.num(2, dataOffset)
            p.num(3, blob.size.toLong())
        }
        p.raw(6, extent(startBlock, blocks.toLong()))
        p.num(7, blocks * 4096L)
        if (blob != null) p.raw(8, sha256(blob))
        return p.bytes()
    }

    private fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

    private fun bz2(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        BZip2CompressorOutputStream(bos).use { it.write(data) }
        return bos.toByteArray()
    }

    private fun xz(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        XZOutputStream(bos, LZMA2Options()).use { it.write(data) }
        return bos.toByteArray()
    }

    private fun zstd(data: ByteArray): ByteArray {
        val zc = ZstdCompressor()
        val out = ByteArray(zc.maxCompressedLength(data.size))
        val n = zc.compress(data, 0, data.size, out, 0, out.size)
        return out.copyOf(n)
    }

    private fun block(seed: Int, count: Int = 4096): ByteArray {
        val b = ByteArray(count)
        var x = seed * 2654435761L + 7
        for (i in b.indices) {
            x = x * 6364136223846793005L + 1442695040888963407L
            b[i] = (x ushr 33).toByte()
        }
        return b
    }

    /**
     * boot.img：20 块，5 个操作（REPLACE / REPLACE_BZ / REPLACE_XZ / 未知类型 99 的 zstd / ZERO）
     * vendor.img：2 块 REPLACE；system.img：1 个 SOURCE_BSDIFF 增量操作（不可独立提取）
     */
    fun build(): Built {
        val blobs = ArrayList<ByteArray>()

        class RawOp(val type: Int, val startBlock: Long, val blocks: Int, val blob: ByteArray?, val dstData: ByteArray)

        val bootOps = ArrayList<RawOp>()
        val b0 = block(1, 4 * 4096); bootOps.add(RawOp(0, 0, 4, b0, b0))
        val raw1 = block(2, 4 * 4096); bootOps.add(RawOp(1, 4, 4, bz2(raw1), raw1))
        val raw2 = block(3, 4 * 4096); bootOps.add(RawOp(8, 8, 4, xz(raw2), raw2))
        val raw3 = block(4, 4 * 4096); bootOps.add(RawOp(99, 12, 4, zstd(raw3), raw3))
        bootOps.add(RawOp(6, 16, 4, null, ByteArray(4 * 4096)))

        val bootImage = ByteArray(20 * 4096)
        bootOps.forEach { op -> System.arraycopy(op.dstData, 0, bootImage, (op.startBlock * 4096).toInt(), op.dstData.size) }

        val vendRaw = block(5, 2 * 4096)

        val opsBoot = Proto()
        val opsVendor = Proto()
        val opsSystem = Proto()
        var offset = 0L
        fun addOp(builder: Proto, type: Int, startBlock: Long, blocks: Int, blob: ByteArray?) {
            builder.raw(8, operationAt(type, startBlock, blocks, blob, offset))
            if (blob != null) { offset += blob.size; blobs.add(blob) }
        }
        bootOps.forEach { addOp(opsBoot, it.type, it.startBlock, it.blocks, it.blob) }
        addOp(opsVendor, 0, 0, 2, vendRaw)
        addOp(opsSystem, 5, 0, 1, null)

        fun partition(name: String, image: ByteArray, ops: ByteArray): ByteArray {
            val info = Proto().apply {
                num(1, image.size.toLong())
                raw(2, sha256(image))
            }.bytes()
            return Proto().apply {
                str(1, name)
                raw(7, info)
                append(ops)
            }.bytes()
        }

        val manifest = Proto().apply {
            num(3, 4096)
            num(12, 0)
            str(18, "2026-12-01")
            raw(13, partition("boot", bootImage, opsBoot.bytes()))
            raw(13, partition("vendor", vendRaw, opsVendor.bytes()))
            raw(13, partition("system", ByteArray(4096), opsSystem.bytes()))
        }.bytes()

        val out = ByteArrayOutputStream()
        out.write("CrAU".toByteArray(Charsets.US_ASCII))
        out.write(
            java.nio.ByteBuffer.allocate(20).order(java.nio.ByteOrder.BIG_ENDIAN)
                .putLong(2L).putLong(manifest.size.toLong()).putInt(0).array()
        )
        out.write(manifest)
        blobs.forEach { out.write(it) }
        return Built(out.toByteArray(), bootImage, mapOf("boot" to bootImage, "vendor" to vendRaw))
    }

    fun writeZip(file: File, payload: ByteArray, comment: String = "") {
        ZipOutputStream(file.outputStream().buffered()).use { z ->
            if (comment.isNotEmpty()) z.setComment(comment)
            z.putNextEntry(ZipEntry("META-INF/com/android/metadata"))
            z.write("post-build=HONOR/HEY4/HEY4:16/HONORHEY4/11.0.0.127:user/release-keys\n".toByteArray())
            z.closeEntry()
            val pe = ZipEntry("payload.bin")
            pe.method = ZipEntry.STORED
            pe.size = payload.size.toLong()
            pe.compressedSize = payload.size.toLong()
            pe.crc = CRC32().apply { update(payload) }.value
            z.putNextEntry(pe)
            z.write(payload)
            z.closeEntry()
            z.putNextEntry(ZipEntry("payload_properties.txt"))
            z.write("FILE_HASH=abc\n".toByteArray())
            z.closeEntry()
        }
    }
}
