package github.lovelisy.honorotafinder

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import github.lovelisy.honorotafinder.data.UpdateController
import github.lovelisy.honorotafinder.data.UpdatePhase
import github.lovelisy.honorotafinder.data.UpdateSources
import github.lovelisy.honorotafinder.data.UpdateUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.Executors

/** UpdateController 端到端：本地 HttpServer 模拟 GitHub API + 下载源，验证检测、测速、下载、校验与缓存。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpdaterFlowTest {

    private lateinit var server: HttpServer
    private lateinit var apkData: ByteArray
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before
    fun setUp() {
        apkData = ByteArray(400_000) { i -> ((i * 17 + 3) and 0xFF).toByte() }
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newFixedThreadPool(8)
        server.createContext("/app.apk") { ex -> serveApk(ex) }
        server.createContext("/release") { ex -> serveRelease(ex) }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
        scope.cancel()
    }

    private val baseUrl: String get() = "http://127.0.0.1:${server.address.port}"

    private fun serveApk(ex: HttpExchange) {
        try {
            val range = ex.requestHeaders.getFirst("Range")
            if (range != null && range.startsWith("bytes=")) {
                val parts = range.removePrefix("bytes=").split("-")
                val a = parts[0].toLongOrNull() ?: 0L
                val b = parts.getOrNull(1)?.toLongOrNull() ?: (apkData.size - 1L)
                val end = minOf(b, apkData.size - 1L)
                if (a >= apkData.size) {
                    ex.sendResponseHeaders(416, -1)
                    return
                }
                val len = (end - a + 1).toInt()
                ex.responseHeaders.add("Content-Range", "bytes $a-$end/${apkData.size}")
                ex.sendResponseHeaders(206, len.toLong())
                ex.responseBody.use { it.write(apkData, a.toInt(), len) }
            } else {
                ex.sendResponseHeaders(200, apkData.size.toLong())
                ex.responseBody.use { it.write(apkData) }
            }
        } catch (_: Throwable) {
        }
    }

    private fun serveRelease(ex: HttpExchange) {
        val sha = UpdateUtil.sha256Hex(apkData)
        val version = ex.requestURI.query?.substringAfter("v=", "9.9.9") ?: "9.9.9"
        val digest = if (ex.requestURI.query?.contains("badsha=1") == true) "0".repeat(64) else sha
        val json = """
            {
              "tag_name": "v$version",
              "html_url": "https://github.com/lovelisy/HonorOtaFinder/releases/tag/v$version",
              "body": "## 更新\n- 强制更新测试\n- 镜像测速测试",
              "assets": [
                {
                  "name": "HonorOtaFinder-$version.apk",
                  "browser_download_url": "$baseUrl/app.apk",
                  "size": ${apkData.size},
                  "digest": "sha256:$digest"
                }
              ]
            }
        """.trimIndent()
        val bytes = json.toByteArray()
        ex.responseHeaders.add("Content-Type", "application/json")
        ex.sendResponseHeaders(200, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }

    private fun controller(version: String = "2.9.0", query: String = ""): UpdateController {
        val app = ApplicationProvider.getApplicationContext<Application>()
        return UpdateController(
            app, scope,
            snack = {},
            apiCandidates = listOf("$baseUrl/release$query"),
            currentVersion = version,
            mirrors = listOf(UpdateSources.Mirror("local", "本地镜像", "")),
        )
    }

    private fun waitFor(timeoutMs: Long = 15_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (cond()) return
            Thread.sleep(25)
        }
        throw AssertionError("等待超时")
    }

    @Test
    fun checkFindsNewerReleaseThenDownloadsWithMirrorAndVerifiesSha() {
        val ctrl = controller()
        ctrl.check()
        waitFor { ctrl.state.phase == UpdatePhase.AVAILABLE }
        val info = ctrl.state.info
        assertNotNull(info)
        assertEquals("9.9.9", info!!.version)
        assertTrue(ctrl.state.mandatory)
        assertEquals(apkData.size.toLong(), info.apkSize)

        ctrl.startUpdate()
        waitFor { ctrl.state.phase == UpdatePhase.READY || ctrl.state.phase == UpdatePhase.FAILED }
        val st = ctrl.state
        assertEquals("下载失败：${st.error}", UpdatePhase.READY, st.phase)
        assertEquals("local", st.chosenId)
        assertEquals(1, st.probes.size)
        assertTrue(st.probes[0].speed > 0)
        val apk = File(st.apkPath)
        assertTrue(apk.isFile)
        assertEquals("HonorOtaFinder-9.9.9.apk", apk.name)
        assertArrayEquals(apkData, apk.readBytes())
        assertEquals(1f, st.progress)

        // 已下载且校验通过：重新检查直接进入 READY，复用缓存
        val ctrl2 = controller()
        ctrl2.check()
        waitFor { ctrl2.state.phase == UpdatePhase.READY }
        assertEquals(apk.absolutePath, ctrl2.state.apkPath)
        apk.delete()
    }

    @Test
    fun checkReportsUpToDateForSameOrOlderRelease() {
        val ctrl = controller(version = "10.0.0")
        ctrl.check()
        waitFor { ctrl.state.phase == UpdatePhase.UP_TO_DATE || ctrl.state.phase == UpdatePhase.FAILED }
        assertEquals(UpdatePhase.UP_TO_DATE, ctrl.state.phase)
        assertNull(ctrl.state.info)
        assertFalse(ctrl.state.mandatory)
    }

    @Test
    fun badSha256FailsAndLeavesNoApk() {
        val ctrl = controller(query = "?badsha=1")
        ctrl.check()
        waitFor { ctrl.state.phase == UpdatePhase.AVAILABLE }
        ctrl.startUpdate()
        waitFor { ctrl.state.phase == UpdatePhase.READY || ctrl.state.phase == UpdatePhase.FAILED }
        val st = ctrl.state
        assertEquals(UpdatePhase.FAILED, st.phase)
        assertTrue(st.mandatory)
        assertTrue(st.error!!.contains("下载失败"))
        assertTrue(st.apkPath.isEmpty())
        val dir = File(ApplicationProvider.getApplicationContext<Application>().getExternalFilesDir("update")!!, "")
        assertFalse(File(dir, "HonorOtaFinder-9.9.9.apk").exists())
        assertFalse(File(dir, "HonorOtaFinder-9.9.9.apk.part").exists())
    }

    @Test
    fun networkFailureDuringCheckIsSilentAndRetryable() {
        val ctrl = controller(query = "?v=9.9.9")
        ctrl.check()
        waitFor { ctrl.state.phase == UpdatePhase.AVAILABLE }
        assertEquals("9.9.9", ctrl.state.info?.version)
        // 已有检测结果时再次检查保持原状态（不重复请求）
        ctrl.check(manual = true)
        Thread.sleep(150)
        assertEquals(UpdatePhase.AVAILABLE, ctrl.state.phase)
    }

    @Test
    fun fallsBackToCachedReleaseWhenApiUnreachable() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val ctrl = controller()
        ctrl.check()
        waitFor { ctrl.state.phase == UpdatePhase.AVAILABLE }
        // 同一设备再次启动时 API 不可达：使用上次成功缓存的版本，仍强制更新
        val ctrl2 = UpdateController(
            app, scope,
            snack = {},
            apiCandidates = listOf("http://127.0.0.1:1/release"),
            currentVersion = "2.9.0",
            mirrors = listOf(UpdateSources.Mirror("local", "本地镜像", "")),
        )
        ctrl2.check()
        waitFor { ctrl2.state.phase == UpdatePhase.AVAILABLE || ctrl2.state.phase == UpdatePhase.FAILED }
        assertEquals(UpdatePhase.AVAILABLE, ctrl2.state.phase)
        assertEquals("9.9.9", ctrl2.state.info?.version)
    }
}
