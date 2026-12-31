package github.lovelisy.honorotafinder

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import github.lovelisy.honorotafinder.data.DlController
import github.lovelisy.honorotafinder.data.StoragePaths
import github.lovelisy.honorotafinder.data.DlStatus
import github.lovelisy.honorotafinder.data.Pkg
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.util.concurrent.atomic.AtomicReference
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 用本地 HttpServer 验证应用内多连接下载器：
 * Range 分块并发、暂停/续传、无 Range 回退单连接、Content-Range 解析。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DownloadTest {

    private lateinit var server: HttpServer
    private lateinit var data: ByteArray
    private val rangeRequests = AtomicInteger(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before
    fun setUp() {
        data = ByteArray(3 * 1024 * 1024 + 12345) { i -> ((i * 31 + 7) and 0xFF).toByte() }
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newFixedThreadPool(16)
        server.createContext("/ota.zip") { ex -> serve(ex, honorRange = true, throttleMs = 25) }
        server.createContext("/norange.zip") { ex -> serve(ex, honorRange = false, throttleMs = 0) }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
        scope.cancel()
    }

    private fun serve(ex: HttpExchange, honorRange: Boolean, throttleMs: Long) {
        try {
            val range = ex.requestHeaders.getFirst("Range")
            if (honorRange && range != null && range.startsWith("bytes=")) {
                rangeRequests.incrementAndGet()
                val parts = range.removePrefix("bytes=").split("-")
                val a = parts[0].toLongOrNull() ?: 0
                val b = parts.getOrNull(1)?.toLongOrNull() ?: (data.size - 1L)
                if (a >= data.size) {
                    ex.sendResponseHeaders(416, -1)
                    return
                }
                val end = minOf(b, data.size - 1L)
                val len = (end - a + 1).toInt()
                ex.responseHeaders.add("Content-Range", "bytes $a-$end/${data.size}")
                ex.responseHeaders.add("Accept-Ranges", "bytes")
                ex.sendResponseHeaders(206, len.toLong())
                ex.responseBody.use { out ->
                    var pos = a.toInt()
                    var remaining = len
                    val buf = ByteArray(32 * 1024)
                    while (remaining > 0) {
                        val n = minOf(remaining, buf.size)
                        out.write(data, pos, n)
                        out.flush()
                        pos += n
                        remaining -= n
                        if (throttleMs > 0) Thread.sleep(throttleMs)
                    }
                }
            } else {
                ex.responseHeaders.add("Content-Type", "application/zip")
                ex.sendResponseHeaders(200, data.size.toLong())
                ex.responseBody.use { it.write(data) }
            }
        } catch (_: Throwable) {
            // 客户端主动断开（暂停 / 取消）时忽略
        } finally {
            ex.close()
        }
    }

    private fun pkg(url: String) = Pkg(
        vid = 983710, version = "11.0.0.127", dev = "HEY4", spath = "", url = url,
        size = data.size.toLong(), patch = "", kernel = "", kernelBuilt = "", kbuilder = "",
        kdate = "", kandroid = "", osAndroid = "16", major = "11", vk = intArrayOf(11, 0, 0, 127), idx = "",
    )

    private fun url(path: String) = "http://127.0.0.1:${server.address.port}$path"

    private fun newController() = DlController(ApplicationProvider.getApplicationContext<Application>(), scope, snack = {})

    private fun waitFor(timeoutMs: Long = 20_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (cond()) return
            Thread.sleep(30)
        }
        throw AssertionError("等待超时")
    }

    @Test
    fun multiConnectionDownloadCompletesAndMatchesBytes() {
        val dl = newController()
        rangeRequests.set(0)
        dl.start(pkg(url("/ota.zip")))
        waitFor { dl.task?.status == DlStatus.DONE || dl.task?.status == DlStatus.FAILED }
        val t = dl.task!!
        assertEquals("下载失败：${t.error}", DlStatus.DONE, t.status)
        assertEquals(data.size.toLong(), t.total)
        assertEquals(data.size.toLong(), t.done)
        assertTrue("应使用多连接（实际 ${t.connections}）", t.connections >= 2)
        assertTrue("应发出多个 Range 请求（实际 ${rangeRequests.get()}）", rangeRequests.get() >= 4)
        assertArrayEquals(data, t.file.readBytes())
        // 下载完成后 .part / .json 侧车文件应清理
        assertTrue(!File(t.file.parentFile, t.fileName + ".part").exists())
        assertTrue(!File(t.file.parentFile, t.fileName + ".json").exists())
        dl.deleteFiles()
    }

    @Test
    fun pauseThenResumeContinuesFromJournal() {
        val dl = newController()
        dl.start(pkg(url("/ota.zip")))
        waitFor { dl.task?.status == DlStatus.RUNNING && dl.task!!.done > 0 }
        Thread.sleep(200)
        dl.pause()
        waitFor { dl.task?.status == DlStatus.PAUSED }
        val paused = dl.task!!
        assertTrue("暂停时应保留部分进度（${paused.done}）", paused.done in 0 until data.size.toLong())
        dl.resume()
        waitFor { dl.task?.status == DlStatus.DONE || dl.task?.status == DlStatus.FAILED }
        val t = dl.task!!
        assertEquals("续传失败：${t.error}", DlStatus.DONE, t.status)
        assertTrue("续传应标记 resumed", t.resumed)
        assertArrayEquals(data, t.file.readBytes())
        dl.deleteFiles()
    }

    @Test
    fun fallsBackToSingleConnectionWhenRangeUnsupported() {
        val dl = newController()
        dl.start(pkg(url("/norange.zip")))
        waitFor { dl.task?.status == DlStatus.DONE || dl.task?.status == DlStatus.FAILED }
        val t = dl.task!!
        assertEquals("下载失败：${t.error}", DlStatus.DONE, t.status)
        assertEquals(1, t.connections)
        assertArrayEquals(data, t.file.readBytes())
        dl.deleteFiles()
    }

    @Test
    fun parseAfterDownloadInvokesCallback() {
        val got = AtomicReference<Pair<File, String>?>(null)
        val dl = DlController(
            ApplicationProvider.getApplicationContext<Application>(), scope,
            onShow = {}, snack = {}, onDownloaded = { f, v, _, _ -> got.set(f to v) },
        )
        dl.start(pkg(url("/ota.zip")), parseAfter = true)
        waitFor { dl.task?.status == DlStatus.DONE && got.get() != null }
        val (f, v) = got.get()!!
        assertEquals("11.0.0.127", v)
        assertTrue(f.isFile)
        assertEquals(data.size.toLong(), f.length())
        // 完成后标记自动复位
        assertTrue(!dl.parseAfter)
        // 同一包已在本地：再次选「下载并解析」应立即回调解析，不再重新下载
        got.set(null)
        dl.start(pkg(url("/ota.zip")), parseAfter = true)
        waitFor { got.get() != null }
        assertEquals("11.0.0.127", got.get()!!.second)
        dl.deleteFiles()
    }

    @Test
    fun threadsClampToOneTo256AndPersist() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dl = DlController(app, scope, snack = {})
        assertEquals(8, dl.conns)
        dl.setThreads(256)
        assertEquals(256, dl.conns)
        dl.setThreads(999)
        assertEquals(256, dl.conns)
        dl.setThreads(0)
        assertEquals(1, dl.conns)
        dl.setThreads(32)
        // 重新创建控制器可读回上次保存的线程数
        val dl2 = DlController(app, scope, snack = {})
        assertEquals(32, dl2.conns)
        dl2.setThreads(8)
    }


    @Test
    fun savesIntoVersionFolderUnderUnifiedDownloadRoot() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dl = DlController(app, scope, snack = {})
        // 根目录固定为公共 Download/HonorOtaFinder（Robolectric 下可写，不回退）
        assertEquals(StoragePaths.publicRoot().absolutePath, dl.outRoot.absolutePath)
        assertTrue(dl.outPublic)
        assertEquals("HonorOtaFinder", dl.outRoot.name)

        val pkg = Pkg(
            vid = 983710, version = "11.0.0.127", dev = "", spath = "", url = "http://127.0.0.1/ota.zip",
            size = 0, patch = "", kernel = "", kernelBuilt = "", kbuilder = "", kdate = "",
            kandroid = "", osAndroid = "", major = "", vk = intArrayOf(), idx = "",
        )
        // 下载文件按系统版本自动建子文件夹：Download/HonorOtaFinder/11.0.0.127/11.0.0.127_983710.zip
        val f = dl.fileFor(pkg)
        assertTrue(f.parentFile!!.isDirectory)
        assertEquals(StoragePaths.publicRoot().absolutePath + "/11.0.0.127", f.parentFile!!.absolutePath)
        assertEquals("11.0.0.127_983710.zip", f.name)

        // 文件列表扫描版本子目录，也兼容旧版直接放在根目录的包；无关 zip 不列出
        val stray = File(f.parentFile, "someone_else.zip").apply { writeText("x") }
        f.writeText("x")
        val legacy = File(dl.outRoot, "10.0.0.150_940120.zip").apply { writeText("x") }
        dl.refreshFiles()
        assertEquals(setOf(f.name, legacy.name), dl.files.map { it.name }.toSet())
        assertEquals("11.0.0.127", dl.versionOf(f.name))
        stray.delete(); f.delete(); legacy.delete(); f.parentFile.delete()
        dl.refreshFiles()
        assertTrue(dl.files.isEmpty())
    }

    @Test
    fun listsExtractedPartitionZipInVersionFolder() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dl = DlController(app, scope, snack = {})
        val dir = File(StoragePaths.publicRoot(), "11.0.0.127").apply { mkdirs() }
        // 分区提取打包出的 <版本>_<分区名>.zip 也算已下载记录，并带上分区包标记
        val partZip = File(dir, "11.0.0.127_xbl-boot.zip").apply { writeText("px") }
        val full = File(dir, "11.0.0.127_983710.zip").apply { writeText("fx") }
        val stray = File(dir, "other_thing.zip").apply { writeText("x") }
        dl.refreshFiles()
        assertEquals(setOf(partZip.name, full.name), dl.files.map { it.name }.toSet())
        val p = dl.files.first { it.name == partZip.name }
        assertTrue(p.partition)
        assertEquals("11.0.0.127", p.version)
        assertFalse(dl.files.first { it.name == full.name }.partition)
        // 删除记录同时删掉磁盘文件
        assertTrue(dl.deleteFile(p))
        assertFalse(partZip.exists())
        partZip.delete(); full.delete(); stray.delete(); dir.delete()
        dl.refreshFiles()
        assertTrue(dl.files.isEmpty())
    }


    @Test
    fun packageZipNameStartsWithModelAndKernel() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dl = DlController(app, scope, snack = {})
        val pkg = Pkg(
            vid = 983710, version = "11.0.0.127", dev = "LGN-AN00", spath = "", url = "http://127.0.0.1/ota.zip",
            size = 0, patch = "",
            kernel = "Linux version 6.12.38-android16-6-gabcdef (build-user@build-host) clang version 14.0.7",
            kernelBuilt = "", kbuilder = "", kdate = "", kandroid = "", osAndroid = "", major = "", vk = intArrayOf(), idx = "",
        )
        val f = dl.fileFor(pkg)
        // 整包下载名以「机型-内核简写」开头，保留版本与 versionID 便于回溯
        assertEquals("LGN-AN00-6.12.38-android16_11.0.0.127_983710.zip", f.name)
        assertEquals(StoragePaths.publicRoot().absolutePath + "/11.0.0.127", f.parentFile!!.absolutePath)
        // 已有旧命名文件时沿用旧文件，避免重复下载
        val legacy = File(f.parentFile, "11.0.0.127_983710.zip").apply { writeText("old") }
        assertEquals(legacy.absolutePath, dl.fileFor(pkg).absolutePath)
        legacy.delete(); f.parentFile?.delete()
    }

    @Test
    fun listsNewNamedPartitionZipInVersionFolder() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dl = DlController(app, scope, snack = {})
        val dir = File(StoragePaths.publicRoot(), "11.0.0.127").apply { mkdirs() }
        val partZip = File(dir, "LGN-AN00-6.12.38-android16_boot-vendor.zip").apply { writeText("p") }
        val full = File(dir, "LGN-AN00-6.12.38-android16_11.0.0.127_983710.zip").apply { writeText("f") }
        val stray = File(dir, "someone_else.zip").apply { writeText("x") }
        dl.refreshFiles()
        assertEquals(setOf(partZip.name, full.name), dl.files.map { it.name }.toSet())
        val p = dl.files.first { it.name == partZip.name }
        assertTrue(p.partition)
        assertEquals("11.0.0.127", p.version)
        assertFalse(dl.files.first { it.name == full.name }.partition)
        assertEquals("11.0.0.127", dl.files.first { it.name == full.name }.version)
        partZip.delete(); full.delete(); stray.delete(); dir.delete()
        dl.refreshFiles()
        assertTrue(dl.files.isEmpty())
    }

    @Test
    fun parsesContentRangeTotal() {
        assertEquals(123456789L, DlController.parseTotalFromContentRange("bytes 0-0/123456789"))
        assertEquals(-1L, DlController.parseTotalFromContentRange("bytes 0-0/*"))
        assertEquals(-1L, DlController.parseTotalFromContentRange(""))
    }
}
