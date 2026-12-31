package github.lovelisy.honorotafinder.payload

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * SAF（content://）文档读取源：通过可定位的 FileChannel 随机读取，
 * 不需要把整包复制到缓存，也不需要「所有文件访问」权限。
 * 移植自 PayloadDumper-Flux（Apache-2.0）的 UriSource。
 */
class UriSource private constructor(
    private val stream: ParcelFileDescriptor.AutoCloseInputStream,
    private val channel: FileChannel,
    override val size: Long,
    private val displayName: String,
) : PayloadSource {

    override fun fileName(): String = displayName

    override fun readFully(offset: Long, buffer: ByteArray, bufOffset: Int, len: Int) {
        if (len == 0) return
        val bb = ByteBuffer.wrap(buffer, bufOffset, len)
        var pos = offset
        var stalls = 0
        while (bb.hasRemaining()) {
            val n = channel.read(bb, pos)
            if (n < 0) throw EOFException("读取越界：$pos（需要 ${offset + len}）")
            if (n == 0) {
                if (++stalls > MAX_STALLS) throw IOException("文件提供方不支持随机读取（位置 $pos，剩余 ${bb.remaining()} 字节）")
                continue
            }
            stalls = 0
            pos += n
        }
    }

    override fun close() {
        runCatching { stream.close() }
    }

    companion object {
        private const val MAX_STALLS = 8

        fun open(context: Context, uri: Uri): UriSource {
            val resolver = context.contentResolver
            val pfd = resolver.openFileDescriptor(uri, "r")
                ?: throw FileNotFoundException("无法打开所选文件：$uri")
            val stream = ParcelFileDescriptor.AutoCloseInputStream(pfd)
            val channel = stream.channel
            val channelSize = runCatching { channel.size() }.getOrDefault(-1L)
            val size = if (channelSize > 0L) channelSize else pfd.statSize
            if (size <= 0L) {
                runCatching { stream.close() }
                throw IOException("所选文件为空或不是可定位读取的文档：$uri")
            }
            val name = queryDisplayName(context, uri)
                ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null }
                ?: "payload.bin"
            return UriSource(stream, channel, size, name)
        }

        private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null }
        }.getOrNull()
    }
}
