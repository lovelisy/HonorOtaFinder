package github.lovelisy.honorotafinder.ui

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import github.lovelisy.honorotafinder.R
import github.lovelisy.honorotafinder.data.AnnounceFormat
import github.lovelisy.honorotafinder.data.AppStore
import github.lovelisy.honorotafinder.data.DeviceInfo
import github.lovelisy.honorotafinder.data.FindIndex
import github.lovelisy.honorotafinder.data.FindKit
import github.lovelisy.honorotafinder.data.KState
import github.lovelisy.honorotafinder.data.ModelCode
import github.lovelisy.honorotafinder.data.Pkg
import github.lovelisy.honorotafinder.data.SortKey
import github.lovelisy.honorotafinder.data.UpdateSources
import github.lovelisy.honorotafinder.data.fmtCount
import github.lovelisy.honorotafinder.data.fmtSize
import github.lovelisy.honorotafinder.data.formatTime

// =====================================================================
// 公共小组件
// =====================================================================

@Composable
private fun SheetHeader(
    title: String,
    subtitle: String,
    icon: Int?,
    onClose: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(pal.panel2),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(icon, null, pal.primary, size = 19.dp)
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = T.title, color = pal.onSurface)
            if (subtitle.isNotEmpty()) {
                Text(subtitle, fontSize = 11.5.sp, color = pal.onSurfaceVariant)
            }
        }
        if (trailing != null) trailing()
        if (onClose != null) {
            Spacer(Modifier.width(4.dp))
            IconAction(R.drawable.ic_close, "关闭", onClose, tint = pal.onSurfaceVariant, size = 34.dp, iconSize = 18.dp)
        }
    }
}

@Composable
private fun GroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = LocalPalette.current.onSurfaceVariant, modifier = modifier)
}

@Composable
private fun ChooseChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    count: String? = null,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
) {
    val pal = LocalPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(11.dp),
        color = if (selected) pal.primaryContainer else pal.panel2,
        contentColor = if (selected) pal.onPrimaryContainer else pal.onSurfaceVariant,
        border = if (selected) BorderStroke(1.dp, pal.primary.copy(alpha = 0.5f)) else null,
        modifier = modifier,
    ) {
        Row(
            Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // 等宽场景下标签占满剩余宽度后省略，计数固定在右侧不被挤掉
            Text(
                label,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (fillWidth) Modifier.weight(1f) else Modifier,
            )
            if (count != null) {
                Text(
                    count,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    color = (if (selected) pal.onPrimaryContainer else pal.onSurfaceVariant).copy(alpha = 0.8f),
                )
            }
        }
    }
}

@Composable
private fun FindInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    fontSize: Float = 13.5f,
) {
    val pal = LocalPalette.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = true,
        textStyle = TextStyle(color = pal.onSurface, fontSize = fontSize.sp, fontWeight = FontWeight.Medium),
        cursorBrush = SolidColor(pal.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(pal.panel2)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, color = pal.onSurfaceVariant.copy(alpha = 0.75f), fontSize = fontSize.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
                if (trailing != null) trailing()
            }
        },
    )
}

// =====================================================================
// 筛选弹层
// =====================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterSheet(store: AppStore, onDismiss: () -> Unit) {
    val pal = LocalPalette.current
    var devQ by remember { mutableStateOf("") }
    val agg = remember(store.pkgs) {
        val majors = store.pkgs.mapNotNull { it.major.toIntOrNull() }
            .filter { it in 5..20 }.groupingBy { it.toString() }.eachCount()
            .entries.sortedByDescending { it.key.toInt() }
        val kands = store.pkgs.groupingBy { it.osAndroid.ifEmpty { "__none" } }.eachCount()
        val andKeys = kands.keys.sortedWith { a, b ->
            when {
                a == "__none" && b == "__none" -> 0
                a == "__none" -> 1
                b == "__none" -> -1
                else -> (b.toIntOrNull() ?: 0) - (a.toIntOrNull() ?: 0)
            }
        }
        val devs = store.pkgs.map { it.dev }.filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        Triple(majors, andKeys.map { it to (kands[it] ?: 0) }, devs)
    }
    val (majors, andKeys, devs) = agg
    val q = devQ.trim()
    val shownDevs = remember(devs, q) {
        if (q.isEmpty()) devs else devs.filter { it.key.contains(q, ignoreCase = true) }
    }
    val hit = store.filtered().size

    BottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.9f, fillHeight = true) {
        SheetHeader("筛选条件", "版本 / 内核 / 解析状态", R.drawable.ic_tune, onClose = onDismiss)
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            item(key = "major") {
                GroupLabel("系统大版本")
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChooseChip(selected = store.major == null, onClick = { store.pickMajor(null) }, label = "全部", count = fmtCount(store.pkgs.size))
                    majors.forEach { (k, n) ->
                        ChooseChip(selected = store.major == k, onClick = { store.pickMajor(k) }, label = "MagicOS $k.x", count = fmtCount(n))
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            item(key = "kandroid") {
                GroupLabel("系统 Android 版本")
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    andKeys.forEach { (k, n) ->
                        val key = k
                        ChooseChip(
                            selected = store.kandroids.contains(key),
                            onClick = { store.toggleKAndroid(key) },
                            label = if (key == "__none") "未知（旧版本）" else "Android $key",
                            count = fmtCount(n),
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            item(key = "kstate") {
                GroupLabel("内核解析状态")
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChooseChip(store.kstate == KState.HAS, { store.setKState(if (store.kstate == KState.HAS) KState.ANY else KState.HAS) }, "只看已解析内核")
                    ChooseChip(store.kstate == KState.MISSING, { store.setKState(if (store.kstate == KState.MISSING) KState.ANY else KState.MISSING) }, "只看缺内核")
                }
                Spacer(Modifier.height(14.dp))
            }
            item(key = "devhead") {
                GroupLabel("机型（${shownDevs.size}/${devs.size}）")
                Spacer(Modifier.height(6.dp))
                FindInput(devQ, { devQ = it }, "筛选机型，如 CGL-LGRP11-CHN", Modifier.fillMaxWidth().testTag("filterDev"))
                Spacer(Modifier.height(8.dp))
            }
            if (shownDevs.isEmpty()) {
                item(key = "devempty") {
                    Text("没有匹配的机型", fontSize = 12.sp, color = pal.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                }
            } else {
                items(
                    items = shownDevs.chunked(2),
                    key = { pair -> "devrow:${pair[0].key}" },
                ) { pair ->
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        pair.forEach { e ->
                            ChooseChip(
                                selected = store.devs.contains(e.key),
                                onClick = { store.toggleDev(e.key) },
                                label = e.key,
                                count = "${e.value}",
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
            item(key = "bottomspace") { Spacer(Modifier.height(8.dp)) }
        }
        DividerH(color = pal.hair)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("命中 ${fmtCount(hit)} 个包", fontSize = 11.5.sp, color = pal.onSurfaceVariant, modifier = Modifier.weight(1f))
            PButton("重置", onClick = {
                store.resetFilters()
            }, kind = BtnKind.TEXT, dense = true)
            Spacer(Modifier.width(4.dp))
            PButton("完成", onClick = onDismiss, kind = BtnKind.PRIMARY, dense = true)
        }
    }
}

// =====================================================================
// 排序弹层
// =====================================================================

@Composable
fun SortSheet(store: AppStore, onDismiss: () -> Unit) {
    val pal = LocalPalette.current
    BottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.9f, fillHeight = true) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("排序方式", style = T.title, color = pal.onSurface, modifier = Modifier.weight(1f))
            IconAction(R.drawable.ic_close, "关闭排序", onDismiss, tint = pal.onSurfaceVariant, size = 34.dp, iconSize = 18.dp)
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(SortKey.entries, key = { it.value }) { k ->
                val on = store.sort == k
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (on) pal.secondaryContainer else Color.Transparent)
                        .clickable {
                            store.sort = k
                            onDismiss()
                        }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(k.label, fontSize = 13.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) pal.onSecondaryContainer else pal.onSurface, modifier = Modifier.weight(1f))
                    if (on) AppIcon(R.drawable.ic_check, null, pal.primary, size = 18.dp)
                }
            }
        }
    }
}

// =====================================================================
// MagicOS 版本弹层
// =====================================================================

@Composable
fun VersionSheet(store: AppStore, onDismiss: () -> Unit) {
    val pal = LocalPalette.current
    val counts = remember(store.pkgs) {
        store.pkgs.mapNotNull { it.major.toIntOrNull() }.filter { it in 5..20 }
            .groupingBy { it.toString() }.eachCount().entries.sortedByDescending { it.key.toInt() }
    }
    BottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.82f, fillHeight = true) {
        SheetHeader("MagicOS 版本", "按系统大版本筛选，点选立即生效", null, onClose = onDismiss)
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f)) {
            item(key = "all") {
                VersionOption("全部版本", fmtCount(store.pkgs.size), selected = store.major == null) {
                    store.pickMajor(null)
                    onDismiss()
                }
            }
            items(counts, key = { "v${it.key}" }) { (k, n) ->
                VersionOption("MagicOS $k.x", fmtCount(n), selected = store.major == k) {
                    store.pickMajor(k)
                    onDismiss()
                }
            }
        }
    }
}

@Composable
private fun VersionOption(name: String, count: String, selected: Boolean, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) pal.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (selected) pal.primary else Color.Transparent)
                .border(1.5.dp, if (selected) pal.primary else pal.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) AppIcon(R.drawable.ic_check, null, pal.onPrimary, size = 14.dp)
        }
        Spacer(Modifier.width(10.dp))
        Text(name, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = pal.onSurface, modifier = Modifier.weight(1f))
        Text(count, fontSize = 12.sp, color = pal.onSurfaceVariant, fontFamily = FontFamily.Monospace)
    }
}

// =====================================================================
// 更多操作
// =====================================================================

@Composable
fun MoreSheet(
    store: AppStore,
    dark: Boolean,
    onDismiss: () -> Unit,
    onAccent: () -> Unit,
    onMirror: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    val pal = LocalPalette.current
    BottomSheet(onDismiss = onDismiss) {
        Text("更多操作", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = pal.onSurface, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
        Spacer(Modifier.height(4.dp))
        MoreItem(R.drawable.ic_campaign, "公告", badge = store.ann != null) {
            onDismiss()
            store.openAnn()
        }
        MoreItem(R.drawable.ic_brightness_6, "切换深浅色", trailing = if (dark) "深色" else "浅色") {
            store.toggleTheme(dark)
            onDismiss()
        }
        MoreItem(R.drawable.ic_palette, "配色方案", trailing = accentLabel(store.accent)) {
            onAccent()
        }
        MoreItem(R.drawable.ic_system_update_alt, "检查更新", trailing = "v${store.updater.currentVersion}", testTag = "moreUpdate") {
            onDismiss()
            store.updater.check(manual = true)
        }
        MoreItem(R.drawable.ic_swap_horiz, "GitHub 镜像", trailing = store.updater.mirrorLabel, testTag = "moreMirror") {
            onMirror()
        }
        MoreItem(R.drawable.ic_refresh, "重新拉取数据", testTag = "moreRefresh") {
            onDismiss()
            onRefresh()
        }
        MoreItem(R.drawable.ic_code, "项目仓库", testTag = "moreRepo") {
            onDismiss()
            onOpenUrl("https://github.com/lovelisy/HonorOtaFinder")
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun MoreItem(icon: Int, label: String, badge: Boolean = false, trailing: String? = null, testTag: String = "", onClick: () -> Unit) {
    val pal = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(icon, null, pal.onSurfaceVariant, size = 20.dp)
        Spacer(Modifier.width(12.dp))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = pal.onSurface, modifier = Modifier.weight(1f))
        if (badge) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(pal.primary))
            Spacer(Modifier.width(6.dp))
        }
        if (trailing != null) {
            Text(trailing, fontSize = 12.sp, color = pal.onSurfaceVariant)
        }
    }
}

// =====================================================================
// 配色方案
// =====================================================================

@Composable
fun AccentSheet(store: AppStore, onDismiss: () -> Unit) {
    val pal = LocalPalette.current
    BottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.72f) {
        SheetHeader("MD3 配色", "Material You 风格，跟随浅色 / 深色自动适配", R.drawable.ic_palette, onClose = onDismiss)
        Spacer(Modifier.height(12.dp))
        // 跟随手机（系统动态取色）
        val phoneOn = store.accent == ACCENT_PHONE
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(if (phoneOn) pal.primaryContainer else pal.panel2)
                .clickable { store.chooseAccent(ACCENT_PHONE) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.sweepGradient(
                            listOf(
                                Color(0xFF3B82F6), Color(0xFFA855F7), Color(0xFFEC4899),
                                Color(0xFFF97316), Color(0xFFEAB308), Color(0xFF3B82F6),
                            )
                        )
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(R.drawable.ic_smartphone, null, Color.White, size = 18.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "跟随手机",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (phoneOn) pal.onPrimaryContainer else pal.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    if (hasDynamicColor()) "使用系统壁纸取色（Android 12+ 动态色彩）" else "系统版本低于 Android 12，自动使用蓝色",
                    fontSize = 11.sp,
                    color = if (phoneOn) pal.onPrimaryContainer.copy(alpha = 0.78f) else pal.onSurfaceVariant,
                )
            }
            if (phoneOn) {
                AppIcon(R.drawable.ic_check, null, pal.onPrimaryContainer, size = 18.dp)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ACCENTS.forEach { a ->
                val on = store.accent == a.id
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { store.chooseAccent(a.id) }
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(a.swatch)
                            .then(if (on) Modifier.border(2.dp, pal.primary, CircleShape).padding(4.dp) else Modifier)
                            .then(if (on) Modifier.border(2.dp, pal.panel, CircleShape) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (on) AppIcon(R.drawable.ic_check, null, Color.White, size = 16.dp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(a.label, fontSize = 11.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) pal.primary else pal.onSurfaceVariant)
                }
            }
        }
    }
}

// =====================================================================
// 公告
// =====================================================================

@Composable
fun AnnounceDialog(store: AppStore) {
    val pal = LocalPalette.current
    val a = store.ann ?: return
    CenterDialog(onDismiss = { store.closeAnn() }) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(999.dp), color = pal.secondaryContainer) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        AppIcon(R.drawable.ic_campaign, null, pal.onSecondaryContainer, size = 14.dp)
                        Text("公告", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = pal.onSecondaryContainer)
                    }
                }
                Spacer(Modifier.weight(1f))
                IconAction(R.drawable.ic_close, "关闭公告", { store.closeAnn() }, tint = pal.onSurfaceVariant, size = 34.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(12.dp))
            Text(a.title, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
            if (a.meta.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(a.meta, fontSize = 11.5.sp, color = pal.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            val lines = remember(a) { AnnounceFormat.lines(a) }
            Column(
                Modifier
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("annBody"),
            ) {
                lines.forEachIndexed { i, line ->
                    val gap = if (i == 0) 0.dp else if (line.bullet) 6.dp else 9.dp
                    if (line.bullet) {
                        Row(Modifier.fillMaxWidth().padding(top = gap)) {
                            Box(
                                Modifier
                                    .padding(top = 7.dp)
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(pal.primary),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                line.text,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = pal.onSurface.copy(alpha = 0.88f),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Text(
                            line.text,
                            fontSize = 13.5.sp,
                            lineHeight = 21.sp,
                            color = pal.onSurface.copy(alpha = 0.9f),
                            modifier = Modifier.padding(top = gap),
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable { store.annMute = !store.annMute }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(19.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (store.annMute) pal.primary else Color.Transparent)
                            .border(1.5.dp, if (store.annMute) pal.primary else pal.outline, RoundedCornerShape(5.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (store.annMute) AppIcon(R.drawable.ic_check, null, pal.onPrimary, size = 13.dp)
                    }
                    Spacer(Modifier.width(7.dp))
                    Text("下次不再提醒", fontSize = 12.5.sp, color = pal.onSurfaceVariant)
                }
                Spacer(Modifier.weight(1f))
                PButton("知道了", onClick = { store.closeAnn() })
            }
        }
    }
}

// =====================================================================
// 下载确认（是否解析全量包）
// =====================================================================

@Composable
fun DownloadAskDialog(store: AppStore) {
    val pal = LocalPalette.current
    val p = store.dlAsk ?: return
    CenterDialog(onDismiss = { store.dismissDownloadAsk() }) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(999.dp), color = pal.secondaryContainer) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        AppIcon(R.drawable.ic_download, null, pal.onSecondaryContainer, size = 14.dp)
                        Text("下载 / 解析", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = pal.onSecondaryContainer)
                    }
                }
                Spacer(Modifier.weight(1f))
                IconAction(R.drawable.ic_close, "关闭下载确认", { store.dismissDownloadAsk() }, tint = pal.onSurfaceVariant, size = 34.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(12.dp))
            Text(p.verText, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull("#${p.vid}", p.dev.ifEmpty { "未知机型" }, if (p.size > 0) fmtSize(p.size) else null).joinToString(" · "),
                fontSize = 11.5.sp,
                color = pal.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "「解析」会直接从链接读取这个全量包的 payload 清单，不会下载整个包；解析后勾选需要提取的分区（如 boot、init_boot、system），只下载所选分区。\n「仅下载」则先把完整全量包保存到本地，稍后再解析。",
                fontSize = 13.5.sp, lineHeight = 21.sp, color = pal.onSurface.copy(alpha = 0.9f),
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PButton("仅下载", onClick = { store.startDownload(p, false) }, kind = BtnKind.TONAL, modifier = Modifier.weight(1f))
                PButton("解析", onClick = { store.parseLink(p) }, icon = R.drawable.ic_auto_awesome, modifier = Modifier.weight(1f))
            }
        }
    }
}

// =====================================================================
// 包详情
// =====================================================================

@Composable
fun DetailSheet(
    store: AppStore,
    onOpenUrl: (String) -> Unit,
    onCopy: (String, String) -> Unit,
    onShare: (String) -> Unit,
    onJump: (Pkg) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = store.sel ?: return
    val pal = LocalPalette.current
    BottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.93f, fillHeight = true) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("包详情", style = T.title, color = pal.onSurface, modifier = Modifier.weight(1f))
            IconAction(R.drawable.ic_close, "关闭详情", onDismiss, tint = pal.onSurfaceVariant, size = 34.dp, iconSize = 18.dp)
        }
        Spacer(Modifier.height(6.dp))
        // 详情内容比弹层高：整块可滚动，长直链 / 下载命令能完整滚出来
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .testTag("detailScroll"),
        ) {
            DetailBody(p, store, onOpenUrl, onCopy, onShare, onJump)
        }
    }
}

@Composable
fun DetailContent(
    pkg: Pkg,
    store: AppStore,
    modifier: Modifier = Modifier,
    inSheet: Boolean,
    onOpenUrl: (String) -> Unit,
    onCopy: (String, String) -> Unit,
    onShare: (String) -> Unit,
    onJump: (Pkg) -> Unit,
) {
    val pal = LocalPalette.current
    if (inSheet) {
        Column(modifier.verticalScroll(rememberScrollState())) {
            DetailBody(pkg, store, onOpenUrl, onCopy, onShare, onJump)
        }
    } else {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(24.dp),
            color = pal.panel,
            border = BorderStroke(1.dp, pal.hair),
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp)) {
                DetailBody(pkg, store, onOpenUrl, onCopy, onShare, onJump)
            }
        }
    }
}

private val LocalCopy = compositionLocalOf<(String, String) -> Unit> { { _, _ -> } }

@Composable
private fun ColumnScope.DetailBody(
    p: Pkg,
    store: AppStore,
    onOpenUrl: (String) -> Unit,
    onCopy: (String, String) -> Unit,
    onShare: (String) -> Unit,
    onJump: (Pkg) -> Unit,
) {
    CompositionLocalProvider(LocalCopy provides onCopy) {
    DetailBodyInner(p, store, onOpenUrl, onShare, onJump)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.DetailBodyInner(
    p: Pkg,
    store: AppStore,
    onOpenUrl: (String) -> Unit,
    onShare: (String) -> Unit,
    onJump: (Pkg) -> Unit,
) {
    val pal = LocalPalette.current
    val fav = store.favs.contains(p.vid)
    val kver = p.kernel.replace(Regex("^Linux version\\s+"), "")
    val curl = "curl -A 'curl/8.0.0' -O '" + p.url + "'"
    val copyFn = LocalCopy.current

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(p.verText, fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (p.dev.isNotEmpty()) Tag(p.dev, bg = pal.primaryContainer.copy(alpha = 0.72f), fg = pal.onPrimaryContainer)
                    else Tag("未知机型", bg = pal.panel2, fg = pal.onSurfaceVariant)
                    if (p.osAndroid.isNotEmpty()) Tag("Android ${p.osAndroid}", bg = pal.panel2, fg = pal.onSurfaceVariant)
                    if (p.kernel.isNotEmpty()) Tag("内核已解析", bg = pal.panel2, fg = pal.onSurfaceVariant)
                }
            }
            Text(
                "#${p.vid}",
                fontSize = 11.sp,
                color = pal.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(pal.panel2)
                    .padding(horizontal = 7.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PButton("下载全量包", onClick = { store.askDownload(p) }, icon = R.drawable.ic_download, modifier = Modifier.weight(1f))
            Surface(
                onClick = { store.toggleFav(p) },
                shape = CircleShape,
                color = if (fav) pal.primaryContainer else pal.secondaryContainer,
                contentColor = if (fav) pal.onPrimaryContainer else pal.onSecondaryContainer,
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AppIcon(R.drawable.ic_star, if (fav) "已收藏" else "收藏", if (fav) Color(0xFFF5A623) else pal.onSecondaryContainer, size = 19.dp)
                }
            }
            Surface(
                onClick = { onShare(p.url) },
                shape = CircleShape,
                color = pal.secondaryContainer,
                contentColor = pal.onSecondaryContainer,
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AppIcon(R.drawable.ic_share, "分享", pal.onSecondaryContainer, size = 18.dp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PButton("复制直链", onClick = { copyFn(p.url, "直链") }, icon = R.drawable.ic_content_copy, kind = BtnKind.OUTLINED, dense = true, modifier = Modifier.weight(1f))
            PButton("复制 curl", onClick = { copyFn(curl, "curl") }, icon = R.drawable.ic_terminal, kind = BtnKind.OUTLINED, dense = true, modifier = Modifier.weight(1f))
            PButton("同版本", onClick = { onJump(p) }, icon = R.drawable.ic_filter_alt, kind = BtnKind.OUTLINED, dense = true, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(14.dp))

        DetailSection(R.drawable.ic_info, "包信息") {
            DetailRow("系统 Android", if (p.osAndroid.isNotEmpty()) "Android ${p.osAndroid}" else "—")
            DetailRow("机型", p.dev.ifEmpty { "—" })
            DetailRow("版本", p.verText)
            DetailRow("完整版本串", p.version.ifEmpty { "—" }, copy = p.version, mono = true)
            DetailRow("versionID", p.vid.toString(), copy = p.vid.toString(), mono = true)
        }
        DetailSection(R.drawable.ic_memory, "内核") {
            if (p.kernel.isNotEmpty()) {
                DetailRow(
                    "内核版本",
                    buildString {
                        append(kver)
                        if (p.kbuilder.isNotEmpty()) append("\n").append(p.kbuilder).append(" #1")
                        if (p.kdate.isNotEmpty()) append("\n").append(p.kdate)
                    },
                    copy = p.kernelBuilt.ifEmpty { kver },
                    mono = true,
                )
            } else {
                DetailRow("内核版本", "暂无内核数据")
            }
            if (p.kandroid.isNotEmpty()) DetailRow("内核基线", "Android ${p.kandroid}")
        }
        DetailSection(R.drawable.ic_cloud_download, "下载与校验") {
            DetailRow("直链", p.url, copy = p.url, mono = true, onClickValue = { onOpenUrl(p.url) })
            DetailRow("文件名", p.spath.ifEmpty { "—" }, copy = p.spath, mono = true)
            if (p.size > 0) DetailRow("体积", fmtSize(p.size) + "（${fmtCount(p.size.toInt())} 字节）")
            if (p.patch.isNotEmpty()) DetailRow("安全补丁", p.patch)
            DetailRow("下载命令", curl, copy = curl, mono = true)
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun DetailSection(icon: Int, title: String, content: @Composable ColumnScope.() -> Unit) {
    val pal = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppIcon(icon, null, pal.onSurfaceVariant, size = 14.dp)
        Spacer(Modifier.width(5.dp))
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = pal.onSurfaceVariant)
    }
    Spacer(Modifier.height(5.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(pal.panel2)
            .padding(horizontal = 12.dp, vertical = 3.dp),
        content = content,
    )
    Spacer(Modifier.height(12.dp))
}

@Composable
private fun DetailRow(
    k: String,
    v: String,
    copy: String? = null,
    mono: Boolean = false,
    onClickValue: (() -> Unit)? = null,
) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.Top) {
        Text(k, fontSize = 11.5.sp, color = pal.onSurfaceVariant, modifier = Modifier.width(74.dp).padding(top = 1.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            v,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            fontFamily = if (mono) FontFamily.Monospace else null,
            fontWeight = FontWeight.Medium,
            color = if (onClickValue != null) pal.primary else pal.onSurface,
            modifier = Modifier
                .weight(1f)
                .then(if (onClickValue != null) Modifier.clickable { onClickValue() } else Modifier),
        )
        if (copy != null && copy.isNotEmpty()) {
            val copyFn = LocalCopy.current
            IconAction(R.drawable.ic_content_copy, "复制$k", { copyFn(copy, k) }, tint = pal.onSurfaceVariant, size = 26.dp, iconSize = 14.dp)
        }
    }
}

// =====================================================================
// 一键找包
// =====================================================================

@Composable
fun FindSheet(
    store: AppStore,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopy: (String, String) -> Unit,
    onDownload: (Pkg) -> Unit = {},
    onDetail: (Pkg) -> Unit,
) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val index = remember(store.pkgs) { FindIndex(store.pkgs) }
    val autoKernel = remember { DeviceInfo.kernelRelease() }
    var kernel by remember { mutableStateOf(autoKernel) }
    var model by remember { mutableStateOf("") }
    var version by remember { mutableStateOf("") }
    var pickerOpen by remember { mutableStateOf(false) }

    val rel = FindKit.relOf(kernel)
    val match = remember(rel, model, version, index) { FindKit.match(store.pkgs, index, kernel, model, version) }
    val near = remember(rel, index) { if (rel.isNotEmpty() && index.byRel[rel] == null) FindKit.nearOf(index.rels, rel) else null }

    if (pickerOpen) {
        ModelPickerSheet(
            models = index.modelCodes,
            selected = FindKit.mcOf(model),
            onPick = { model = it; pickerOpen = false },
            onDismiss = { pickerOpen = false },
        )
        return
    }

    BottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.93f) {
        // 内容区最多占满剩余高度，底部「清空」固定在面板底端，不随内容滚出屏幕
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(pal.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(R.drawable.ic_auto_awesome, null, pal.onSecondaryContainer, size = 19.dp)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("一键找包", style = T.title, color = pal.onSurface)
                    Text("内核 + 机型匹配官方全量包", fontSize = 11.5.sp, color = pal.onSurfaceVariant)
                }
                IconAction(R.drawable.ic_close, "关闭一键找包", onDismiss, tint = pal.onSurfaceVariant, size = 34.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(10.dp))

            // 检测信息（紧凑：系统版本 + 内核或未读取状态，内核过长截断）
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(pal.panel2).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(pal.panel),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(R.drawable.ic_smartphone, null, pal.primary, size = 16.dp) }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Android ${Build.VERSION.RELEASE}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                rel.isEmpty() -> "未读取内核"
                                rel == autoKernel -> "本机内核"
                                else -> "手动内核"
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = pal.primary,
                        )
                    }
                    if (rel.isNotEmpty()) {
                        Text(
                            rel,
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = pal.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text("在下方填写内核版本（uname -r 第一段）", fontSize = 10.5.sp, color = pal.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            // 内核
            FindFieldLabel(
                title = "内核版本",
                hint = when {
                    rel.isEmpty() -> "必填 · uname -r 第一段"
                    rel == autoKernel -> "已自动读取"
                    else -> "手动填写"
                },
                trailing = {
                    Text(
                        "重读本机",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = pal.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                val k = DeviceInfo.kernelRelease()
                                if (k.isNotEmpty()) {
                                    kernel = k
                                    store.snack("已读取本机内核 $k")
                                } else {
                                    store.snack("读取不到本机内核，请手动填写")
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                },
            )
            Spacer(Modifier.height(5.dp))
            FindInput(
                kernel, { kernel = it },
                "如 6.6.139-android15-8-ga812a1946391-…-4k",
                Modifier.fillMaxWidth().testTag("findKernel"),
                trailing = {
                    Text(
                        "粘贴",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = pal.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = cm.primaryClip
                                val t = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(ctx).toString().trim() else ""
                                if (t.isNotEmpty()) kernel = t else store.snack("剪贴板为空")
                            }
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                    )
                },
            )
            Spacer(Modifier.height(10.dp))

            // 机型 + 版本
            FindFieldLabel(title = "机型代码", hint = "可选")
            Spacer(Modifier.height(5.dp))
            FindInput(
                model, { model = it },
                "如 PTP / PTP-AN10，或点右侧选择",
                Modifier.fillMaxWidth().testTag("findModel"),
                trailing = {
                    IconAction(R.drawable.ic_list, "从列表选择机型", { pickerOpen = true }, tint = pal.onSurfaceVariant, size = 30.dp, iconSize = 18.dp)
                },
            )
            Spacer(Modifier.height(10.dp))
            FindFieldLabel(title = "系统版本", hint = "可选")
            Spacer(Modifier.height(5.dp))
            FindInput(version, { version = it }, "如 11.0.0.141(SP3)", Modifier.fillMaxWidth().testTag("findVersion"))
            Spacer(Modifier.height(10.dp))

            // 结果区
            Column(Modifier.fillMaxWidth()) {
                if (rel.isEmpty()) {
                    // 规则说明（精简为两行，权重细节不铺在界面上）
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(pal.panel2).padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        FindRule("1", "内核 release 必须与索引完全一致（uname -r 第一段）")
                        FindRule("2", "同内核按 机型 → SP → 完整版本 → 版本一致 → 前三段 → 非 log → 最新 versionID 排序")
                        Text(
                            "索引 ${fmtCount(store.pkgs.size)} 包 · ${fmtCount(index.rels.size)} 内核 · ${index.modelCodes.size} 机型",
                            fontSize = 10.5.sp,
                            color = pal.onSurfaceVariant,
                        )
                    }
                } else if (index.byRel[rel] == null) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(pal.panel2).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("没有找到匹配的包", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
                        Spacer(Modifier.height(3.dp))
                        Text("内核 release $rel 不在当前索引中", fontSize = 11.5.sp, color = pal.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Text("只保留 uname -r 第一段，不要带 #1 SMP 之后的内容。", fontSize = 11.sp, color = pal.onSurfaceVariant)
                        val n = near
                        if (n != null && n.first.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                if (n.second) "相近内核 release（点击填入，仅供参考）" else "索引中的部分内核 release（点击填入）",
                                fontSize = 10.5.sp,
                                color = pal.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(5.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                n.first.forEach { r ->
                                    Surface(
                                        onClick = { kernel = r },
                                        shape = RoundedCornerShape(9.dp),
                                        color = pal.panel,
                                    ) {
                                        Text(r, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = pal.onSurface, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                                    }
                                }
                            }
                        }
                    }
                } else if (match != null) {
                    FindMatchCard(match, pal, onOpenUrl, onCopy, onDownload, onDetail)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        Spacer(Modifier.height(8.dp))
        DividerH(color = pal.hair)
        Spacer(Modifier.height(10.dp))
        // 匹配结果随输入实时刷新，底部只保留清空表单的动作
        PButton(
            "清空",
            onClick = { kernel = ""; model = ""; version = "" },
            icon = R.drawable.ic_delete,
            kind = BtnKind.TONAL,
            modifier = Modifier.fillMaxWidth().height(46.dp).testTag("findClear"),
        )
    }
}

/** 机型代码选择面板：全宽底部弹层 + 搜索 + 数量，替代原来的窄下拉菜单 */
@Composable
private fun ModelPickerSheet(
    models: List<ModelCode>,
    selected: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val pal = LocalPalette.current
    var q by remember { mutableStateOf("") }
    val list = remember(models, q) { FindKit.filterModels(models, q) }
    BottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.86f, fillHeight = true) {
        SheetHeader(
            "选择机型代码",
            "共 ${fmtCount(models.size)} 个代码 · 按包数量排序",
            R.drawable.ic_smartphone,
            onClose = onDismiss,
        )
        Spacer(Modifier.height(10.dp))
        SearchField(
            q,
            { q = it },
            "搜索代码或机型名，如 PTP / Magic",
            Modifier.fillMaxWidth().testTag("modelSearch"),
            onClear = { q = "" },
            fontSize = 13.5f,
            imeAction = ImeAction.Done,
        )
        Spacer(Modifier.height(8.dp))
        if (list.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    "没有匹配的机型代码\n关闭本页后可直接在输入框填写自定义代码",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = pal.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).testTag("modelPickerList"),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(list, key = { it.code }) { mc ->
                    val on = mc.code == selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (on) pal.secondaryContainer else Color.Transparent)
                            .clickable { onPick(mc.code) }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("modelRow_${mc.code}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                mc.code,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (on) pal.onSecondaryContainer else pal.onSurface,
                            )
                            if (mc.name != mc.code) {
                                Text(
                                    mc.name,
                                    fontSize = 11.sp,
                                    color = if (on) pal.onSecondaryContainer.copy(alpha = 0.85f) else pal.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Text(
                            "${fmtCount(mc.count)} 个包",
                            fontSize = 11.sp,
                            color = if (on) pal.onSecondaryContainer else pal.onSurfaceVariant,
                        )
                        if (on) {
                            Spacer(Modifier.width(6.dp))
                            AppIcon(R.drawable.ic_check, null, pal.primary, size = 16.dp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "点一行即填入；也可直接在输入框写自定义代码（如 PTP-AN10）。",
            fontSize = 10.5.sp,
            color = pal.onSurfaceVariant,
        )
    }
}

@Composable
private fun FindFieldLabel(title: String, hint: String, trailing: (@Composable () -> Unit)? = null) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = pal.onSurface)
        Spacer(Modifier.width(5.dp))
        Text(
            hint,
            fontSize = 10.5.sp,
            color = pal.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Spacer(Modifier.width(5.dp))
            trailing()
        }
    }
}

@Composable
private fun FindRule(num: String, text: String) {
    val pal = LocalPalette.current
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(17.dp).clip(CircleShape).background(pal.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(num, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = pal.onPrimaryContainer)
        }
        Spacer(Modifier.width(7.dp))
        Text(text, fontSize = 11.5.sp, lineHeight = 16.sp, color = pal.onSurfaceVariant, modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FindMatchCard(
    m: github.lovelisy.honorotafinder.data.FindKit.Match,
    pal: Palette,
    onOpenUrl: (String) -> Unit,
    onCopy: (String, String) -> Unit,
    onDownload: (Pkg) -> Unit,
    onDetail: (Pkg) -> Unit,
) {
    val p = m.pkg
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(pal.primaryContainer.copy(alpha = if (pal.dark) 0.35f else 0.55f))
            .border(1.dp, pal.primary.copy(alpha = 0.28f), RoundedCornerShape(20.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                p.verText,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = pal.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "#${p.vid}",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = pal.onSurfaceVariant,
                modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(pal.panel).padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (p.dev.isNotEmpty()) Tag(p.dev, bg = pal.panel, fg = pal.onSurface)
            if (p.osAndroid.isNotEmpty()) Tag("Android ${p.osAndroid}", bg = pal.panel, fg = pal.onSurfaceVariant)
            if (p.kernel.isNotEmpty()) Tag("内核已解析", bg = pal.panel, fg = pal.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (m.mc.isNotEmpty()) {
                Tag(
                    if (m.chkModel) "机型 ${m.mc} ✓" else "机型 ${m.mc} 未命中",
                    bg = if (m.chkModel) pal.primary else pal.panel,
                    fg = if (m.chkModel) pal.onPrimary else pal.onSurfaceVariant,
                )
            }
            if (m.sp.isNotEmpty()) {
                Tag(
                    if (m.chkSp) "${m.sp} ✓" else "${m.sp} 未命中",
                    bg = if (m.chkSp) pal.primary else pal.panel,
                    fg = if (m.chkSp) pal.onPrimary else pal.onSurfaceVariant,
                )
            }
            if (m.v4.isNotEmpty()) {
                Tag(
                    if (m.chkV4) "完整版本 ${m.v4} ✓" else "完整版本 ${m.v4} 未命中",
                    bg = if (m.chkV4) pal.primary else pal.panel,
                    fg = if (m.chkV4) pal.onPrimary else pal.onSurfaceVariant,
                )
            }
            // 完整四段已命中时前三段标签冗余，只在未指定完整版本或完整版本未命中时显示
            if (m.v3.isNotEmpty() && !m.chkV4) {
                Tag(
                    if (m.chkV3) "版本 ${m.v3} ✓" else "版本 ${m.v3} 未命中",
                    bg = if (m.chkV3) pal.primary else pal.panel,
                    fg = if (m.chkV3) pal.onPrimary else pal.onSurfaceVariant,
                )
            }
            if (m.exact) {
                Tag("版本完全一致 ✓", bg = pal.primary, fg = pal.onPrimary)
            }
            if (m.isLog && !m.wantLog) {
                Tag("log 版 -10", bg = pal.panel, fg = pal.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            if (m.score > 0) "匹配分 ${m.score} · 同内核 ${fmtCount(m.total)} 个包"
            else "同内核 ${fmtCount(m.total)} 个包 · 未填机型/版本，按最新取",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = pal.primary,
        )
        if (m.mc.isNotEmpty() && !m.chkModel) {
            Spacer(Modifier.height(5.dp))
            Text(
                "同内核下没有机型代码 ${m.mc} 的包，已按最新版本兜底，下载前请核对机型。",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = pal.error,
            )
        }
        if (m.v4.isNotEmpty() && !m.chkV4) {
            Spacer(Modifier.height(5.dp))
            Text(
                "同内核下没有系统版本 ${m.v4} 的包，已按最新版本兜底，下载前请核对版本。",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = pal.error,
            )
        } else if (m.v4.isEmpty() && m.v3.isNotEmpty() && !m.chkV3) {
            Spacer(Modifier.height(5.dp))
            Text(
                "同内核下没有系统版本 ${m.v3}.x 的包，已按最新版本兜底，下载前请核对版本。",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = pal.error,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PButton("查看详情", onClick = { onDetail(p) }, dense = true, modifier = Modifier.weight(1f))
            PButton("下载全量包", onClick = { onDownload(p) }, kind = BtnKind.TONAL, dense = true, modifier = Modifier.weight(1f))
            PButton("复制直链", onClick = { onCopy(p.url, "直链") }, kind = BtnKind.TEXT, dense = true)
        }
    }
}

// =====================================================================
// GitHub 镜像选择（默认自动测速选最快）
// =====================================================================

@Composable
fun MirrorSheet(store: AppStore, onDismiss: () -> Unit) {
    BottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.86f) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("mirrorSheet"),
        ) {
            SheetHeader(
                "GitHub 镜像",
                "检查更新与下载安装包使用的下载源，默认自动测速选最快",
                R.drawable.ic_swap_horiz,
                onClose = onDismiss,
            )
            Spacer(Modifier.height(12.dp))
            val cur = store.updater.mirrorMode
            MirrorOption(
                id = UpdateSources.MIRROR_AUTO,
                label = "自动（测速选最快）",
                subtitle = "并发测试各下载源速度，自动选择最快的镜像（推荐）",
                selected = cur == UpdateSources.MIRROR_AUTO,
            ) {
                store.updater.chooseMirror(UpdateSources.MIRROR_AUTO)
                onDismiss()
            }
            Spacer(Modifier.height(6.dp))
            UpdateSources.MIRRORS.forEach { m ->
                MirrorOption(
                    id = m.id,
                    label = m.label,
                    subtitle = if (m.prefix.isEmpty()) "直接从 github.com 下载" else m.prefix,
                    selected = cur == m.id,
                ) {
                    store.updater.chooseMirror(m.id)
                    onDismiss()
                }
                Spacer(Modifier.height(6.dp))
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun MirrorOption(id: String, label: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) pal.primaryContainer else pal.panel2)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("mirrorOption_$id"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                label,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) pal.onPrimaryContainer else pal.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                fontSize = 11.sp,
                color = if (selected) pal.onPrimaryContainer.copy(alpha = 0.78f) else pal.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            AppIcon(R.drawable.ic_check, null, pal.onPrimaryContainer, size = 18.dp)
        }
    }
}
