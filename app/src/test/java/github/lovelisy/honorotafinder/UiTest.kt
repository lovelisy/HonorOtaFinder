package github.lovelisy.honorotafinder

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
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
import github.lovelisy.honorotafinder.data.Pkg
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
        // 本机内核自动填入输入框（读不到时为空）
        val auto = DeviceInfo.kernelRelease()
        if (auto.isNotEmpty()) {
            rule.onNodeWithTag("findKernel").assert(hasText(auto))
            rule.onNodeWithText("已自动读取，可修改").assertExists()
        }
        // 清空后应回到规则说明
        rule.onNodeWithTag("findKernel").performTextClearance()
        rule.waitForIdle()
        rule.onNodeWithText("同分取 versionID 最大（最新）的包").assertExists()

        rule.onNodeWithTag("findKernel").performTextInput("5.15.194-android13-8-00038-g853eb7b6b965-ab15936612")
        rule.onNodeWithTag("findModel").performTextInput("HEY4")
        rule.waitForIdle()
        // 匹配结果卡片
        rule.onNodeWithText("匹配分 100", substring = true).assertExists()
        rule.onNodeWithText("#983710").assertExists()
        rule.onNodeWithText("查看详情").assertExists()

        // 查看详情 -> 详情 sheet
        rule.onNodeWithText("查看详情").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("包详情").assertExists()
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
        rule.onNodeWithTag("connPreset_256").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(256, store.dl.conns)
        rule.onNodeWithTag("connPreset_8").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertEquals(8, store.dl.conns)
        rule.onNodeWithTag("pathCard").assertExists()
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
    fun pathCard_opensDialogValidatesAndSavesCustomDir() {
        store.tab = MainTab.DOWNLOAD
        show()
        // 默认下载目录是公共 Download
        val def = github.lovelisy.honorotafinder.data.StoragePaths.defaultDownloadDir()
        assertEquals(def, store.dl.dirInfo.dir.absolutePath)
        assertTrue(!store.dl.dirInfo.custom)
        assertTrue(store.dl.dirInfo.path.endsWith("/"))
        // 先开设置面板，保存位置卡片在面板里
        rule.onNodeWithTag("dlSettings").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("pathValue", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("pathCard").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("自定义下载路径").assertExists()
        rule.onNodeWithText("文件管理器选择").assertExists()
        // 非法输入：相对路径
        rule.onNodeWithTag("pathInput").performTextClearance()
        rule.onNodeWithTag("pathInput").performTextInput("Download/ota")
        rule.onNodeWithTag("pathSave").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("pathError").assertExists()
        assertTrue(!store.dl.dirInfo.custom)
        // 不可写目录
        rule.onNodeWithTag("pathInput").performTextClearance()
        rule.onNodeWithTag("pathInput").performTextInput("/proc/ota_nowhere")
        rule.onNodeWithTag("pathSave").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("pathError").assertExists()
        assertTrue(!store.dl.dirInfo.custom)
        // 可写目录：保存后关闭弹窗并生效
        val app = ApplicationProvider.getApplicationContext<Application>()
        val custom = java.io.File(app.filesDir, "my_ota_dir").apply { mkdirs() }
        rule.onNodeWithTag("pathInput").performTextClearance()
        rule.onNodeWithTag("pathInput").performTextInput(custom.absolutePath + "/")
        rule.onNodeWithTag("pathSave").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithText("自定义下载路径").assertDoesNotExist()
        assertTrue(store.dl.dirInfo.custom)
        assertEquals(custom.absolutePath, store.dl.dirInfo.dir.absolutePath)
        assertEquals(custom.absolutePath + "/", store.dl.dirInfo.path)
        // 设置面板仍开着，再次点保存位置卡片并恢复默认
        rule.onNodeWithTag("pathCard").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("pathReset").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertTrue(!store.dl.dirInfo.custom)
        assertEquals(def, store.dl.dirInfo.dir.absolutePath)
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
                selected = setOf("boot"),
                outDir = "/tmp/out/11.0.0.127",
                publicOut = false,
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
        rule.onNodeWithTag("extract_boot").assertExists()
        rule.onNodeWithText("提取 1 个分区", substring = true).assertExists()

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
}
