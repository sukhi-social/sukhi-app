package social.sukhi.shell.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import social.sukhi.shell.R
import social.sukhi.shell.data.UI_LANG

/*
 * The faces of about.sukhi.social and web-next: Zen Maru Gothic for Japanese, Gothic A1 for
 * Korean, Nunito for Latin and Cyrillic. The system's font provider fetches them, so the app
 * doesn't carry them (a weight of Zen Maru Gothic alone is ~4 MB). Until one arrives, and on a
 * device without the provider, text is in the system font.
 */
private val provider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs,
)

private fun family(name: String): FontFamily = GoogleFont(name).let { f ->
    FontFamily(
        Font(f, provider, FontWeight.Normal),
        Font(f, provider, FontWeight.Medium),
        Font(f, provider, FontWeight.Bold),
    )
}

private val japanese = family("Zen Maru Gothic")
private val korean = family("Gothic A1")
private val latin = family("Nunito")

/** The letters for text in [lang]. Chinese keeps the Japanese face, and the system's for what it lacks. */
fun familyFor(lang: String): FontFamily = when (lang) { "ja", "zh" -> japanese; "ko" -> korean; else -> latin }

/** Follows the device: light paper by day, the lamp-lit room when the system is dark. */
@Composable
fun SukhiTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    // the app's own words; what people wrote is set by its own language (Words.kt)
    SukhiThemeCore(if (dark) DarkColors else LightColors, typeIn(UI_LANG), content)
}
