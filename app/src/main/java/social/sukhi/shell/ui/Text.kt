package social.sukhi.shell.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.font.FontWeight
import androidx.core.text.HtmlCompat
import coil.compose.AsyncImage
import java.time.Duration
import java.time.Instant
import social.sukhi.shell.data.Emoji

/** Post HTML to plain text, keeping line and paragraph breaks. */
fun htmlToText(html: String): String = toSpanned(html).toString().trim()

private fun toSpanned(html: String) =
    HtmlCompat.fromHtml(
        html.replace(Regex("<br\\s*/?>"), "\n").replace("</p>", "\n\n").replace(Regex("\\s*\n\\s*\n\\s*\n+"), "\n\n"),
        HtmlCompat.FROM_HTML_MODE_COMPACT,
    )

/** Rough length of a post for deciding whether to fold it. */
fun isLong(text: String): Boolean = text.length + text.count { it == '\n' } * 30 > 220

fun ago(iso: String): String = try {
    val d = Duration.between(Instant.parse(iso), Instant.now())
    when {
        d.seconds < 60 -> "いま"
        d.toMinutes() < 60 -> "${d.toMinutes()}分"
        d.toHours() < 24 -> "${d.toHours()}時間"
        else -> "${d.toDays()}日"
    }
} catch (e: Exception) { "" }

class Rich(val text: AnnotatedString, val inline: Map<String, InlineTextContent>)

private val emojiRe = Regex(":([A-Za-z0-9_]+):")

/**
 * Text with custom emoji drawn inline, and (when [links] is given) tappable links.
 * [links] are (start, end, url) over [plain].
 */
fun buildRich(plain: String, emojis: List<Emoji>, links: List<Triple<Int, Int, String>>, linkColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified, onLink: (String) -> Unit): Rich {
    val byCode = emojis.associateBy { it.shortcode }
    val matches = emojiRe.findAll(plain).filter { it.groupValues[1] in byCode }.associateBy { it.range.first }
    val used = LinkedHashMap<String, InlineTextContent>()
    val sorted = links.filter { it.first < it.second }.sortedBy { it.first }
    val text = buildAnnotatedString {
        var li = 0
        var open = false
        var openEnd = 0
        var i = 0
        while (i < plain.length) {
            if (open && i >= openEnd) { pop(); open = false }
            while (!open && li < sorted.size && sorted[li].first < i) li++
            if (!open && li < sorted.size && sorted[li].first == i) {
                val (_, e, url) = sorted[li++]
                pushLink(LinkAnnotation.Clickable(url, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.None))) { onLink(url) })
                open = true; openEnd = e
            }
            val m = matches[i]
            if (m != null) {
                val code = m.groupValues[1]
                used.getOrPut(code) {
                    InlineTextContent(Placeholder(1.3.em, 1.3.em, PlaceholderVerticalAlign.TextCenter)) {
                        AsyncImage(model = byCode[code]!!.url, contentDescription = ":$code:", modifier = Modifier.fillMaxSize())
                    }
                }
                appendInlineContent(code, m.value)
                i = m.range.last + 1
            } else { append(plain[i]); i++ }
        }
        if (open) pop()
    }
    return Rich(text, used)
}

/** HTML to [Rich], with links (and the tap handler) from the `<a>` tags. */
fun richFromHtml(html: String, emojis: List<Emoji>, linkColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified, onLink: (String) -> Unit): Rich {
    val sp = toSpanned(html)
    val plain = sp.toString().trimEnd()
    val links = sp.getSpans(0, sp.length, android.text.style.URLSpan::class.java).mapNotNull { u ->
        val s = sp.getSpanStart(u); val e = minOf(sp.getSpanEnd(u), plain.length)
        if (s in 0 until e) Triple(s, e, u.url) else null
    }
    return buildRich(plain, emojis, links, linkColor, onLink)
}

/** A line of text (a name, say) that may contain custom emoji. */
@Composable
fun EmojiText(text: String, emojis: List<Emoji>, modifier: Modifier = Modifier, fontWeight: FontWeight? = null,
              color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, maxLines: Int = 1) {
    val r = remember(text, emojis) { buildRich(text, emojis, emptyList()) {} }
    Text(r.text, inlineContent = r.inline, modifier = modifier, fontWeight = fontWeight, color = color, fontSize = fontSize, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}
