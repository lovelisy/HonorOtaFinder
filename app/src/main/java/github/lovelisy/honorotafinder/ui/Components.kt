package github.lovelisy.honorotafinder.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import github.lovelisy.honorotafinder.R

// ---------- 颜色便捷扩展 ----------
val Palette.panel: Color get() = if (dark) surfaceLow else surfaceLowest
val Palette.panel2: Color get() = if (dark) surfaceContainer else surfaceLow
val Palette.field: Color get() = if (dark) surfaceHigh else surfaceContainer
val Palette.hair: Color get() = outlineVariant.copy(alpha = 0.56f)
val Palette.hairStrong: Color get() = outlineVariant.copy(alpha = 0.86f)

val PanelShape = RoundedCornerShape(24.dp)
val CardShape = RoundedCornerShape(20.dp)

@Composable
fun rememberPalette(): Palette = LocalPalette.current

// ---------- 图标 ----------
@Composable
fun AppIcon(res: Int, contentDescription: String?, tint: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Icon(
        painter = painterResource(res),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(size),
    )
}

@Composable
fun IconAction(
    res: Int,
    desc: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalPalette.current.onSurfaceVariant,
    bg: Color = Color.Transparent,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    enabled: Boolean = true,
    badge: Int = 0,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "iconPress",
    )
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(bg)
            .clickable(
                interactionSource = src,
                indication = LocalIndication.current,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(res, desc, if (enabled) tint else tint.copy(alpha = 0.38f), size = iconSize)
        if (badge > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 4.dp)
                    .clip(CircleShape)
                    .background(LocalPalette.current.error)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text("$badge", color = LocalPalette.current.onError, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---------- 标签 / 胶囊 ----------
@Composable
fun Tag(
    text: String,
    modifier: Modifier = Modifier,
    bg: Color = LocalPalette.current.panel2,
    fg: Color = LocalPalette.current.onSurfaceVariant,
    icon: Int? = null,
    border: Color? = null,
    fontSize: Float = 10.5f,
) {
    Surface(shape = RoundedCornerShape(7.dp), color = bg, border = border?.let { BorderStroke(1.dp, it) }, modifier = modifier) {
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (icon != null) AppIcon(icon, null, fg, size = 11.dp)
            Text(text, color = fg, fontSize = fontSize.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, lineHeight = 13.sp, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 可点击的筛选胶囊（版本 / 收藏 / 新增 / 筛选条件）。 */
@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    centered: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val pal = LocalPalette.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) pal.primaryContainer else pal.panel2,
        contentColor = if (selected) pal.onPrimaryContainer else pal.onSurfaceVariant,
        modifier = modifier,
    ) {
        Row(
            if (centered) Modifier.fillMaxWidth().padding(contentPadding) else Modifier.padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (centered) Arrangement.Center else Arrangement.spacedBy(5.dp),
            content = content,
        )
    }
}

// ---------- 按钮 ----------
enum class BtnKind { PRIMARY, TONAL, OUTLINED, TEXT }

@Composable
fun PButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    kind: BtnKind = BtnKind.PRIMARY,
    enabled: Boolean = true,
    dense: Boolean = false,
    large: Boolean = false,
) {
    val pal = LocalPalette.current
    val bg: Color
    val fg: Color
    val border: Color?
    when (kind) {
        BtnKind.PRIMARY -> { bg = pal.primary; fg = pal.onPrimary; border = null }
        BtnKind.TONAL -> { bg = pal.secondaryContainer; fg = pal.onSecondaryContainer; border = null }
        BtnKind.OUTLINED -> { bg = pal.panel; fg = pal.onSurface; border = pal.hairStrong }
        BtnKind.TEXT -> { bg = Color.Transparent; fg = pal.primary; border = null }
    }
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "btnPress",
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(999.dp),
        color = if (enabled) bg else bg.copy(alpha = 0.5f),
        contentColor = if (enabled) fg else fg.copy(alpha = 0.5f),
        border = border?.let { BorderStroke(1.dp, it) },
        interactionSource = src,
        modifier = modifier
            .heightIn(min = if (dense) 36.dp else 44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Row(
            Modifier.padding(
                horizontal = if (dense) 10.dp else if (large) 20.dp else 14.dp,
                vertical = if (dense) 6.dp else if (large) 14.dp else 9.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                AppIcon(icon, null, fg, size = if (dense) 15.dp else if (large) 20.dp else 16.dp)
                Spacer(Modifier.width(if (large) 8.dp else 5.dp))
            }
            Text(
                text,
                fontSize = if (dense) 12.sp else if (large) 15.5.sp else 13.sp,
                fontWeight = if (large) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------- 卡片容器 ----------
@Composable
fun PanelCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(14.dp),
    shape: RoundedCornerShape = PanelShape,
    color: Color = LocalPalette.current.panel,
    border: Color = LocalPalette.current.hair,
    content: @Composable ColumnScope.() -> Unit,
) {
    val pal = LocalPalette.current
    Surface(
        modifier = modifier,
        shape = shape,
        color = color,
        border = BorderStroke(1.dp, border),
        shadowElevation = if (pal.dark) 0.dp else 1.dp,
        tonalElevation = 0.dp,
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.onSurface, size: Float = 14f) {
    Text(text, color = color, fontSize = size.sp, fontWeight = FontWeight.Bold, modifier = modifier)
}

@Composable
fun DividerH(color: Color = LocalPalette.current.hair, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color))
}

// ---------- 输入框 ----------
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onClear: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    leadingIcon: Int = R.drawable.ic_search,
    fontSize: Float = 14.5f,
    singleLine: Boolean = true,
    imeAction: ImeAction = ImeAction.Search,
    onImeAction: (() -> Unit)? = null,
    fieldBg: Color = LocalPalette.current.field,
) {
    val pal = LocalPalette.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = singleLine,
        textStyle = TextStyle(color = pal.onSurface, fontSize = fontSize.sp, fontWeight = FontWeight.Medium),
        cursorBrush = SolidColor(pal.primary),
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = KeyboardActions(onAny = { onImeAction?.invoke() }),
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .clip(RoundedCornerShape(23.dp))
                    .background(fieldBg)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(leadingIcon, null, pal.onSurfaceVariant, size = 20.dp)
                Spacer(Modifier.width(9.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(placeholder, color = pal.onSurfaceVariant.copy(alpha = 0.8f), fontSize = fontSize.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
                if (value.isNotEmpty() && onClear != null) {
                    IconAction(R.drawable.ic_close, "清空", onClear, size = 28.dp, iconSize = 16.dp, tint = pal.onSurfaceVariant)
                }
                if (trailing != null) trailing()
            }
        },
    )
}

// ---------- 弹层 ----------
/** 底部抽屉式弹层（详情 / 筛选 / 排序 / 版本 / 更多 / 配色 / 找包） */
@Composable
fun BottomSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeightFraction: Float = 0.88f,
    fillHeight: Boolean = false,
    bottomPadding: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val pal = LocalPalette.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val enter = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            enter.animateTo(1f, tween(durationMillis = 260, easing = FastOutSlowInEasing))
        }
        Box(Modifier.fillMaxSize()) {
            // 遮罩淡入 + 面板自底部弹入
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = enter.value }
                    .background(Color.Black.copy(alpha = 0.42f))
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            )
            BoxWithConstraints(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val p = enter.value
                        translationY = (1f - p) * 72.dp.toPx()
                        alpha = 0.35f + 0.65f * p
                    },
            ) {
                val maxH = maxHeight * maxHeightFraction
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (fillHeight) Modifier.height(maxH) else Modifier.heightIn(max = maxH))
                        .imePadding(),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = pal.panel,
                    border = BorderStroke(1.dp, pal.hair),
                    shadowElevation = 16.dp,
                ) {
                    Column(Modifier.navigationBarsPadding()) {
                        Box(
                            Modifier
                                .padding(top = 10.dp, bottom = 4.dp)
                                .align(Alignment.CenterHorizontally)
                                .size(width = 34.dp, height = 4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(pal.outlineVariant),
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (fillHeight) Modifier.weight(1f) else Modifier)
                                .padding(horizontal = 16.dp)
                                .padding(top = 4.dp, bottom = bottomPadding),
                            content = content,
                        )
                    }
                }
            }
        }
    }
}

/** 居中对话框（公告） */
@Composable
fun CenterDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val pal = LocalPalette.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val enter = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            enter.animateTo(1f, tween(durationMillis = 220, easing = FastOutSlowInEasing))
        }
        Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = enter.value }
                    .background(Color.Black.copy(alpha = 0.42f))
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            )
            Surface(
                modifier = modifier
                    .padding(horizontal = 20.dp)
                    .widthIn(max = 440.dp)
                    .graphicsLayer {
                        val p = enter.value
                        scaleX = 0.92f + 0.08f * p
                        scaleY = 0.92f + 0.08f * p
                        alpha = 0.4f + 0.6f * p
                    },
                shape = RoundedCornerShape(28.dp),
                color = pal.panel,
                border = BorderStroke(1.dp, pal.hair),
                shadowElevation = 18.dp,
            ) {
                Column(content = content)
            }
        }
    }
}

/** 底部提示条（snack） */
@Composable
fun SnackBar(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (LocalPalette.current.dark) LocalPalette.current.surfaceHighest else Color(0xFF2B2C33),
        contentColor = Color.White,
        shadowElevation = 6.dp,
    ) {
        Text(
            text,
            Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

/** 顶部进度条 */
@Composable
fun TopProgress(progress: Float?) {
    val pal = LocalPalette.current
    val animated by animateFloatAsState(
        targetValue = (progress ?: 0f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 220),
        label = "topProgress",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .height(3.dp)
            .background(pal.primaryContainer),
    ) {
        if (progress != null && progress >= 0f) {
            Box(
                Modifier
                    .fillMaxWidth(if (animated <= 0f) progress.coerceIn(0f, 1f) else animated)
                    .fillMaxHeight()
                    .background(pal.primary),
            )
        } else {
            Box(
                Modifier
                    .fillMaxWidth(0.35f)
                    .fillMaxHeight()
                    .background(pal.primary),
            )
        }
    }
}
