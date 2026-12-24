package social.sukhi.shell.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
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
import android.content.Context
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.time.Duration
import java.time.Instant
import social.sukhi.shell.data.Emoji
import social.sukhi.shell.data.textLang

/** Post HTML to plain text, keeping line and paragraph breaks. */
fun htmlToText(html: String): String = toSpanned(html).toString().replace(PARAGRAPH, '\n').trim()

private val paragraphStart = Regex("""<p(\s[^>]*)?>""", RegexOption.IGNORE_CASE)

private fun toSpanned(html: String) =
    HtmlCompat.fromHtml(
        html.replace(Regex("<br\\s*/?>"), "\n").replace("</p>", "\n\n").replace(Regex("\\s*\n\\s*\n\\s*\n+"), "\n\n")
            // each paragraph after the first is marked, to leave an empty line before it as the web does
            // (the parser itself gives only a line break between paragraphs)
            .replace(paragraphStart) { if (it.range.first == 0) it.value else it.value + PARAGRAPH }
            // a mention's display name after its handle (Hackers' Pub): marked, to draw it quieter, with a space before it
            .replace(Regex("""<span class="name">(.*?)</span>""")) { " $NAME_OPEN${it.groupValues[1]}$NAME_CLOSE" },
        HtmlCompat.FROM_HTML_MODE_COMPACT,
    )

/** Marks (private use) around a mention's display name, taken out again before drawing. */
private const val NAME_OPEN = '\uE000'
private const val NAME_CLOSE = '\uE001'
private const val PARAGRAPH = '\uE002'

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
 * [links] are (start, end, url) over [plain]. [images]: pictures the HTML had inline, by their
 * place in [plain] (one U+FFFC each); one inside a link is a mention's face, drawn small and round.
 * [quiet]: ranges drawn in [quietColor] (a mention's display name).
 */
fun buildRich(
    plain: String, emojis: List<Emoji>, links: List<Triple<Int, Int, String>>,
    linkColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
    images: Map<Int, String> = emptyMap(), quiet: List<IntRange> = emptyList(),
    quietColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
    styles: List<Pair<IntRange, SpanStyle>> = emptyList(),
    onLink: (String) -> Unit,
): Rich {
    val byCode = emojis.associateBy { it.shortcode }
    val matches = emojiRe.findAll(plain).filter { it.groupValues[1] in byCode }.associateBy { it.range.first }
    val used = LinkedHashMap<String, InlineTextContent>()
    val sorted = links.filter { it.first < it.second }.sortedBy { it.first }
    fun inLink(i: Int) = sorted.any { i >= it.first && i < it.second }
    val text = buildAnnotatedString {
        var li = 0
        var open = false
        var openEnd = 0
        var i = 0
        // where each character of [plain] landed (a dropped U+FFFC moves the rest back by one)
        val pos = IntArray(plain.length + 1)
        while (i < plain.length) {
            pos[i] = length
            if (open && i >= openEnd) { pop(); open = false }
            while (!open && li < sorted.size && sorted[li].first < i) li++
            if (!open && li < sorted.size && sorted[li].first == i) {
                val (_, e, url) = sorted[li++]
                pushLink(LinkAnnotation.Clickable(url, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.None))) { onLink(url) })
                open = true; openEnd = e
            }
            val m = matches[i]
            val img = images[i]
            if (m != null) {
                val code = m.groupValues[1]
                used.getOrPut(code) {
                    InlineTextContent(Placeholder(1.3.em, 1.3.em, PlaceholderVerticalAlign.TextCenter)) {
                        EmojiImage(byCode[code]!!.url, code)
                    }
                }
                appendInlineContent(code, m.value)
                for (k in i..m.range.last) pos[k] = pos[i] + (k - i)
                i = m.range.last + 1
            } else if (img != null) {
                val face = inLink(i)
                val id = (if (face) "face:" else "img:") + img
                used.getOrPut(id) {
                    if (face) InlineTextContent(Placeholder(1.1.em, 1.em, PlaceholderVerticalAlign.TextCenter)) {
                        // a little gap after the face, as the web leaves one
                        Box(Modifier.fillMaxSize().padding(end = 2.dp)) {
                            EmojiImage(img, "", Modifier.fillMaxSize().clip(CircleShape))
                        }
                    } else InlineTextContent(Placeholder(1.3.em, 1.3.em, PlaceholderVerticalAlign.TextCenter)) { EmojiImage(img, "") }
                }
                appendInlineContent(id, "\uFFFC")
                i++
            } else if (plain[i] == '\uFFFC') { i++ } // a picture we have no address for: leave nothing, not "OBJ"
            else { append(plain[i]); i++ }
        }
        if (open) pop()
        pos[plain.length] = length
        fun span(r: IntRange) = pos[r.first.coerceIn(0, plain.length)] until pos[(r.last + 1).coerceIn(0, plain.length)]
        styles.forEach { (r, st) -> span(r).let { if (!it.isEmpty()) addStyle(st, it.first, it.last + 1) } }
        quiet.forEach { r -> span(r).let { if (!it.isEmpty()) addStyle(SpanStyle(color = quietColor, fontWeight = FontWeight.Normal), it.first, it.last + 1) } }
    }
    return Rich(text, used)
}

/** HTML to [Rich], with links (and the tap handler) from the `<a>` tags, and its inline pictures. */
fun richFromHtml(html: String, emojis: List<Emoji>, linkColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
                 quietColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified, onLink: (String) -> Unit): Rich {
    val sp = toSpanned(html)
    val raw = sp.toString().trimEnd()
    val pics = sp.getSpans(0, sp.length, android.text.style.ImageSpan::class.java).mapNotNull { im ->
        im.source?.takeIf { it.startsWith("https://") }?.let { sp.getSpanStart(im) to it }
    }.toMap()
    // take the name marks out, keeping where everything else moved to
    val at = IntArray(raw.length + 1)
    val plain = StringBuilder()
    val quiet = mutableListOf<IntRange>()
    val images = HashMap<Int, String>()
    var from = -1
    raw.forEachIndexed { i, ch ->
        at[i] = plain.length
        when (ch) {
            NAME_OPEN -> from = plain.length
            NAME_CLOSE -> { if (from >= 0 && plain.length > from) quiet += from until plain.length; from = -1 }
            PARAGRAPH -> if (plain.isNotEmpty() && !plain.endsWith("\n\n")) plain.append('\n')
            else -> { pics[i]?.let { images[plain.length] = it }; plain.append(ch) }
        }
    }
    at[raw.length] = plain.length
    val links = sp.getSpans(0, sp.length, android.text.style.URLSpan::class.java).mapNotNull { u ->
        val s0 = sp.getSpanStart(u); val e0 = minOf(sp.getSpanEnd(u), raw.length)
        if (s0 in 0 until e0) Triple(at[s0], at[e0], u.url) else null
    }
    // bold and italic, as the HTML has them (an article's title in a post, a <b> or <em> in one)
    val styles = sp.getSpans(0, sp.length, android.text.style.StyleSpan::class.java).mapNotNull { st ->
        val s0 = sp.getSpanStart(st); val e0 = minOf(sp.getSpanEnd(st), raw.length)
        val style = when (st.style) {
            android.graphics.Typeface.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
            android.graphics.Typeface.ITALIC -> SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            android.graphics.Typeface.BOLD_ITALIC -> SpanStyle(fontWeight = FontWeight.Bold, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            else -> null
        }
        if (style != null && s0 in 0 until e0) (at[s0] until at[e0]) to style else null
    }
    return buildRich(plain.toString(), emojis, links, linkColor, images, quiet, quietColor, styles, onLink)
}

/** A line of text (a name, say) that may contain custom emoji, set in its own language ([lang] if it says one). */
@Composable
fun EmojiText(text: String, emojis: List<Emoji>, modifier: Modifier = Modifier, fontWeight: FontWeight? = null,
              color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, maxLines: Int = 1, lang: String? = null) {
    val r = remember(text, emojis) { buildRich(text, emojis, emptyList()) {} }
    val l = remember(text, lang) { textLang(lang, text) }
    val t = remember(r, l) { r.text.inScripts(l) }
    Text(t, inlineContent = r.inline, style = typeIn(l).bodyLarge.sized(fontSize), modifier = modifier, fontWeight = fontWeight, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}


/**
 * Custom emoji are the same few images repeated all over a screen. Coil 2 doesn't merge requests
 * that are in flight at once, so each copy was fetched on its own. This loads each URL once, shares
 * the pending load between every caller, and keeps the decoded bitmap.
 */
object EmojiCache {
    private val done = LruCache<String, ImageBitmap>(400)
    private val pending = HashMap<String, Deferred<ImageBitmap?>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun peek(url: String): ImageBitmap? = done.get(url)

    suspend fun load(ctx: Context, url: String): ImageBitmap? {
        done.get(url)?.let { return it }
        val app = ctx.applicationContext
        var mine: Deferred<ImageBitmap?>? = null
        val d = synchronized(pending) {
            pending.getOrPut(url) {
                scope.async(start = CoroutineStart.LAZY) { fetch(app, url) }.also { mine = it }
            }
        }
        mine?.start()
        return d.await()
    }

    private suspend fun fetch(ctx: Context, url: String): ImageBitmap? = try {
        val req = ImageRequest.Builder(ctx).data(url).size(128).allowHardware(false).build()
        (ctx.imageLoader.execute(req) as? SuccessResult)?.drawable?.toBitmap()?.asImageBitmap()?.also { done.put(url, it) }
    } catch (e: Exception) { null } finally {
        synchronized(pending) { pending.remove(url) }
    }
}

@Composable
fun EmojiImage(url: String, code: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val ctx = LocalContext.current
    var bmp by remember(url) { mutableStateOf(EmojiCache.peek(url)) }
    LaunchedEffect(url) { if (bmp == null) bmp = EmojiCache.load(ctx, url) }
    bmp?.let { Image(it, if (code.isEmpty()) null else ":$code:", modifier, contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
}
