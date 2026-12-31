package github.lovelisy.honorotafinder.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 与网页版 theme.js 一致的 Material 3 配色 token。 */
data class Palette(
    val dark: Boolean,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    val surface: Color,
    val onSurface: Color,
    val surfaceLowest: Color,
    val surfaceLow: Color,
    val surfaceContainer: Color,
    val surfaceHigh: Color,
    val surfaceHighest: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val outlineVariant: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
)

private val LIGHT = Palette(
    dark = false,
    primary = Color(0xFF0A59F7), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE2FF), onPrimaryContainer = Color(0xFF00174B),
    secondaryContainer = Color(0xFFE2E7F9), onSecondaryContainer = Color(0xFF151B2C),
    tertiary = Color(0xFF7B4E79), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD7FA), onTertiaryContainer = Color(0xFF310A34),
    surface = Color(0xFFFBF8FF), onSurface = Color(0xFF1A1B21),
    surfaceLowest = Color(0xFFFFFFFF),
    surfaceLow = Color(0xFFF5F2FA),
    surfaceContainer = Color(0xFFEFEDF4),
    surfaceHigh = Color(0xFFE9E7EF),
    surfaceHighest = Color(0xFFE4E1E9),
    onSurfaceVariant = Color(0xFF45464F), outline = Color(0xFF767680), outlineVariant = Color(0xFFC6C6D0),
    error = Color(0xFFBA1A1A), onError = Color(0xFFFFFFFF), errorContainer = Color(0xFFFFDAD6),
)

private val DARK = Palette(
    dark = true,
    primary = Color(0xFFB4C5FF), onPrimary = Color(0xFF002E6A),
    primaryContainer = Color(0xFF004494), onPrimaryContainer = Color(0xFFDCE2FF),
    secondaryContainer = Color(0xFF414659), onSecondaryContainer = Color(0xFFE2E7F9),
    tertiary = Color(0xFFEBB5E7), onTertiary = Color(0xFF4B2748),
    tertiaryContainer = Color(0xFF613F61), onTertiaryContainer = Color(0xFFFFD7FA),
    surface = Color(0xFF121318), onSurface = Color(0xFFE3E1E9),
    surfaceLowest = Color(0xFF0D0E13),
    surfaceLow = Color(0xFF1A1B21),
    surfaceContainer = Color(0xFF1E1F25),
    surfaceHigh = Color(0xFF292A2F),
    surfaceHighest = Color(0xFF34343A),
    onSurfaceVariant = Color(0xFFC6C5D0), outline = Color(0xFF90909A), outlineVariant = Color(0xFF45464F),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF93000A),
)

/** 跟随手机壁纸取色（Android 12+ 动态色彩）。 */
const val ACCENT_PHONE = "phone"

/** 5 套 MD3 配色（由 [ACCENT_PHONE] 作为默认值，其余仅覆盖 primary/tertiary 系列）。 */
data class Accent(val id: String, val label: String, val swatch: Color, val light: AccentColors, val dark: AccentColors)

data class AccentColors(
    val primary: Color, val onPrimary: Color, val primaryContainer: Color, val onPrimaryContainer: Color,
    val tertiary: Color, val tertiaryContainer: Color, val onTertiaryContainer: Color,
)

val ACCENTS: List<Accent> = listOf(
    Accent(
        "blue", "蓝色", Color(0xFF0A59F7),
        AccentColors(
            Color(0xFF0A59F7), Color(0xFFFFFFFF), Color(0xFFDCE2FF), Color(0xFF00174B),
            Color(0xFF7B4E79), Color(0xFFFFD7FA), Color(0xFF310A34)
        ),
        AccentColors(
            Color(0xFFB4C5FF), Color(0xFF002E6A), Color(0xFF004494), Color(0xFFDCE2FF),
            Color(0xFFEBB5E7), Color(0xFF613F61), Color(0xFFFFD7FA)
        )
    ),
    Accent(
        "violet", "紫色", Color(0xFF6750A4),
        AccentColors(
            Color(0xFF6750A4), Color(0xFFFFFFFF), Color(0xFFEADDFF), Color(0xFF21005D),
            Color(0xFF7D5260), Color(0xFFFFD8E4), Color(0xFF31111D)
        ),
        AccentColors(
            Color(0xFFD0BCFF), Color(0xFF381E72), Color(0xFF4F378B), Color(0xFFEADDFF),
            Color(0xFFEFB8C8), Color(0xFF633B48), Color(0xFFFFD8E4)
        )
    ),
    Accent(
        "green", "绿色", Color(0xFF146C2E),
        AccentColors(
            Color(0xFF146C2E), Color(0xFFFFFFFF), Color(0xFFA6F4B8), Color(0xFF00210B),
            Color(0xFF00658E), Color(0xFFC6E7FF), Color(0xFF001E2E)
        ),
        AccentColors(
            Color(0xFF8BDA9B), Color(0xFF00391A), Color(0xFF005022), Color(0xFFA6F4B8),
            Color(0xFF8ACFF8), Color(0xFF004D6E), Color(0xFFC6E7FF)
        )
    ),
    Accent(
        "teal", "青色", Color(0xFF006A6A),
        AccentColors(
            Color(0xFF006A6A), Color(0xFFFFFFFF), Color(0xFF9CF0EF), Color(0xFF002020),
            Color(0xFF4F5E99), Color(0xFFDDE1FF), Color(0xFF091A51)
        ),
        AccentColors(
            Color(0xFF80D4D3), Color(0xFF003737), Color(0xFF004F4F), Color(0xFF9CF0EF),
            Color(0xFFB6C4FF), Color(0xFF374675), Color(0xFFDDE1FF)
        )
    ),
    Accent(
        "orange", "橙色", Color(0xFF8B5000),
        AccentColors(
            Color(0xFF8B5000), Color(0xFFFFFFFF), Color(0xFFFFDCC2), Color(0xFF2D1600),
            Color(0xFF6B5B00), Color(0xFFF5E285), Color(0xFF211C00)
        ),
        AccentColors(
            Color(0xFFFFB77C), Color(0xFF4A2800), Color(0xFF6B3A00), Color(0xFFFFDCC2),
            Color(0xFFD8C76A), Color(0xFF524500), Color(0xFFF5E285)
        )
    ),
)

/** 从系统动态取色（Material You）方案构造 Palette。 */
fun paletteFromScheme(s: ColorScheme, dark: Boolean): Palette = Palette(
    dark = dark,
    primary = s.primary, onPrimary = s.onPrimary,
    primaryContainer = s.primaryContainer, onPrimaryContainer = s.onPrimaryContainer,
    secondaryContainer = s.secondaryContainer, onSecondaryContainer = s.onSecondaryContainer,
    tertiary = s.tertiary, onTertiary = s.onTertiary,
    tertiaryContainer = s.tertiaryContainer, onTertiaryContainer = s.onTertiaryContainer,
    surface = s.surface, onSurface = s.onSurface,
    surfaceLowest = s.surfaceContainerLowest, surfaceLow = s.surfaceContainerLow,
    surfaceContainer = s.surfaceContainer, surfaceHigh = s.surfaceContainerHigh,
    surfaceHighest = s.surfaceContainerHighest,
    onSurfaceVariant = s.onSurfaceVariant, outline = s.outline, outlineVariant = s.outlineVariant,
    error = s.error, onError = s.onError, errorContainer = s.errorContainer,
)

/** 配色显示名（含「跟随手机」）。 */
fun accentLabel(id: String): String =
    if (id == ACCENT_PHONE) "跟随手机" else ACCENTS.firstOrNull { it.id == id }?.label ?: "蓝色"

/** 系统是否支持动态取色（Android 12 / API 31 及以上）。 */
fun hasDynamicColor(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

fun paletteFor(accentId: String, dark: Boolean): Palette {
    val base = if (dark) DARK else LIGHT
    val a = ACCENTS.firstOrNull { it.id == accentId } ?: ACCENTS[0]
    val c = if (dark) a.dark else a.light
    return base.copy(
        primary = c.primary, onPrimary = c.onPrimary,
        primaryContainer = c.primaryContainer, onPrimaryContainer = c.onPrimaryContainer,
        tertiary = c.tertiary, tertiaryContainer = c.tertiaryContainer,
        onTertiaryContainer = c.onTertiaryContainer,
    )
}

private fun Palette.toColorScheme(): ColorScheme {
    val light = !dark
    val base = if (light) lightColorScheme() else darkColorScheme()
    return base.copy(
        primary = primary, onPrimary = onPrimary,
        primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
        secondary = onSurfaceVariant, onSecondary = surface,
        secondaryContainer = secondaryContainer, onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary, onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer, onTertiaryContainer = onTertiaryContainer,
        background = surface, onBackground = onSurface,
        surface = surface, onSurface = onSurface,
        surfaceVariant = surfaceHighest, onSurfaceVariant = onSurfaceVariant,
        surfaceContainerLowest = surfaceLowest, surfaceContainerLow = surfaceLow,
        surfaceContainer = surfaceContainer, surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = surfaceHighest,
        outline = outline, outlineVariant = outlineVariant,
        error = error, onError = onError, errorContainer = errorContainer,
        scrim = Color(0xFF000000),
    )
}

val LocalPalette = compositionLocalOf { LIGHT }

val AppTypography = Typography()

@Composable
fun AppTheme(accentId: String, darkOverride: Boolean?, content: @Composable () -> Unit) {
    val dark = darkOverride ?: isSystemInDarkTheme()
    val context = LocalContext.current
    val pal = remember(accentId, dark) {
        if (accentId == ACCENT_PHONE && hasDynamicColor()) {
            val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            paletteFromScheme(scheme, dark)
        } else {
            paletteFor(accentId, dark)
        }
    }
    CompositionLocalProvider(LocalPalette provides pal) {
        MaterialTheme(
            colorScheme = pal.toColorScheme(),
            typography = AppTypography,
            content = content,
        )
    }
}

/** 常用文字样式 */
object T {
    val heroTitle = TextStyle(fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.W800, letterSpacing = (-0.5).sp)
    val heroSub = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
    val cardVer = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
    val cardMeta = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
    val label = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    val chip = TextStyle(fontSize = 12.5.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    val statVal = TextStyle(fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
    val statLbl = TextStyle(fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
    val mono = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp)
    val title = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
}
