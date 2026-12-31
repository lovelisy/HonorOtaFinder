package github.lovelisy.honorotafinder.payload

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32

/** 断点身份：把已完成的操作序号绑定到确切的 manifest、分区名与块大小。 */
fun payloadResumeIdentity(payload: ParsedPayload, partitionName: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update("HonorOtaFinder payload resume v1\u0000".toByteArray(Charsets.UTF_8))
    val m = payload.manifestBytes
    val n = partitionName.toByteArray(Charsets.UTF_8)
    digest.update(ByteBuffer.allocate(4).putInt(m.size).array())
    digest.update(m)
    digest.update(ByteBuffer.allocate(4).putInt(n.size).array())
    digest.update(n)
    digest.update(ByteBuffer.allocate(4).putInt(payload.blockSize).array())
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

/**
 * 绑定身份的断点续提日志：每条记录带逆序索引与 CRC，损坏或不完整的记录不会被当作已完成操作。
 * 移植自 PayloadDumper-Flux（Apache-2.0）的 ResumeState。
 */
class ResumeState(
    private val sidecar: File,
    private val identity: String,
    private val operationCount: Int,
    private val expectedSize: Long,
) {
    private val done = ConcurrentHashMap.newKeySet<Int>()
    private val lock = Any()

    init {
        require(identity.isNotBlank())
        require(operationCount in 0..MAX_OPERATIONS)
        require(expectedSize >= 0)
    }

    /** 在打开/截断输出镜像之前调用；输出缺失或长度不符时不会沿用旧记录。 */
    fun load(outputFile: File) = synchronized(lock) {
        checkInterrupted()
        done.clear()
        val candidate = HashSet<Int>()
        val valid = if (!outputFile.isFile || outputFile.length() != expectedSize || !sidecar.isFile ||
            sidecar.length() > MAX_HEADER_BYTES + operationCount.toLong() * RECORD_BYTES
        ) {
            false
        } else {
            try {
                DataInputStream(sidecar.inputStream().buffered()).use { input ->
                    if (input.readLong() != MAGIC || input.readUTF() != identity ||
                        input.readInt() != operationCount || input.readLong() != expectedSize
                    ) {
                        false
                    } else {
                        while (input.available() > 0) {
                            checkInterrupted()
                            val index = input.readInt()
                            val inverse = input.readInt()
                            val crc = input.readInt()
                            if (index !in 0 until operationCount || inverse != index.inv() || crc != recordCrc(index))
                                throw IOException("断点记录损坏")
                            candidate.add(index)
                        }
                        true
                    }
                }
            } catch (_: IOException) {
                checkInterrupted()
                false
            }
        }
        if (valid) done.addAll(candidate) else writeHeader()
    }

    fun isDone(index: Int): Boolean = index in 0 until operationCount && done.contains(index)
    fun completedIndices(): Set<Int> = done.toSet()

    /** 调用前必须已把该操作的数据刷入镜像文件。 */
    fun mark(index: Int) = synchronized(lock) {
        require(index in 0 until operationCount)
        checkInterrupted()
        if (!done.contains(index)) {
            FileOutputStream(sidecar, true).use { file ->
                val out = DataOutputStream(file)
                out.writeInt(index)
                out.writeInt(index.inv())
                out.writeInt(recordCrc(index))
                out.flush()
                file.fd.sync()
            }
            done.add(index)
        }
    }

    /** 只保留空的身份头，重试时不沿用任何已完成记录。 */
    fun clear() = synchronized(lock) {
        checkInterrupted()
        done.clear()
        writeHeader()
    }

    private fun writeHeader() {
        val parent = sidecar.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) throw IOException("无法创建断点目录")
        FileOutputStream(sidecar, false).use { file ->
            val out = DataOutputStream(file)
            out.writeLong(MAGIC)
            out.writeUTF(identity)
            out.writeInt(operationCount)
            out.writeLong(expectedSize)
            out.flush()
            file.fd.sync()
        }
    }

    private fun recordCrc(index: Int): Int = CRC32().apply {
        update(ByteBuffer.allocate(8).putInt(index).putInt(index.inv()).array())
    }.value.toInt()

    private fun checkInterrupted() {
        if (Thread.currentThread().isInterrupted) throw CancellationException("断点日志操作被中断")
    }

    companion object {
        const val MAX_OPERATIONS = 1_000_000
        private const val MAGIC = 0x484F4652534D4531L // HOFR SME1
        private const val RECORD_BYTES = 12
        private const val MAX_HEADER_BYTES = 4096L
    }
}
