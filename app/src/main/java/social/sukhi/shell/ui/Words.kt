package social.sukhi.shell.ui

import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import social.sukhi.shell.data.Script
import social.sukhi.shell.data.scriptRuns
import social.sukhi.shell.data.textLang

/*
 * Words people wrote (as opposed to the app's own, which are Japanese): each is set in its own
 * language's letters and spacing, as [textLang] reads it.
 */

private val types = HashMap<Pair<String, Boolean>, Typography>()

/** The type sizes and spacing for text in [lang] (see [sukhiTypography]); [page]: an article, read whole. */
fun typeIn(lang: String, page: Boolean = false): Typography =
    synchronized(types) { types.getOrPut(lang to page) { sukhiTypography(familyFor(lang, page), lang, page) } }

/**
 * Text in [lang] with the other scripts in it set in their own letters. One Compose FontFamily
 * doesn't fall back letter by letter, and what it lacks would come from the system font.
 * Latin inside Japanese stays in the Japanese face, whose Latin is drawn to go with it.
 * Where the text already chose a font (code), it is left alone. In Korean text the spaces between
 * words are set a little wider, but not the ones inside a run of Latin.
 */
fun AnnotatedString.inScripts(lang: String, page: Boolean = false): AnnotatedString {
    val base = when (lang) { "ja", "zh" -> Script.Japanese; "ko" -> Script.Hangul; else -> Script.Other }
    val runs = scriptRuns(text).filter { it.script != base && !(it.script == Script.Other && base == Script.Japanese) }
    val gaps = if (base == Script.Hangul) text.indices.filter { i -> text[i] == ' ' && runs.none { i in it.start until it.end } } else emptyList()
    if (runs.isEmpty() && gaps.isEmpty()) return this
    val chosen = spanStyles.filter { it.item.fontFamily != null }
    val src = this
    return buildAnnotatedString {
        append(src)
        for (r in runs) {
            if (chosen.any { it.start < r.end && r.start < it.end }) continue
            val style = when (r.script) {
                Script.Japanese -> SpanStyle(fontFamily = familyFor("ja"), letterSpacing = trackingFor("zh"))
                Script.Hangul -> SpanStyle(fontFamily = familyFor("ko", page), letterSpacing = trackingFor("ko", page))
                Script.Other -> SpanStyle(fontFamily = familyFor("en"), letterSpacing = trackingFor("en"))
            }
            addStyle(style, r.start, r.end)
        }
        for (i in gaps) if (chosen.none { i in it.start until it.end }) addStyle(SpanStyle(letterSpacing = KoreanWordGap), i, i + 1)
    }
}

/** A plain piece of what someone wrote: a handle, a poll choice, a link's title. [role] picks its size; [page]: part of an article. */
@Composable
fun Words(
    text: String, modifier: Modifier = Modifier, lang: String? = null, role: Typography.() -> TextStyle = { bodyLarge },
    color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, fontWeight: FontWeight? = null, maxLines: Int = Int.MAX_VALUE,
    page: Boolean = false,
) {
    val l = remember(text, lang) { textLang(lang, text) }
    val t = remember(text, l, page) { AnnotatedString(text).inScripts(l, page) }
    Text(t, modifier, style = typeIn(l, page).role().sized(fontSize), color = color, fontWeight = fontWeight, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/**
 * The style at another size, its line height scaled with it. A bare fontSize on Text keeps the
 * role's line height (it is in sp), so small words sat far apart, as in a link card's description.
 */
fun TextStyle.sized(size: TextUnit): TextStyle = when {
    size == TextUnit.Unspecified -> this
    lineHeight.isSp && fontSize.isSp && size.isSp -> copy(fontSize = size, lineHeight = (lineHeight.value * size.value / fontSize.value).sp)
    else -> copy(fontSize = size)
}

/** "@name@server": always Latin letters. */
@Composable
fun Handle(acct: String, modifier: Modifier = Modifier, role: Typography.() -> TextStyle = { bodyMedium }) =
    Words(if (acct.startsWith("@")) acct else "@$acct", modifier, lang = "en", role = role, color = Muted, maxLines = 1)
