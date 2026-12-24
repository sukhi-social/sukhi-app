package social.sukhi.shell.ui

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import social.sukhi.shell.AppViewModel
import social.sukhi.shell.Screen
import social.sukhi.shell.data.*

/*
 * Drawing MFM (see data/Mfm.kt). Every mark that stands still is drawn: sizes, colours, fonts,
 * rotation, flipping, moving and scaling, borders, ruby, blur (tap to see through it), centring,
 * quotes, code, maths (as its source), search boxes and times. The ones that move ($[spin],
 * $[shake], $[rainbow] …) keep only their text, as on the web: a post should sit still to be read.
 *
 * Text marks become spans of one Text. A mark that changes a box (rotate, flip, border, ruby …)
 * becomes an inline box sized by measuring what it holds, drawn with that transform.
 */

/** The functions that only move: their text stays, the motion goes. */
private val motion = setOf("tada", "jelly", "twitch", "shake", "spin", "jump", "bounce", "rainbow", "sparkle")

/** The functions drawn as a box of their own, rather than a span. */
private val boxes = setOf("flip", "rotate", "position", "scale", "border", "ruby", "blur")

/** What a post's MFM needs from around it: its emoji, the way to its links, and how to read its mentions. */
class MfmPost(val status: Status, val vm: AppViewModel, val onLink: (String) -> Unit)

/** A post's MFM source, drawn. [collapsed] shows only the first few lines (続きを読む opens the rest). */
@Composable
fun MfmBody(post: MfmPost, collapsed: Boolean, modifier: Modifier = Modifier) {
    val src = post.status.mfm.orEmpty()
    val nodes = remember(src) { parseMfm(src) }
    val lang = remember(nodes, post.status.language) { textLang(post.status.language, mfmToPlain(nodes)) }
    val style = typeIn(lang).bodyLarge
    val lh = style.lineHeight
    val lineDp = with(LocalDensity.current) {
        when { lh.isSp -> lh.toDp(); lh.isEm && style.fontSize.isSp -> (style.fontSize.value * lh.value).sp.toDp(); else -> 26.dp }
    }
    Column(modifier.let { if (collapsed) it.heightIn(max = lineDp * 7).clipToBounds() else it }) {
        MfmBlocks(nodes, post, style, TextAlign.Start, lang)
    }
}

/** Nodes as blocks: runs of inline nodes become one text, each block node its own part. */
@Composable
private fun MfmBlocks(nodes: List<MfmNode>, post: MfmPost, style: TextStyle, align: TextAlign, lang: String) {
    val parts = remember(nodes) {
        val out = ArrayList<List<MfmNode>>(); var run = ArrayList<MfmNode>()
        for (n in nodes) {
            if (n.isBlock) { if (run.isNotEmpty()) { out.add(run); run = ArrayList() }; out.add(listOf(n)) } else run.add(n)
        }
        if (run.isNotEmpty()) out.add(run)
        // a line break that only separated two blocks says nothing
        out.filterNot { p -> p.size == 1 && (p[0] as? MfmNode.Text)?.text?.isBlank() == true }
    }
    parts.forEach { p ->
        val n = p.singleOrNull()
        if (n != null && n.isBlock) MfmBlock(n, post, style, align, lang) else MfmText(p, post, style, align, lang)
    }
}

@Composable
private fun MfmBlock(n: MfmNode, post: MfmPost, style: TextStyle, align: TextAlign, lang: String) {
    val c = SukhiTheme.colors
    val mono = style.copy(fontFamily = FontFamily.Monospace, fontSize = style.fontSize * 0.9f, lineHeight = 1.5.em)
    when (n) {
        is MfmNode.Quote -> Row(Modifier.padding(vertical = 4.dp).height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(c.borderStrong))
            Column(Modifier.padding(start = 10.dp)) { MfmBlocks(n.children, post, style.copy(color = c.textMuted), align, lang) }
        }
        is MfmNode.Center -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            MfmBlocks(n.children, post, style, TextAlign.Center, lang)
        }
        is MfmNode.CodeBlock -> Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.sm)).background(c.fillSoft)
            .horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(n.code, style = mono, softWrap = false)
        }
        // no TeX engine here: the formula is shown as written, set apart like the web's
        is MfmNode.MathBlock -> Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.sm)).background(c.fillSoft)
            .horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp), Alignment.Center) {
            Text(n.formula, style = mono.copy(fontStyle = FontStyle.Italic), softWrap = false)
        }
        is MfmNode.Search -> Row(
            Modifier.padding(vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.sm)).border(1.dp, c.border, RoundedCornerShape(Radius.sm))
                .clickable(role = Role.Button, onClickLabel = "さがす") { post.vm.searchFor = n.query; post.vm.push(Screen.Search) }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(n.query, style = style, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.Search, null, tint = c.accentStrong, modifier = Modifier.padding(start = 8.dp).size(18.dp))
            Text("検索", color = c.accentStrong, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 4.dp))
        }
        else -> {}
    }
}

// ── inline ──────────────────────────────────────────────────────────────────────────────────

private class Built(val text: AnnotatedString, val inline: Map<String, InlineTextContent>, val placeholders: List<AnnotatedString.Range<Placeholder>>)

/** Building one Text: the spans, and the boxes and emoji drawn inline. */
private class Builder(
    val post: MfmPost, val base: TextStyle, val scale: Float, val measurer: TextMeasurer, val density: Density,
    val colors: SukhiColors, val reveal: SnapshotStateMap<String, Boolean>, val lang: String,
) {
    val b = AnnotatedString.Builder()
    val inline = LinkedHashMap<String, InlineTextContent>()
    val placeholders = ArrayList<AnnotatedString.Range<Placeholder>>()
    private var n = 0
    private val byCode = post.status.emojis.associateBy { it.shortcode }

    fun build(nodes: List<MfmNode>): Built { nodes.forEach(::node); return Built(b.toAnnotatedString().inScripts(lang), inline, placeholders) }

    private fun place(alt: String, p: Placeholder, content: @Composable (String) -> Unit) {
        val id = "mfm${n++}"
        inline[id] = InlineTextContent(p, content)
        val start = b.length
        b.appendInlineContent(id, alt)
        placeholders.add(AnnotatedString.Range(p, start, b.length))
    }

    private fun link(url: String?, onTap: () -> Unit, body: () -> Unit) {
        b.pushLink(LinkAnnotation.Clickable(url ?: "mfm", TextLinkStyles(SpanStyle(color = colors.accentStrong))) { onTap() })
        body()
        b.pop()
    }

    private fun span(style: SpanStyle, body: () -> Unit) { b.pushStyle(style); body(); b.pop() }

    private fun children(list: List<MfmNode>) = list.forEach(::node)

    fun node(x: MfmNode) {
        when (x) {
            is MfmNode.Text -> b.append(x.text)
            is MfmNode.Plain -> b.append(x.text)
            is MfmNode.Bold -> span(SpanStyle(fontWeight = FontWeight.Bold)) { children(x.children) }
            is MfmNode.Italic -> span(SpanStyle(fontStyle = FontStyle.Italic)) { children(x.children) }
            is MfmNode.Strike -> span(SpanStyle(textDecoration = TextDecoration.LineThrough)) { children(x.children) }
            is MfmNode.Small -> span(SpanStyle(fontSize = 0.8.em, color = colors.textMuted)) { children(x.children) }
            is MfmNode.InlineCode -> span(SpanStyle(fontFamily = FontFamily.Monospace, background = colors.fillSoft, fontSize = 0.92.em)) { b.append(x.code) }
            is MfmNode.MathInline -> span(SpanStyle(fontFamily = FontFamily.Monospace, fontStyle = FontStyle.Italic, background = colors.fillSoft)) { b.append(x.formula) }
            is MfmNode.Url -> link(x.url, { post.onLink(x.url) }) { b.append(x.url) }
            is MfmNode.Link -> link(x.url, { post.onLink(x.url) }) { children(x.children) }
            is MfmNode.Mention -> {
                val url = mentionUrl(x)
                link(url, { post.onLink(url) }) { b.append(x.acct) }
            }
            is MfmNode.Hashtag -> {
                val known = post.status.tags.firstOrNull { it.name.equals(x.tag, ignoreCase = true) }?.url
                link(known, { if (known != null) post.onLink(known) else post.vm.push(Screen.Tag(x.tag)) }) { b.append("#${x.tag}") }
            }
            is MfmNode.EmojiCode -> {
                val e = byCode[x.name]
                if (e == null) b.append(":${x.name}:")
                else place(":${x.name}:", Placeholder(1.3.em, 1.3.em, PlaceholderVerticalAlign.TextCenter)) { EmojiImage(e.url, x.name) }
            }
            is MfmNode.Fn -> fn(x)
            // a block can't sit inside a line; if one does (a quote in a link), keep its words
            else -> b.append(mfmToPlain(listOf(x)))
        }
    }

    /**
     * An @mention, as an address the post's links already know (so it opens the profile here),
     * or else the account's page on its server. "@name" alone is someone on the author's server.
     */
    private fun mentionUrl(m: MfmNode.Mention): String {
        val authorHost = post.status.account.acct.substringAfter('@', "").ifEmpty { null }
        val host = m.host ?: authorHost
        val hit = post.status.mentions.firstOrNull { k ->
            k.username.equals(m.username, ignoreCase = true) &&
                (host == null || k.acct.substringAfter('@', "").ifEmpty { hostOf(post.vm.server) }.equals(host, ignoreCase = true))
        }
        return hit?.url ?: "https://${host ?: hostOf(post.vm.server)}/@${m.username}"
    }

    private fun fn(f: MfmNode.Fn) {
        val a = f.args
        when (f.name) {
            in motion -> children(f.children) // moves on Misskey; here only its words, standing still
            "x2", "x3", "x4" -> {
                val k = f.name.substring(1).toFloat()
                span(SpanStyle(fontSize = k.em)) { withScale(k) { children(f.children) } }
            }
            "fg" -> span(SpanStyle(color = mfmColor(a["color"]) ?: colors.text)) { children(f.children) }
            "bg" -> span(SpanStyle(background = mfmColor(a["color"]) ?: Color.Transparent)) { children(f.children) }
            "font" -> {
                val fam = when {
                    "serif" in a -> FontFamily.Serif
                    "monospace" in a -> FontFamily.Monospace
                    "cursive" in a -> FontFamily.Cursive
                    "fantasy" in a -> FontFamily.SansSerif
                    else -> null
                }
                if (fam != null) span(SpanStyle(fontFamily = fam)) { children(f.children) } else children(f.children)
            }
            "unixtime" -> {
                val t = mfmToPlain(f.children).trim().toLongOrNull()
                if (t == null) children(f.children)
                else span(SpanStyle(color = colors.textMuted)) {
                    b.append("🕒 ")
                    b.append(runCatching { DateTimeFormatter.ofPattern("yyyy/M/d HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(t)) }.getOrDefault(t.toString()))
                }
            }
            in boxes -> box(f)
            else -> children(f.children) // a function this app doesn't know: its words
        }
    }

    private var extra = 1f
    private fun withScale(k: Float, body: () -> Unit) { extra *= k; body(); extra /= k }

    /** A box of its own: measure what it holds, leave that much room, and draw it transformed there. */
    private fun box(f: MfmNode.Fn) {
        val size = base.fontSize * (scale * extra)
        val inner = Builder(post, base.copy(fontSize = size), 1f, measurer, density, colors, reveal, lang)
        val a = f.args
        val ruby = f.name == "ruby"
        val (baseNodes, reading) = if (ruby) rubyParts(f.children) else f.children to null
        val built = inner.build(baseNodes)
        val style = base.copy(fontSize = size, lineHeight = 1.3.em)
        val m = measurer.measure(built.text, style, softWrap = false, placeholders = built.placeholders)
        var w = m.size.width.toFloat(); var h = m.size.height.toFloat()
        val rubyStyle = style.copy(fontSize = size * 0.5f, lineHeight = 1.2.em)
        if (reading != null) {
            val r = measurer.measure(AnnotatedString(reading), rubyStyle, softWrap = false)
            w = maxOf(w, r.size.width.toFloat()); h += r.size.height
        }
        val pad = if (f.name == "border") with(density) { ((a["width"]?.toFloatOrNull() ?: 1f).coerceIn(0f, 20f).dp + 4.dp).toPx() * 2 } else 0f
        val key = "${post.status.id}:${System.identityHashCode(f)}"
        val ph = with(density) { Placeholder((w + pad).toSp(), (h + pad).toSp(), PlaceholderVerticalAlign.TextCenter) }
        place(mfmToPlain(f.children), ph) {
            val draw: @Composable () -> Unit = {
                if (reading != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(reading, style = rubyStyle, softWrap = false, color = colors.textMuted)
                    Text(built.text, inlineContent = built.inline, style = style, softWrap = false)
                } else Text(built.text, inlineContent = built.inline, style = style, softWrap = false)
            }
            Box(Modifier.fillMaxSize(), Alignment.Center) { Box(transform(f, key)) { draw() } }
        }
    }

    /** "$[ruby 本文 ふりがな]": the last word is the reading. */
    private fun rubyParts(kids: List<MfmNode>): Pair<List<MfmNode>, String?> {
        val last = kids.lastOrNull() as? MfmNode.Text ?: return kids to null
        val t = last.text.trimEnd()
        val cut = maxOf(t.lastIndexOf(' '), t.lastIndexOf('\u3000'))
        if (cut <= 0) return kids to null
        return (kids.dropLast(1) + MfmNode.Text(t.substring(0, cut))) to t.substring(cut + 1)
    }

    private fun transform(f: MfmNode.Fn, key: String): Modifier {
        val a = f.args
        fun num(k: String, d: Float, lo: Float, hi: Float) = (a[k]?.toFloatOrNull() ?: d).coerceIn(lo, hi)
        return when (f.name) {
            "flip" -> {
                val h = "h" in a || "v" !in a; val v = "v" in a
                Modifier.graphicsLayer(scaleX = if (h) -1f else 1f, scaleY = if (v) -1f else 1f)
            }
            "rotate" -> {
                val deg = num("deg", 90f, -3600f, 3600f)
                Modifier.graphicsLayer(rotationZ = if ("x" in a || "y" in a) 0f else deg, rotationX = if ("x" in a) deg else 0f, rotationY = if ("y" in a) deg else 0f)
            }
            "position" -> {
                val em = base.fontSize.value * scale * extra * density.fontScale * density.density
                Modifier.graphicsLayer(translationX = num("x", 0f, -10f, 10f) * em, translationY = num("y", 0f, -10f, 10f) * em)
            }
            "scale" -> Modifier.graphicsLayer(scaleX = num("x", 1f, -5f, 5f), scaleY = num("y", 1f, -5f, 5f))
            "border" -> {
                val width = num("width", 1f, 0f, 20f).dp
                val r = num("radius", 0f, 0f, 100f).dp
                val col = mfmColor(a["color"]) ?: colors.text
                Modifier.border(BorderStroke(width, col), RoundedCornerShape(r)).let { if ("noclip" in a) it else it.clip(RoundedCornerShape(r)) }.padding(4.dp)
            }
            // blur: tap to see through it, as Misskey does on hover; before Android 12 a veil stands in for it
            "blur" -> {
                val shown = reveal[key] == true
                Modifier.clickable(onClickLabel = if (shown) "ぼかす" else "見る") { reveal[key] = !shown }
                    .let { if (shown) it else if (Build.VERSION.SDK_INT >= 31) it.blur(6.dp) else it.graphicsLayer(alpha = 0.12f) }
            }
            else -> Modifier
        }
    }
}

/** MFM colours are bare hex: "f00", "f00a", "ff0000" or "ff0000aa". */
private fun mfmColor(v: String?): Color? {
    val h = v?.trim()?.removePrefix("#")?.lowercase() ?: return null
    if (!h.all { it in "0123456789abcdef" }) return null
    val full = when (h.length) {
        3 -> h.map { "$it$it" }.joinToString("") + "ff"
        4 -> h.map { "$it$it" }.joinToString("")
        6 -> h + "ff"
        8 -> h
        else -> return null
    }
    val rgba = full.toLong(16)
    return Color(red = ((rgba shr 24) and 0xff).toInt(), green = ((rgba shr 16) and 0xff).toInt(), blue = ((rgba shr 8) and 0xff).toInt(), alpha = (rgba and 0xff).toInt())
}

@Composable
private fun MfmText(nodes: List<MfmNode>, post: MfmPost, style: TextStyle, align: TextAlign, lang: String) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val colors = SukhiTheme.colors
    val reveal = remember { mutableStateMapOf<String, Boolean>() }
    // trim the line breaks at the edges of a run: the blocks around it already part it
    val trimmed = remember(nodes) { trimEdges(nodes) }
    val built = remember(trimmed, style, density, colors, lang, post.status.emojis, post.vm.server) {
        Builder(post, style, 1f, measurer, density, colors, reveal, lang).build(trimmed)
    }
    if (built.text.isEmpty()) return
    Text(built.text, inlineContent = built.inline, style = style.copy(textAlign = align), modifier = Modifier.fillMaxWidth())
}

private fun trimEdges(nodes: List<MfmNode>): List<MfmNode> {
    if (nodes.isEmpty()) return nodes
    val out = nodes.toMutableList()
    (out.first() as? MfmNode.Text)?.let { out[0] = MfmNode.Text(it.text.trimStart('\n')) }
    (out.last() as? MfmNode.Text)?.let { out[out.size - 1] = MfmNode.Text(it.text.trimEnd('\n')) }
    return out.filterNot { it is MfmNode.Text && it.text.isEmpty() }
}
