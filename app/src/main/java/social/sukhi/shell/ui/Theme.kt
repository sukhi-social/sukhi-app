package social.sukhi.shell.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import social.sukhi.shell.R
import social.sukhi.shell.data.UI_LANG

/*
 * Zen Maru Gothic for Japanese and Nunito for Latin and Cyrillic, as on the web. The system's font
 * provider fetches them, so the app doesn't carry them (a weight of Zen Maru Gothic alone is
 * ~4 MB). Until one arrives, and on a device without the provider, text is in the system font.
 *
 * Korean comes with the app, since the provider has neither face: Pretendard for what flows past
 * (posts, names, notices), whose words stand apart at a glance, and NanumSquareRound for an
 * article, round and slower to read. Both are under the SIL Open Font License, kept as released;
 * its text is in assets/licenses.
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
private val korean = FontFamily(Font(R.font.pretendard_regular, FontWeight.Normal), Font(R.font.pretendard_bold, FontWeight.Bold))
private val koreanPage = FontFamily(Font(R.font.nanum_square_round_regular, FontWeight.Normal), Font(R.font.nanum_square_round_bold, FontWeight.Bold))
private val latin = family("Nunito")

/** The letters for text in [lang], on an article's [page] or not. Chinese keeps the Japanese face, and the system's for what it lacks. */
fun familyFor(lang: String, page: Boolean = false): FontFamily = when (lang) { "ja", "zh" -> japanese; "ko" -> if (page) koreanPage else korean; else -> latin }

/** Follows the device: light paper by day, the lamp-lit room when the system is dark. */
@Composable
fun SukhiTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    // the app's own words; what people wrote is set by its own language (Words.kt)
    SukhiThemeCore(if (dark) DarkColors else LightColors, typeIn(UI_LANG), content)
}
