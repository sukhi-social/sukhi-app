package social.sukhi.shell.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import social.sukhi.shell.R

/*
 * The round face of about.sukhi.social (Zen Maru Gothic), fetched by the system's font
 * provider instead of carried in the app (each weight is ~4 MB). Until it arrives, and on a
 * device without the provider, text is in the system font. Korean has no glyphs in it and
 * falls back to the system's Korean face.
 */
private val provider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs,
)
private val zenMaru = GoogleFont("Zen Maru Gothic")

val SukhiFontFamily = FontFamily(
    Font(zenMaru, provider, FontWeight.Normal),
    Font(zenMaru, provider, FontWeight.Medium),
    Font(zenMaru, provider, FontWeight.Bold),
)

/** Follows the device: light paper by day, the lamp-lit room when the system is dark. */
@Composable
fun SukhiTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val lang = LocalConfiguration.current.locales[0].language
    val type = remember(lang) { sukhiTypography(SukhiFontFamily, lang) }
    SukhiThemeCore(if (dark) DarkColors else LightColors, type, content)
}
