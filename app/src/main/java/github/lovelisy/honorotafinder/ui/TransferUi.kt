package github.lovelisy.honorotafinder.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import github.lovelisy.honorotafinder.R
import github.lovelisy.honorotafinder.data.AppStore
import github.lovelisy.honorotafinder.data.DlFile
import github.lovelisy.honorotafinder.data.DlStatus
import github.lovelisy.honorotafinder.data.DlTask
import github.lovelisy.honorotafinder.data.ExDone
import github.lovelisy.honorotafinder.data.ExPart
import github.lovelisy.honorotafinder.data.ExPhase
import github.lovelisy.honorotafinder.data.ExState
import github.lovelisy.honorotafinder.data.StoragePaths
import github.lovelisy.honorotafinder.data.fmtCount
import github.lovelisy.honorotafinder.data.fmtSize
import github.lovelisy.honorotafinder.data.formatTime
import java.util.Locale
import kotlin.math.roundToInt

private fun fmtSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0) return "—"
    val kb = bytesPerSec / 1024.0
    return if (kb >= 1024) String.format(Locale.US, "%.1f MB/s", kb / 1024) else String.format(Locale.US, "%.0f KB/s", kb)
}

private fun fmtEta(done: Long, total: Long, speed: Long): String {
    if (speed <= 0 || total <= 0 || done >= total) return ""
    val sec = ((total - done) / speed).coerceAtLeast(0)
    return when {
        sec >= 3600 -> String.format(Locale.US, "约 %d 小时 %d 分", sec / 3600, (sec % 3600) / 60)
        sec >= 60 -> String.format(Locale.US, "约 %d 分 %d 秒", sec / 60, sec % 60)
        else -> "约 $sec 秒"
    }
}

@Composable
private fun ProgressBar(progress: Float, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val pal = LocalPalette.current
    val shape = RoundedCornerShape(height / 2)
    Box(modifier.fillMaxWidth().height(height).clip(shape).background(pal.primaryContainer.copy(alpha = if (pal.dark) 0.55f else 0.75f))) {
        if (progress > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(shape)
                    .background(pal.primary),
            )
        }
    }
}

private fun statusLabel(s: DlStatus): String = when (s) {
    DlStatus.PROBING -> "连接中"
    DlStatus.RUNNING -> "下载中"
    DlStatus.PAUSED -> "已暂停"
    DlStatus.DONE -> "已完成"
    DlStatus.FAILED -> "下载失败"
}

// =====================================================================
// 下载页（底部「下载」页签）
// =====================================================================

@Composable
fun DownloadScreen(
    store: AppStore,
    onCopy: (String, String) -> Unit,
    onRequestStorage: () -> Unit,
    onPickFile: () -> Unit,
    onGoHome: () -> Unit,
) {
    if (store.ex.sheetOpen) {
        ParseScreen(store, onCopy, onRequestStorage)
        return
    }
    val task = store.dl.task
    val allFiles = store.dl.files
    val files = if (task?.status == DlStatus.DONE) allFiles.filter { it.file.absolutePath != task.file.absolutePath } else allFiles
    val ex = store.ex.state
    var linkOpen by remember { mutableStateOf(false) }
    var pathOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }

    if (settingsOpen) {
        DlSettingsSheet(store, onDismiss = { settingsOpen = false }, onEditPath = { pathOpen = true })
    }
    if (pathOpen) {
        PathDialog(store, onDismiss = { pathOpen = false }, onRequestStorage = onRequestStorage)
    }
    if (linkOpen) {
        LinkParseDialog(
            onDismiss = { linkOpen = false },
            onConfirm = { url ->
                linkOpen = false
                store.ex.openUrl(url, null)
            },
        )
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        DownloadTopBar(onSettings = { settingsOpen = true })
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("downloadList"),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 116.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "sources") { SourceTiles(onPickFile = onPickFile, onLink = { linkOpen = true }) }
            if (store.ex.hasContent || ex.phase == ExPhase.FAILED) {
                item(key = "resume") {
                    ParseResumeCard(
                        st = ex,
                        onOpen = { store.ex.sheetOpen = true },
                    )
                }
            }
            item(key = "taskhdr") { SectionHead("下载任务", if (task != null) statusLabel(task.status) else null) }
            item(key = "task") {
                if (task != null) ActiveTaskCard(store, task, onRequestStorage = onRequestStorage)
                else EmptyTaskCard(onGoHome)
            }
            if (files.isNotEmpty()) {
                item(key = "fileshdr") { SectionHead("已下载文件", "${files.size} 个") }
                items(files, key = { it.file.absolutePath }) { f ->
                    DownloadedRow(
                        f = f,
                        onParse = { store.ex.open(f.file, f.version) },
                        onDelete = { store.dl.deleteFile(f) },
                    )
                }
            }
        }
    }
}

/** 下载页顶栏：标题 + 右上角设置齿轮（线程数 / 保存位置）。 */
@Composable
private fun DownloadTopBar(onSettings: () -> Unit) {
    val pal = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("下载与解析", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
            Spacer(Modifier.height(1.dp))
            Text("多连接下载 · payload 分区提取", fontSize = 11.sp, color = pal.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(pal.panel)
                .border(1.dp, pal.hair, CircleShape)
                .clickable(onClick = onSettings)
                .testTag("dlSettings"),
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(R.drawable.ic_settings, "下载设置", pal.onSurfaceVariant, size = 20.dp)
        }
    }
}

/** 两个并排的解析入口：本地包 / 直链。 */
@Composable
private fun SourceTiles(onPickFile: () -> Unit, onLink: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SourceTile(
            icon = R.drawable.ic_folder_open,
            title = "本地包解析",
            sub = "OTA ZIP / payload",
            tag = "pickLocal",
            emphasized = false,
            onClick = onPickFile,
            modifier = Modifier.weight(1f),
        )
        SourceTile(
            icon = R.drawable.ic_link,
            title = "直链解析",
            sub = "只读清单再提取",
            tag = "pickLink",
            emphasized = true,
            onClick = onLink,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SourceTile(
    icon: Int,
    title: String,
    sub: String,
    tag: String,
    emphasized: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pal = LocalPalette.current
    PanelCard(
        modifier = modifier.clip(PanelShape).clickable(onClick = onClick).testTag(tag),
        padding = PaddingValues(13.dp),
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(if (emphasized) pal.primaryContainer else pal.panel2),
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(icon, null, if (emphasized) pal.onPrimaryContainer else pal.primary, size = 18.dp)
        }
        Spacer(Modifier.height(9.dp))
        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = pal.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(sub, fontSize = 10.5.sp, color = pal.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 粘贴 OTA 直链后直接远程解析（不下载整包）。 */
@Composable
private fun LinkParseDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val pal = LocalPalette.current
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    fun submit() {
        val u = url.trim()
        when {
            u.isEmpty() -> error = "请粘贴 OTA 全量包直链"
            !u.startsWith("http://") && !u.startsWith("https://") -> error = "链接需要以 http:// 或 https:// 开头"
            else -> onConfirm(u)
        }
    }
    CenterDialog(onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(999.dp), color = pal.secondaryContainer) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        AppIcon(R.drawable.ic_link, null, pal.onSecondaryContainer, size = 14.dp)
                        Text("链接解析", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = pal.onSecondaryContainer)
                    }
                }
                Spacer(Modifier.weight(1f))
                IconAction(R.drawable.ic_close, "关闭链接解析", onDismiss, tint = pal.onSurfaceVariant, size = 34.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(12.dp))
            Text("输入 OTA 全量包直链", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(
                "支持 http/https 直链（如 update_full_base.zip 或 payload.bin）。解析只读取包内清单，不会下载整个文件；随后勾选需要提取的分区，只下载所选部分。",
                fontSize = 12.5.sp, lineHeight = 19.sp, color = pal.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            SearchField(
                value = url,
                onValueChange = { url = it; error = null },
                placeholder = "https://.../update_full_base.zip",
                modifier = Modifier.fillMaxWidth().testTag("linkInput"),
                onClear = { url = ""; error = null },
                leadingIcon = R.drawable.ic_link,
                fontSize = 13f,
                imeAction = ImeAction.Go,
                onImeAction = { submit() },
            )
            if (error != null) {
                Spacer(Modifier.height(6.dp))
                Text(error!!, fontSize = 11.5.sp, color = pal.error)
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("取消", onClick = onDismiss, kind = BtnKind.TONAL, modifier = Modifier.weight(1f))
                PButton("解析", onClick = { submit() }, icon = R.drawable.ic_auto_awesome, modifier = Modifier.weight(1f).testTag("linkConfirm"))
            }
        }
    }
}

@Composable
private fun ParseResumeCard(st: ExState, onOpen: () -> Unit) {
    val pal = LocalPalette.current
    PanelCard(
        modifier = Modifier.fillMaxWidth().clip(PanelShape).clickable(onClick = onOpen).testTag("resumeParse"),
        padding = PaddingValues(11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(pal.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_layers, null, pal.onPrimaryContainer, size = 18.dp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when (st.phase) {
                        ExPhase.PARSING -> "正在解析 · ${st.fileName}"
                        ExPhase.RUNNING -> "正在提取 · ${st.current ?: st.fileName}"
                        ExPhase.DONE -> "上次解析 · ${st.fileName}"
                        else -> "继续解析 · ${st.fileName}"
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = pal.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when (st.phase) {
                        ExPhase.PARSING -> "读取 payload 清单中"
                        ExPhase.RUNNING -> "${(st.overall * 100).roundToInt()}% · ${fmtSize(st.bytesDone)} / ${fmtSize(st.bytesTotal)}"
                        else -> "${st.partitions.size} 个分区 · 可提取 ${st.supportedCount} 个"
                    },
                    fontSize = 10.5.sp,
                    color = pal.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(6.dp))
            Tag("打开", bg = pal.panel2, fg = pal.primary)
        }
    }
}

@Composable
private fun SectionHead(title: String, trailing: String?) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(3.dp, 13.dp).clip(RoundedCornerShape(2.dp)).background(pal.primary))
        Spacer(Modifier.width(6.dp))
        Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = pal.onSurface, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, fontSize = 10.5.sp, color = pal.onSurfaceVariant)
    }
}

@Composable
private fun EmptyTaskCard(onGoHome: () -> Unit) {
    val pal = LocalPalette.current
    PanelCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 16.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(pal.panel2),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_download, null, pal.onSurfaceVariant, size = 20.dp)
            }
            Spacer(Modifier.height(8.dp))
            Text("还没有下载任务", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = pal.onSurface)
            Spacer(Modifier.height(3.dp))
            Text("在列表页点「下载」，或用上方入口直接解析", fontSize = 11.sp, color = pal.onSurfaceVariant, textAlign = TextAlign.Center, lineHeight = 16.sp)
            Spacer(Modifier.height(10.dp))
            PButton("去列表找包", onClick = onGoHome, kind = BtnKind.TONAL, dense = true, icon = R.drawable.ic_package_2)
        }
    }
}

@Composable
private fun ActiveTaskCard(store: AppStore, t: DlTask, onRequestStorage: () -> Unit) {
    val pal = LocalPalette.current
    val percentInt = (t.percent * 100).roundToInt()
    val errorStatus = t.status == DlStatus.FAILED
    val activeStatus = t.status == DlStatus.RUNNING || t.status == DlStatus.PROBING
    PanelCard(Modifier.fillMaxWidth().testTag("activeTask"), padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    t.version,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = pal.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "#${t.vid} · ${t.fileName}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = pal.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Tag(
                when (t.status) {
                    DlStatus.PROBING -> "连接服务器"
                    DlStatus.RUNNING -> if (t.resumed) "下载中 · 已续传" else "下载中"
                    DlStatus.PAUSED -> "已暂停"
                    DlStatus.DONE -> "已完成"
                    DlStatus.FAILED -> "下载失败"
                },
                bg = when {
                    errorStatus -> pal.errorContainer
                    t.status == DlStatus.DONE -> pal.primaryContainer
                    activeStatus -> pal.primaryContainer.copy(alpha = if (pal.dark) 0.5f else 0.75f)
                    else -> pal.panel2
                },
                fg = when {
                    errorStatus -> pal.error
                    t.status == DlStatus.DONE || activeStatus -> pal.onPrimaryContainer
                    else -> pal.onSurfaceVariant
                },
            )
        }
        Spacer(Modifier.height(13.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                when (t.status) {
                    DlStatus.DONE -> "100%"
                    DlStatus.PROBING -> "…"
                    else -> "$percentInt%"
                },
                fontSize = 38.sp,
                fontWeight = FontWeight.Bold,
                color = pal.onSurface,
            )
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                when (t.status) {
                    DlStatus.RUNNING -> {
                        Text(fmtSpeed(t.speed), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.primary)
                        val eta = fmtEta(t.done, t.total, t.speed)
                        if (eta.isNotEmpty()) {
                            Spacer(Modifier.height(1.dp))
                            Text(eta, fontSize = 10.5.sp, color = pal.onSurfaceVariant)
                        }
                    }
                    DlStatus.PROBING -> Text("连接中…", fontSize = 11.sp, color = pal.onSurfaceVariant)
                    DlStatus.DONE -> Text("已保存到本地", fontSize = 11.sp, color = pal.onSurfaceVariant)
                    DlStatus.PAUSED -> {
                        Text("继续可断点续传", fontSize = 11.sp, color = pal.onSurfaceVariant)
                        Spacer(Modifier.height(1.dp))
                        Text("进度已保存", fontSize = 10.sp, color = pal.onSurfaceVariant)
                    }
                    DlStatus.FAILED -> Text("下载失败", fontSize = 11.sp, color = pal.error)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        ProgressBar(if (t.status == DlStatus.PROBING) 0f else t.percent, height = 9.dp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (t.total > 0) "${fmtSize(t.done)} / ${fmtSize(t.total)}" else fmtSize(t.done.coerceAtLeast(0)),
                fontSize = 11.5.sp,
                color = pal.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            val trailing = when {
                t.status == DlStatus.DONE -> null
                t.connections > 0 && t.total > 0 -> "${t.connections} 连接 · 剩余 ${fmtSize((t.total - t.done).coerceAtLeast(0))}"
                t.connections > 0 -> "${t.connections} 连接"
                t.total > 0 -> "剩余 ${fmtSize((t.total - t.done).coerceAtLeast(0))}"
                else -> null
            }
            if (trailing != null) Text(trailing, fontSize = 10.5.sp, color = pal.onSurfaceVariant, maxLines = 1)
        }
        if (t.error != null && t.status == DlStatus.FAILED) {
            Spacer(Modifier.height(9.dp))
            Text(
                "失败原因：${t.error}",
                fontSize = 12.sp,
                color = pal.error,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pal.errorContainer.copy(alpha = 0.6f)).padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        when (t.status) {
            DlStatus.PROBING, DlStatus.RUNNING -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("暂停", onClick = { store.dl.pause() }, icon = R.drawable.ic_pause, kind = BtnKind.TONAL, modifier = Modifier.weight(1f))
                PButton("取消下载", onClick = { store.dl.cancel() }, kind = BtnKind.OUTLINED, modifier = Modifier.weight(1f))
            }
            DlStatus.PAUSED -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("继续下载", onClick = { store.dl.resume() }, icon = R.drawable.ic_play_arrow, modifier = Modifier.weight(1f))
                PButton("取消", onClick = { store.dl.cancel() }, kind = BtnKind.OUTLINED, modifier = Modifier.weight(1f))
            }
            DlStatus.FAILED -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("重试", onClick = { store.dl.resume() }, icon = R.drawable.ic_refresh, modifier = Modifier.weight(1f))
                PButton("取消", onClick = { store.dl.cancel() }, kind = BtnKind.OUTLINED, modifier = Modifier.weight(1f))
            }
            DlStatus.DONE -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton(
                    "解析分区",
                    onClick = { store.ex.open(t.file, t.version) },
                    icon = R.drawable.ic_layers,
                    modifier = Modifier.weight(1f).testTag("parseFromTask"),
                )
                PButton("删除", onClick = { store.dl.deleteFiles() }, kind = BtnKind.OUTLINED, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** 下载设置面板：线程数与保存位置，从下载页右上角齿轮进入。 */
@Composable
private fun DlSettingsSheet(store: AppStore, onDismiss: () -> Unit, onEditPath: () -> Unit) {
    val pal = LocalPalette.current
    BottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.88f) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("dlSettingsSheet")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(pal.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(R.drawable.ic_settings, null, pal.onSecondaryContainer, size = 19.dp)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("下载设置", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
                    Text("线程数与保存位置，改动立即生效", fontSize = 11.5.sp, color = pal.onSurfaceVariant)
                }
                IconAction(R.drawable.ic_close, "关闭下载设置", onDismiss, tint = pal.onSurfaceVariant, size = 34.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(12.dp))
            ThreadCard(store)
            Spacer(Modifier.height(10.dp))
            PathCard(store, onClick = onEditPath)
            Spacer(Modifier.height(12.dp))
            PButton("完成", onClick = onDismiss, icon = R.drawable.ic_check, modifier = Modifier.fillMaxWidth().testTag("dlSettingsDone"))
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ThreadCard(store: AppStore) {
    val pal = LocalPalette.current
    val conns = store.dl.conns
    PanelCard(Modifier.fillMaxWidth().testTag("threadCard"), padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(pal.panel2),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_device_hub, null, pal.primary, size = 18.dp)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text("下载线程数", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = pal.onSurface)
                Text("并发连接 1–256，运行中调整即时生效", fontSize = 10.5.sp, color = pal.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Text("$conns", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = pal.primary)
            Text(" 线程", fontSize = 11.sp, color = pal.onSurfaceVariant)
        }
        ThreadSlider(
            value = conns,
            onChange = { store.dl.setThreads(it) },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (n in listOf(8, 16, 32, 64, 128, 256)) {
                FilterChip(
                    selected = conns == n,
                    onClick = { store.dl.setThreads(n) },
                    modifier = Modifier.testTag("connPreset_$n"),
                ) {
                    Text("$n", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "分块 1–4 MiB 自适应；线程数越高越吃带宽，服务器限速时提升有限。已完成的分块不会重下。",
            fontSize = 10.5.sp,
            lineHeight = 15.sp,
            color = pal.onSurfaceVariant,
        )
    }
}

@Composable
private fun PathCard(store: AppStore, onClick: () -> Unit) {
    val pal = LocalPalette.current
    val info = store.dl.dirInfo
    PanelCard(
        modifier = Modifier.fillMaxWidth().clip(PanelShape).clickable(onClick = onClick).testTag("pathCard"),
        padding = PaddingValues(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(if (info.fallback) pal.errorContainer else pal.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_folder_open, null, if (info.fallback) pal.error else pal.onPrimaryContainer, size = 18.dp)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("保存位置", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = pal.onSurface)
                    Spacer(Modifier.width(6.dp))
                    Tag(
                        if (info.custom) "自定义" else "默认",
                        bg = if (info.custom) pal.primaryContainer.copy(alpha = if (pal.dark) 0.55f else 0.8f) else pal.panel2,
                        fg = if (info.custom) pal.onPrimaryContainer else pal.onSurfaceVariant,
                    )
                    if (info.fallback) {
                        Spacer(Modifier.width(4.dp))
                        Tag("待授权", bg = pal.errorContainer, fg = pal.error)
                    }
                }
                Text(
                    if (info.fallback) "公共目录暂不可写，先存到应用私有目录" else "下载的 OTA 包保存到此目录",
                    fontSize = 10.5.sp,
                    color = if (info.fallback) pal.error else pal.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Tag("修改", bg = pal.panel2, fg = pal.primary)
        }
        Spacer(Modifier.height(9.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(pal.field)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Text(
                info.path,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
                color = if (info.fallback) pal.onSurfaceVariant else pal.onSurface,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                modifier = Modifier.testTag("pathValue"),
            )
        }
    }
}

/** 自定义下载路径：直接输入绝对路径，或呼出系统文件管理器选文件夹。 */
@Composable
private fun PathDialog(store: AppStore, onDismiss: () -> Unit, onRequestStorage: () -> Unit) {
    val pal = LocalPalette.current
    val info = store.dl.dirInfo
    var path by remember { mutableStateOf(info.wantPath.trimEnd('/').ifEmpty { "/" }) }
    var error by remember { mutableStateOf<String?>(null) }
    val defaultPath = remember { StoragePaths.defaultDownloadDir() }

    fun fail(err: String) {
        path = path.trim()
        error = err
    }

    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val p = StoragePaths.treeUriToPath(uri)
            if (p == null) {
                error = "仅支持本机存储目录（内部存储 / SD 卡）"
            } else {
                path = p
                val err = store.dl.setDir(p)
                if (err == null) {
                    onDismiss()
                    store.snack("下载路径已设为 ${store.dl.dirInfo.path}")
                } else {
                    fail(err)
                }
            }
        }
    }

    fun save() {
        val t = path.trim()
        if (t.isEmpty()) {
            store.dl.resetDir()
            onDismiss()
            store.snack("已恢复默认下载路径 ${store.dl.dirInfo.path}")
            return
        }
        val err = store.dl.setDir(t)
        if (err == null) {
            onDismiss()
            store.snack("下载路径已设为 ${store.dl.dirInfo.path}")
        } else {
            fail(err)
        }
    }

    CenterDialog(onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(999.dp), color = pal.secondaryContainer) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        AppIcon(R.drawable.ic_folder_open, null, pal.onSecondaryContainer, size = 14.dp)
                        Text("保存位置", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = pal.onSecondaryContainer)
                    }
                }
                Spacer(Modifier.weight(1f))
                IconAction(R.drawable.ic_close, "关闭路径设置", onDismiss, tint = pal.onSurfaceVariant, size = 34.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(12.dp))
            Text("自定义下载路径", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(
                "默认保存到公共 Download 目录（$defaultPath/）。可直接输入绝对路径，或用文件管理器选文件夹；修改只影响之后新建的任务。",
                fontSize = 12.5.sp, lineHeight = 19.sp, color = pal.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            SearchField(
                value = path,
                onValueChange = { path = it; error = null },
                placeholder = "${defaultPath}/",
                modifier = Modifier.fillMaxWidth().testTag("pathInput"),
                onClear = { path = ""; error = null },
                leadingIcon = R.drawable.ic_folder_open,
                fontSize = 12.5f,
                imeAction = ImeAction.Done,
                onImeAction = { save() },
            )
            if (info.fallback) {
                Spacer(Modifier.height(9.dp))
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pal.errorContainer.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 9.dp),
                ) {
                    Text(
                        "没有「所有文件访问」权限时无法写入公共目录，当前暂时保存到应用私有目录：${info.path}",
                        fontSize = 11.sp, lineHeight = 16.sp, color = pal.error,
                    )
                    Spacer(Modifier.height(6.dp))
                    PButton("去授权", onClick = onRequestStorage, icon = R.drawable.ic_verified, dense = true, modifier = Modifier.testTag("pathGrant"))
                }
            }
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error!!, fontSize = 11.5.sp, lineHeight = 16.sp, color = pal.error, modifier = Modifier.testTag("pathError"))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton(
                    "文件管理器选择",
                    onClick = { runCatching { treePicker.launch(null) }.onFailure { error = "无法打开文件管理器" } },
                    icon = R.drawable.ic_folder_open,
                    kind = BtnKind.TONAL,
                    dense = true,
                    modifier = Modifier.weight(1f).testTag("pathPickTree"),
                )
                PButton(
                    "恢复默认",
                    onClick = {
                        store.dl.resetDir()
                        onDismiss()
                        store.snack("已恢复默认下载路径 ${store.dl.dirInfo.path}")
                    },
                    kind = BtnKind.OUTLINED,
                    dense = true,
                    modifier = Modifier.weight(1f).testTag("pathReset"),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("取消", onClick = onDismiss, kind = BtnKind.TONAL, modifier = Modifier.weight(1f))
                PButton("保存", onClick = { save() }, icon = R.drawable.ic_check, modifier = Modifier.weight(1f).testTag("pathSave"))
            }
        }
    }
}

/** 1–256 线程滑杆（自绘细轨 + 圆形滑块，比 M3 默认竖条滑块更顺手）。 */
@Composable
private fun ThreadSlider(value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val pal = LocalPalette.current
    val density = LocalDensity.current
    val padPx = with(density) { 10.dp.toPx() }
    var widthPx by remember { mutableStateOf(0f) }
    fun update(x: Float) {
        if (widthPx <= 0f) return
        val usable = (widthPx - padPx * 2).coerceAtLeast(1f)
        val f = ((x - padPx) / usable).coerceIn(0f, 1f)
        onChange(1 + (f * 255f).roundToInt())
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(Unit) { detectTapGestures { update(it.x) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> update(change.position.x); change.consume() } }
            .testTag("connSlider"),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val h = 6.dp.toPx()
            val cy = size.height / 2f
            val trackW = (size.width - padPx * 2).coerceAtLeast(1f)
            val f = ((value - 1) / 255f).coerceIn(0f, 1f)
            val track = pal.primaryContainer.copy(alpha = if (pal.dark) 0.5f else 0.8f)
            drawRoundRect(color = track, topLeft = Offset(padPx, cy - h / 2f), size = Size(trackW, h), cornerRadius = CornerRadius(h / 2f))
            if (f > 0f) {
                drawRoundRect(color = pal.primary, topLeft = Offset(padPx, cy - h / 2f), size = Size(trackW * f, h), cornerRadius = CornerRadius(h / 2f))
            }
            val cx = padPx + trackW * f
            drawCircle(color = pal.panel, radius = 11.dp.toPx(), center = Offset(cx, cy))
            drawCircle(color = pal.primary, radius = 8.dp.toPx(), center = Offset(cx, cy))
        }
    }
}

@Composable
private fun DownloadedRow(f: DlFile, onParse: () -> Unit, onDelete: () -> Unit) {
    val pal = LocalPalette.current
    PanelCard(
        modifier = Modifier.fillMaxWidth().testTag("fileRow_${f.name}"),
        padding = PaddingValues(start = 11.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(pal.panel2),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_inventory_2, null, pal.onSurfaceVariant, size = 18.dp)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(f.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, color = pal.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text("${fmtSize(f.size)} · ${formatTime(f.mtime)}", fontSize = 10.5.sp, color = pal.onSurfaceVariant, maxLines = 1)
            }
            Spacer(Modifier.width(4.dp))
            PButton("解析", onClick = onParse, icon = R.drawable.ic_layers, dense = true)
            IconAction(R.drawable.ic_delete, "删除 ${f.name}", onDelete, tint = pal.onSurfaceVariant, size = 34.dp, iconSize = 18.dp)
        }
    }
}

// =====================================================================
// 解析页（下载页内的二级页面）
// =====================================================================

@Composable
fun ParseScreen(store: AppStore, onCopy: (String, String) -> Unit, onRequestStorage: () -> Unit) {
    val pal = LocalPalette.current
    val st = store.ex.state
    val close: () -> Unit = { store.ex.closeSheet() }
    BackHandler {
        if (st.phase == ExPhase.RUNNING) store.snack("正在提取，可先取消或等待完成") else close()
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().testTag("parseScreen")) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(R.drawable.ic_arrow_back, "返回下载列表", close, tint = pal.onSurface, size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(2.dp))
            Column(Modifier.weight(1f)) {
                Text("解析 payload", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
                Text(
                    st.fileName.ifEmpty { "等待选择文件" },
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = pal.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconAction(R.drawable.ic_close, "关闭解析面板", { store.ex.dismiss() }, tint = pal.onSurfaceVariant, size = 38.dp, iconSize = 18.dp)
        }

        when {
            st.phase == ExPhase.PARSING -> Column(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (st.remote) "正在从链接读取 payload 清单…" else "正在读取 payload 清单…",
                    fontSize = 14.sp, fontWeight = FontWeight.Medium, color = pal.onSurface,
                )
                Spacer(Modifier.height(12.dp))
                ProgressBar(0.35f)
                Spacer(Modifier.height(10.dp))
                Text(
                    st.fileName + if (st.fileSize > 0) " · ${fmtSize(st.fileSize)}" else "",
                    fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = pal.onSurfaceVariant,
                )
                if (st.remote) {
                    Spacer(Modifier.height(6.dp))
                    Text("只读取 ZIP 目录与清单，不下载整包", fontSize = 10.5.sp, color = pal.onSurfaceVariant)
                }
            }

            st.phase == ExPhase.FAILED && st.partitions.isEmpty() -> Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp)) {
                Spacer(Modifier.height(12.dp))
                PanelCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(R.drawable.ic_close, null, pal.error, size = 18.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("无法解析这个文件", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        st.error ?: "未知错误",
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = pal.error,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pal.errorContainer.copy(alpha = 0.55f)).padding(10.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "支持标准 A/B 全量 OTA ZIP（payload.bin 以 STORED 存放，支持 ZIP64 与带注释的包）或裸 payload.bin；增量包与加密包无法解析。",
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = pal.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.weight(1f))
                PButton("返回下载列表", onClick = close, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }

            else -> {
                var search by remember { mutableStateOf("") }
                val q = search.trim()
                val shown = remember(st.partitions, q) {
                    if (q.isEmpty()) st.partitions
                    else st.partitions.filter { it.name.contains(q, true) || it.opSummary.contains(q, true) }
                }
                Column(Modifier.fillMaxWidth().weight(1f)) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f).testTag("partList"),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "info") { FirmwareInfoCard(st) }
                        item(key = "outdir") { OutDirBar(st, onRequestStorage) }
                        if (st.phase == ExPhase.READY || st.phase == ExPhase.RUNNING) {
                            item(key = "search") {
                                SearchField(
                                    value = search,
                                    onValueChange = { search = it },
                                    placeholder = "搜索分区，如 boot / system / vendor",
                                    modifier = Modifier.fillMaxWidth().testTag("partSearch"),
                                    onClear = { search = "" },
                                    fontSize = 13.5f,
                                    imeAction = ImeAction.Done,
                                )
                            }
                            item(key = "selhdr") { SelectionHeader(store, st) }
                        }
                        if (shown.isEmpty()) {
                            item(key = "empty") {
                                Text(
                                    "没有匹配「$q」的分区",
                                    fontSize = 12.sp,
                                    color = pal.onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        } else {
                            items(shown, key = { it.name }) { p -> PartRow(store, p, st) }
                        }
                    }
                    ParseActionBar(store, st, onCopy = onCopy)
                }
            }
        }
    }
}

@Composable
private fun FirmwareInfoCard(st: ExState) {
    val pal = LocalPalette.current
    PanelCard(Modifier.fillMaxWidth(), padding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(pal.panel2),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_inventory_2, null, pal.primary, size = 17.dp)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text("固件信息", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
                Text("${fmtSize(st.fileSize)} · ${st.partitions.size} 个分区", fontSize = 10.5.sp, color = pal.onSurfaceVariant)
            }
            if (st.remote) {
                Tag("远程链接", bg = pal.primaryContainer.copy(alpha = if (pal.dark) 0.55f else 0.8f), fg = pal.onPrimaryContainer)
                if (st.payloadVersion > 0) Spacer(Modifier.width(5.dp))
            }
            if (st.payloadVersion > 0) Tag("payload v${st.payloadVersion}", bg = pal.panel2, fg = pal.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoCell("系统版本", if (st.androidVersion.isNotEmpty()) "Android ${st.androidVersion}" else "未知", Modifier.weight(1f))
            InfoCell("安全补丁", st.securityPatch.ifEmpty { "未知" }, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoCell("可提取分区", "${st.supportedCount} / ${st.partitions.size}", Modifier.weight(1f))
            InfoCell("块大小", if (st.blockSize > 0) "${fmtCount(st.blockSize)} 字节" else "未知", Modifier.weight(1f))
        }
        if (st.fingerprint.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("构建指纹", fontSize = 10.sp, color = pal.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
            Text(
                st.fingerprint,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                fontFamily = FontFamily.Monospace,
                color = pal.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (st.manifestSize > 0) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Tag("清单 ${fmtSize(st.manifestSize)}", bg = pal.panel2, fg = pal.onSurfaceVariant)
                if (st.partitions.any { !it.supported }) {
                    Tag("含不可提取分区 ${st.partitions.count { !it.supported }} 个", bg = pal.errorContainer, fg = pal.error)
                }
            }
        }
    }
}

@Composable
private fun InfoCell(label: String, value: String, modifier: Modifier = Modifier) {
    val pal = LocalPalette.current
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(pal.panel2).padding(horizontal = 9.dp, vertical = 7.dp),
    ) {
        Text(label, fontSize = 9.5.sp, color = pal.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pal.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun OutDirBar(st: ExState, onRequestStorage: () -> Unit) {
    val pal = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(pal.panel2).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(R.drawable.ic_folder_open, null, pal.onSurfaceVariant, size = 15.dp)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (st.publicOut) "输出目录 · Download/HonorOtaFinder/${folderTag(st.outDir)}" else "输出目录（应用目录）",
                fontSize = 10.5.sp,
                color = pal.onSurfaceVariant,
            )
            Text(st.outDir, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, color = pal.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!st.publicOut && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && st.phase != ExPhase.RUNNING) {
            Spacer(Modifier.width(6.dp))
            PButton("存到 Download", onClick = onRequestStorage, kind = BtnKind.TONAL, dense = true)
        }
    }
}

@Composable
private fun SelectionHeader(store: AppStore, st: ExState) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "分区（已选 ${st.selectedParts.size} 个 · ${fmtSize(st.selectedBytes)}）",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = pal.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (st.phase == ExPhase.READY) {
            PButton("仅 boot", onClick = { store.ex.selectBoot() }, kind = BtnKind.TEXT, dense = true)
            PButton("全选", onClick = { store.ex.selectAll() }, kind = BtnKind.TEXT, dense = true)
            PButton("清空", onClick = { store.ex.selectNone() }, kind = BtnKind.TEXT, dense = true)
        }
    }
}

@Composable
private fun PartRow(store: AppStore, p: ExPart, st: ExState) {
    val pal = LocalPalette.current
    val res: ExDone? = st.results.lastOrNull { it.name == p.name }
    val running = st.phase == ExPhase.RUNNING && st.current == p.name
    val selected = p.name in st.selected
    val selectable = st.phase == ExPhase.READY && p.supported
    val bg = when {
        running -> pal.primaryContainer.copy(alpha = if (pal.dark) 0.5f else 0.7f)
        selected && st.phase == ExPhase.READY && p.supported -> pal.primaryContainer.copy(alpha = if (pal.dark) 0.4f else 0.6f)
        else -> pal.panel2
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .clickable(enabled = selectable) { store.ex.toggle(p.name) }
            .padding(horizontal = 10.dp, vertical = 9.dp)
            .testTag("part_${p.name}"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                st.phase == ExPhase.READY -> CheckMark(checked = selected && p.supported, enabled = p.supported)
                res != null && res.error == null -> StatusDot(
                    icon = if (res.verified == false) R.drawable.ic_close else R.drawable.ic_check,
                    tint = if (res.verified == false) pal.error else pal.primary,
                    bg = if (res.verified == false) pal.errorContainer else pal.primaryContainer,
                )
                res?.error != null -> StatusDot(R.drawable.ic_close, pal.error, pal.errorContainer)
                running -> StatusDot(R.drawable.ic_download, pal.primary, pal.primaryContainer)
                else -> StatusDot(if (p.supported) R.drawable.ic_layers else R.drawable.ic_close, if (p.supported) pal.onSurfaceVariant else pal.error, pal.panel)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        p.name,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = if (p.supported) pal.onSurface else pal.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (p.hasHash) {
                        Spacer(Modifier.width(5.dp))
                        Tag("SHA-256", bg = pal.panel, fg = pal.onSurfaceVariant, fontSize = 9f)
                    }
                    if (!p.supported) {
                        Spacer(Modifier.width(5.dp))
                        Tag("不可提取", bg = pal.errorContainer, fg = pal.error, fontSize = 9f)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "${fmtSize(p.size)} · ${p.ops} 个操作 · ${p.opSummary.ifEmpty { "—" }}",
                    fontSize = 10.5.sp,
                    color = pal.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!p.supported && p.reason != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(p.reason, fontSize = 10.sp, color = pal.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (running) {
                    Spacer(Modifier.height(5.dp))
                    ProgressBar(st.partProgress, height = 4.dp)
                    Spacer(Modifier.height(3.dp))
                    Text("提取中 ${(st.partProgress * 100).roundToInt()}%", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = pal.primary)
                }
                if (res != null) {
                    Spacer(Modifier.height(2.dp))
                    val ok = res.error == null && res.verified != false
                    Text(
                        when {
                            res.error != null -> "失败：${res.error}"
                            res.verified == true -> "已提取并校验通过 · ${res.path}"
                            res.verified == false -> "已提取但校验失败 · ${res.path}"
                            else -> "已提取 · ${res.path}"
                        },
                        fontSize = 10.sp,
                        color = if (ok) pal.onSurfaceVariant else pal.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            when {
                running -> Text("${(st.partProgress * 100).roundToInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = pal.primary)
                st.phase == ExPhase.READY && p.supported -> PButton(
                    "提取",
                    onClick = { store.ex.startSingle(p.name) },
                    kind = BtnKind.TONAL,
                    dense = true,
                    modifier = Modifier.testTag("extract_${p.name}"),
                )
                res != null && res.error == null -> Tag(
                    if (res.verified == false) "校验失败" else if (res.verified == true) "校验通过" else "已提取",
                    bg = if (res.verified == false) pal.errorContainer else pal.primaryContainer,
                    fg = if (res.verified == false) pal.error else pal.onPrimaryContainer,
                    fontSize = 9f,
                )
                !p.supported -> Tag("增量", bg = pal.errorContainer.copy(alpha = 0.7f), fg = pal.error, fontSize = 9f)
                else -> Unit
            }
        }
    }
}

@Composable
private fun StatusDot(icon: Int, tint: Color, bg: Color) {
    Box(Modifier.size(20.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        AppIcon(icon, null, tint, size = 12.dp)
    }
}

@Composable
private fun ParseActionBar(store: AppStore, st: ExState, onCopy: (String, String) -> Unit) {
    val pal = LocalPalette.current
    Surface(
        modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
        color = pal.panel,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        border = BorderStroke(1.dp, pal.hair),
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            when (st.phase) {
                ExPhase.READY -> {
                    PButton(
                        "提取 ${st.selectedParts.size} 个分区（${fmtSize(st.selectedBytes)}）",
                        onClick = { store.ex.start() },
                        icon = R.drawable.ic_download,
                        enabled = st.selectedParts.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (!st.publicOut && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                            "点分区右侧「提取」可单独提取；勾选后可批量。当前保存到应用目录，授权「所有文件访问」可存到公共 Download/HonorOtaFinder"
                        else if (!st.publicOut)
                            "点分区右侧「提取」可单独提取；勾选后可批量。输出在应用目录 Android/data 下"
                        else "点分区右侧「提取」可单独提取；勾选后可批量。输出目录可复制路径后用文件管理器打开",
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        color = pal.onSurfaceVariant,
                    )
                }
                ExPhase.RUNNING -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("正在提取：${st.current ?: "…"}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = pal.onSurface, modifier = Modifier.weight(1f))
                        Text("${(st.overall * 100).roundToInt()}%", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = pal.primary)
                    }
                    Spacer(Modifier.height(6.dp))
                    ProgressBar(st.overall, height = 9.dp)
                    Spacer(Modifier.height(5.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${fmtSize(st.bytesDone)} / ${fmtSize(st.bytesTotal)}", fontSize = 11.sp, color = pal.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        Text("${st.current ?: ""} ${(st.partProgress * 100).roundToInt()}%", fontSize = 11.sp, color = pal.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(8.dp))
                    PButton("取消提取", onClick = { store.ex.cancel() }, kind = BtnKind.OUTLINED, modifier = Modifier.fillMaxWidth())
                }
                ExPhase.DONE -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "提取完成 · ${st.results.count { it.error == null }} 个分区",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = pal.primary,
                            )
                            Text(
                                "校验通过 ${st.results.count { it.verified == true }} 个 · ${folderTag(st.outDir)}",
                                fontSize = 10.5.sp,
                                color = pal.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        PButton("再选分区", onClick = { store.ex.backToReady() }, kind = BtnKind.TEXT, dense = true)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PButton("复制目录", onClick = { onCopy(st.outDir, "输出目录") }, icon = R.drawable.ic_content_copy, kind = BtnKind.OUTLINED, modifier = Modifier.weight(1f))
                        PButton("完成", onClick = { store.ex.closeSheet() }, modifier = Modifier.weight(1f))
                    }
                }
                ExPhase.FAILED -> {
                    if (st.error != null) {
                        Text(
                            "提取中断：${st.error}",
                            fontSize = 11.5.sp,
                            color = pal.error,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pal.errorContainer.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PButton("复制目录", onClick = { onCopy(st.outDir, "输出目录") }, icon = R.drawable.ic_content_copy, kind = BtnKind.OUTLINED, modifier = Modifier.weight(1f))
                        PButton("返回选择", onClick = { store.ex.backToReady() }, modifier = Modifier.weight(1f))
                    }
                }
                else -> Unit
            }
        }
    }
}

private fun folderTag(path: String): String = path.substringAfter("HonorOtaFinder/", "").ifEmpty { path.substringAfterLast('/') }

@Composable
private fun CheckMark(checked: Boolean, enabled: Boolean) {
    val pal = LocalPalette.current
    val bg = when {
        !enabled -> pal.field.copy(alpha = 0.6f)
        checked -> pal.primary
        else -> Color.Transparent
    }
    val borderColor = when {
        !enabled -> pal.outlineVariant.copy(alpha = 0.6f)
        checked -> pal.primary
        else -> pal.outline
    }
    Box(
        Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(bg).border(1.5.dp, borderColor, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) AppIcon(R.drawable.ic_check, null, pal.onPrimary, size = 13.dp)
    }
}
