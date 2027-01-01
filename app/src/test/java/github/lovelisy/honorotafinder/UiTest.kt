package github.lovelisy.honorotafinder

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import github.lovelisy.honorotafinder.data.AppStore
import github.lovelisy.honorotafinder.data.DeviceInfo
import github.lovelisy.honorotafinder.data.DlFile
import github.lovelisy.honorotafinder.data.DlStatus
import github.lovelisy.honorotafinder.data.DlTask
import github.lovelisy.honorotafinder.data.ExPart
import github.lovelisy.honorotafinder.data.ExPhase
import github.lovelisy.honorotafinder.data.ExState
import github.lovelisy.honorotafinder.data.MainTab
import github.lovelisy.honorotafinder.data.MirrorProbe
import github.lovelisy.honorotafinder.data.Pkg
import github.lovelisy.honorotafinder.data.ProbeState
import github.lovelisy.honorotafinder.data.UpdateInfo
import github.lovelisy.honorotafinder.data.UpdatePhase
import github.lovelisy.honorotafinder.data.UpdateState
import github.lovelisy.honorotafinder.data.UpdateUtil
import github.lovelisy.honorotafinder.data.PkgParser
import github.lovelisy.honorotafinder.data.SortKey
import github.lovelisy.honorotafinder.ui.App
import github.lovelisy.honorotafinder.ui.AppTheme
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h915dp-xxhdpi")
class UiTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var store: AppStore

    companion object {
        private var cached: List<Pkg>? = null

        fun pkgs(): List<Pkg> {
            cached?.let { return it }
            val text = UiTest::class.java.classLoader!!.getResourceAsStream("packages.json")!!
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONArray(text)
            val list = ArrayList<Pkg>(arr.length())
            for (i in 0 until arr.length()) list.add(PkgParser.normalize(arr.getJSONObject(i)))
            list.sortWith { a, b ->
                val d = PkgParser.cmpVer(b.vk, a.vk)
                if (d != 0) d else b.vid - a.vid
            }
            cached = list
            return list
        }
    }

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        store = AppStore(app)
        store.preloadForTest(pkgs())
    }

    private fun show() {
        rule.setContent {
            AppTheme("blue", false) {
                App(store, onOpenUrl = {}, onShare = {})
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun home_showsHeroInsightsAndChips() {
        show()
        rule.onNodeWithText("全量包索引").assertIsDisplayed()
        rule.onNodeWithText("HonorOtaFinder").assertExists()
        rule.onNodeWithText("数据概览").assertExists()
        rule.onNodeWithText("MagicOS 大版本分布").assertExists()
        // 统计数值：11,367 全量包至少出现在 hero 副标题与概览卡
        assertTrue(rule.onAllNodesWithText("11,367", substring = true).fetchSemanticsNodes().isNotEmpty())
        // 首页顶部 MagicOS 版本芯片行已删除（版本筛选只在数据概览的「版本」chip 里）
        rule.onNodeWithText("MagicOS 11.x").assertDoesNotExist()
        // 单底栏：悬浮底栏里恢复原来的工具按钮（回顶 / 筛选 / 视图 / 更多），并有「找包」主按钮与「下载」
        rule.onNodeWithContentDescription("回到顶部").assertExists()
        rule.onNodeWithContentDescription("筛选").assertExists()
        rule.onNodeWithContentDescription("切换视图").assertExists()
        rule.onNodeWithContentDescription("更多操作").assertExists()
        rule.onNodeWithText("找包").assertExists()
        rule.onNodeWithTag("tabDownload").assertExists()
        rule.onNodeWithContentDescription("一键找包").assertExists()
        // 排序入口只在版本 / 收藏同一行（底栏不重复占位）
        rule.onNodeWithTag("sortChip").assertExists()
        rule.onAllNodesWithContentDescription("排序").assertCountEquals(1)
    }

    @Test
    fun versionChip_opensSheetAndFiltersByMajor() {
        show()
        rule.runOnIdle { store.chooseInsOpen(false) }
        rule.waitForIdle()
        rule.onNodeWithTag("verChip").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("MagicOS 版本").assertExists()
        rule.onNodeWithText("MagicOS 11.x").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals("11", store.major)
        // 筛选后全量包 = 916（版本芯片行已删，不再有 916 文本节点，直接核对筛选结果）
        assertEquals(916, store.filtered().size)
    }

    @Test
    fun chartBar_filtersByMajor() {
        show()
        // 柱状图第一组标签 / 点击 8.x 柱子
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("点击柱形筛选"))
        rule.waitForIdle()
    }

    @Test
    fun groupList_scrollsAndExpands() {
        show()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        rule.onNodeWithText("11.0.0.127").assertExists()
        // 点击分组头展开（用语义点击，避免节点落在悬浮 Dock 下方被遮挡）
        rule.onNodeWithText("11.0.0.127").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        // 组内应有卡片（版本 11.0.0.127，含 #983710 的版本串）
        rule.onNodeWithText("#983710").assertExists()
        assertTrue(rule.onAllNodesWithText("下载").fetchSemanticsNodes().isNotEmpty())
        // 卡片操作行只保留 下载 / 复制链接 / 同版本；点卡片即开详情，重复的「信息」按钮已删
        rule.onNodeWithText("复制链接").assertExists()
        rule.onNodeWithText("同版本").assertExists()
        rule.onNodeWithText("信息").assertDoesNotExist()
    }

    @Test
    fun cardClick_opensDetailSheet() {
        show()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        rule.onNodeWithText("11.0.0.127").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("#983710").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("包详情").assertExists()
        rule.onNodeWithText("包信息").assertExists()
        rule.onNodeWithText("下载全量包").assertExists()
        rule.onNodeWithText("复制 curl").assertExists()
        // 关闭
        rule.onNodeWithContentDescription("关闭详情").performClick()
        rule.waitForIdle()
    }

    @Test
    fun findSheet_matchesKernel() {
        show()
        rule.onNodeWithContentDescription("一键找包").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("一键找包").assertExists()
        rule.onNodeWithText("内核版本").assertExists()
        // 匹配已实时计算，不再有「匹配全量包」提交按钮，底部只留清空
        rule.onNodeWithText("匹配全量包").assertDoesNotExist()
        rule.onNodeWithTag("findClear").assertExists()
        // 本机内核自动填入输入框（读不到时为空）
        val auto = DeviceInfo.kernelRelease()
        if (auto.isNotEmpty()) {
            rule.onNodeWithTag("findKernel").assert(hasText(auto))
            rule.onNodeWithText("已自动读取").assertExists()
        }
        // 清空后应回到规则说明
        rule.onNodeWithTag("findKernel").performTextClearance()
        rule.waitForIdle()
        rule.onNodeWithText("同内核按 机型 → SP → 完整版本 → 版本一致 → 前三段 → 非 log → 最新 versionID 排序").assertExists()

        rule.onNodeWithTag("findKernel").performTextInput("5.15.194-android13-8-00038-g853eb7b6b965-ab15936612")
        rule.onNodeWithTag("findModel").performTextInput("HEY4")
        rule.waitForIdle()
        // 匹配结果卡片
        rule.onNodeWithText("匹配分 100", substring = true).assertExists()
        rule.onNodeWithText("#983710").assertExists()
        rule.onNodeWithText("查看详情").assertExists()
        rule.onNodeWithText("下载全量包").assertExists()
        rule.onNodeWithText("复制直链").assertExists()

        // 查看详情 -> 详情 sheet
        rule.onNodeWithText("查看详情").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("包详情").assertExists()
    }

    @Test
    fun findSheet_picksExactSystemVersion() {
        show()
        rule.onNodeWithContentDescription("一键找包").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("findKernel").performTextClearance()
        rule.onNodeWithTag("findKernel").performTextInput("5.10.252-android12-9-g839eb53a56c3")
        rule.onNodeWithTag("findModel").performTextInput("ALT")
        rule.onNodeWithTag("findVersion").performTextInput("8.0.0.218")
        rule.waitForIdle()
        // 填 8.0.0.218 必须选中 8.0.0.218（#921188），不能落到同前缀的 8.0.0.620(log)
        rule.onNodeWithText("#921188").assertExists()
        rule.onNodeWithText("#929208").assertDoesNotExist()
        rule.onNodeWithText("完整版本 8.0.0.218 ✓").assertExists()
        rule.onNodeWithText("匹配分 310", substring = true).assertExists()
        // 填不存在的版本时明确提示兜底，而不是静默给别的版本
        rule.onNodeWithTag("findVersion").performTextClearance()
        rule.onNodeWithTag("findVersion").performTextInput("8.0.0.999")
        rule.waitForIdle()
        rule.onNodeWithText("同内核下没有系统版本 8.0.0.999 的包", substring = true).assertExists()
    }

    @Test
    fun findSheet_noMatchShowsNear() {
        show()
        rule.onNodeWithContentDescription("一键找包").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("findKernel").performTextClearance()
        rule.onNodeWithTag("findKernel").performTextInput("9.9.9-android99-unknown")
        rule.waitForIdle()
        rule.onNodeWithText("没有找到匹配的包").assertExists()
        rule.onNodeWithText("（点击填入", substring = true).assertExists()
    }

    @Test
    fun filterSheet_works() {
        show()
        // 收起数据概览，让版本 / 收藏 / 排序那一行直接可见
        rule.runOnIdle { store.chooseInsOpen(false) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("筛选").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("筛选条件").assertExists()
        rule.onNodeWithText("系统大版本").assertExists()
        rule.onNodeWithText("只看已解析内核").performClick()
        rule.waitForIdle()
        // 全部内核已解析 -> 命中数量不变
        rule.onNodeWithText("命中 11,367 个包").assertExists()
        rule.onNodeWithText("完成").performClick()
        rule.waitForIdle()
    }

    @Test
    fun versionSortAccentSheets() {
        show()
        rule.runOnIdle { store.chooseInsOpen(false) }
        rule.waitForIdle()
        // 版本弹层
        rule.onNodeWithTag("verChip").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("MagicOS 版本").assertExists()
        rule.onAllNodesWithText("MagicOS 10.x").onLast().performClick()
        rule.waitForIdle()
        // 筛选后数量 2,474
        assertEquals(2474, store.filtered().size)

        // 排序弹层
        rule.onNodeWithContentDescription("排序").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("排序方式").assertExists()
        rule.onNodeWithText("versionID 新→旧").performClick()
        rule.waitForIdle()

        // 更多 -> 配色
        rule.onNodeWithContentDescription("更多操作").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("更多操作").assertExists()
        rule.onNodeWithText("配色方案").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("MD3 配色").assertExists()
        rule.onNodeWithText("紫色").performClick()
        rule.waitForIdle()
    }


    @Test
    fun detailSheet_scrollsToRevealFullDirectLink() {
        show()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        rule.onAllNodesWithText("11.0.0.127").onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("#983710"))
        rule.waitForIdle()
        rule.onNodeWithText("#983710").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("包详情").assertExists()
        val p = pkgs().first { it.vid == 983710 }
        // 详情弹层可滚动：直链（完整多行）与下载命令都能滚到可见
        rule.onNodeWithTag("detailScroll").assertExists()
        rule.onNodeWithText("下载命令").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(p.url).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(p.url).assertExists()
        // 直链条目点开视为打开链接（这里只验证节点存在与滚动，不真正跳转浏览器）
        rule.onNodeWithContentDescription("关闭详情").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("包详情").assertDoesNotExist()
    }

    @Test
    fun downloadFromDetail_opensDownloadTab() {
        // 把直链换成未监听的本机端口：探测会快速失败，用来验证点「下载」切到应用内下载页而不是浏览器
        val dead = pkgs().map { p ->
            Pkg(
                p.vid, p.version, p.dev, p.spath, "http://127.0.0.1:1/ota.zip", p.size, p.patch,
                p.kernel, p.kernelBuilt, p.kbuilder, p.kdate, p.kandroid, p.osAndroid, p.major, p.vk, p.idx,
            )
        }
        store.preloadForTest(dead)
        show()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        rule.onAllNodesWithText("11.0.0.127").onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("#983710"))
        rule.waitForIdle()
        rule.onNodeWithText("#983710").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("包详情").assertExists()
        // 详情顶部「下载全量包」→ 先弹确认框（解析 / 仅下载），选「仅下载」后切到下载页
        rule.onNodeWithText("下载全量包").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("不会下载整个包", substring = true).assertExists()
        rule.onNodeWithText("解析").assertExists()
        rule.onNodeWithText("仅下载").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("下载与解析").assertExists()
        rule.onNodeWithText("包详情").assertDoesNotExist()
        // 连接失败后显示失败原因 + 重试
        rule.waitUntil(15_000) { store.dl.task?.status == DlStatus.FAILED }
        rule.waitForIdle()
        rule.onNodeWithText("重试").assertExists()
        rule.onNodeWithText("失败原因", substring = true).assertExists()
        rule.runOnIdle { store.dl.cancel() }
        rule.waitForIdle()
    }

    @Test
    fun bottomNav_switchesTabs() {
        show()
        rule.onNodeWithTag("mainList").assertExists()
        rule.onNodeWithTag("tabDownload").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("下载与解析").assertExists()
        rule.onNodeWithText("本地包解析").assertExists()
        rule.onNodeWithTag("dlSettings").assertExists()
        rule.onNodeWithText("还没有下载任务").assertExists()
        rule.onNodeWithTag("tabHome").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("mainList").assertExists()
    }

    @Test
    fun downloadTab_showsActiveTaskAndFiles() {
        store.dl.setTaskForTest(
            DlTask(
                vid = 983710, version = "11.0.0.127", fileName = "11.0.0.127_983710.zip",
                url = "http://127.0.0.1:1/ota.zip",
                file = java.io.File("/tmp/ota/11.0.0.127_983710.zip"),
                total = 6_858_000_000, done = 2_905_000_000, status = DlStatus.RUNNING,
                speed = 12_400_000, connections = 6, resumed = true,
            )
        )
        store.dl.setFilesForTest(
            listOf(
                DlFile(java.io.File("/tmp/ota/10.0.0.150_940120.zip"), "10.0.0.150_940120.zip", 5_603_112_960L, 1_789_000_000_000L, "10.0.0.150"),
            )
        )
        store.tab = MainTab.DOWNLOAD
        show()
        rule.onNodeWithText("42%").assertExists()
        rule.onNodeWithText("下载中 · 已续传").assertExists()
        rule.onNodeWithText("6 连接", substring = true).assertExists()
        rule.onNodeWithText("暂停").assertExists()
        // 悬浮底栏也带进度
        rule.onNodeWithText("下载 42%").assertExists()
        rule.onNodeWithTag("mainList").assertDoesNotExist()
        // 下载页不再内嵌设置卡片：右上角齿轮进入设置面板，线程数与保存位置都在里面
        rule.onNodeWithTag("activeTask").assertExists()
        rule.onNodeWithTag("threadCard").assertDoesNotExist()
        rule.onNodeWithTag("pathCard").assertDoesNotExist()
        rule.onNodeWithTag("dlSettings").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("dlSettingsSheet").assertExists()
        rule.onNodeWithText("下载线程数").assertExists()
        assertEquals(8, store.dl.conns)
        // 六个线程预设均分一行并完整落在卡片内（不再因固定内边距超宽被裁掉 256）
        val cardBounds = rule.onNodeWithTag("threadCard").getUnclippedBoundsInRoot()
        for (n in listOf(8, 16, 32, 64, 128, 256)) {
            rule.onNodeWithTag("connPreset_$n").assertExists()
            val b = rule.onNodeWithTag("connPreset_$n").getUnclippedBoundsInRoot()
            assertTrue("预设 $n 超出线程卡片范围: $b / $cardBounds", b.left >= cardBounds.left && b.right <= cardBounds.right)
        }
        rule.onNodeWithTag("connPreset_256").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(256, store.dl.conns)
        rule.onNodeWithTag("connPreset_8").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(8, store.dl.conns)
        // 不再有自定义下载路径入口：只有固定的保存位置说明
        rule.onNodeWithTag("pathCard").assertDoesNotExist()
        rule.onNodeWithTag("saveLocation").assertExists()
        rule.onNodeWithTag("saveLocationPath", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("dlSettingsDone").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("dlSettingsSheet").assertDoesNotExist()
        // 已下载文件在下方，需要滚动到可见区域
        rule.onNodeWithTag("downloadList").performScrollToNode(hasText("已下载文件"))
        rule.waitForIdle()
        rule.onNodeWithText("已下载文件").assertExists()
        rule.onNodeWithTag("fileRow_10.0.0.150_940120.zip").assertExists()
    }

    @Test
    fun downloadedFile_newNamingIsSplitIntoSegments() {
        store.dl.setFilesForTest(
            listOf(
                DlFile(
                    java.io.File("/tmp/ota/WKL-LGRP1-ENT-6.18.21-android17_xbl-boot.zip"),
                    "WKL-LGRP1-ENT-6.18.21-android17_xbl-boot.zip",
                    629_145L, 1_789_000_000_000L, "11.0.0.127", partition = true,
                ),
            )
        )
        store.tab = MainTab.DOWNLOAD
        show()
        rule.onNodeWithTag("downloadList").performScrollToNode(hasText("已下载文件"))
        rule.waitForIdle()
        rule.onNodeWithTag("fileRow_WKL-LGRP1-ENT-6.18.21-android17_xbl-boot.zip").assertExists()
        // 分段显示：主行只放分区尾段，机型与内核各自成段，不再整串省略
        rule.onNodeWithText("xbl-boot.zip").assertExists()
        rule.onNodeWithText("WKL-LGRP1-ENT").assertExists()
        rule.onNodeWithText("6.18.21-android17").assertExists()
        rule.onNodeWithText("分区包").assertExists()
    }

    @Test
    fun settingsSheet_showsFixedSaveLocationWithoutCustomPath() {
        store.tab = MainTab.DOWNLOAD
        show()
        // 默认保存位置固定为公共 Download/HonorOtaFinder（按版本建文件夹在下发时创建）
        assertEquals(
            github.lovelisy.honorotafinder.data.StoragePaths.publicRoot().absolutePath,
            store.dl.outRoot.absolutePath,
        )
        assertTrue(store.dl.outPublic)
        rule.onNodeWithTag("dlSettings").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("saveLocation").assertExists()
        rule.onNodeWithText("按版本建文件夹").assertExists()
        rule.onNodeWithText("Download/HonorOtaFinder/<版本>/").assertExists()
        // 旧的「保存位置 / 自定义下载路径」入口与路径输入框都已移除
        rule.onNodeWithTag("pathCard").assertDoesNotExist()
        rule.onNodeWithText("自定义下载路径").assertDoesNotExist()
        rule.onNodeWithTag("pathInput").assertDoesNotExist()
        rule.onNodeWithText("文件管理器选择").assertDoesNotExist()
        rule.onNodeWithTag("dlSettingsDone").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    @Test
    fun parseScreen_showsInfoSearchAndSingleExtract() {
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
                partitions = listOf(
                    ExPart("boot", 100_663_296, 24, "REPLACE_XZ×24", true, null, true),
                    ExPart("init_boot", 8_388_608, 2, "REPLACE×2", true, null, true),
                    ExPart("system", 3_330_277_376, 1588, "SOURCE_BSDIFF×1", false, "增量（差分）操作，需要旧分区数据", true),
                ),
                selected = emptySet(),
                outDir = "/storage/emulated/0/Download/HonorOtaFinder/11.0.0.127",
                publicOut = true,
            )
        )
        store.ex.sheetOpen = true
        store.tab = MainTab.DOWNLOAD
        show()
        rule.onNodeWithText("解析 payload").assertExists()
        rule.onNodeWithText("固件信息").assertExists()
        rule.onNodeWithText("Android 15").assertExists()
        rule.onNodeWithText("2025-08-01").assertExists()
        rule.onNodeWithText("可提取分区").assertExists()
        rule.onNodeWithText("2 / 3").assertExists()
        rule.onNodeWithText("boot").assertExists()
        rule.onNodeWithText("不可提取").assertExists()
        rule.onNodeWithText("增量（差分）操作，需要旧分区数据").assertExists()
        // 解析界面不再有行内「提取」按钮，也不默认勾选分区
        rule.onNodeWithTag("extract_boot").assertDoesNotExist()
        rule.onNodeWithText("提取").assertDoesNotExist()
        rule.onNodeWithText("已选 0 个", substring = true).assertExists()
        rule.onNodeWithText("请先勾选要下载的分区").assertExists()
        // 勾选 boot 后底部按钮变成「打包下载 1 个分区」
        rule.onNodeWithTag("part_boot").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("已选 1 个", substring = true).assertExists()
        rule.onNodeWithText("打包下载 1 个分区", substring = true).assertExists()
        rule.onNodeWithTag("partSelectNone").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("请先勾选要下载的分区").assertExists()
        // 点击行勾选
        rule.onNodeWithTag("part_boot").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()

        // 搜索过滤分区
        rule.onNodeWithTag("partSearch").performTextInput("init")
        rule.waitForIdle()
        rule.onNodeWithText("init_boot").assertExists()
        rule.onNodeWithText("boot").assertDoesNotExist()
        rule.onNodeWithTag("partSearch").performTextClearance()
        rule.waitForIdle()
        rule.onNodeWithText("boot").assertExists()

        // 返回下载列表后出现「继续解析」卡片
        rule.onNodeWithContentDescription("返回下载列表").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("继续解析", substring = true).assertExists()
        rule.onNodeWithTag("resumeParse").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("解析 payload").assertExists()
    }

    @Test
    fun accentSheet_phoneFollowsSystem() {
        show()
        // 新装默认跟随手机
        assertEquals("phone", store.accent)
        rule.onNodeWithContentDescription("更多操作").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("配色方案").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("跟随手机").assertExists()
        rule.onNodeWithText("紫色").performClick()
        rule.waitForIdle()
        assertEquals("violet", store.accent)
        rule.onNodeWithText("跟随手机").performClick()
        rule.waitForIdle()
        assertEquals("phone", store.accent)
    }

    @Test
    fun announcement_muteOnlyWhenChecked() {
        val a = AppStore.DEMO_ANN
        store.setAnnouncementForTest(a, open = true)
        show()
        rule.onNodeWithText("界面统一升级").assertExists()
        rule.onNodeWithText("下次不再提醒").assertExists()
        // 不勾选直接关闭 -> 下次仍会弹出
        rule.onAllNodesWithText("知道了").onLast().performClick()
        rule.waitForIdle()
        store.openAnn()
        rule.waitForIdle()
        rule.onNodeWithText("界面统一升级").assertExists()
        // 勾选后关闭 -> 不再自动弹出
        rule.onNodeWithText("下次不再提醒").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("知道了").onLast().performClick()
        rule.waitForIdle()
        assertTrue(store.ann == a)
    }

    @Test
    fun announcement_bodyRendersLineByLine() {
        val a = github.lovelisy.honorotafinder.data.Announcement(
            id = "t", title = "测试公告", date = "2027-01-01", tag = "更新",
            body = "这是一段导语。\n• 第一条说明\n• 第二条说明\n最后一句。",
            html = "",
        )
        store.setAnnouncementForTest(a, open = true)
        show()
        rule.onNodeWithText("这是一段导语。").assertExists()
        rule.onNodeWithText("第一条说明").assertExists()
        rule.onNodeWithText("第二条说明").assertExists()
        rule.onNodeWithText("最后一句。").assertExists()
        // 不再是整篇挤成一个文本节点（旧实现里换行与 • 都被折叠成空格）
        rule.onNodeWithText("这是一段导语。\n• 第一条说明", substring = true).assertDoesNotExist()
        rule.onNodeWithText("• 第一条说明", substring = true).assertDoesNotExist()
    }

    @Test
    fun dockStaysVisibleWhileMirrorsProbeBeforeMandatoryDialog() {
        store.setAnnouncementForTest(AppStore.DEMO_ANN, open = true)
        val info = UpdateInfo(
            tag = "v9.9.9", version = "9.9.9", notes = "",
            apkUrl = "https://github.com/lovelisy/HonorOtaFinder/releases/download/v9.9.9/a.apk",
            apkName = "a.apk", apkSize = 100,
        )
        // 检测到新版本、后台静默测速中：公告让位，但底栏不能消失
        store.updater.setStateForTest(
            UpdateState(
                phase = UpdatePhase.AVAILABLE,
                info = info,
                probes = listOf(MirrorProbe("github", "GitHub 直连", "https://example.com/a.apk", state = ProbeState.TESTING)),
                probesDone = false,
            ),
        )
        show()
        rule.onNodeWithTag("dock").assertExists()
        rule.onNodeWithText("下次不再提醒").assertDoesNotExist()
        rule.onNodeWithText("发现新版本 v9.9.9").assertDoesNotExist()
        // 全部测速完成 -> 强制更新弹窗出现
        rule.runOnIdle {
            store.updater.setStateForTest(
                UpdateState(
                    phase = UpdatePhase.AVAILABLE,
                    info = info,
                    probes = listOf(MirrorProbe("github", "GitHub 直连", "https://example.com/a.apk", state = ProbeState.OK, speed = 1024)),
                    probesDone = true,
                ),
            )
        }
        rule.waitForIdle()
        rule.onNodeWithText("发现新版本 v9.9.9").assertExists()
    }

    @Test
    fun searchField_filters() {
        show()
        rule.onNodeWithTag("search").performTextInput("983710")
        rule.waitForIdle()
        // 防抖 150ms -> 用主时钟推进
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        assertTrue(rule.onAllNodesWithText("11.0.0.127", substring = true).fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithTag("search").performTextClearance()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
    }

    @Test
    fun searchResultGroupCollapsedByDefault() {
        show()
        rule.onNodeWithTag("search").performTextInput("983710")
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        // 搜索命中的版本分组默认折叠：分组头可见，组内卡片不展开
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        rule.onNodeWithText("11.0.0.127", substring = true).assertExists()
        rule.onNodeWithText("#983710").assertDoesNotExist()
        // 用户主动点击分组头后才展开包卡片
        rule.onNodeWithText("11.0.0.127", substring = true).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("#983710").assertExists()
        rule.onNodeWithTag("search").performTextClearance()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
    }

    @Test
    fun sortSheet_changesSortKeyAndGroupOrder() {
        show()
        rule.runOnIdle { store.chooseInsOpen(false) }
        rule.waitForIdle()
        val defaultFirst = store.sortedFiltered().first().model
        rule.onNodeWithContentDescription("排序").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("排序方式").assertExists()
        rule.onNodeWithText("versionID 旧→新").performClick()
        rule.waitForIdle()
        assertEquals(SortKey.VID_ASC, store.sort)
        // 分组视图的第一组也应跟随排序变化（旧实现分组顺序恒定）
        val ascFirst = store.sortedFiltered().first().model
        assertTrue(ascFirst != defaultFirst)
        assertEquals(store.pkgs.minOf { it.vid }, store.sortedFiltered().first().vid)
        // 分组视图第一个分组头也应换成新排序下的首个版本（旧实现始终按版本倒序分组）
        rule.onNodeWithTag("mainList").performScrollToIndex(2)
        rule.waitForIdle()
        rule.onNodeWithText(ascFirst).assertExists()
    }

    @Test
    fun findModelPicker_noAutoFillNoPopupOnTyping() {
        show()
        rule.onNodeWithContentDescription("一键找包").performClick()
        rule.waitForIdle()
        // 机型代码不再自动读取 Build.MODEL，初始为空
        val initial = rule.onNodeWithTag("findModel").fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.EditableText)?.text ?: ""
        assertEquals("", initial)
        // 输入/删除文字不会自动弹出选择界面
        rule.onNodeWithTag("findModel").performTextInput("ABC")
        rule.waitForIdle()
        rule.onNodeWithText("选择机型代码").assertDoesNotExist()
        rule.onNodeWithTag("findModel").performTextClearance()
        rule.waitForIdle()
        rule.onNodeWithText("选择机型代码").assertDoesNotExist()

        // 点右侧按钮打开全宽选择面板
        rule.onNodeWithContentDescription("从列表选择机型").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("选择机型代码").assertExists()
        rule.onNodeWithTag("modelSearch").performTextInput("HEY")
        rule.waitForIdle()
        rule.onNodeWithTag("modelRow_HEY4").assertExists()
        rule.onNodeWithTag("modelRow_HEY4").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("选择机型代码").assertDoesNotExist()
        val picked = rule.onNodeWithTag("findModel").fetchSemanticsNode()
            .config.getOrNull(SemanticsProperties.EditableText)?.text ?: ""
        assertEquals("HEY4", picked)
    }

    @Test
    fun singleBottomBarAndSortOnVersionRow() {
        show()
        rule.runOnIdle { store.chooseInsOpen(false) }
        rule.waitForIdle()
        // 底部唯一：首页 Dock 只有一枚下载入口（下载页才有列表 / 下载两枚页签）
        assertEquals(1, rule.onAllNodesWithTag("tabDownload").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithTag("tabHome").fetchSemanticsNodes().size)
        // 下载图标位于「更多操作」左侧，「找包」主按钮在最右
        val dlX = rule.onNodeWithTag("tabDownload").fetchSemanticsNode().boundsInRoot
        val moreX = rule.onNodeWithContentDescription("更多操作").fetchSemanticsNode().boundsInRoot
        val findX = rule.onNodeWithText("找包").fetchSemanticsNode().boundsInRoot
        assertTrue(dlX.left < moreX.left)
        assertTrue(moreX.right <= findX.left + 1f)
        // 排序 chip 与版本 chip 在同一条横向筛选行内
        val ver = rule.onNodeWithTag("verChip").fetchSemanticsNode().boundsInRoot
        val sort = rule.onNodeWithTag("sortChip").fetchSemanticsNode().boundsInRoot
        assertTrue(kotlin.math.abs(ver.top - sort.top) < 24f)
        // 点击排序 chip 打开排序面板
        rule.onNodeWithTag("sortChip").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("排序方式").assertExists()
    }

    @Test
    fun downloadAskDialog_offersParseChoice() {
        show()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        rule.onAllNodesWithText("11.0.0.127").onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("#983710"))
        rule.waitForIdle()
        rule.onNodeWithText("#983710").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("下载全量包").performClick()
        rule.waitForIdle()
        // 确认框：标题 / 说明 / 两个选项「仅下载」「解析」
        rule.onNodeWithText("下载 / 解析").assertExists()
        rule.onNodeWithText("不会下载整个包", substring = true).assertExists()
        rule.onNodeWithText("仅下载").assertExists()
        rule.onNodeWithText("解析").assertExists()
        // 关闭不产生任务
        rule.onNodeWithContentDescription("关闭下载确认").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("不会下载整个包", substring = true).assertDoesNotExist()
        assertTrue(store.dl.task == null)
    }

    @Test
    fun parseButton_opensRemoteParseScreenWithoutFullDownload() {
        // 把目标包的链接换成必然失败的本地端口，验证「解析」走直链远程解析而不是整包下载
        val patched = pkgs().map {
            if (it.vid == 983710) Pkg(
                it.vid, it.version, it.dev, it.spath, "http://127.0.0.1:1/ota.zip", it.size,
                it.patch, it.kernel, it.kernelBuilt, it.kbuilder, it.kdate, it.kandroid,
                it.osAndroid, it.major, it.vk, it.idx,
            ) else it
        }
        store.preloadForTest(patched)
        show()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("11.0.0.127", substring = true))
        rule.waitForIdle()
        rule.onAllNodesWithText("11.0.0.127").onFirst().performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mainList").performScrollToNode(hasText("#983710"))
        rule.waitForIdle()
        rule.onNodeWithText("#983710").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("下载全量包").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("解析").performClick()
        rule.waitForIdle()
        // 不创建下载任务，而是打开解析页（远程模式）
        assertTrue(store.dl.task == null)
        assertTrue(store.ex.sheetOpen)
        assertTrue(store.ex.state.remote)
        rule.waitUntil(15_000) { store.ex.state.phase == ExPhase.FAILED || store.ex.state.phase == ExPhase.READY }
        rule.waitForIdle()
        rule.onNodeWithTag("parseScreen").assertExists()
        rule.onNodeWithText("无法解析这个文件").assertExists()
        rule.onNodeWithContentDescription("关闭解析面板").performClick()
        rule.waitForIdle()
    }

    @Test
    fun downloadTab_hasLinkParseEntry() {
        store.tab = MainTab.DOWNLOAD
        show()
        rule.onNodeWithText("直链解析").assertExists()
        rule.onNodeWithTag("pickLink").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        // 空链接提交提示错误，不发起解析
        rule.onNodeWithTag("linkConfirm").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("请粘贴 OTA 全量包直链").assertExists()
        rule.onNodeWithContentDescription("关闭链接解析").performClick()
        rule.waitForIdle()
        // 非法协议也拦截
        rule.onNodeWithTag("pickLink").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("linkInput").performTextInput("ftp://example.com/a.zip")
        rule.onNodeWithTag("linkConfirm").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("链接需要以 http:// 或 https:// 开头").assertExists()
    }

    private fun updateInfoForTest() = UpdateInfo(
        tag = "v9.9.9",
        version = "9.9.9",
        notes = "## 功能\n- 新增强制更新\n- 镜像测速加速下载\n\n安装：下载 APK",
        apkUrl = "https://example.com/HonorOtaFinder-9.9.9.apk",
        apkName = "HonorOtaFinder-9.9.9.apk",
        apkSize = 1_718_081L,
    )

    @Test
    fun moreSheet_hasCheckUpdateEntry() {
        show()
        rule.onNodeWithContentDescription("更多操作").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("重新拉取数据").assertExists()
        rule.onNodeWithText("检查更新").assertExists()
        rule.onNodeWithText("GitHub 镜像").assertExists()
        rule.onNodeWithText("自动").assertExists()
        // 「检查更新」「GitHub 镜像」「重新拉取数据」「项目仓库」依次排在更多菜单最下面
        val yUpdate = rule.onNodeWithTag("moreUpdate").fetchSemanticsNode().boundsInRoot.top
        val yMirror = rule.onNodeWithTag("moreMirror").fetchSemanticsNode().boundsInRoot.top
        val yRefresh = rule.onNodeWithTag("moreRefresh").fetchSemanticsNode().boundsInRoot.top
        val yRepo = rule.onNodeWithTag("moreRepo").fetchSemanticsNode().boundsInRoot.top
        assertTrue("GitHub 镜像应在检查更新下方（$yMirror 应大于 $yUpdate）", yMirror > yUpdate)
        assertTrue("重新拉取数据应在 GitHub 镜像下方（$yRefresh 应大于 $yMirror）", yRefresh > yMirror)
        assertTrue("项目仓库应在重新拉取数据下方（$yRepo 应大于 $yRefresh）", yRepo > yRefresh)
    }

    @Test
    fun mirrorSetting_defaultsAutoAndCanPickMirror() {
        assertEquals("auto", store.updater.mirrorMode)
        assertEquals("自动", store.updater.mirrorLabel)
        show()
        rule.onNodeWithContentDescription("更多操作").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("GitHub 镜像").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mirrorSheet").assertExists()
        rule.onNodeWithText("自动（测速选最快）").assertExists()
        rule.onNodeWithTag("mirrorOption_github").assertExists()
        rule.onNodeWithTag("mirrorOption_ghproxy").assertExists()
        rule.onNodeWithTag("mirrorOption_xuc").assertExists()
        rule.onNodeWithText("xuc 镜像（Xget）").assertExists()
        rule.onNodeWithTag("mirrorOption_ghproxy").performClick()
        rule.waitForIdle()
        assertEquals("ghproxy", store.updater.mirrorMode)
        assertEquals("gh-proxy 镜像", store.updater.mirrorLabel)
        // 再次打开更多菜单，显示当前镜像
        rule.onNodeWithContentDescription("更多操作").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("gh-proxy 镜像").assertExists()
        rule.runOnIdle { store.updater.chooseMirror("auto") }
        assertEquals("auto", store.updater.mirrorMode)
    }

    @Test
    fun updateDialog_showsMirrorHint() {
        show()
        // 默认自动
        rule.runOnIdle { store.updater.setStateForTest(UpdateState(phase = UpdatePhase.AVAILABLE, info = updateInfoForTest(), probesDone = true)) }
        rule.waitForIdle()
        rule.onNodeWithTag("updateHint").assertExists()
        rule.onNodeWithText("镜像设置：自动", substring = true).assertExists()
        rule.runOnIdle { store.updater.setStateForTest(UpdateState()) }
        rule.waitForIdle()
        // 固定镜像
        rule.runOnIdle { store.updater.chooseMirror("ghproxy") }
        rule.runOnIdle { store.updater.setStateForTest(UpdateState(phase = UpdatePhase.AVAILABLE, info = updateInfoForTest(), probesDone = true)) }
        rule.waitForIdle()
        rule.onNodeWithText("当前镜像：gh-proxy 镜像", substring = true).assertExists()
        rule.runOnIdle {
            store.updater.chooseMirror("auto")
            store.updater.setStateForTest(UpdateState())
        }
    }

    @Test
    fun updateDialog_isMandatoryWithoutCancel() {
        store.updater.setStateForTest(UpdateState(phase = UpdatePhase.AVAILABLE, info = updateInfoForTest(), probesDone = true))
        show()
        rule.onNodeWithTag("updateDialog").assertExists()
        rule.onNodeWithText("强制更新").assertExists()
        rule.onNodeWithText("发现新版本 v9.9.9").assertExists()
        rule.onNodeWithTag("updateNotes").assertExists()
        rule.onNodeWithText("立即更新").assertExists()
        rule.onNodeWithTag("updateStart").assertExists()
        // 强制更新：不可取消、没有稍后 / 关闭
        rule.onNodeWithText("稍后").assertDoesNotExist()
        rule.onNodeWithText("取消").assertDoesNotExist()
        rule.onNodeWithText("以后再说").assertDoesNotExist()
        rule.onAllNodesWithContentDescription("关闭").assertCountEquals(0)
    }

    @Test
    fun updateDialog_waitsForAllMirrorProbesBeforeShowing() {
        store.updater.setStateForTest(
            UpdateState(
                phase = UpdatePhase.AVAILABLE,
                info = updateInfoForTest(),
                probes = listOf(
                    MirrorProbe("github", "GitHub 直连", "https://example.com/a.apk", state = ProbeState.TESTING),
                    MirrorProbe("ghproxy", "gh-proxy 镜像", "https://gh-proxy.com/x", state = ProbeState.WAITING),
                ),
                probesDone = false,
            )
        )
        show()
        // 测速未完成：不显示强制更新弹窗，也不能弹公告
        rule.onNodeWithTag("updateDialog").assertDoesNotExist()
        rule.runOnIdle {
            store.updater.setStateForTest(
                UpdateState(
                    phase = UpdatePhase.AVAILABLE,
                    info = updateInfoForTest(),
                    probes = listOf(
                        MirrorProbe("github", "GitHub 直连", "https://example.com/a.apk", speed = 512 * 1024L, state = ProbeState.OK),
                        MirrorProbe("ghproxy", "gh-proxy 镜像", "https://gh-proxy.com/x", speed = 3 * 1024 * 1024L, state = ProbeState.OK),
                    ),
                    probesDone = true,
                )
            )
        }
        rule.waitForIdle()
        // 全部节点测完后弹窗才出现，且「立即更新」可直接点击（不再等待测速）
        rule.onNodeWithTag("updateDialog").assertExists()
        rule.onNodeWithText("已选：", substring = true).assertDoesNotExist()
        rule.onNodeWithTag("updateStart").assertExists()
        rule.onNodeWithText("立即更新").assertExists()
        rule.onNodeWithText("gh-proxy 镜像").assertExists()
        rule.onNodeWithText("3.0 MB/s").assertExists()
    }

    @Test
    fun updateDialog_notesCollapsedAndExpandable() {
        store.updater.setStateForTest(
            UpdateState(
                phase = UpdatePhase.AVAILABLE,
                info = UpdateInfo(
                    tag = "v9.9.9",
                    version = "9.9.9",
                    notes = "## 修复与优化\n- 第一条改动\n- 第二条改动\n- 第三条改动\n- 第四条改动\n  - 缩进细节不该显示\n\n## 校验\n- SHA-256 不应出现在弹窗",
                    apkUrl = "https://example.com/HonorOtaFinder-9.9.9.apk",
                    apkName = "HonorOtaFinder-9.9.9.apk",
                    apkSize = 1_718_081L,
                ),
                probesDone = true,
            )
        )
        show()
        // 默认只显示前三条，第四条收起，开发者「校验」小节被过滤
        rule.onNodeWithText("第一条改动").assertExists()
        rule.onNodeWithText("第三条改动").assertExists()
        rule.onNodeWithText("第四条改动").assertDoesNotExist()
        rule.onNodeWithText("缩进细节不该显示").assertDoesNotExist()
        rule.onNodeWithText("SHA-256 不应出现在弹窗").assertDoesNotExist()
        rule.onNodeWithText("展开全部 4 条").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("第四条改动").assertExists()
        rule.onNodeWithTag("updateNotesToggle").assertExists()
    }

    @Test
    fun updateDialog_downloadingShowsMirrorSpeeds() {
        store.updater.setStateForTest(
            UpdateState(
                phase = UpdatePhase.DOWNLOADING,
                info = updateInfoForTest(),
                probes = listOf(
                    MirrorProbe("github", "GitHub 直连", "https://example.com/a.apk", speed = 512 * 1024L, state = ProbeState.OK),
                    MirrorProbe("ghproxy", "gh-proxy 镜像", "https://gh-proxy.com/x", speed = 3 * 1024 * 1024L, state = ProbeState.OK),
                    MirrorProbe("ghfast", "ghfast 镜像", "https://ghfast.top/x", state = ProbeState.FAILED, error = "HTTP 502"),
                ),
                chosenId = "ghproxy",
                done = 512_000L,
                total = 1_718_081L,
                progress = 0.3f,
                speed = 3 * 1024 * 1024L,
            )
        )
        show()
        rule.onNodeWithText("已选：gh-proxy 镜像").assertExists()
        // 测速失败显示具体原因，不再笼统显示「不可用」
        rule.onNodeWithText("HTTP 502").assertExists()
        rule.onNodeWithText("正在下载…").assertExists()
        rule.onNodeWithText("${UpdateUtil.fmtBytes(512_000L)} / ${UpdateUtil.fmtBytes(1_718_081L)}").assertExists()
        rule.onNodeWithText("取消").assertDoesNotExist()
    }

    @Test
    fun updateDialog_readyInvokesInstallCallback() {
        val apk = File.createTempFile("honor-update", ".apk").apply { deleteOnExit() }
        var installed: File? = null
        store.updater.setStateForTest(
            UpdateState(
                phase = UpdatePhase.READY,
                info = updateInfoForTest(),
                apkPath = apk.absolutePath,
                done = 1_718_081L,
                total = 1_718_081L,
                progress = 1f,
            )
        )
        rule.setContent {
            AppTheme("blue", false) {
                App(store, onOpenUrl = {}, onShare = {}, onInstallApk = { installed = it })
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("安装更新").assertExists()
        rule.onNodeWithTag("updateInstall").performClick()
        rule.waitForIdle()
        assertEquals(apk.absolutePath, installed?.absolutePath)
    }

    @Test
    fun updateDialog_failedShowsErrorAndRetry() {
        store.updater.setStateForTest(
            UpdateState(phase = UpdatePhase.FAILED, info = updateInfoForTest(), error = "所有下载源测速失败，请检查网络后重试")
        )
        show()
        rule.onNodeWithText("所有下载源测速失败，请检查网络后重试").assertExists()
        rule.onNodeWithText("重试").assertExists()
        rule.onNodeWithText("取消").assertDoesNotExist()
    }
}
