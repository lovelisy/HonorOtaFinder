package github.lovelisy.honorotafinder.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import github.lovelisy.honorotafinder.R
import github.lovelisy.honorotafinder.data.MirrorProbe
import github.lovelisy.honorotafinder.data.ProbeState
import github.lovelisy.honorotafinder.data.UpdateController
import github.lovelisy.honorotafinder.data.UpdatePhase
import github.lovelisy.honorotafinder.data.UpdateSources
import github.lovelisy.honorotafinder.data.UpdateState
import github.lovelisy.honorotafinder.data.UpdateUtil
import java.io.File

/**
 * 强制更新弹窗：检测到 GitHub 有新版本时展示，不能取消、不能返回/点击外部关闭。
 * 流程：立即更新 → 并测各下载源速度 → 选最快镜像下载 → 安装更新。
 */
@Composable
fun UpdateDialog(ctrl: UpdateController, onInstall: (File) -> Unit) {
    val state = ctrl.state
    val info = state.info ?: return
    val pal = LocalPalette.current
    val phase = state.phase

    Dialog(
        // 强制更新：不接受任何关闭操作
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        // 遮罩铺满整个窗口（含系统栏），不再因外层 padding 漏出四边
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                val maxCard = maxHeight
                Surface(
                    modifier = Modifier.widthIn(max = 440.dp).heightIn(max = maxCard).testTag("updateDialog"),
                    shape = RoundedCornerShape(28.dp),
                    color = pal.panel,
                    border = BorderStroke(1.dp, pal.hair),
                ) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                        // 顶部：状态徽标 + 版本变化
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = RoundedCornerShape(999.dp), color = pal.primaryContainer) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    AppIcon(R.drawable.ic_system_update_alt, null, pal.onPrimaryContainer, size = 14.dp)
                                    Text(
                                        "强制更新",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = pal.onPrimaryContainer,
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                "v${ctrl.currentVersion} → v${info.version}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = FontFamily.Monospace,
                                color = pal.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "发现新版本 v${info.version}",
                            fontSize = 19.sp,
                            lineHeight = 25.sp,
                            fontWeight = FontWeight.Bold,
                            color = pal.onSurface,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "需更新后才能继续使用",
                            fontSize = 12.sp,
                            color = pal.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))

                        Column(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            val entries = remember(info.version, info.notes) {
                                UpdateUtil.noteEntries(info.notes)
                            }
                            if (entries.isNotEmpty()) {
                                NotesCard(entries)
                                Spacer(Modifier.height(10.dp))
                            }

                            if (state.probes.isNotEmpty()) {
                                MirrorSection(state)
                                Spacer(Modifier.height(8.dp))
                            }

                            when (phase) {
                                UpdatePhase.DOWNLOADING -> {
                                    UpdateProgress(state.progress)
                                    Spacer(Modifier.height(6.dp))
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "${UpdateUtil.fmtBytes(state.done)} / ${UpdateUtil.fmtBytes(state.total)}",
                                            fontSize = 11.5.sp,
                                            color = pal.onSurfaceVariant,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            UpdateUtil.fmtSpeed(state.speed),
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = pal.primary,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                }
                                UpdatePhase.FAILED -> {
                                    if (!state.error.isNullOrBlank()) {
                                        Text(
                                            state.error,
                                            fontSize = 12.sp,
                                            color = pal.error,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(pal.errorContainer.copy(alpha = 0.6f))
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                                UpdatePhase.READY -> {
                                    Text(
                                        "安装包已下载并校验通过，请安装更新。",
                                        fontSize = 12.sp,
                                        color = pal.onSurfaceVariant,
                                    )
                                }
                                else -> {
                                    val fixed = UpdateSources.mirrorById(ctrl.mirrorMode)
                                    val hint = when {
                                        phase == UpdatePhase.PROBING -> "正在测试下载源速度…"
                                        fixed != null -> "当前镜像：${fixed.label} · 可在「更多操作 → GitHub 镜像」改为自动"
                                        state.probes.isNotEmpty() && state.probesDone ->
                                            "镜像设置：自动 · 已测速 ${state.probes.size} 个源，将按最快镜像下载"
                                        else -> "镜像设置：自动 · 将测试各下载源后选最快镜像下载"
                                    }
                                    Text(
                                        hint,
                                        fontSize = 11.5.sp,
                                        lineHeight = 17.sp,
                                        color = pal.onSurfaceVariant,
                                        modifier = Modifier.testTag("updateHint"),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        when (phase) {
                            UpdatePhase.READY -> PButton(
                                "安装更新",
                                onClick = {
                                    val p = state.apkPath
                                    if (p.isNotEmpty()) onInstall(File(p))
                                },
                                icon = R.drawable.ic_system_update_alt,
                                large = true,
                                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("updateInstall"),
                            )
                            UpdatePhase.FAILED -> PButton(
                                "重试",
                                onClick = { ctrl.startUpdate() },
                                icon = R.drawable.ic_refresh,
                                large = true,
                                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("updateRetry"),
                            )
                            UpdatePhase.AVAILABLE -> if (state.probes.isNotEmpty() && !state.probesDone) PButton(
                                "正在测速…",
                                onClick = {},
                                enabled = false,
                                icon = R.drawable.ic_radar,
                                large = true,
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) else PButton(
                                "立即更新",
                                onClick = { ctrl.startUpdate() },
                                icon = R.drawable.ic_bolt,
                                large = true,
                                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("updateStart"),
                            )
                            UpdatePhase.PROBING -> PButton(
                                "正在测速…",
                                onClick = {},
                                enabled = false,
                                icon = R.drawable.ic_radar,
                                large = true,
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            )
                            UpdatePhase.DOWNLOADING -> PButton(
                                "正在下载…",
                                onClick = {},
                                enabled = false,
                                icon = R.drawable.ic_download,
                                large = true,
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            )
                            else -> PButton(
                                "立即更新",
                                onClick = { ctrl.startUpdate() },
                                icon = R.drawable.ic_bolt,
                                large = true,
                                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("updateStart"),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 更新内容卡片：默认只列前三条要点，其余可展开。 */
@Composable
private fun NotesCard(entries: List<String>) {
    val pal = LocalPalette.current
    val limit = 3
    var open by remember(entries) { mutableStateOf(false) }
    val shown = if (open) entries else entries.take(limit)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(pal.field)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("更新内容", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = pal.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            if (entries.size > limit) {
                Text(
                    if (open) "收起" else "展开全部 ${entries.size} 条",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = pal.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { open = !open }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("updateNotesToggle"),
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .then(
                    if (open) Modifier.heightIn(max = 132.dp).verticalScroll(rememberScrollState())
                    else Modifier
                )
                .testTag("updateNotes"),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            for (line in shown) {
                Row(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier
                            .padding(top = 6.dp)
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(pal.primary),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        line,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = pal.onSurface.copy(alpha = 0.9f),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun MirrorSection(state: UpdateState) {
    val pal = LocalPalette.current
    val chosen = state.chosen
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(pal.field)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("updateMirrors"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("下载源测速", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = pal.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            if (chosen != null) {
                Surface(shape = RoundedCornerShape(999.dp), color = pal.secondaryContainer) {
                    Text(
                        "已选：${chosen.label}",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = pal.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                            .testTag("updateChosen"),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (row in state.probes.chunked(2)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    row.forEach { p ->
                        MirrorCell(p, selected = state.chosenId == p.id, modifier = Modifier.weight(1f))
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MirrorCell(p: MirrorProbe, selected: Boolean, modifier: Modifier = Modifier) {
    val pal = LocalPalette.current
    val dot = when (p.state) {
        ProbeState.OK -> pal.primary
        ProbeState.FAILED -> pal.outline
        ProbeState.TESTING -> pal.tertiary
        ProbeState.WAITING -> pal.outlineVariant
    }
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) pal.secondaryContainer.copy(alpha = 0.65f) else Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 5.dp)
            .testTag("mirror_${p.id}"),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.padding(top = 5.dp).size(6.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(5.dp))
        Column(Modifier.weight(1f)) {
            Text(
                p.label,
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = pal.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                mirrorStatus(p),
                fontSize = 10.sp,
                fontWeight = if (p.state == ProbeState.OK) FontWeight.Bold else FontWeight.Normal,
                fontFamily = FontFamily.Monospace,
                color = if (p.state == ProbeState.OK) pal.primary else pal.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 测速状态短标签：把底层英文错误压成中文短语，HTTP 状态码保留原样。 */
internal fun mirrorStatus(p: MirrorProbe): String = when (p.state) {
    ProbeState.WAITING -> "等待"
    ProbeState.TESTING -> "测速中…"
    ProbeState.OK -> UpdateUtil.fmtSpeed(p.speed)
    ProbeState.FAILED -> {
        val e = p.error?.trim().orEmpty()
        when {
            e.isEmpty() -> "不可用"
            e.contains("时间", ignoreCase = false) || e.contains("timeout", ignoreCase = true) -> "超时"
            e.contains("resolve", ignoreCase = true) || e.contains("解析", ignoreCase = false) ||
                e.contains("unknown host", ignoreCase = true) -> "解析失败"
            e.contains("connect", ignoreCase = true) || e.contains("连接", ignoreCase = false) -> "连接失败"
            else -> e.take(16)
        }
    }
}

@Composable
private fun UpdateProgress(progress: Float) {
    val pal = LocalPalette.current
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), label = "updateProgress")
    Box(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(pal.primaryContainer.copy(alpha = if (pal.dark) 0.55f else 0.75f)),
    ) {
        if (shown > 0.001f) {
            Box(
                Modifier
                    .fillMaxWidth(shown)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(pal.primary),
            )
        }
    }
}
