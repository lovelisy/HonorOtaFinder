package github.lovelisy.honorotafinder.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import github.lovelisy.honorotafinder.R
import github.lovelisy.honorotafinder.data.AppStore
import github.lovelisy.honorotafinder.data.DlStatus
import github.lovelisy.honorotafinder.data.KState
import github.lovelisy.honorotafinder.data.MainTab
import github.lovelisy.honorotafinder.data.Pkg
import github.lovelisy.honorotafinder.data.PkgParser
import github.lovelisy.honorotafinder.data.SortKey
import github.lovelisy.honorotafinder.data.ViewMode
import github.lovelisy.honorotafinder.data.exportCsv
import github.lovelisy.honorotafinder.data.fmtCount
import github.lovelisy.honorotafinder.data.fmtSize
import github.lovelisy.honorotafinder.data.formatTime
import github.lovelisy.honorotafinder.data.groupSorted
import github.lovelisy.honorotafinder.data.sortedByKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun App(
    store: AppStore,
    onOpenUrl: (String) -> Unit,
    onShare: (String) -> Unit,
    onRequestStorage: () -> Unit = {},
    onInstallApk: (File) -> Unit = {},
) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp >= 840

    var filterOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    var verOpen by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    var accentOpen by remember { mutableStateOf(false) }
    var mirrorOpen by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var detailOpen by remember { mutableStateOf(false) }

    // 本地固件包选择（SAF，直接按 URI 读取，不复制文件、不需要存储权限）
    val localPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            store.ex.openUri(uri)
        }
    }
    fun pickLocal() {
        runCatching { localPicker.launch(arrayOf("*/*")) }
            .onFailure { store.snack("无法打开文件选择器") }
    }

    // 切到下载页时关掉首页弹层（详情 / 找包 / 筛选等）
    LaunchedEffect(store.tab) {
        if (store.tab == MainTab.DOWNLOAD) {
            filterOpen = false; sortOpen = false; verOpen = false
            moreOpen = false; accentOpen = false; mirrorOpen = false; findOpen = false; detailOpen = false
        }
    }

    fun copyText(text: String, label: String) {
        if (text.isEmpty()) { store.snack("没有可复制的内容"); return }
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label.ifEmpty { "text" }, text))
            store.snack(if (label.isEmpty()) "已复制" else "已复制：$label")
        } catch (_: Throwable) {
            store.snack("复制失败，请手动选择文本")
        }
    }

    fun scrollTop() {
        scope.launch { listState.animateScrollToItem(0) }
    }

    fun scrollToList() {
        scope.launch { listState.animateScrollToItem(2) }
    }

    // CSV 导出（SAF，无需存储权限）
    var pendingCsv by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val data = pendingCsv
        pendingCsv = null
        if (uri != null && data != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { os -> os.write(data.first.toByteArray(Charsets.UTF_8)) }
            }.onSuccess { store.snack("已导出 ${fmtCount(data.second)} 条记录") }
                .onFailure { store.snack("导出失败") }
        }
    }

    fun exportCsv() {
        val rows = store.sortedFiltered()
        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        pendingCsv = exportCsv(rows) to rows.size
        runCatching { csvLauncher.launch("honor-ota-$stamp.csv") }
            .onFailure { store.snack("无法打开文件选择器") }
    }

    // 公告自动消失由 store 控制；这里只处理返回键（Dialog 自动处理）
    LaunchedEffect(store.snackId) {
        if (store.snackMsg != null) {
            delay(1900)
            store.clearSnack()
        }
    }

    val parseFull = store.tab == MainTab.DOWNLOAD && store.ex.sheetOpen
    val upd = store.updater.state
    // 公告是否真正显示：检测到新版本后的后台测速期间、以及强制更新弹窗期间会把公告让位，
    // 此时底栏不能被 annOpen 误隐藏（否则静默测速那几秒底栏会消失一下）。
    val annShowing = store.annOpen && !upd.mandatory && !upd.waitingProbes
    val chromeFree = !filterOpen && !sortOpen && !verOpen && !moreOpen && !accentOpen && !mirrorOpen && !findOpen && !annShowing

    Box(Modifier.fillMaxSize().background(palette.surface)) {
        // 首页 <-> 下载页横向淡入淡出转场（方向随目标页签翻转）
        AnimatedContent(
            targetState = store.tab,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val dir = if (targetState == MainTab.DOWNLOAD) 1 else -1
                (slideInHorizontally(tween(280)) { w -> dir * w / 5 } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(240)) { w -> -dir * w / 6 } + fadeOut(tween(150)))
            },
            label = "tabSwitch",
        ) { tab ->
        if (tab == MainTab.DOWNLOAD) {
            DownloadScreen(
                store = store,
                onCopy = { t, l -> copyText(t, l) },
                onRequestStorage = onRequestStorage,
                onPickFile = { pickLocal() },
                onGoHome = { store.tab = MainTab.HOME },
            )
        } else if (wide) {
            Row(Modifier.fillMaxSize().statusBarsPadding()) {
                MainList(
                    store = store,
                    listState = listState,
                    modifier = Modifier.weight(1f),
                    wide = true,
                    onFilter = { filterOpen = true },
                    onSort = { sortOpen = true },
                    onVer = { verOpen = true },
                    onFind = { findOpen = true },
                    onTop = { scrollTop() },
                    onScrollList = { scrollToList() },
                    onSelect = { p ->
                        store.select(p)
                    },
                    onOpenUrl = onOpenUrl,
                    onCopy = { t, l -> copyText(t, l) },
                    onExport = { exportCsv() },
                )
                if (store.sel != null) {
                    Box(Modifier.width(380.dp).padding(end = 12.dp)) {
                        DetailContent(
                            pkg = store.sel!!,
                            store = store,
                            modifier = Modifier.fillMaxSize(),
                            inSheet = false,
                            onOpenUrl = onOpenUrl,
                            onCopy = { t, l -> copyText(t, l) },
                            onShare = { onShare(it) },
                            onJump = { store.jumpModel(it) },
                        )
                    }
                }
            }
        } else {
            MainList(
                store = store,
                listState = listState,
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                wide = false,
                onFilter = { filterOpen = true },
                onSort = { sortOpen = true },
                onVer = { verOpen = true },
                onFind = { findOpen = true },
                onTop = { scrollTop() },
                onScrollList = { scrollToList() },
                onSelect = { p ->
                    store.select(p)
                    detailOpen = true
                },
                onOpenUrl = onOpenUrl,
                onCopy = { t, l -> copyText(t, l) },
                onExport = { exportCsv() },
            )
            if (store.sel != null && detailOpen) {
                DetailSheet(store, onOpenUrl, { t, l -> copyText(t, l) }, { onShare(it) }, {
                    store.jumpModel(it)
                    detailOpen = false
                    scrollTop()
                }) {
                    detailOpen = false
                }
            }
        }
        }

        // 顶部进度条
        if (store.loading || !store.ready) {
            val prog = if (store.totalBytes > 0) (store.progressBytes.toFloat() / store.totalBytes) else -1f
            Box(Modifier.align(Alignment.TopCenter).statusBarsPadding()) { TopProgress(if (prog < 0f) null else prog) }
        }

        // 悬浮底栏：唯一一条底栏（原来的悬浮工具条 + 下载合并在一起，不再有贴底导航栏）
        AnimatedVisibility(
            visible = chromeFree && !parseFull,
            enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 3 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(200)) { it / 3 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 12.dp, end = 12.dp, bottom = 14.dp),
        ) {
            Dock(
                store = store,
                modifier = Modifier.testTag("dock"),
                onFilter = { filterOpen = true },
                onSort = { sortOpen = true },
                onMore = { moreOpen = true },
                onFind = { findOpen = true },
                onTop = { scrollTop() },
            )
        }

        // Snackbar
        AnimatedVisibility(
            visible = store.snackMsg != null,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (parseFull || !chromeFree) 28.dp else 96.dp, start = 20.dp, end = 20.dp),
        ) {
            SnackBar(store.snackMsg ?: "")
        }

        // ---------- 弹层 ----------
        if (filterOpen) FilterSheet(store, onDismiss = { filterOpen = false })
        if (sortOpen) SortSheet(store, onDismiss = { sortOpen = false })
        if (verOpen) VersionSheet(store, onDismiss = { verOpen = false })
        if (moreOpen) MoreSheet(store, dark = palette.dark, onDismiss = { moreOpen = false }, onAccent = { moreOpen = false; accentOpen = true }, onMirror = { moreOpen = false; mirrorOpen = true }, onOpenUrl = onOpenUrl, onRefresh = { store.refresh() })
        if (accentOpen) AccentSheet(store, onDismiss = { accentOpen = false })
        if (mirrorOpen) MirrorSheet(store, onDismiss = { mirrorOpen = false })
        if (findOpen) FindSheet(store, onDismiss = { findOpen = false }, onOpenUrl = onOpenUrl, onCopy = { t, l -> copyText(t, l) }, onDownload = { p -> store.askDownload(p) }, onDetail = { p ->
            findOpen = false
            store.select(p)
            if (!wide) detailOpen = true
        })
        if (annShowing) AnnounceDialog(store)
        if (store.dlAsk != null) DownloadAskDialog(store)
        // 检测到新版本：不可取消的强制更新弹窗（盖在最上层）
        if (store.updater.state.mandatory) UpdateDialog(store.updater, onInstallApk)
    }
}

// =====================================================================
// 主列表
// =====================================================================

private data class GroupBlock(val model: String, val list: List<Pkg>)

@Composable
private fun MainList(
    store: AppStore,
    listState: LazyListState,
    modifier: Modifier,
    wide: Boolean,
    onFilter: () -> Unit,
    onSort: () -> Unit,
    onVer: () -> Unit,
    onFind: () -> Unit,
    onTop: () -> Unit,
    onScrollList: () -> Unit,
    onSelect: (Pkg) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopy: (String, String) -> Unit,
    onExport: () -> Unit,
) {
    val rows = remember(store.pkgs, store.q, store.major, store.devs, store.kandroids, store.kstate, store.favOnly, store.newOnly, store.favs, store.newSince) {
        store.filtered()
    }
    val sortedRows = remember(rows, store.sort) { rows.sortedByKey(store.sort) }
    val groups = remember(sortedRows) {
        sortedRows.groupSorted(store.sort).map { (m, arr) -> GroupBlock(m, arr) }
    }

    val horizontal = if (wide) 20.dp else 12.dp
    // 悬浮底栏高度约 56dp + 14dp 间距，底部再叠系统导航栏留白，保证最后一项不被遮挡
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPad = if (wide) 96.dp else 86.dp + navBottom

    LazyColumn(
        state = listState,
        modifier = modifier.testTag("mainList"),
        contentPadding = PaddingValues(bottom = bottomPad),
    ) {
        item(key = "hero") {
            Column(Modifier.padding(horizontal = horizontal)) {
                HeroSection(store, onFind)
            }
            Spacer(Modifier.height(8.dp))
        }
        item(key = "ins") {
            InsightsSection(
                store = store,
                rows = rows,
                onVer = onVer,
                onSort = onSort,
                onExport = onExport,
            )
        }
        if (store.newBannerOn) {
            item(key = "newbanner") {
                NewBanner(store, onScrollList = onScrollList)
            }
        }
        if (store.pkgs.isEmpty() && store.loadError != null) {
            item(key = "loaderr") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("数据加载失败", style = T.title, color = LocalPalette.current.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Text(store.loadError ?: "", color = LocalPalette.current.onSurfaceVariant, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    PButton("重试", onClick = { store.refresh() }, icon = R.drawable.ic_refresh)
                }
            }
        } else if (rows.isEmpty()) {
            item(key = "empty") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("没有匹配的包", style = T.title, color = LocalPalette.current.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Text("试试换个版本号，或清掉筛选条件", color = LocalPalette.current.onSurfaceVariant, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    PButton("清空条件", onClick = {
                        store.resetAll()
                    }, kind = BtnKind.TONAL)
                }
            }
        } else {
            when (store.view) {
                ViewMode.GROUP -> {
                    val shown = groups.take(store.groupLimit)
                    shown.forEach { g ->
                        // 搜索结果默认折叠，仅保留用户主动展开的状态；不再因搜索自动展开
                        val open = g.model in store.openGroups
                        item(key = "gh:${g.model}") {
                            GroupHeader(
                                g = g,
                                open = open,
                                isNewest = g.list.maxOf { it.vid } == rows.maxOf { it.vid },
                                modifier = Modifier.padding(horizontal = horizontal, vertical = 5.dp),
                                onToggle = {
                                    store.openGroups = if (open && g.model in store.openGroups) store.openGroups - g.model
                                    else store.openGroups + g.model
                                },
                            )
                        }
                        if (open) {
                            val visible = g.list.take(store.perGroup)
                            items(visible, key = { "c:${it.vid}" }) { p ->
                                PkgCard(
                                    p = p,
                                    store = store,
                                    modifier = Modifier.padding(horizontal = horizontal, vertical = 4.dp),
                                    selected = store.sel?.vid == p.vid,
                                    onClick = { onSelect(p) },
                                    onOpenUrl = onOpenUrl,
                                    onCopy = onCopy,
                                    onJump = { store.jumpModel(it) },
                                )
                            }
                            if (g.list.size > store.perGroup) {
                                item(key = "gm:${g.model}") {
                                    Box(Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 4.dp), contentAlignment = Alignment.Center) {
                                        PButton("展开全部 ${g.list.size} 个", onClick = { store.perGroup = 100000 }, kind = BtnKind.TEXT, dense = true)
                                    }
                                }
                            }
                        }
                    }
                    if (groups.size > shown.size) {
                        item(key = "gmore") {
                            Box(Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 10.dp), contentAlignment = Alignment.Center) {
                                PButton("加载更多分组（还有 ${groups.size - shown.size} 个）", onClick = { store.groupLimit += 60 }, kind = BtnKind.OUTLINED)
                            }
                        }
                    }
                }
                ViewMode.FLAT -> {
                    val slice = sortedRows.take(store.limit)
                    items(slice, key = { "f:${it.vid}" }) { p ->
                        PkgCard(
                            p = p,
                            store = store,
                            modifier = Modifier.padding(horizontal = horizontal, vertical = 4.dp),
                            selected = store.sel?.vid == p.vid,
                            onClick = { onSelect(p) },
                            onOpenUrl = onOpenUrl,
                            onCopy = onCopy,
                            onJump = { store.jumpModel(it) },
                        )
                    }
                    if (sortedRows.size > slice.size) {
                        item(key = "fmore") {
                            Box(Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 10.dp), contentAlignment = Alignment.Center) {
                                PButton("再加载 ${minOf(80, sortedRows.size - slice.size)} 个（剩 ${sortedRows.size - slice.size}）", onClick = { store.limit += 80 }, kind = BtnKind.OUTLINED)
                            }
                        }
                    }
                }
                ViewMode.GRID -> {
                    val slice = sortedRows.take(store.limit)
                    items(slice.chunked(2), key = { "gr:${it[0].vid}" }) { row ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            row.forEach { p ->
                                GridCard(
                                    p = p,
                                    store = store,
                                    modifier = Modifier.weight(1f),
                                    selected = store.sel?.vid == p.vid,
                                    onClick = { onSelect(p) },
                                    onOpenUrl = onOpenUrl,
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    if (sortedRows.size > slice.size) {
                        item(key = "grmore") {
                            Box(Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 10.dp), contentAlignment = Alignment.Center) {
                                PButton("再加载 ${minOf(80, sortedRows.size - slice.size)} 个（剩 ${sortedRows.size - slice.size}）", onClick = { store.limit += 80 }, kind = BtnKind.OUTLINED)
                            }
                        }
                    }
                }
            }
            item(key = "footer") {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = horizontal, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "数据源：update-mobile.hihonorcdn.com · packages.json（内核与元信息已内联）",
                        color = LocalPalette.current.onSurfaceVariant,
                        fontSize = 10.5.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "共 ${fmtCount(store.pkgs.size)} 条 · head #${store.pkgs.maxOfOrNull { it.vid } ?: 0}" + if (store.fromCache) " · 缓存" else "",
                        color = LocalPalette.current.onSurfaceVariant.copy(alpha = 0.7f),
                        fontSize = 10.5.sp,
                    )
                }
            }
        }
    }
}

// =====================================================================
// Hero
// =====================================================================

@Composable
private fun HeroSection(store: AppStore, onFind: () -> Unit) {
    val pal = LocalPalette.current
    val stats = remember(store.pkgs) {
        val list = store.pkgs
        val withK = list.count { it.kernel.isNotEmpty() || it.kernelBuilt.isNotEmpty() }
        val vers = list.map { it.model }.toSet().size
        Triple(list.size, vers, if (list.isEmpty()) 0 else Math.round(withK * 100.0 / list.size).toInt())
    }
    val timeText = remember(store.generatedAt) {
        val f = formatTime(store.generatedAt)
        if (f.length > 10) f.substring(5) else f
    }
    PanelCard(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        padding = PaddingValues(16.dp),
        shape = RoundedCornerShape(24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher),
                contentDescription = null,
                modifier = Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)),
            )
            Spacer(Modifier.width(6.dp))
            Text("HonorOtaFinder", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
            Box(
                Modifier
                    .padding(horizontal = 8.dp)
                    .width(1.dp)
                    .height(13.dp)
                    .background(pal.hairStrong),
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (pal.dark) Color(0xFF16301F) else Color(0xFFDCFCE7),
            ) {
                Text(
                    "LIVE",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    color = if (pal.dark) Color(0xFF86EFAC) else Color(0xFF15803D),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                )
            }
            Spacer(Modifier.weight(1f))
            if (timeText.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "UPDATED",
                        color = pal.onSurfaceVariant,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        timeText,
                        color = pal.onSurfaceVariant,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("全量包索引", style = T.heroTitle, color = pal.onSurface)
        Spacer(Modifier.height(4.dp))
        val statsText: AnnotatedString = remember(stats) {
            if (stats.first == 0) {
                AnnotatedString("按系统版本、内核与构建号检索，一键直链下载")
            } else {
                buildAnnotatedString {
                    val raw = "${fmtCount(stats.first)} 个全量包 · ${fmtCount(stats.second)} 个版本 · 内核 ${stats.third}% 已解析"
                    val re = Regex("\\d[\\d,]*(?:\\.\\d+)?%?")
                    var last = 0
                    for (m in re.findAll(raw)) {
                        append(raw.substring(last, m.range.first))
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = pal.onSurface))
                        append(m.value)
                        pop()
                        last = m.range.last + 1
                    }
                    append(raw.substring(last))
                }
            }
        }
        Text(statsText, color = pal.onSurfaceVariant, style = T.heroSub)
        Spacer(Modifier.height(12.dp))
        HeroSearch(store, onFind)
    }
}

@Composable
private fun HeroSearch(store: AppStore, onFind: () -> Unit) {
    val pal = LocalPalette.current
    var qInput by remember { mutableStateOf(store.q) }
    LaunchedEffect(store.q) { if (qInput != store.q) qInput = store.q }
    LaunchedEffect(qInput) {
        if (qInput != store.q) {
            delay(150)
            store.q = qInput
            store.resetListWindow()
        }
    }
    SearchField(
        value = qInput,
        onValueChange = { qInput = it },
        placeholder = "搜机型 / 版本 / ID",
        modifier = Modifier.fillMaxWidth().testTag("search"),
        onClear = {
            qInput = ""
            store.q = ""
            store.resetListWindow()
        },
        trailing = {
            Surface(
                onClick = onFind,
                shape = CircleShape,
                color = pal.primary,
                contentColor = pal.onPrimary,
                modifier = Modifier.padding(start = 4.dp).size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AppIcon(R.drawable.ic_auto_awesome, "一键找包", pal.onPrimary, size = 20.dp)
                }
            }
        },
    )
}

// =====================================================================
// 数据概览
// =====================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InsightsSection(store: AppStore, rows: List<Pkg>, onVer: () -> Unit, onSort: () -> Unit, onExport: () -> Unit) {
    val pal = LocalPalette.current
    val versionChipLabel = when {
        store.major == null -> "全部"
        else -> "${store.major}.x"
    }
    val newCount = remember(store.pkgs, store.newSince) {
        if (store.newSince > 0) store.pkgs.count { it.vid > store.newSince } else 0
    }
    PanelCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        shape = RoundedCornerShape(24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(pal.primary))
            Spacer(Modifier.width(6.dp))
            Text("数据概览", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
            Spacer(Modifier.width(8.dp))
            Surface(shape = RoundedCornerShape(999.dp), color = if (pal.dark) Color(0xFF16301F) else Color(0xFFDCFCE7)) {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(if (pal.dark) Color(0xFF86EFAC) else Color(0xFF16A34A)))
                    Spacer(Modifier.width(4.dp))
                    Text("实时统计", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = if (pal.dark) Color(0xFF86EFAC) else Color(0xFF15803D))
                }
            }
            Spacer(Modifier.weight(1f))
            IconAction(R.drawable.ic_download, "导出 CSV", onExport, tint = pal.primary, size = 34.dp, iconSize = 19.dp)
            Row(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { store.chooseInsOpen(!store.insOpen) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (store.insOpen) "收起" else "展开", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.onSurfaceVariant)
                AppIcon(if (store.insOpen) R.drawable.ic_expand_more else R.drawable.ic_expand_less, null, pal.onSurfaceVariant, size = 16.dp)
            }
        }
        if (store.insOpen) {
            Spacer(Modifier.height(10.dp))
            val kernelCnt = rows.count { it.kernel.isNotEmpty() }
            val verCnt = rows.map { it.model }.toSet().size
            val maxVid = rows.maxOfOrNull { it.vid } ?: 0
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("全量包", fmtCount(rows.size), "当前筛选结果", Modifier.weight(1f), primary = true)
                StatTile(
                    "内核已解析", fmtCount(kernelCnt),
                    if (rows.isEmpty()) "—" else String.format(Locale.US, "%.1f%% 覆盖率", kernelCnt * 100.0 / rows.size),
                    Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("系统版本", fmtCount(verCnt), "去重后的版本数", Modifier.weight(1f))
                StatTile("最高 versionID", fmtCount(maxVid), "当前结果中最大 ID", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            ChartsRow(store)
        }
        Spacer(Modifier.height(10.dp))
        DividerH(color = pal.hair)
        Spacer(Modifier.height(10.dp))
        // 筛选胶囊自动换行：不再因单行放不下而在右侧裁掉半个「新增」按钮和数量
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(selected = store.major != null, onClick = onVer, modifier = Modifier.testTag("verChip")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("版本", fontSize = 11.sp, color = LocalPalette.current.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(versionChipLabel, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    AppIcon(R.drawable.ic_expand_more, null, LocalPalette.current.onSurfaceVariant, size = 15.dp)
                }
            }
            FilterChip(selected = store.favOnly, onClick = { store.toggleFavOnly() }) {
                AppIcon(R.drawable.ic_star, null, LocalPalette.current.onSurfaceVariant, size = 14.dp)
                Text("收藏", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Text("${store.favs.size}", fontSize = 10.5.sp, color = LocalPalette.current.onSurfaceVariant)
            }
            FilterChip(
                selected = false,
                onClick = onSort,
                modifier = Modifier.testTag("sortChip").semantics { contentDescription = "排序" },
            ) {
                AppIcon(R.drawable.ic_swap_vert, null, LocalPalette.current.onSurfaceVariant, size = 14.dp)
                Text("排序", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
            if (newCount > 0) {
                FilterChip(selected = store.newOnly, onClick = { store.toggleNewOnly() }) {
                    Tag("NEW", bg = Color.Transparent, fg = pal.error, border = pal.error.copy(alpha = 0.55f), fontSize = 9f)
                    Text("新增", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("$newCount", fontSize = 10.5.sp, color = LocalPalette.current.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, sub: String, modifier: Modifier = Modifier, primary: Boolean = false) {
    val pal = LocalPalette.current
    val bg = if (primary) pal.primaryContainer else pal.panel2
    val fg = if (primary) pal.onPrimaryContainer else pal.onSurface
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(label, color = fg.copy(alpha = 0.75f), style = T.statLbl)
        Spacer(Modifier.height(2.dp))
        Text(value, color = fg, style = T.statVal)
        Spacer(Modifier.height(1.dp))
        Text(sub, color = fg.copy(alpha = 0.62f), fontSize = 10.5.sp)
    }
}

@Composable
private fun ChartsRow(store: AppStore) {
    val pal = LocalPalette.current
    val majorData = remember(store.pkgs) {
        store.pkgs.mapNotNull { it.major.toIntOrNull() }
            .groupingBy { it.toString() }.eachCount()
            .entries.sortedBy { it.key.toInt() }.takeLast(8)
    }
    val androidData = remember(store.pkgs) {
        val ks = store.pkgs.filter { it.osAndroid.isNotEmpty() }
            .groupingBy { it.osAndroid }.eachCount()
            .entries.sortedByDescending { it.key.toInt() }.take(5)
        ks to ks.sumOf { it.value }
    }
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(pal.panel2)
                .padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("MagicOS 大版本分布", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
                Spacer(Modifier.weight(1f))
                Text("点击柱形筛选", fontSize = 9.5.sp, color = pal.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            if (majorData.isEmpty()) {
                Text("暂无数据", fontSize = 11.sp, color = pal.onSurfaceVariant)
            } else {
                val maxN = majorData.maxOf { it.value }.coerceAtLeast(1)
                Row(
                    Modifier.fillMaxWidth().height(104.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    majorData.forEach { (k, n) ->
                        val selected = store.major == k
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { store.chooseMajor(k) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            Text(fmtCount(n), fontSize = 8.5.sp, color = pal.onSurfaceVariant, maxLines = 1)
                            Spacer(Modifier.height(2.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth(0.62f)
                                    .height((12 + 56 * n / maxN).dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (selected) pal.primary else pal.primary.copy(alpha = 0.72f)),
                            )
                            Spacer(Modifier.height(3.dp))
                            Text("$k.x", fontSize = 9.5.sp, color = if (selected) pal.primary else pal.onSurfaceVariant, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                        }
                    }
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(pal.panel2)
                .padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("系统 Android", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = pal.onSurface, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Text("点图例", fontSize = 9.5.sp, color = pal.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            if (androidData.first.isEmpty()) {
                Text("暂无数据", fontSize = 11.sp, color = pal.onSurfaceVariant)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(66.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val stroke = 11.dp.toPx()
                            val inset = stroke / 2
                            val arcSize = Size(size.width - stroke, size.height - stroke)
                            val total = androidData.second.coerceAtLeast(1)
                            var start = -90f
                            androidData.first.forEachIndexed { i, (_, n) ->
                                val sweep = 360f * n / total
                                if (sweep > 0f) {
                                    drawArc(
                                        color = donutColor(i, pal),
                                        startAngle = start,
                                        sweepAngle = (sweep - 1.2f).coerceAtLeast(0.5f),
                                        useCenter = false,
                                        topLeft = Offset(inset, inset),
                                        size = arcSize,
                                        style = Stroke(width = stroke, cap = StrokeCap.Butt),
                                    )
                                }
                                start += sweep
                            }
                        }
                        Text(fmtCount(androidData.second), fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
                    }
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        androidData.first.withIndex().chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                pair.forEach { (i, e) ->
                                    val k = e.key
                                    val n = e.value
                                    val on = store.kandroids.contains(k)
                                    Row(
                                        Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(if (on) pal.primaryContainer else Color.Transparent)
                                            .clickable { store.toggleKAndroid(k) }
                                            .padding(horizontal = 3.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(Modifier.size(7.dp).clip(CircleShape).background(donutColor(i, pal)))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Android $k", fontSize = 9.5.sp, color = pal.onSurface, maxLines = 1)
                                        Spacer(Modifier.weight(1f))
                                        Text(fmtCount(n), fontSize = 9.5.sp, color = pal.onSurfaceVariant, maxLines = 1)
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun donutColor(i: Int, pal: Palette): Color = when (i) {
    0 -> pal.primary
    1 -> pal.tertiary
    2 -> lerp(pal.primary, pal.tertiary, 0.38f)
    3 -> lerp(pal.tertiary, pal.error, 0.38f)
    else -> lerp(pal.primary, pal.field, 0.58f)
}

// =====================================================================
// 新包横幅
// =====================================================================

@Composable
private fun NewBanner(store: AppStore, onScrollList: () -> Unit) {
    val pal = LocalPalette.current
    val n = remember(store.pkgs, store.newSince) { store.pkgs.count { it.vid > store.newSince } }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(pal.primaryContainer.copy(alpha = if (pal.dark) 0.55f else 0.75f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(R.drawable.ic_auto_awesome, null, pal.onPrimaryContainer, size = 17.dp)
        Spacer(Modifier.width(6.dp))
        Text(
            buildAnnotatedString {
                append("自上次访问新增 ")
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append("$n")
                pop()
                append(" 个全量包")
            },
            color = pal.onPrimaryContainer,
            fontSize = 12.5.sp,
            modifier = Modifier.weight(1f),
            maxLines = 2,
        )
        PButton("只看新增", onClick = {
            store.favOnly = false
            store.newOnly = true
            store.resetListWindow()
            store.newBannerOn = false
            onScrollList()
        }, kind = BtnKind.OUTLINED, dense = true)
        Spacer(Modifier.width(4.dp))
        PButton("知道了", onClick = { store.newBannerOn = false }, kind = BtnKind.TEXT, dense = true)
    }
}

// =====================================================================
// 列表项
// =====================================================================

@Composable
private fun GroupHeader(g: GroupBlock, open: Boolean, isNewest: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val pal = LocalPalette.current
    val arr = g.list
    val top = arr[0]
    val devs = arr.map { it.dev }.filter { it.isNotEmpty() }.distinct()
    val devTag = when {
        devs.size == 1 -> devs[0]
        devs.size > 1 -> "${devs[0]} +${devs.size - 1}"
        else -> "未知机型"
    }
    val krels = arr.map { it.kernel }.filter { it.isNotEmpty() }.distinct()
    val kernTag = when {
        krels.size == 1 -> krels[0]
        krels.size > 1 -> "${krels[0]} +${krels.size - 1}"
        else -> "暂无内核"
    }
    val maxVid = arr.maxOf { it.vid }
    Surface(
        onClick = onToggle,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = pal.panel,
        border = androidx.compose.foundation.BorderStroke(1.dp, pal.hair),
        shadowElevation = if (pal.dark) 0.dp else 1.dp,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(pal.panel2),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_layers, null, pal.primary, size = 18.dp)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Tag(devTag, bg = pal.primaryContainer.copy(alpha = 0.75f), fg = pal.onPrimaryContainer)
                    Tag(kernTag, bg = pal.panel2, fg = pal.onSurfaceVariant, fontSize = 9.5f)
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        g.model,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = pal.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isNewest) {
                        Text("最新", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = pal.primary)
                    } else if (top.major.isNotEmpty()) {
                        Text("M${top.major}", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = pal.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "versionID ${fmtCount(maxVid)}" +
                        (if (top.osAndroid.isNotEmpty()) " · Android ${top.osAndroid}" else " · 未知版本") +
                        (if (top.patch.isNotEmpty()) " · 补丁 ${top.patch}" else ""),
                    fontSize = 10.5.sp,
                    color = pal.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(6.dp))
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(R.drawable.ic_package_2, null, pal.onSurfaceVariant, size = 12.dp)
                    Spacer(Modifier.width(2.dp))
                    Text("${arr.size}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
                    Spacer(Modifier.width(2.dp))
                    Text("个包", fontSize = 10.sp, color = pal.onSurfaceVariant)
                }
                AppIcon(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more, null, pal.onSurfaceVariant, size = 20.dp)
            }
        }
    }
}

@Composable
private fun PkgCard(
    p: Pkg,
    store: AppStore,
    modifier: Modifier = Modifier,
    selected: Boolean,
    onClick: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopy: (String, String) -> Unit,
    onJump: (Pkg) -> Unit,
) {
    val pal = LocalPalette.current
    val fav = store.favs.contains(p.vid)
    val isNew = store.newSince > 0 && p.vid > store.newSince
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = pal.panel,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) pal.primary.copy(alpha = 0.55f) else pal.hair),
        shadowElevation = if (pal.dark) 0.dp else 1.dp,
    ) {
        Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 11.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p.dev.isNotEmpty()) {
                    Tag(p.dev, bg = pal.primaryContainer.copy(alpha = 0.7f), fg = pal.onPrimaryContainer)
                } else {
                    Tag("未知机型", bg = pal.panel2, fg = pal.onSurfaceVariant)
                }
                Spacer(Modifier.width(4.dp))
                if (p.kernel.isNotEmpty()) Tag("内核", bg = pal.panel2, fg = pal.onSurfaceVariant)
                if (isNew) {
                    Spacer(Modifier.width(4.dp))
                    Tag("NEW", bg = Color.Transparent, fg = pal.error, border = pal.error.copy(alpha = 0.55f), fontSize = 9f)
                }
                Spacer(Modifier.weight(1f))
                Text("#${p.vid}", fontSize = 11.sp, color = pal.onSurfaceVariant, fontFamily = FontFamily.Monospace)
                IconAction(
                    R.drawable.ic_star, "收藏",
                    onClick = { store.toggleFav(p) },
                    tint = if (fav) Color(0xFFF5A623) else pal.onSurfaceVariant,
                    size = 34.dp, iconSize = 18.dp,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(p.verText, style = T.cardVer, color = pal.onSurface)
            val meta = listOfNotNull(
                if (p.size > 0) fmtSize(p.size) else null,
                if (p.patch.isNotEmpty()) "补丁 ${p.patch}" else null,
                p.spath.ifEmpty { null },
            )
            if (meta.isNotEmpty()) {
                Text(
                    meta.joinToString(" · "),
                    style = T.cardMeta,
                    color = pal.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }
            Spacer(Modifier.height(5.dp))
            val kern = p.kernel.ifEmpty { p.kernelBuilt }
            if (kern.isNotEmpty()) {
                Text(
                    kern,
                    style = T.mono.copy(fontSize = 11.5.sp),
                    color = pal.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(pal.panel2)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            } else {
                Text(
                    "暂无内核",
                    fontSize = 11.sp,
                    color = pal.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(pal.panel2)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().padding(end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                // 点卡片本身就是看详情，「信息」按钮与点击重复，删除后三个按钮等宽排布不会溢出
                PButton("下载", onClick = { store.askDownload(p) }, icon = R.drawable.ic_download, dense = true, modifier = Modifier.weight(1f))
                PButton("复制链接", onClick = { onCopy(p.url, "直链") }, icon = R.drawable.ic_content_copy, kind = BtnKind.TONAL, dense = true, modifier = Modifier.weight(1f))
                PButton("同版本", onClick = { onJump(p) }, icon = R.drawable.ic_filter_alt, kind = BtnKind.TEXT, dense = true)
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun GridCard(
    p: Pkg,
    store: AppStore,
    modifier: Modifier = Modifier,
    selected: Boolean,
    onClick: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    val pal = LocalPalette.current
    val fav = store.favs.contains(p.vid)
    val isNew = store.newSince > 0 && p.vid > store.newSince
    val accent = when (p.osAndroid.toIntOrNull() ?: 0) {
        17, 18 -> pal.primary
        16 -> pal.tertiary
        15 -> lerp(pal.primary, pal.tertiary, 0.38f)
        14 -> lerp(pal.tertiary, pal.error, 0.38f)
        13 -> pal.error
        else -> pal.outline
    }
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = pal.panel,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) pal.primary.copy(alpha = 0.55f) else pal.hair),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                Spacer(Modifier.width(5.dp))
                Text(if (p.osAndroid.isNotEmpty()) "Android ${p.osAndroid}" else "未知版本", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = pal.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                if (isNew) Text("NEW", fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = pal.error)
                IconAction(R.drawable.ic_star, "收藏", { store.toggleFav(p) }, tint = if (fav) Color(0xFFF5A623) else pal.onSurfaceVariant, size = 26.dp, iconSize = 15.dp)
            }
            Spacer(Modifier.height(4.dp))
            if (p.dev.isNotEmpty()) {
                Text(p.dev, fontSize = 9.5.sp, color = pal.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(p.verText, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.onSurface, maxLines = 2)
            Text("#${p.vid}" + if (p.size > 0) " · ${fmtSize(p.size)}" else "", fontSize = 10.sp, color = pal.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val kern = p.kernel.ifEmpty { p.kernelBuilt }
                Text(
                    kern.ifEmpty { "暂无内核" },
                    fontSize = 9.sp,
                    color = pal.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(pal.panel2)
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                )
                IconAction(R.drawable.ic_download, "下载", { store.askDownload(p) }, tint = pal.primary, size = 30.dp, iconSize = 17.dp)
            }
        }
    }
}

// =====================================================================
// 悬浮底栏（原悬浮工具条 + 下载合并为唯一一条底栏）
// =====================================================================

@Composable
private fun Dock(
    store: AppStore,
    modifier: Modifier = Modifier,
    onFilter: () -> Unit,
    onSort: () -> Unit,
    onMore: () -> Unit,
    onFind: () -> Unit,
    onTop: () -> Unit,
) {
    val pal = LocalPalette.current
    val t = store.dl.task
    val showProgress = t != null && (t.status == DlStatus.RUNNING || t.status == DlStatus.PROBING || t.status == DlStatus.PAUSED)
    val pct = t?.let { (it.percent * 100).roundToInt() } ?: 0
    val viewIcon = when (store.view) {
        ViewMode.GROUP -> R.drawable.ic_view_agenda
        ViewMode.FLAT -> R.drawable.ic_view_stream
        ViewMode.GRID -> R.drawable.ic_grid_view
    }
    Surface(
        modifier = modifier.animateContentSize(tween(240)),
        shape = RoundedCornerShape(999.dp),
        color = pal.panel.copy(alpha = 0.97f),
        border = androidx.compose.foundation.BorderStroke(1.dp, pal.hair),
    ) {
        if (store.tab == MainTab.DOWNLOAD) {
            // 下载页：列表 / 下载 两枚页签
            Row(
                Modifier.padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DockTab(
                    icon = R.drawable.ic_list,
                    label = "列表",
                    selected = false,
                    onClick = { store.tab = MainTab.HOME },
                    modifier = Modifier.testTag("tabHome"),
                )
                DockTab(
                    icon = R.drawable.ic_download,
                    label = if (showProgress) "下载 $pct%" else "下载",
                    selected = true,
                    showDot = showProgress,
                    onClick = { store.tab = MainTab.DOWNLOAD },
                    modifier = Modifier.testTag("tabDownload"),
                )
            }
        } else {
            // 首页：原来的悬浮工具条（回顶 / 筛选 / 视图 / 下载 / 更多）＋ 找包
            Row(
                Modifier.padding(6.dp).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconAction(R.drawable.ic_arrow_upward, "回到顶部", onTop, tint = pal.onSurfaceVariant, size = 44.dp, iconSize = 22.dp)
                IconAction(
                    R.drawable.ic_tune, "筛选", onFilter,
                    tint = if (store.filterBadge() > 0) pal.primary else pal.onSurfaceVariant,
                    size = 44.dp, iconSize = 22.dp, badge = store.filterBadge(),
                )
                IconAction(viewIcon, "切换视图", { store.cycleView() }, tint = pal.onSurfaceVariant, size = 44.dp, iconSize = 22.dp)
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable { store.tab = MainTab.DOWNLOAD }
                        .testTag("tabDownload"),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(R.drawable.ic_download, "下载", if (showProgress) pal.primary else pal.onSurfaceVariant, size = 22.dp)
                    if (showProgress) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 1.dp, end = 0.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(pal.primary)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text("$pct%", color = pal.onPrimary, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
                IconAction(R.drawable.ic_more_horiz, "更多操作", onMore, tint = pal.onSurfaceVariant, size = 44.dp, iconSize = 22.dp)
                Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(26.dp).background(pal.hairStrong))
                Spacer(Modifier.width(4.dp))
                Surface(
                    onClick = onFind,
                    shape = RoundedCornerShape(999.dp),
                    color = pal.primary,
                    contentColor = pal.onPrimary,
                ) {
                    Row(
                        Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(R.drawable.ic_auto_awesome, null, pal.onPrimary, size = 17.dp)
                        Spacer(Modifier.width(5.dp))
                        Text("找包", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = pal.onPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun DockTab(
    icon: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDot: Boolean = false,
) {
    val pal = LocalPalette.current
    val bg by animateColorAsState(
        targetValue = if (selected) pal.secondaryContainer else Color.Transparent,
        animationSpec = tween(220),
        label = "tabBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) pal.onSecondaryContainer else pal.onSurfaceVariant,
        animationSpec = tween(220),
        label = "tabFg",
    )
    Row(
        modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            AppIcon(icon, null, fg, size = 22.dp)
            if (showDot) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(pal.primary),
                )
            }
        }
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
        )
    }
}