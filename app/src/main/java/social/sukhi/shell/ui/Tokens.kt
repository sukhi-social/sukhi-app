package social.sukhi.shell.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * Design tokens, copied from sukhi-fedi's web-next (public/css/tokens.css), so the app and the
 * web read as the same place: warm cream paper, brown ink, one orange.
 *
 * Only plain Compose here (no Android imports), so the same file can be drawn on the desktop
 * for previews. The Android-only part (fonts, system bars) is in Theme.kt.
 */

@Immutable
data class SukhiColors(
    val bg: Color,
    val surface: Color,
    val text: Color,
    val textMuted: Color,
    val border: Color,
    val borderStrong: Color,
    /** The edge of something you press or type into (3:1 on the paper). */
    val control: Color,
    /** Only for what is looked at (a mark, a wash). Never for text: it is under 4.5:1. */
    val accent: Color,
    val accentSoft: Color,
    /** The orange anything read uses: link text, a labelled button. */
    val accentStrong: Color,
    val onAccent: Color,
    /** The one red: "this undoes" or "this failed". Never decoration. */
    val danger: Color,
    val dark: Boolean,
) {
    /** Ink at low opacity, so washes stay in the paper family. */
    val fillSoft get() = text.copy(alpha = 0.06f)
    val fillHover get() = text.copy(alpha = 0.11f)
    val fillActive get() = text.copy(alpha = 0.14f)
    val fillActiveEdge get() = text.copy(alpha = 0.34f)
    val scrim get() = Color(0x73000000)
}

val LightColors = SukhiColors(
    bg = Color(0xFFFFFAF3),
    surface = Color(0xFFFFFFFF),
    text = Color(0xFF3D3029),
    textMuted = Color(0xFF7A685B),
    border = Color(0xFFF0DFCC),
    borderStrong = Color(0xFFDCC7AE),
    control = Color(0xFF9C8878),
    accent = Color(0xFFD9702E),
    accentSoft = Color(0xFFFDE8D4),
    accentStrong = Color(0xFFA34D16),
    onAccent = Color(0xFFFFFFFF),
    danger = Color(0xFF9E3B2E),
    dark = false,
)

/** The same room with the lamp lit. */
val DarkColors = SukhiColors(
    bg = Color(0xFF1F1915),
    surface = Color(0xFF2A221C),
    text = Color(0xFFF3E9DF),
    textMuted = Color(0xFFB9A797),
    border = Color(0xFF3D3027),
    borderStrong = Color(0xFF54453A),
    control = Color(0xFF8A7767),
    accent = Color(0xFFF0A56B),
    accentSoft = Color(0xFF3A2B20),
    accentStrong = Color(0xFFF0A56B),
    onAccent = Color(0xFF1F1915),
    danger = Color(0xFFE58A78),
    dark = true,
)

/** Spacing, as web-next's --space-*. */
object Space {
    val s1 = 4.dp
    val s2 = 8.dp
    val s3 = 12.dp
    val s4 = 16.dp
    val s5 = 20.dp
    val s6 = 24.dp
    val s8 = 32.dp
}

/** Round cards with a hairline, pills for what you press. */
object Radius {
    val card = 16.dp
    val sm = 11.dp
    val pill = RoundedCornerShape(percent = 50)
    /** Avatars are soft squares, as on the web (--radius-sm on a 40px face). */
    val avatar = RoundedCornerShape(percent = 28)
}

/** Android's press size (Google: 48dp). The web reads the same number on Android. */
val TapMin = 48.dp

val LocalSukhiColors = staticCompositionLocalOf { LightColors }

object SukhiTheme {
    val colors: SukhiColors @Composable @ReadOnlyComposable get() = LocalSukhiColors.current
}

// The names the screens were first written with. They now follow the theme (light or dark).
val Accent: Color @Composable @ReadOnlyComposable get() = SukhiTheme.colors.accentStrong
val Paper: Color @Composable @ReadOnlyComposable get() = SukhiTheme.colors.bg
/** A sheet laid on the paper: dialogs, link cards, text fields. */
val Sheet: Color @Composable @ReadOnlyComposable get() = SukhiTheme.colors.surface
val Ink: Color @Composable @ReadOnlyComposable get() = SukhiTheme.colors.text
val Muted: Color @Composable @ReadOnlyComposable get() = SukhiTheme.colors.textMuted
val Chip: Color @Composable @ReadOnlyComposable get() = SukhiTheme.colors.accentSoft
val Line: Color @Composable @ReadOnlyComposable get() = SukhiTheme.colors.border
val Danger: Color @Composable @ReadOnlyComposable get() = SukhiTheme.colors.danger
val FillSoft: Color @Composable @ReadOnlyComposable get() = SukhiTheme.colors.fillSoft
val FillActive: Color @Composable @ReadOnlyComposable get() = SukhiTheme.colors.fillActive

/**
 * Space between letters, by the language of the text: Japanese a little open. Korean by its face:
 * Pretendard as drawn, only its titles a touch closer; the face of an article's [page] tighter.
 */
fun trackingFor(lang: String, page: Boolean = false, size: Float = 17f): TextUnit = when {
    lang == "ja" -> 0.075.em
    lang != "ko" -> 0.em
    page -> if (size >= 19f) (-0.02).em else if (size < 15f) (-0.015).em else (-0.03).em
    else -> if (size >= 19f) (-0.01).em else 0.em
}

/** The spacing on a space between Korean words: wider than between letters, so each word holds together. */
val KoreanWordGap = 0.02.em

/**
 * Languages that want more room between lines than Latin does: Japanese, Chinese and Korean letters
 * fill their square, and Thai, the Indic scripts and Arabic carry marks above and below.
 */
private val roomy = setOf("ja", "zh", "ko", "th", "lo", "km", "my", "hi", "mr", "ne", "bn", "ta", "te", "ar", "fa", "ur", "he")

/**
 * Type, as web-next: one size step per role, line height 1.6, and the spacing of the text's
 * language. Latin letters are smaller in their line, so theirs sit a little closer. Pretendard
 * looks small beside the others, so Korean outside an article's [page] is half a step larger.
 */
fun sukhiTypography(family: FontFamily = FontFamily.Default, lang: String = "ja", page: Boolean = false): Typography {
    val grow = if (lang == "ko" && !page) 0.5f else 0f
    fun s(size: Float, weight: FontWeight = FontWeight.Normal, leading: Float = 1.6f): TextStyle {
        val l = when {
            lang in roomy -> leading
            leading < 1.6f -> minOf(leading, 1.3f)
            size > 14f -> 1.55f
            else -> 1.5f
        }
        return TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = (size * l).sp, fontWeight = weight, letterSpacing = trackingFor(lang, page, size))
    }
    return Typography(
        displaySmall = s(34f, FontWeight.Bold, 1.3f),   // --text-2xl
        headlineMedium = s(28f, FontWeight.Bold, 1.35f),
        headlineSmall = s(24f, FontWeight.Bold, 1.4f),  // --text-xl
        titleLarge = s(22f, FontWeight.Bold, 1.4f),
        titleMedium = s(19f, FontWeight.Bold, 1.45f),   // --text-lg
        titleSmall = s(17f, FontWeight.Bold),
        bodyLarge = s(17f + grow),                      // --text-base: what Text uses by default
        bodyMedium = s(14f + grow),                     // --text-sm
        bodySmall = s(12f),
        labelLarge = s(15f, FontWeight.Bold, 1.3f),     // buttons
        labelMedium = s(12f, FontWeight.Bold, 1.3f),    // section heads
        labelSmall = s(11f, FontWeight.Medium, 1.3f),   // the bottom bar
    )
}

/** An article's paragraphs, read at length: Latin a step larger with closer lines, the others airier. */
fun Typography.article(lang: String): TextStyle =
    if (lang in roomy) bodyLarge.copy(lineHeight = 1.75.em) else bodyLarge.copy(fontSize = 18.sp, lineHeight = 1.65.em)

val SukhiShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(Radius.sm),
    medium = RoundedCornerShape(Radius.card),
    large = RoundedCornerShape(Radius.card),
    extraLarge = RoundedCornerShape(24.dp),
)

/** Material's roles, filled from the tokens, so the stock parts (menus, switches, sheets) fit. */
fun SukhiColors.toScheme(): ColorScheme {
    val raised = fillActive.compositeOver(bg)
    val soft = fillSoft.compositeOver(bg)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accentStrong, onPrimary = onAccent,
        primaryContainer = accentSoft, onPrimaryContainer = text,
        secondary = accentStrong, onSecondary = onAccent,
        secondaryContainer = accentSoft, onSecondaryContainer = text,
        tertiary = accentStrong, onTertiary = onAccent,
        background = bg, onBackground = text,
        surface = bg, onSurface = text,
        surfaceVariant = soft, onSurfaceVariant = textMuted,
        surfaceTint = Color.Transparent,
        surfaceBright = surface, surfaceDim = soft,
        surfaceContainerLowest = surface, surfaceContainerLow = bg,
        surfaceContainer = surface, surfaceContainerHigh = surface, surfaceContainerHighest = raised,
        outline = control, outlineVariant = border,
        error = danger, onError = onAccent,
        scrim = Color.Black,
    )
}

/** The theme without anything Android-only. [SukhiTheme] (Theme.kt) passes the fonts and the device's light/dark. */
@Composable
fun SukhiThemeCore(colors: SukhiColors, typography: Typography = sukhiTypography(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSukhiColors provides colors) {
        MaterialTheme(colorScheme = colors.toScheme(), typography = typography, shapes = SukhiShapes, content = content)
    }
}

/**
 * The system's font size is set large (150% or more). Rows that sit side by side at the usual
 * size then wrap onto more lines rather than clip or squeeze; nothing is made smaller to fit.
 */
val bigText: Boolean
    @Composable @ReadOnlyComposable get() = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.5f
