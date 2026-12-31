package github.lovelisy.honorotafinder

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import github.lovelisy.honorotafinder.data.ExController
import github.lovelisy.honorotafinder.data.ExPhase
import github.lovelisy.honorotafinder.payload.FileSource
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.util.zip.ZipFile
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** ExController 状态机联调：open → 解析 READY（不默认勾选、不可提取标记）→ 勾选 → start → 单个 ZIP（内容与校验）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExtractFlowTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun waitFor(timeoutMs: Long = 20_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (cond()) return
            Thread.sleep(30)
        }
        throw AssertionError("等待超时")
    }

    private fun zipEntries(zip: File): Map<String, ByteArray> =
        ZipFile(zip).use { zf ->
            zf.entries().asSequence().associate { e -> e.name to zf.getInputStream(e).use { it.readBytes() } }
        }

    @Test
    fun extractedZipNotifiesDownloadRecords() {
        val built = PayloadFixtures.build()
        val zip = File(tmp.root, "ota.zip")
        PayloadFixtures.writeZip(zip, built.bytes, comment = "demo")
        val app = ApplicationProvider.getApplicationContext<Application>()
        val got = AtomicReference<File?>(null)
        val ex = ExController(app, scope, snack = {}, onExtracted = { got.set(it) })
        ex.open(zip, "11.0.0.127")
        waitFor { ex.state.phase == ExPhase.READY || ex.state.phase == ExPhase.FAILED }
        ex.toggle("boot")
        ex.start()
        waitFor(30_000) { ex.state.phase == ExPhase.DONE || ex.state.phase == ExPhase.FAILED }
        assertEquals(ExPhase.DONE, ex.state.phase)
        // 提取完成即回调打包出的 ZIP，供下载页刷新已下载记录
        val notified = got.get()
        assertTrue("应回调提取出的 ZIP", notified != null && notified.isFile)
        assertEquals(File(ex.state.zipPath).absolutePath, notified!!.absolutePath)
        assertEquals("11.0.0.127_boot.zip", notified.name)
        notified.delete()
    }

    @Test
    fun prepareThenExtractAndVerify() {
        val built = PayloadFixtures.build()
        val zip = File(tmp.root, "ota.zip")
        PayloadFixtures.writeZip(zip, built.bytes, comment = "demo")
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ex = ExController(app, scope) {}

        ex.open(zip, "11.0.0.127")
        waitFor { ex.state.phase == ExPhase.READY || ex.state.phase == ExPhase.FAILED }
        val ready = ex.state
        assertEquals("解析失败：${ready.error}", ExPhase.READY, ready.phase)
        assertEquals(listOf("boot", "vendor", "system"), ready.partitions.map { it.name })
        // 不再默认勾选任何分区
        assertTrue(ready.selected.isEmpty())
        assertTrue(ready.selectedParts.isEmpty())
        assertTrue(ready.outDir.contains("HonorOtaFinder/11.0.0.127"))
        // 未勾选直接开始：给出提示且不进入 RUNNING
        ex.start()
        Thread.sleep(120)
        assertEquals(ExPhase.READY, ex.state.phase)
        assertTrue(ready.partitions[0].opSummary.contains("REPLACE_BZ×1"))
        assertFalse(ready.partitions[2].supported)
        assertTrue(ready.partitions[2].reason!!.contains("增量"))
        assertEquals(4096, ready.blockSize)
        assertEquals(2L, ready.payloadVersion)
        // 固件信息来自 zip 内的 META-INF metadata 与清单补丁级别
        assertEquals("16", ready.androidVersion)
        assertEquals("2026-12-01", ready.securityPatch)
        assertTrue(ready.fingerprint.contains("HONOR/HEY4/HEY4:16"))

        // 全选不会包含不可提取的分区
        ex.selectAll()
        assertEquals(setOf("boot", "vendor"), ex.state.selected)

        ex.start()
        waitFor(30_000) { ex.state.phase == ExPhase.DONE || ex.state.phase == ExPhase.FAILED }
        val done = ex.state
        assertEquals("提取失败：${done.error}", ExPhase.DONE, done.phase)
        assertEquals(2, done.results.size)
        // 多个分区统一进一个 ZIP，不再散落多个 .img
        val outZip = File(done.zipPath)
        assertTrue("应生成 ZIP：${done.zipPath}", outZip.isFile)
        assertEquals("11.0.0.127_boot-vendor.zip", outZip.name)
        assertTrue(outZip.parentFile.absolutePath.endsWith("/HonorOtaFinder/11.0.0.127"))
        assertTrue(done.results.all { it.path == outZip.absolutePath })
        val entries = zipEntries(outZip)
        assertEquals(setOf("boot.img", "vendor.img"), entries.keys)
        assertArrayEquals(built.image, entries["boot.img"])
        assertArrayEquals(built.partitions["vendor"], entries["vendor.img"])
        assertTrue(done.results.all { it.verified == true })
        // 输出目录只有这一个 ZIP（临时镜像已清理）
        val left = File(done.outDir).listFiles()!!.map { it.name }
        assertEquals(listOf(outZip.name), left)
        assertEquals(1f, done.overall)
        scope.cancel()
    }

    @Test
    fun extractedZipNameStartsWithModelAndKernel() {
        val built = PayloadFixtures.build()
        val zip = File(tmp.root, "ota-model.zip")
        PayloadFixtures.writeZip(zip, built.bytes)
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ex = ExController(app, scope) {}
        ex.openWith(
            "model", zip.name, zip.length(), "11.0.0.127",
            model = "LGN-AN00",
            kernel = "Linux version 6.12.38-android16-6-gabcdef123 (build-user@build-host) clang version 14.0.7",
        ) { FileSource(zip) }
        waitFor { ex.state.phase == ExPhase.READY || ex.state.phase == ExPhase.FAILED }
        assertEquals(ExPhase.READY, ex.state.phase)
        ex.toggle("boot")
        ex.start()
        waitFor(30_000) { ex.state.phase == ExPhase.DONE || ex.state.phase == ExPhase.FAILED }
        val st = ex.state
        assertEquals("提取失败：${st.error}", ExPhase.DONE, st.phase)
        val outZip = File(st.zipPath)
        assertEquals("LGN-AN00-6.12.38-android16_boot.zip", outZip.name)
        assertTrue(outZip.isFile)
        outZip.delete()
    }

    @Test
    fun openNonOtaFileReportsParseError() {
        val bad = File(tmp.root, "not-ota.zip").apply { writeBytes(ByteArray(2048) { 1 }) }
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ex = ExController(app, scope) {}
        ex.open(bad, "x")
        waitFor { ex.state.phase == ExPhase.FAILED || ex.state.phase == ExPhase.READY }
        assertEquals(ExPhase.FAILED, ex.state.phase)
        assertTrue(!ex.state.error.isNullOrBlank())
        scope.cancel()
    }

    @Test
    fun onlyCheckedPartitionPackedIntoZip() {
        val built = PayloadFixtures.build()
        val zip = File(tmp.root, "ota-single.zip")
        PayloadFixtures.writeZip(zip, built.bytes)
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ex = ExController(app, scope) {}
        ex.open(zip, "11.0.0.127")
        waitFor { ex.state.phase == ExPhase.READY || ex.state.phase == ExPhase.FAILED }
        assertEquals(ExPhase.READY, ex.state.phase)

        // 只勾选 vendor
        ex.toggle("vendor")
        assertEquals(setOf("vendor"), ex.state.selected)
        ex.start()
        waitFor(30_000) { ex.state.phase == ExPhase.DONE || ex.state.phase == ExPhase.FAILED }
        val st = ex.state
        assertEquals("提取失败：${st.error}", ExPhase.DONE, st.phase)
        assertEquals(listOf("vendor"), st.results.map { it.name })
        assertEquals(true, st.results[0].verified)
        val outZip = File(st.zipPath)
        assertEquals("11.0.0.127_vendor.zip", outZip.name)
        val entries = zipEntries(outZip)
        assertEquals(setOf("vendor.img"), entries.keys)
        assertArrayEquals(built.partitions["vendor"], entries["vendor.img"])
    }

    @Test
    fun openUriReadsLocalZipWithoutCopy() {
        val built = PayloadFixtures.build()
        val zip = File(tmp.root, "ota-uri.zip")
        PayloadFixtures.writeZip(zip, built.bytes)
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ex = ExController(app, scope) {}
        ex.openUri(Uri.fromFile(zip))
        waitFor { ex.state.phase == ExPhase.READY || ex.state.phase == ExPhase.FAILED }
        val st = ex.state
        assertEquals("URI 解析失败：${st.error}", ExPhase.READY, st.phase)
        assertEquals("ota-uri.zip", st.fileName)
        assertEquals(listOf("boot", "vendor", "system"), st.partitions.map { it.name })
        assertEquals("16", st.androidVersion)
    }

    /** 支持 Range 的本地文件服务：模拟 OTA 直链（206 + Content-Range）。 */
    private fun serveRange(ex: HttpExchange, data: ByteArray, hits: AtomicInteger) {
        try {
            val range = ex.requestHeaders.getFirst("Range")
            if (range != null && range.startsWith("bytes=")) {
                hits.incrementAndGet()
                val parts = range.removePrefix("bytes=").split("-")
                val a = parts[0].toLongOrNull() ?: 0L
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
                ex.responseBody.use { it.write(data, a.toInt(), len) }
            } else {
                ex.sendResponseHeaders(200, data.size.toLong())
                ex.responseBody.use { it.write(data) }
            }
        } catch (_: Throwable) {
            // 客户端断开时忽略
        } finally {
            ex.close()
        }
    }

    @Test
    fun remoteLink_parsesWithoutFullDownloadAndExtractsSelectedOnly() {
        val built = PayloadFixtures.build()
        val zip = File(tmp.root, "ota-remote.zip")
        PayloadFixtures.writeZip(zip, built.bytes, comment = "remote")
        val data = zip.readBytes()
        val hits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newFixedThreadPool(8)
        server.createContext("/update_full_base.zip") { ex -> serveRange(ex, data, hits) }
        server.start()
        try {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val ex = ExController(app, scope) {}
            val url = "http://127.0.0.1:${server.address.port}/update_full_base.zip"
            ex.openUrl(url, "11.0.0.127")
            waitFor { ex.state.phase == ExPhase.READY || ex.state.phase == ExPhase.FAILED }
            val ready = ex.state
            assertEquals("远程解析失败：${ready.error}", ExPhase.READY, ready.phase)
            assertTrue(ready.remote)
            assertEquals("update_full_base.zip", ready.fileName)
            assertEquals(data.size.toLong(), ready.fileSize)
            assertEquals(listOf("boot", "vendor", "system"), ready.partitions.map { it.name })
            assertTrue(ready.selected.isEmpty())
            assertEquals("16", ready.androidVersion)
            // 解析阶段只发了少量 Range 请求（读 ZIP 目录 / 清单），远小于文件大小
            val parseHits = hits.get()
            assertTrue("解析应只做少量范围读取，实际 $parseHits 次", parseHits in 1..14)

            // 只勾选 boot：只下载并提取 boot，不去下载 vendor / system
            ex.toggle("boot")
            ex.start()
            waitFor(30_000) { ex.state.phase == ExPhase.DONE || ex.state.phase == ExPhase.FAILED }
            val done = ex.state
            assertEquals("远程提取失败：${done.error}", ExPhase.DONE, done.phase)
            assertEquals(listOf("boot"), done.results.map { it.name })
            assertEquals(true, done.results[0].verified)
            val zip1 = File(done.zipPath)
            assertEquals("11.0.0.127_boot.zip", zip1.name)
            val e1 = zipEntries(zip1)
            assertEquals(setOf("boot.img"), e1.keys)
            assertArrayEquals(built.image, e1["boot.img"])
            assertFalse(File(done.outDir, "vendor.img").exists())
            assertTrue(hits.get() > parseHits)

            // 再选 vendor（取消 boot）：只下载 vendor，生成只含 vendor 的 ZIP
            ex.backToReady()
            ex.toggle("boot")
            ex.toggle("vendor")
            assertEquals(setOf("vendor"), ex.state.selected)
            ex.start()
            waitFor(30_000) { ex.state.phase == ExPhase.DONE || ex.state.phase == ExPhase.FAILED }
            val done2 = ex.state
            assertEquals("远程提取失败：${done2.error}", ExPhase.DONE, done2.phase)
            assertEquals(listOf("vendor"), done2.results.map { it.name })
            val e2 = zipEntries(File(done2.zipPath))
            assertEquals(setOf("vendor.img"), e2.keys)
            assertArrayEquals(built.partitions["vendor"], e2["vendor.img"])
        } finally {
            server.stop(0)
            scope.cancel()
        }
    }

    @Test
    fun extractionOpensSourceOffMainThread() {
        val built = PayloadFixtures.build()
        val zip = File(tmp.root, "ota.zip")
        PayloadFixtures.writeZip(zip, built.bytes)
        val app = ApplicationProvider.getApplicationContext<Application>()
        val mainExec = Executors.newSingleThreadExecutor { r -> Thread(r, "fake-main") }
        val mainScope = CoroutineScope(SupervisorJob() + mainExec.asCoroutineDispatcher())
        try {
            val ex = ExController(app, mainScope) {}
            val factoryThread = AtomicReference<String?>(null)
            val readThread = AtomicReference<String?>(null)
            ex.openWith("local", zip.name, zip.length(), "11.0.0.127") {
                factoryThread.set(Thread.currentThread().name)
                val inner = github.lovelisy.honorotafinder.payload.FileSource(zip)
                object : github.lovelisy.honorotafinder.payload.PayloadSource {
                    override val size: Long = inner.size
                    override fun fileName(): String = inner.fileName()
                    override fun readFully(offset: Long, buffer: ByteArray, bufOffset: Int, len: Int) {
                        readThread.set(Thread.currentThread().name)
                        inner.readFully(offset, buffer, bufOffset, len)
                    }
                    override fun close() = inner.close()
                }
            }
            waitFor { ex.state.phase == ExPhase.READY || ex.state.phase == ExPhase.FAILED }
            assertEquals("解析失败：${ex.state.error}", ExPhase.READY, ex.state.phase)

            // 提取阶段：打开源与读取分区都不得跑在主线程（真机上会抛 NetworkOnMainThreadException）
            factoryThread.set(null)
            readThread.set(null)
            ex.toggle("boot")
            ex.start()
            waitFor(30_000) { ex.state.phase == ExPhase.DONE || ex.state.phase == ExPhase.FAILED }
            assertEquals("提取失败：${ex.state.error}", ExPhase.DONE, ex.state.phase)
            val ft = factoryThread.get()
            val rt = readThread.get()
            assertTrue("提取没有重新打开固件源", ft != null)
            assertTrue("读取分区没有发生", rt != null)
            assertTrue("打开固件源不应在主线程，实际：$ft", ft != "fake-main")
            assertTrue("读取分区不应在主线程，实际：$rt", rt != "fake-main")
        } finally {
            mainScope.cancel()
            mainExec.shutdownNow()
        }
    }

    @Test
    fun remoteLinkWithoutRangeSupportFailsClearly() {
        val data = ByteArray(4096)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/no-range.zip") { ex ->
            ex.sendResponseHeaders(200, data.size.toLong())
            ex.responseBody.use { it.write(data) }
            ex.close()
        }
        server.start()
        try {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val ex = ExController(app, scope) {}
            ex.openUrl("http://127.0.0.1:${server.address.port}/no-range.zip", "x")
            waitFor { ex.state.phase == ExPhase.FAILED || ex.state.phase == ExPhase.READY }
            assertEquals(ExPhase.FAILED, ex.state.phase)
            assertTrue(
                "应提示服务器不支持 Range：${ex.state.error}",
                ex.state.error?.contains("Range") == true,
            )
        } finally {
            server.stop(0)
            scope.cancel()
        }
    }
}
