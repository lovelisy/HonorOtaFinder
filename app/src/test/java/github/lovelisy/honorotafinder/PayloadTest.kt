package github.lovelisy.honorotafinder

import github.lovelisy.honorotafinder.payload.FileSource
import github.lovelisy.honorotafinder.payload.ManifestParser
import github.lovelisy.honorotafinder.payload.OpType
import github.lovelisy.honorotafinder.payload.ParsedPayload
import github.lovelisy.honorotafinder.payload.PayloadExtractor
import github.lovelisy.honorotafinder.payload.PayloadParser
import github.lovelisy.honorotafinder.payload.ResumeState
import github.lovelisy.honorotafinder.payload.payloadResumeIdentity
import io.airlift.compress.zstd.ZstdCompressor
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 用合成 payload 验证解析/提取核心：
 * ZIP 内定位 payload.bin → CrAU 头 + manifest（手写 protobuf）→ REPLACE / REPLACE_BZ /
 * REPLACE_XZ / 未知类型(zstd) / ZERO 操作 → SHA-256 校验 → 断点续提 → 增量操作拒绝。
 */
class PayloadTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // ---------- 合成 payload 构造 ----------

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

    /** 以「绝对块号」构造一个目标范围为 [startBlock, startBlock+blocks) 的操作。 */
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

    private class Built(val bytes: ByteArray, val image: ByteArray, val partitions: Map<String, ByteArray>)

    /**
     * boot.img：20 块，共 5 个操作
     *   0-3   REPLACE
     *   4-7   REPLACE_BZ
     *   8-11  REPLACE_XZ
     *   12-15 未知类型 99（zstd 数据）
     *   16-19 ZERO
     * vendor.img：2 块 REPLACE；system.img：1 个 SOURCE_BSDIFF 增量操作（应被拒绝）
     */
    private fun buildPayload(): Built {
        val blobs = ArrayList<ByteArray>()
        data class RawOp(val type: Int, val startBlock: Long, val blocks: Int, val blob: ByteArray?, val dstData: ByteArray)
        val bootOps = ArrayList<RawOp>()

        val b0 = block(1, 4 * 4096); bootOps.add(RawOp(OpType.REPLACE, 0, 4, b0, b0))
        val raw1 = block(2, 4 * 4096); val c1 = bz2(raw1); bootOps.add(RawOp(OpType.REPLACE_BZ, 4, 4, c1, raw1))
        val raw2 = block(3, 4 * 4096); val c2 = xz(raw2); bootOps.add(RawOp(OpType.REPLACE_XZ, 8, 4, c2, raw2))
        val raw3 = block(4, 4 * 4096); val c3 = zstd(raw3); bootOps.add(RawOp(99, 12, 4, c3, raw3))
        val zero = ByteArray(4 * 4096); bootOps.add(RawOp(OpType.ZERO, 16, 4, null, zero))

        val bootImage = ByteArray(20 * 4096)
        bootOps.forEach { op ->
            System.arraycopy(op.dstData, 0, bootImage, (op.startBlock * 4096).toInt(), op.dstData.size)
        }

        val vendRaw = block(5, 2 * 4096)
        val vendorImage = vendRaw

        val opsBoot = Proto()
        val opsVendor = Proto()
        val opsSystem = Proto()

        var offset = 0L
        fun addOp(builder: Proto, type: Int, startBlock: Long, blocks: Int, blob: ByteArray?) {
            builder.raw(8, operationAt(type, startBlock, blocks, blob, offset))
            if (blob != null) { offset += blob.size; blobs.add(blob) }
        }
        bootOps.forEach { addOp(opsBoot, it.type, it.startBlock, it.blocks, it.blob) }
        addOp(opsVendor, OpType.REPLACE, 0, 2, vendRaw)
        // SOURCE_BSDIFF 增量操作（不提供 blob 也应先被拒绝）
        addOp(opsSystem, OpType.SOURCE_BSDIFF, 0, 1, null)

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
            raw(13, partition("vendor", vendorImage, opsVendor.bytes()))
            raw(13, partition("system", ByteArray(4096), opsSystem.bytes()))
        }.bytes()

        val out = ByteArrayOutputStream()
        out.write("CrAU".toByteArray(Charsets.US_ASCII))
        val header = java.nio.ByteBuffer.allocate(20).order(java.nio.ByteOrder.BIG_ENDIAN)
            .putLong(2L).putLong(manifest.size.toLong()).putInt(0)
        out.write(header.array())
        out.write(manifest)
        blobs.forEach { out.write(it) }
        return Built(out.toByteArray(), bootImage, mapOf("boot" to bootImage, "vendor" to vendorImage))
    }

    private fun writeZip(file: File, payload: ByteArray, comment: String = "") {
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

    // ---------- 测试 ----------

    @Test
    fun parsesRealMagicOs11Manifest() {
        // 来自真实全量包（versionID 983710，MagicOS 11.0.0.127，HEY4）的 292 KB 清单
        val bytes = javaClass.classLoader!!.getResourceAsStream("real-manifest-983710.bin")!!.readBytes()
        assertEquals(292636, bytes.size)
        val m = ManifestParser.parse(bytes)
        assertEquals(4096, m.blockSize)
        assertEquals(57, m.partitions.size)
        val boot = m.partitions.first { it.name == "boot" }
        assertEquals(100_663_296L, boot.newSize)
        assertEquals(48, boot.operations.size)
        assertEquals(mapOf(8 to 22, 0 to 1, 1 to 25), boot.operations.groupingBy { it.type }.eachCount())
        assertEquals(22, boot.operations.count { it.type == OpType.REPLACE_XZ })
        assertEquals(25, boot.operations.count { it.type == OpType.REPLACE_BZ })
        val system = m.partitions.first { it.name == "system" }
        assertEquals(3_330_277_376L, system.newSize)
        assertEquals(1588, system.operations.size)
        // 全量包只用到 REPLACE / REPLACE_BZ / REPLACE_XZ，全部可独立提取
        val allOps = m.partitions.flatMap { it.operations }
        assertEquals(setOf(0, 1, 8), allOps.map { it.type }.toSet())
        assertTrue(allOps.all { PayloadExtractor.unsupportedReason(it) == null })
        assertTrue(m.partitions.all { it.newHash.size == 32 })
    }

    @Test
    fun parsesPayloadInsideZipWithComment() {
        val payload = buildPayload()
        val zip = File(tmp.root, "ota.zip")
        writeZip(zip, payload.bytes, comment = "OTA comment")

        val parsed = PayloadParser.parseFile(zip)
        assertEquals(4096, parsed.blockSize)
        assertEquals(2L, parsed.formatVersion)
        assertEquals(listOf("boot", "vendor", "system"), parsed.partitions.map { it.name })
        val boot = parsed.partitions[0]
        assertEquals(20 * 4096L, boot.newSize)
        assertEquals(32, boot.newHash.size)
        assertEquals(5, boot.operations.size)
        assertEquals(listOf(0, 1, 8, 99, 6), boot.operations.map { it.type })
        assertEquals("2026-12-01", parsed.manifest.securityPatchLevel)
    }

    @Test
    fun parsesRawPayloadFile() {
        val payload = buildPayload()
        val f = File(tmp.root, "payload.bin").apply { writeBytes(payload.bytes) }
        val parsed = PayloadParser.parseFile(f)
        assertEquals(3, parsed.partitions.size)
        assertEquals(0L, parsed.archiveSize - payload.bytes.size.toLong())
    }

    @Test
    fun rejectsNonOtaFile() {
        val f = File(tmp.root, "random.zip").apply { writeBytes(ByteArray(4096) { 7 }) }
        try {
            PayloadParser.parseFile(f)
            fail("应当抛出 IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("EOCD") || e.message!!.contains("payload"))
        }
    }

    @Test
    fun extractsAllOperationTypesAndVerifies() = runBlocking {
        val built = buildPayload()
        val zip = File(tmp.root, "ota.zip")
        writeZip(zip, built.bytes)
        val parsed = PayloadParser.parseFile(zip)
        val outDir = File(tmp.root, "out")

        val progress = ArrayList<Float>()
        val extractor = PayloadExtractor(workers = 3)
        val result = FileSource(zip).use { src ->
            extractor.extractPartition(parsed, src, parsed.partitions[0], outDir, verify = true) { progress.add(it) }
        }
        assertEquals(true, result.verified)
        assertArrayEquals(built.image, result.outputFile.readBytes())
        assertEquals("boot.img", result.outputFile.name)
        assertEquals(1f, progress.last())
        assertEquals(0L, result.resumedBytes)
        // 完成后断点日志被清空（只剩身份头）
        val journal = File(outDir, "boot.img.resume")
        assertTrue(!journal.exists() || journal.length() < 128)

        // vendor 分区：单个 REPLACE
        val vendor = FileSource(zip).use { src ->
            extractor.extractPartition(parsed, src, parsed.partitions[1], outDir, verify = true) {}
        }
        assertEquals(true, vendor.verified)
        assertArrayEquals(built.partitions["vendor"], vendor.outputFile.readBytes())
    }

    @Test
    fun rejectsDeltaPartitionWithClearMessage() = runBlocking {
        val built = buildPayload()
        val zip = File(tmp.root, "ota.zip")
        writeZip(zip, built.bytes)
        val parsed = PayloadParser.parseFile(zip)
        val system = parsed.partitions[2]
        assertNotNull(PayloadExtractor.unsupportedReason(system.operations[0]))
        try {
            FileSource(zip).use { src ->
                PayloadExtractor(2).extractPartition(parsed, src, system, File(tmp.root, "out"), verify = true) {}
            }
            fail("增量分区应当被拒绝")
        } catch (e: IOException) {
            assertTrue(e.message!!, e.message!!.contains("增量"))
            assertTrue(e.message!!, e.message!!.contains("SOURCE_BSDIFF"))
        }
    }

    @Test
    fun resumeSkipsCompletedOperations() = runBlocking {
        val built = buildPayload()
        val zip = File(tmp.root, "ota.zip")
        writeZip(zip, built.bytes)
        val parsed = PayloadParser.parseFile(zip)
        val outDir = File(tmp.root, "resume-out").apply { mkdirs() }
        val boot = parsed.partitions[0]
        val outFile = File(outDir, "boot.img")
        // 预先准备一份「前两个操作已完成（前 8 块数据已就位）」的镜像 + 日志
        val pre = ByteArray(20 * 4096)
        System.arraycopy(built.image, 0, pre, 0, 8 * 4096)
        outFile.writeBytes(pre)
        val journal = ResumeState(
            sidecar = File(outDir, "boot.img.resume"),
            identity = payloadResumeIdentity(parsed, boot.name),
            operationCount = boot.operations.size,
            expectedSize = boot.newSize,
        )
        journal.load(outFile)
        journal.mark(0)
        journal.mark(1)

        val result = FileSource(zip).use { src ->
            PayloadExtractor(3).extractPartition(parsed, src, boot, outDir, verify = true) {}
        }
        assertEquals(true, result.verified)
        assertArrayEquals(built.image, outFile.readBytes())
        assertTrue("应跳过前 2 个操作（16384 + 16384 字节）", result.resumedBytes == 8L * 4096)
    }
}
