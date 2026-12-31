package github.lovelisy.honorotafinder

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import github.lovelisy.honorotafinder.data.ExController
import github.lovelisy.honorotafinder.data.ExPhase
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** ExController 状态机联调：open → 解析 READY（默认勾选、不可提取标记）→ start → DONE（文件与校验）。 */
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
        assertEquals(setOf("boot"), ready.selected)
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
        val bootRes = done.results.first { it.name == "boot" }
        assertEquals(true, bootRes.verified)
        assertArrayEquals(built.image, File(bootRes.path).readBytes())
        val vendorRes = done.results.first { it.name == "vendor" }
        assertEquals(true, vendorRes.verified)
        assertArrayEquals(built.partitions["vendor"], File(vendorRes.path).readBytes())
        assertEquals(1f, done.overall)
        scope.cancel()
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
    fun extractsSinglePartitionFromRowAction() {
        val built = PayloadFixtures.build()
        val zip = File(tmp.root, "ota-single.zip")
        PayloadFixtures.writeZip(zip, built.bytes)
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ex = ExController(app, scope) {}
        ex.open(zip, "11.0.0.127")
        waitFor { ex.state.phase == ExPhase.READY || ex.state.phase == ExPhase.FAILED }
        assertEquals(ExPhase.READY, ex.state.phase)

        // 行内「提取」只提取单个分区，不改动勾选
        val before = ex.state.selected
        ex.startSingle("vendor")
        waitFor(30_000) { ex.state.phase == ExPhase.DONE || ex.state.phase == ExPhase.FAILED }
        val st = ex.state
        assertEquals("提取失败：${st.error}", ExPhase.DONE, st.phase)
        assertEquals(before, st.selected)
        assertEquals(listOf("vendor"), st.results.map { it.name })
        assertEquals(true, st.results[0].verified)
        assertTrue(File(st.outDir, "vendor.img").isFile)
        assertFalse(File(st.outDir, "boot.img").exists())
        assertArrayEquals(built.partitions["vendor"], File(st.outDir, "vendor.img").readBytes())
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
            assertEquals(setOf("boot"), ready.selected)
            assertEquals("16", ready.androidVersion)
            // 解析阶段只发了少量 Range 请求（读 ZIP 目录 / 清单），远小于文件大小
            val parseHits = hits.get()
            assertTrue("解析应只做少量范围读取，实际 $parseHits 次", parseHits in 1..14)

            // 默认只勾选 boot：只下载并提取 boot，不去下载 vendor / system
            ex.start()
            waitFor(30_000) { ex.state.phase == ExPhase.DONE || ex.state.phase == ExPhase.FAILED }
            val done = ex.state
            assertEquals("远程提取失败：${done.error}", ExPhase.DONE, done.phase)
            assertEquals(listOf("boot"), done.results.map { it.name })
            assertEquals(true, done.results[0].verified)
            assertArrayEquals(built.image, File(done.results[0].path).readBytes())
            assertFalse(File(done.outDir, "vendor.img").exists())
            assertTrue(hits.get() > parseHits)

            // 再单独提取 vendor
            ex.backToReady()
            ex.startSingle("vendor")
            waitFor(30_000) { ex.state.phase == ExPhase.DONE || ex.state.phase == ExPhase.FAILED }
            val done2 = ex.state
            assertEquals("远程提取失败：${done2.error}", ExPhase.DONE, done2.phase)
            val vendor = done2.results.first { it.name == "vendor" }
            assertEquals(true, vendor.verified)
            assertArrayEquals(built.partitions["vendor"], File(vendor.path).readBytes())
        } finally {
            server.stop(0)
            scope.cancel()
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
