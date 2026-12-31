package github.lovelisy.honorotafinder.payload

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import java.util.zip.CRC32
import java.util.zip.Inflater

/** 从固件推导出的信息；空串表示未知，绝不读取本机 Build。 */
data class FirmwareFields(
    val androidVersion: String = "",
    val securityPatchLevel: String = "",
    val fingerprint: String = "",
) {
    fun fallback(other: FirmwareFields) = FirmwareFields(
        androidVersion.ifEmpty { other.androidVersion },
        securityPatchLevel.ifEmpty { other.securityPatchLevel },
        fingerprint.ifEmpty { other.fingerprint },
    )
}

/**
 * 读取 OTA 包内的目标版本信息：META-INF/com/android/metadata.pb（protobuf）与
 * META-INF/com/android/metadata（文本），最后回退 payload 清单里的安全补丁级别。
 * 移植自 PayloadDumper-Flux（Apache-2.0）的 FirmwareMetadata / FirmwareMetadataReader。
 */
object FirmwareMetadata {

    private const val MAX_TEXT_BYTES = 1024 * 1024
    private const val METADATA = "META-INF/com/android/metadata"
    private const val METADATA_PB = "META-INF/com/android/metadata.pb"
    private val fingerprintPattern =
        Regex("^[^/:\\s]+/[^/:\\s]+/[^/:\\s]+:([^/:\\s]+)/[^/:\\s]+/[^/:\\s]+:[^/:\\s]+/[^/:\\s]+$")
    private val patchPattern = Regex("\\d{4}-\\d{2}-\\d{2}")

    /** 读取整个 OTA ZIP 的版本信息；裸 payload 或读取失败时只回退清单补丁。 */
    fun readFromArchive(source: PayloadSource, manifest: ArchiveManifest): FirmwareFields {
        val manifestFields = FirmwareFields(securityPatchLevel = cleanPatch(manifest.securityPatchLevel))
        if (source.size < 4) return manifestFields
        val entries = runCatching { ZipScanner.scanEntries(source) }.getOrNull().orEmpty()
        if (entries.isEmpty()) return manifestFields
        var fields = FirmwareFields()
        entries.filter { it.name == METADATA_PB }.singleOrNull()?.let { e ->
            runCatching { fromOtaProto(readEntry(source, e)) }.getOrNull()?.let { fields = fields.fallback(it) }
        }
        entries.filter { it.name == METADATA }.singleOrNull()?.let { e ->
            runCatching { fromOtaText(String(readEntry(source, e), Charsets.UTF_8)) }.getOrNull()?.let { fields = fields.fallback(it) }
        }
        return fields.fallback(manifestFields)
    }

    /** 文本 metadata：只有 post-build / post-sdk-level / post-security-patch-level 描述目标版本。 */
    fun fromOtaText(text: String): FirmwareFields {
        val values = properties(text)
        return targetFields(
            values["post-build"].orEmpty(),
            values["post-sdk-level"].orEmpty(),
            values["post-security-patch-level"].orEmpty(),
        )
    }

    /** protobuf metadata.pb：field 6 是 postcondition（目标），precondition 不作为回退。 */
    fun fromOtaProto(bytes: ByteArray): FirmwareFields {
        if (bytes.size > MAX_TEXT_BYTES) throw IOException("metadata 超出读取上限")
        val input = WireReader(bytes)
        var result = FirmwareFields()
        while (input.hasMore()) {
            val tag = input.readTag()
            if (tag == 50) {
                val post = WireReader(input.readBytes())
                val builds = mutableListOf<String>()
                var sdk = ""
                var patch = ""
                while (post.hasMore()) {
                    when (val t = post.readTag()) {
                        18 -> builds.add(String(post.readBytes(), Charsets.UTF_8))
                        42 -> sdk = String(post.readBytes(), Charsets.UTF_8)
                        50 -> patch = String(post.readBytes(), Charsets.UTF_8)
                        else -> post.skip(t)
                    }
                }
                result = targetFields(builds.joinToString("|"), sdk, patch).fallback(result)
            } else {
                input.skip(tag)
            }
        }
        return result
    }

    private fun targetFields(build: String, sdk: String, patch: String): FirmwareFields {
        val fp = cleanFingerprint(build)
        return FirmwareFields(
            androidVersion = releaseFromFingerprint(fp).ifEmpty { releaseFromSdk(sdk) },
            securityPatchLevel = cleanPatch(patch),
            fingerprint = fp,
        )
    }

    private fun properties(text: String): Map<String, String> {
        if (text.length > MAX_TEXT_BYTES) throw IOException("metadata 超出读取上限")
        val result = linkedMapOf<String, String>()
        val conflicting = hashSetOf<String>()
        text.removePrefix("\uFEFF").lineSequence().forEach { line ->
            val t = line.trim()
            if (t.isEmpty() || t.startsWith('#')) return@forEach
            val eq = t.indexOf('=')
            if (eq <= 0) return@forEach
            val k = t.substring(0, eq).trim()
            val v = clean(t.substring(eq + 1))
            if (result.containsKey(k) && result[k] != v) conflicting.add(k)
            result[k] = v
        }
        conflicting.forEach(result::remove)
        return result
    }

    private fun clean(v: String): String = v.trim().takeIf {
        it.length <= 4096 && it.none { c -> c.code < 32 || c.code == 127 } &&
            !it.equals("unknown", true) && !it.equals("null", true) && it != "—"
    }.orEmpty()

    private fun cleanFingerprint(v: String): String {
        val list = clean(v).split('|').map(String::trim).filter(String::isNotEmpty).distinct()
        return if (list.isNotEmpty() && list.all { fingerprintPattern.matches(it) }) list.joinToString("|") else ""
    }

    fun releaseFromFingerprint(v: String): String {
        val set = v.split('|').mapNotNull { fingerprintPattern.matchEntire(it.trim())?.groupValues?.get(1) }.distinct()
        return set.singleOrNull().orEmpty()
    }

    fun releaseFromSdk(v: String): String = when (v.trim().toIntOrNull()) {
        19, 20 -> "4.4"
        21 -> "5.0"
        22 -> "5.1"
        23 -> "6.0"
        24 -> "7.0"
        25 -> "7.1"
        26 -> "8.0"
        27 -> "8.1"
        28 -> "9"
        29 -> "10"
        30 -> "11"
        31 -> "12"
        32 -> "12L"
        33 -> "13"
        34 -> "14"
        35 -> "15"
        36 -> "16"
        else -> ""
    }

    fun cleanPatch(v: String): String {
        val t = v.trim()
        if (!patchPattern.matches(t)) return ""
        return runCatching { LocalDate.parse(t).toString() }.getOrNull().orEmpty()
    }

    /** 读取 ZIP 内的小条目（STORED 或 DEFLATE），限制大小并校验 CRC。 */
    private fun readEntry(source: PayloadSource, e: ZipEntryInfo): ByteArray {
        if (e.flags and 1 != 0) throw IOException("加密条目无法读取")
        if (e.method != 0 && e.method != 8) throw IOException("不支持的压缩方式：${e.method}")
        if (e.uncompressedSize !in 0L..MAX_TEXT_BYTES.toLong() || e.compressedSize !in 0L..MAX_TEXT_BYTES.toLong()) {
            throw IOException("metadata 超出读取上限")
        }
        val dataStart = ZipScanner.dataOffsetForEntry(source, e)
        if (dataStart < 0 || dataStart + e.compressedSize > source.size) throw IOException("ZIP 条目越界")
        val raw = source.readFully(dataStart, e.compressedSize.toInt())
        val bytes = if (e.method == 0) raw else inflate(raw, e.uncompressedSize.toInt())
        val expected = e.crc32
        if (expected != null) {
            val crc = CRC32().apply { update(bytes) }.value
            if (crc != expected) throw IOException("metadata CRC 校验失败")
        }
        return bytes
    }

    private fun inflate(compressed: ByteArray, expectedSize: Int): ByteArray {
        val inf = Inflater(true)
        try {
            inf.setInput(compressed)
            val out = ByteArray(expectedSize + 1)
            var off = 0
            while (!inf.finished()) {
                val n = inf.inflate(out, off, out.size - off)
                off += n
                if (off > expectedSize) throw IOException("metadata 解压长度超出声明")
                if (n == 0 && !inf.finished()) throw IOException("metadata 压缩流无效或被截断")
            }
            if (off != expectedSize) throw IOException("metadata 解压长度不匹配")
            return out.copyOf(expectedSize)
        } finally {
            inf.end()
        }
    }

    private class WireReader(private val buf: ByteArray) {
        private var pos = 0
        fun hasMore() = pos < buf.size
        fun readTag(): Int {
            val v = readVarint().toInt()
            if (v == 0) throw IOException("protobuf 标签非法")
            return v
        }
        private fun readVarint(): Long {
            var shift = 0
            var result = 0L
            while (shift < 64) {
                if (pos >= buf.size) throw IOException("protobuf 数据截断")
                val b = buf[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
            throw IOException("protobuf varint 过长")
        }
        fun readBytes(): ByteArray {
            val len = readVarint().toInt()
            if (len < 0 || len > buf.size - pos) throw IOException("protobuf 长度越界")
            val out = buf.copyOfRange(pos, pos + len)
            pos += len
            return out
        }
        fun skip(tag: Int) {
            when (tag and 7) {
                0 -> readVarint()
                1 -> pos += 8
                2 -> { val n = readVarint().toInt(); if (n < 0 || n > buf.size - pos) throw IOException("protobuf 越界"); pos += n }
                5 -> pos += 4
                else -> throw IOException("不支持的 protobuf 字段类型：${tag and 7}")
            }
            if (pos > buf.size) throw IOException("protobuf 数据截断")
        }
    }
}
