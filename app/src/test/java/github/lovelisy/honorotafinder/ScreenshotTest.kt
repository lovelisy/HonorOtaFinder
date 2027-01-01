package github.lovelisy.honorotafinder

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import github.lovelisy.honorotafinder.data.AppStore
import github.lovelisy.honorotafinder.data.DlFile
import github.lovelisy.honorotafinder.data.DlStatus
import github.lovelisy.honorotafinder.data.DlTask
import github.lovelisy.honorotafinder.data.ExDone
import github.lovelisy.honorotafinder.data.ExPart
import github.lovelisy.honorotafinder.data.ExPhase
import github.lovelisy.honorotafinder.data.ExState
import github.lovelisy.honorotafinder.data.MainTab
import github.lovelisy.honorotafinder.data.MirrorProbe
import github.lovelisy.honorotafinder.data.ProbeState
import github.lovelisy.honorotafinder.data.UpdateInfo
import github.lovelisy.honorotafinder.data.UpdatePhase
import github.lovelisy.honorotafinder.data.UpdateState
import github.lovelisy.honorotafinder.ui.App
import github.lovelisy.honorotafinder.ui.AppTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 用 Robolectric 原生图形渲染真实 Compose 界面并导出 PNG，用于视觉巡检。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h915dp-xxhdpi")
class ScreenshotTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var store: AppStore

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        store = AppStore(app)
        store.preloadForTest(UiTest.pkgs())
    }

    private fun show(dark: Boolean = false, accent: String = "blue") {
        rule.setContent {
            AppTheme(accent, dark) {
                App(store, onOpenUrl = {}, onShare = {})
            }
        }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun home_light() {
        show()
        shot("01-home-light")
    }

    @Test
    fun home_dark() {
        show(dark = true)
        shot("02-home-dark")
    }

    @Test
    fun filters_row() {
        store.chooseInsOpen(false)
        show()
        shot("19-filters-row")
    }

    @Test
    fun group_expanded() {
        show()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        rule.onNodeWithText("11.0.0.127").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("#983710"))
        rule.waitForIdle()
        shot("03-group-expanded")
    }

    @Test
    fun search_group_collapsed() {
        store.chooseInsOpen(false)
        show()
        rule.onNodeWithTag("search").performTextInput("983710")
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        shot("34-search-collapsed")
    }

    @Test
    fun detail_sheet() {
        show()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        rule.onNodeWithText("11.0.0.127").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("#983710"))
        rule.waitForIdle()
        rule.onNodeWithText("#983710").performClick()
        rule.waitForIdle()
        shot("04-detail-sheet")
    }

    @Test
    fun download_ask() {
        show()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        rule.onNodeWithText("11.0.0.127").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("#983710"))
        rule.waitForIdle()
        rule.onNodeWithText("#983710").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("下载全量包").performClick()
        rule.waitForIdle()
        shot("20-download-ask")
    }

    @Test
    fun find_sheet() {
        show()
        rule.onNodeWithContentDescription("一键找包").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("findKernel").performTextClearance()
        rule.waitForIdle()
        shot("05-find-rules")
        rule.onNodeWithTag("findKernel").performTextInput("5.15.194-android13-8-00038-g853eb7b6b965-ab15936612")
        rule.onNodeWithTag("findModel").performTextInput("HEY4")
        rule.waitForIdle()
        shot("06-find-match")
    }

    @Test
    fun model_picker() {
        show()
        rule.onNodeWithContentDescription("一键找包").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("从列表选择机型").performClick()
        rule.waitForIdle()
        shot("17-model-picker")
    }

    @Test
    fun version_sheet() {
        show()
        rule.onNodeWithTag("verChip").performClick()
        rule.waitForIdle()
        shot("07-version-sheet")
    }

    @Test
    fun filter_sheet() {
        show()
        rule.onNodeWithContentDescription("筛选").performClick()
        rule.waitForIdle()
        shot("08-filter-sheet")
    }

    @Test
    fun announcement() {
        store.setAnnouncementForTest(AppStore.DEMO_ANN, open = true)
        show()
        shot("09-announcement")
    }

    /** 线上 v2.9.4 公告的真实排版（长正文 + 项目符号逐条显示） */
    @Test
    fun announcement_releaseBody() {
        store.setAnnouncementForTest(
            github.lovelisy.honorotafinder.data.Announcement(
                id = "release-2027-01-01-app-2.9.4",
                title = "v2.9.4 更新",
                date = "2027-01-01",
                tag = "更新",
                body = "HonorOtaFinder Android v2.9.4 已发布，旧版本将自动检测并强制更新：\n" +
                    "• 公告正文逐行排版：导语与条目分开显示，不再挤成一大段\n" +
                    "• 修复检测到新版本后静默测速期间底栏消失\n" +
                    "• 一键找包界面精简：去掉冗长说明与重复信息，标签不再显示分值\n" +
                    "APK 下载：GitHub Releases 下载页",
                html = "",
            ),
            open = true,
        )
        show()
        shot("32-announcement-release")
    }

    /** 检测到新版本后的静默测速期间：公告让位，但底栏必须仍然可见 */
    @Test
    fun update_probing_keepsDock() {
        store.setAnnouncementForTest(AppStore.DEMO_ANN, open = true)
        val info = UpdateInfo(
            tag = "v9.9.9", version = "9.9.9", notes = "",
            apkUrl = "https://github.com/lovelisy/HonorOtaFinder/releases/download/v9.9.9/a.apk",
            apkName = "a.apk", apkSize = 1_800_000,
        )
        store.updater.setStateForTest(
            UpdateState(
                phase = UpdatePhase.AVAILABLE,
                info = info,
                probes = listOf(
                    MirrorProbe("github", "GitHub 直连", "u", state = ProbeState.OK, speed = 524_288),
                    MirrorProbe("ghproxy", "gh-proxy 镜像", "u", state = ProbeState.TESTING),
                ),
                probesDone = false,
            ),
        )
        show()
        shot("33-probing-keeps-dock")
    }

    @Test
    fun phone_theme() {
        show(accent = github.lovelisy.honorotafinder.ui.ACCENT_PHONE)
        shot("11-home-phone-light")
    }

    @Test
    fun phone_theme_dark() {
        show(dark = true, accent = github.lovelisy.honorotafinder.ui.ACCENT_PHONE)
        shot("12-home-phone-dark")
    }

    @Test
    fun accent_sheet() {
        show(accent = github.lovelisy.honorotafinder.ui.ACCENT_PHONE)
        rule.onNodeWithContentDescription("更多操作").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("配色方案").performClick()
        rule.waitForIdle()
        shot("13-accent-sheet")
    }

    private val ZIP = "/storage/emulated/0/Download/HonorOtaFinder/11.0.0.127/11.0.0.127_boot-init_boot.zip"

    private fun demoParts() = listOf(
        ExPart("boot", 100_663_296, 24, "REPLACE_XZ×24", true, null, true),
        ExPart("init_boot", 8_388_608, 2, "REPLACE×2", true, null, true),
        ExPart("vendor_boot", 100_663_296, 20, "REPLACE_BZ×20", true, null, true),
        ExPart("dtbo", 33_554_432, 8, "REPLACE×8", true, null, true),
        ExPart("system", 3_221_225_472, 1680, "REPLACE_XZ×1680", true, null, true),
        ExPart("system_dlkm", 12_582_912, 1, "SOURCE_BSDIFF×1", false, "SOURCE_BSDIFF：增量（差分）操作，需要旧分区数据", true),
    )

    @Test
    fun download_tab() {
        store.dl.setTaskForTest(
            DlTask(
                vid = 983710, version = "11.0.0.127", fileName = "11.0.0.127_983710.zip",
                url = "https://otafsc.h2os.com/patch/ota.zip",
                file = File("/storage/emulated/0/Android/data/github.lovelisy.honorotafinder/files/Download/ota/11.0.0.127_983710.zip"),
                total = 6_858_000_000, done = 2_905_000_000, status = DlStatus.RUNNING,
                speed = 12_400_000, connections = 6, resumed = true,
            )
        )
        store.dl.setFilesForTest(
            listOf(
                DlFile(
                    File("/storage/emulated/0/Android/data/github.lovelisy.honorotafinder/files/Download/ota/10.0.0.150_940120.zip"),
                    "10.0.0.150_940120.zip", 5_603_112_960L, 1_789_000_000_000L, "10.0.0.150",
                ),
            )
        )
        store.tab = MainTab.DOWNLOAD
        show()
        shot("14-download-tab")
    }

    @Test
    fun download_partition_record() {
        store.dl.setFilesForTest(
            listOf(
                DlFile(
                    File("/storage/emulated/0/Download/HonorOtaFinder/11.0.0.127/11.0.0.127_xbl-boot.zip"),
                    "11.0.0.127_xbl-boot.zip", 24_955_648L, 1_789_000_000_000L, "11.0.0.127", partition = true,
                ),
                DlFile(
                    File("/storage/emulated/0/Download/HonorOtaFinder/10.0.0.150/10.0.0.150_940120.zip"),
                    "10.0.0.150_940120.zip", 5_603_112_960L, 1_789_000_000_000L, "10.0.0.150",
                ),
            )
        )
        store.tab = MainTab.DOWNLOAD
        show()
        shot("27-partition-record")
    }

    @Test
    fun download_long_name_segments() {
        store.dl.setFilesForTest(
            listOf(
                DlFile(
                    File("/storage/emulated/0/Download/HonorOtaFinder/11.0.0.127/WKL-LGRP1-ENT-6.18.21-android17_xbl-boot.zip"),
                    "WKL-LGRP1-ENT-6.18.21-android17_xbl-boot.zip",
                    629_145L, 1_789_000_000_000L, "11.0.0.127", partition = true,
                ),
                DlFile(
                    File("/storage/emulated/0/Download/HonorOtaFinder/11.0.0.127/WKL-LGRP1-ENT-6.18.21-android17_11.0.0.127_983710.zip"),
                    "WKL-LGRP1-ENT-6.18.21-android17_11.0.0.127_983710.zip",
                    6_196_231_994L, 1_789_000_000_000L, "11.0.0.127",
                ),
            )
        )
        store.tab = MainTab.DOWNLOAD
        show()
        shot("31-download-name-segments")
    }

    @Test
    fun parse_screen() {
        store.ex.setStateForTest(
            ExState(
                phase = ExPhase.READY,
                fileName = "11.0.0.127_983710.zip",
                fileSize = 6_196_231_994,
                androidVersion = "15",
                securityPatch = "2025-08-01",
                fingerprint = "HONOR/BVL-AN00/BVL-AN00:15/HONORBVL-AN00/2025.08.01:user/release-keys",
                blockSize = 4096,
                payloadVersion = 2,
                manifestSize = 292_636,
                partitions = demoParts(),
                selected = emptySet(),
                outDir = "/storage/emulated/0/Download/HonorOtaFinder/11.0.0.127",
                publicOut = false,
            )
        )
        store.ex.sheetOpen = true
        store.tab = MainTab.DOWNLOAD
        show()
        shot("15-parse-screen")
    }

    @Test
    fun parse_done() {
        store.ex.setStateForTest(
            ExState(
                phase = ExPhase.DONE,
                fileName = "11.0.0.127_983710.zip",
                fileSize = 6_196_231_994,
                androidVersion = "15",
                securityPatch = "2025-08-01",
                fingerprint = "HONOR/BVL-AN00/BVL-AN00:15/HONORBVL-AN00/2025.08.01:user/release-keys",
                blockSize = 4096,
                payloadVersion = 2,
                manifestSize = 292_636,
                partitions = demoParts(),
                selected = setOf("boot", "init_boot"),
                outDir = "/storage/emulated/0/Download/HonorOtaFinder/11.0.0.127",
                publicOut = true,
                overall = 1f,
                bytesDone = 109_051_904,
                bytesTotal = 109_051_904,
                results = listOf(
                    ExDone("boot", 100_663_296, true, ZIP),
                    ExDone("init_boot", 8_388_608, true, ZIP),
                ),
                zipPath = ZIP,
            )
        )
        store.ex.sheetOpen = true
        store.tab = MainTab.DOWNLOAD
        show()
        shot("16-parse-done")
    }

    @Test
    fun download_done_tab() {
        store.dl.setTaskForTest(
            DlTask(
                vid = 983710, version = "11.0.0.127", fileName = "11.0.0.127_983710.zip",
                url = "https://otafsc.h2os.com/patch/ota.zip",
                file = File("/storage/emulated/0/Android/data/github.lovelisy.honorotafinder/files/Download/ota/11.0.0.127_983710.zip"),
                total = 6_196_231_994, done = 6_196_231_994, status = DlStatus.DONE, connections = 6, resumed = false,
            )
        )
        store.tab = MainTab.DOWNLOAD
        show()
        shot("18-download-done")
    }

    @Test
    fun download_paused() {
        store.dl.setThreads(32)
        store.dl.setTaskForTest(
            DlTask(
                vid = 953892, version = "11.0.0.501", fileName = "11.0.0.501_953892.zip",
                url = "https://otafsc.h2os.com/patch/ota.zip",
                file = File("/storage/emulated/0/Android/data/github.lovelisy.honorotafinder/files/Download/ota/11.0.0.501_953892.zip"),
                total = 10_037_000_000, done = 4_810_000_000, status = DlStatus.PAUSED,
                connections = 0, resumed = true,
            )
        )
        store.tab = MainTab.DOWNLOAD
        show()
        shot("21-download-paused")
        store.dl.setThreads(8)
    }



    @Test
    fun detail_sheet_full_link() {
        show()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        rule.onNodeWithText("11.0.0.127").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("#983710"))
        rule.waitForIdle()
        rule.onNodeWithText("#983710").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("下载命令").performScrollTo()
        rule.waitForIdle()
        shot("24-detail-full-link")
    }

    @Test
    fun settings_sheet() {
        store.tab = MainTab.DOWNLOAD
        show()
        shot("25-download-page")
        rule.onNodeWithTag("dlSettings").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        shot("26-download-settings")
    }

    @Test
    fun more_sheet() {
        show()
        rule.onNodeWithContentDescription("更多操作").performClick()
        rule.waitForIdle()
        shot("10-more-sheet")
    }

    private fun demoUpdateInfo() = UpdateInfo(
        tag = "v2.9.0",
        version = "2.9.0",
        notes = "## 更新内容\n- 固件提取 ZIP 改名：以「机型-内核版本」开头\n- 新增强制更新：从 GitHub 检测新版本，不可取消\n- 更新包下载自动测试各下载源速度，选择最快的镜像加速\n- 新增更多菜单「检查更新」入口\n\n## 校验\n- 安装包下载完成后自动校验 SHA-256",
        apkUrl = "https://github.com/lovelisy/HonorOtaFinder/releases/download/v2.9.0/HonorOtaFinder-2.9.0.apk",
        apkName = "HonorOtaFinder-2.9.0.apk",
        apkSize = 1_900_000L,
    )

    @Test
    fun update_dialog() {
        store.updater.setStateForTest(
            UpdateState(
                phase = UpdatePhase.AVAILABLE,
                info = demoUpdateInfo(),
                probes = listOf(
                    MirrorProbe("github", "GitHub 直连", "https://github.com/x.apk", speed = 512 * 1024L, state = ProbeState.OK),
                    MirrorProbe("ghproxy", "gh-proxy 镜像", "https://gh-proxy.com/x", speed = 3_200_000L, state = ProbeState.OK),
                    MirrorProbe("xuc", "xuc 镜像（Xget）", "https://xget.xi-xu.me/gh/x", speed = 2_600_000L, state = ProbeState.OK),
                    MirrorProbe("ghfast", "ghfast 镜像", "https://ghfast.top/x", speed = 1_800_000L, state = ProbeState.OK),
                    MirrorProbe("ghproxy-net", "ghproxy.net 镜像", "https://ghproxy.net/x", state = ProbeState.FAILED, error = "超时"),
                    MirrorProbe("moeyy", "moeyy 镜像", "https://github.moeyy.xyz/x", state = ProbeState.FAILED, error = "超时"),
                ),
                probesDone = true,
            )
        )
        show()
        shot("28-update-dialog")
    }

    @Test
    fun update_downloading() {
        store.updater.setStateForTest(
            UpdateState(
                phase = UpdatePhase.DOWNLOADING,
                info = demoUpdateInfo(),
                probes = listOf(
                    MirrorProbe("github", "GitHub 直连", "https://github.com/x.apk", speed = 512 * 1024L, state = ProbeState.OK),
                    MirrorProbe("ghproxy", "gh-proxy 镜像", "https://gh-proxy.com/x", speed = 3_200_000L, state = ProbeState.OK),
                    MirrorProbe("xuc", "xuc 镜像（Xget）", "https://xget.xi-xu.me/gh/x", speed = 2_400_000L, state = ProbeState.OK),
                    MirrorProbe("ghfast", "ghfast 镜像", "https://ghfast.top/x", speed = 1_800_000L, state = ProbeState.OK),
                    MirrorProbe("ghproxy-net", "ghproxy.net 镜像", "https://ghproxy.net/x", state = ProbeState.FAILED, error = "超时"),
                    MirrorProbe("moeyy", "moeyy 镜像", "https://github.moeyy.xyz/x", state = ProbeState.FAILED, error = "超时"),
                ),
                chosenId = "ghproxy",
                done = 962_000L,
                total = 1_900_000L,
                progress = 0.5f,
                speed = 3_200_000L,
            )
        )
        show()
        shot("29-update-downloading")
    }

    @Test
    fun mirror_sheet() {
        show()
        rule.onNodeWithContentDescription("更多操作").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("GitHub 镜像").performClick()
        rule.waitForIdle()
        shot("30-mirror-sheet")
    }
}
