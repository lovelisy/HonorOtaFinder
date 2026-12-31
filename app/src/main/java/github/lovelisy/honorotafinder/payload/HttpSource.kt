package github.lovelisy.honorotafinder.payload

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * 远程 HTTP 读取源：用 Range 请求按绝对偏移随机读取 OTA 全量包直链（ZIP 或裸 payload.bin），
 * 支持「不下载整包，先读清单，再只下载所选的几个分区」的解析/提取流程。
 * 设计思路参考 PayloadDumper-Flux（Apache-2.0）的 HTTP 模式：
 * 先以 `Range: bytes=0-0` 探测文件总长，随后每次读取都带 `Range: bytes=start-end`，
 * 校验返回的 206 状态码与 Content-Range 起点，遇到瞬时网络错误按次数退避重试。
 */
class HttpSource private constructor(
    private val url: String,
    override val size: Long,
    private val name: String,
) : PayloadSource {

    override fun fileName(): String = name

    override fun readFully(offset: Long, buffer: ByteArray, bufOffset: Int, len: Int) {
        if (len == 0) return
        if (offset < 0 || len < 0 || offset > size - len) {
            throw IOException("读取越界：偏移 $offset，长度 $len，文件共 $size 字节")
        }
        var attempt = 0
        while (true) {
            try {
                fetchRange(offset, len, buffer, bufOffset)
                return
            } catch (e: IOException) {
                attempt++
                if (attempt > MAX_RETRIES || Thread.currentThread().isInterrupted) throw e
                try {
                    Thread.sleep(RETRY_BASE_MS * attempt)
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("远程读取被中断", ie)
                }
            }
        }
    }

    private fun fetchRange(offset: Long, len: Int, buffer: ByteArray, bufOffset: Int) {
        val end = offset + len - 1
        val conn = openConnection(url).apply {
            setRequestProperty("Range", "bytes=$offset-$end")
        }
        try {
            val code = conn.responseCode
            if (code != HTTP_PARTIAL) {
                if (code == HTTP_OK) {
                    throw IOException("该链接的服务器不支持 Range 分段读取，无法只读取所选内容；可先下载完整包再解析")
                }
                throw IOException("远程读取失败：HTTP $code（${conn.responseMessage ?: "无描述"}）")
            }
            val encoding = conn.contentEncoding?.lowercase(Locale.US) ?: ""
            if (encoding.isNotEmpty() && encoding != "identity") {
                throw IOException("服务器返回了压缩传输（$encoding），无法按偏移读取")
            }
            val contentRange = conn.getHeaderField("Content-Range")
            val start = parseRangeStart(contentRange)
            if (start == null || start != offset) {
                throw IOException("服务器返回的数据范围与请求不符（请求从 $offset 开始，返回 ${contentRange ?: "缺失 Content-Range"}）")
            }
            val input = conn.inputStream
            var got = 0
            while (got < len) {
                val n = input.read(buffer, bufOffset + got, len - got)
                if (n < 0) throw IOException("连接提前结束：已读取 $got / $len 字节")
                got += n
            }
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    override fun close() = Unit

    companion object {
        const val USER_AGENT = "HonorOtaFinder/2.3 (Android)"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 45_000
        private const val MAX_RETRIES = 3
        private const val RETRY_BASE_MS = 400L
        private const val HTTP_OK = 200
        private const val HTTP_PARTIAL = 206

        private fun openConnection(url: String): HttpURLConnection =
            (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", USER_AGENT)
            }

        /** 探测链接是否可用并读取文件总长度；服务器不支持 Range 时明确报错。 */
        fun open(rawUrl: String): HttpSource {
            val url = rawUrl.trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                throw IOException("链接必须以 http:// 或 https:// 开头")
            }
            val conn = openConnection(url).apply {
                setRequestProperty("Range", "bytes=0-0")
            }
            try {
                val code = conn.responseCode
                if (code == HTTP_OK) {
                    throw IOException("该链接的服务器不支持 Range 分段读取，无法只解析链接；可先下载完整包再解析")
                }
                if (code != HTTP_PARTIAL) {
                    throw IOException("无法访问这个链接：HTTP $code（${conn.responseMessage ?: "无描述"}）")
                }
                val total = parseRangeTotal(conn.getHeaderField("Content-Range"))
                    ?: throw IOException("无法获取文件大小（缺少 Content-Range）")
                if (total <= 0L) throw IOException("链接指向的文件为空")
                val finalUrl = conn.url?.toString()?.takeIf { it.startsWith("http") } ?: url
                return HttpSource(finalUrl, total, fileNameFrom(url))
            } finally {
                runCatching { conn.disconnect() }
            }
        }

        /** 解析 `Content-Range: bytes 0-0/12345` 的起点。 */
        fun parseRangeStart(header: String?): Long? {
            val m = Regex("^bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)$", RegexOption.IGNORE_CASE).find(header?.trim() ?: "") ?: return null
            return m.groupValues[1].toLongOrNull()
        }

        /** 解析 `Content-Range: bytes 0-0/12345` 的总长度；`*` 时返回 null。 */
        fun parseRangeTotal(header: String?): Long? {
            val m = Regex("^bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)$", RegexOption.IGNORE_CASE).find(header?.trim() ?: "") ?: return null
            return m.groupValues[3].toLongOrNull()
        }

        private fun fileNameFrom(url: String): String {
            val path = runCatching { URL(url).path }.getOrNull() ?: url
            val seg = path.substringAfterLast('/').substringBefore('?').ifBlank { null }
            return seg ?: "payload.bin"
        }
    }
}
