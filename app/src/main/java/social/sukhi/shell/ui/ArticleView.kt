package social.sukhi.shell.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil.compose.AsyncImage
import social.sukhi.shell.data.Emoji
import social.sukhi.shell.data.textLang

/*
 * An article's HTML, read as a page rather than a post: one block at a time (paragraphs,
 * headings, lists, quotes, code, pictures), each paragraph indented as its language sets type.
 *
 * - Japanese, Chinese, Korean: every paragraph's first line in by one full-width letter (1em),
 *   the first paragraph too, as in a book.
 * - Other languages (English and the rest): the first paragraph after a heading, a picture or the
 *   start stays flush; each one after another paragraph goes in by 1.5em, the book convention.
 *
 * Both are in em, so they grow with the text size. Nesting: a list inside a list item goes one
 * step further in (a step is 1.5 times the text size), and a quote's own paragraphs, lists and
 * quotes are read by the same rules inside its bar.
 */

/** How far a paragraph's first line goes in, in [lang]; [follows] whether a paragraph came just before. */
fun paragraphIndent(lang: String?, follows: Boolean): TextUnit = when (lang?.substringBefore('-')?.lowercase()) {
    "ja", "zh", "ko" -> 1.em
    else -> if (follows) 1.5.em else 0.em
}

private class Block(val tag: String, val html: String)

private val voidTags = setOf("br", "img", "hr", "input", "meta", "link", "source", "wbr")
private val blockTags = setOf("p", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "blockquote", "pre", "figure", "table", "hr", "div", "section", "dl", "details")
private val tagRe = Regex("""<(/?)([a-zA-Z][a-zA-Z0-9]*)\b[^>]*?(/?)>""")

/**
 * The top-level blocks of [html]. Text between blocks becomes a paragraph of its own. A div or a
 * section is opened up and its own blocks taken, so a wrapper doesn't swallow the indent.
 */
private fun blocks(html: String): List<Block> {
    val out = mutableListOf<Block>()
    var depth = 0
    var top: String? = null
    var startInner = 0
    var loose = 0 // where text outside any block began
    fun flushLoose(end: Int) {
        val t = html.substring(loose, end)
        if (t.isNotBlank()) out += Block("p", t)
    }
    for (m in tagRe.findAll(html)) {
        val closing = m.groupValues[1] == "/"
        val name = m.groupValues[2].lowercase()
        val selfClosing = m.groupValues[3] == "/" || name in voidTags
        if (top == null) {
            if (!closing && name in blockTags) {
                flushLoose(m.range.first)
                if (name == "hr") { out += Block("hr", ""); loose = m.range.last + 1; continue }
                if (selfClosing) { loose = m.range.last + 1; continue }
                top = name; depth = 1; startInner = m.range.last + 1
            } else if (!closing && name == "img") {
                // a picture on its own between blocks
                flushLoose(m.range.first)
                out += Block("figure", m.value); loose = m.range.last + 1
            }
        } else if (name == top && !selfClosing) {
            if (closing) depth-- else depth++
            if (depth == 0) {
                val inner = html.substring(startInner, m.range.first)
                if (top == "div" || top == "section") out += blocks(inner) else out += Block(top, inner)
                top = null; loose = m.range.last + 1
            }
        }
    }
    if (top != null) out += Block(top, html.substring(startInner)) // unclosed: take the rest
    else flushLoose(html.length)
    return out
        // a paragraph that is only a picture (Markdown's way of putting one in) is a picture
        .map { if (it.tag == "p" && it.html.contains("<img") && htmlToText(it.html).replace("\uFFFC", "").isBlank()) Block("figure", it.html) else it }
        .filterNot { it.tag != "hr" && it.tag != "figure" && htmlToText(it.html).isBlank() }
        .ifEmpty { if (html.isNotBlank()) listOf(Block("p", html)) else emptyList() }
}

/** Code as it was written: tags out, entities back, every space and line kept. */
private fun codeText(html: String): String =
    html.replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'").replace("&nbsp;", " ").replace("&amp;", "&")
        .trimEnd()

/** One list item: how deep it sits (0 = the outer list), its marker, and its own words. */
private class Item(val depth: Int, val marker: String, val html: String)

/** The top-level [name] elements of [html] (counting nested ones of the same name), as their inner HTML. */
private fun topLevel(html: String, names: Set<String>): List<Pair<String, IntRange>> {
    val out = mutableListOf<Pair<String, IntRange>>()
    var top: String? = null; var depth = 0; var innerStart = 0; var outerStart = 0
    for (m in tagRe.findAll(html)) {
        val closing = m.groupValues[1] == "/"
        val name = m.groupValues[2].lowercase()
        if (top == null) {
            if (!closing && name in names) { top = name; depth = 1; innerStart = m.range.last + 1; outerStart = m.range.first }
        } else if (name == top) {
            if (closing) depth-- else depth++
            if (depth == 0) { out += html.substring(innerStart, m.range.first) to (outerStart..m.range.last); top = null }
        }
    }
    if (top != null) out += html.substring(innerStart) to (outerStart until html.length)
    return out
}

/**
 * A list, flattened in reading order with each item's depth, so a list inside an item sits
 * one step further in. Bullets change with depth (・ ◦ ▪), as the eye expects; numbers count per list.
 */
private fun listItems(inner: String, ordered: Boolean, depth: Int = 0): List<Item> {
    if (depth > 8) return emptyList()
    val bullets = listOf("・", "◦", "▪")
    val out = mutableListOf<Item>()
    topLevel(inner, setOf("li")).forEachIndexed { n, (li, _) ->
        val subs = topLevel(li, setOf("ul", "ol"))
        // the item's own words: everything but its sub-lists
        var own = li
        subs.asReversed().forEach { (_, r) -> own = own.removeRange(r) }
        own = own.replace(Regex("</?p\\b[^>]*>"), " ").trim()
        out += Item(depth, if (ordered) "${n + 1}." else bullets[depth % bullets.size], own)
        subs.forEach { (sub, r) -> out += listItems(sub, li.substring(r).trimStart().startsWith("<ol", ignoreCase = true), depth + 1) }
    }
    return out
}

/** [nested]: how many quotes this sits inside (a quote's paragraphs are read with the same rules). */
@Composable
fun ArticleBody(html: String, lang: String?, emojis: List<Emoji>, onLink: (String) -> Unit, nested: Int = 0) {
    val list = remember(html) { blocks(html) }
    // a quote inside can be in another language than what quotes it
    val l = remember(html, lang) { textLang(lang, htmlToText(html)) }
    val type = typeIn(l, page = true)
    val reading = type.article(l)
    val link = Accent
    val quiet = Muted
    // between blocks, more than the space between lines (1.75em leaves about 12 there), so a new
    // paragraph reads as one
    Column(verticalArrangement = Arrangement.spacedBy(Space.s5)) {
        var prevParagraph = false
        list.forEach { b ->
            when (b.tag) {
                "p" -> {
                    val indent = paragraphIndent(l, prevParagraph)
                    val r = remember(b.html, emojis, link, quiet) { richFromHtml(b.html, emojis, link, quiet, onLink) }
                    // the indent is a paragraph style, so it holds for the first line of each paragraph in the block
                    val styled = remember(r, indent, l) {
                        buildAnnotatedString {
                            withStyleParagraph(indent) { append(r.text) }
                        }.inScripts(l, page = true)
                    }
                    Text(styled, inlineContent = r.inline, style = reading)
                    prevParagraph = true
                }
                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    val r = remember(b.html, emojis, link, quiet) { richFromHtml(b.html, emojis, link, quiet, onLink) }
                    val style = when (b.tag) { "h1", "h2" -> type.titleLarge; "h3" -> type.titleMedium; else -> type.titleSmall }
                    Text(remember(r, l) { r.text.inScripts(l, page = true) }, inlineContent = r.inline, style = style, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = Space.s3).semantics { heading() })
                    prevParagraph = false
                }
                "ul", "ol" -> {
                    val items = remember(b.html) { listItems(b.html, b.tag == "ol") }
                    // each step in is as wide as the indent of an English paragraph: it grows with the text size
                    val step = with(LocalDensity.current) { (reading.fontSize * 1.5f).toDp() }
                    Column(verticalArrangement = Arrangement.spacedBy(Space.s1)) {
                        items.forEach { it ->
                            val r = remember(it.html, emojis, link, quiet) { richFromHtml(it.html, emojis, link, quiet, onLink) }
                            Row(Modifier.padding(start = step * it.depth)) {
                                Text(it.marker, color = Muted, style = reading.copy(lineHeight = 1.6.em), modifier = Modifier.widthIn(min = step))
                                Text(remember(r, l) { r.text.inScripts(l, page = true) }, inlineContent = r.inline, style = reading.copy(lineHeight = 1.6.em), modifier = Modifier.weight(1f))
                            }
                        }
                    }
                    prevParagraph = false
                }
                "blockquote" -> {
                    // a quote holds blocks of its own: its paragraphs keep their indent, and a quote in a
                    // quote gets a second bar (up to a few; deeper ones are read as plain words)
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(Line))
                        Spacer(Modifier.width(Space.s3))
                        Box(Modifier.weight(1f)) {
                            CompositionLocalProvider(LocalContentColor provides Muted) {
                                if (nested < 4) ArticleBody(b.html, lang, emojis, onLink, nested + 1)
                                else {
                                    val r = remember(b.html, emojis, link, quiet) { richFromHtml(b.html, emojis, link, quiet, onLink) }
                                    Text(remember(r, l) { r.text.inScripts(l, page = true) }, inlineContent = r.inline, style = reading)
                                }
                            }
                        }
                    }
                    prevParagraph = false
                }
                "pre" -> {
                    val code = remember(b.html) { codeText(b.html) }
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.sm)).background(FillSoft).horizontalScroll(rememberScrollState()).padding(Space.s3)) {
                        Text(code, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = MaterialTheme.typography.bodyMedium.fontSize), softWrap = false)
                    }
                    prevParagraph = false
                }
                "figure" -> {
                    Regex("""<img\b[^>]*\bsrc="(https://[^"]+)"[^>]*>""").findAll(b.html).forEach { m ->
                        val alt = Regex("""\balt="([^"]*)"""").find(m.value)?.groupValues?.get(1)
                        AsyncImage(m.groupValues[1], alt, contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.sm)))
                    }
                    Regex("""<figcaption\b[^>]*>([\s\S]*?)</figcaption>""").find(b.html)?.let {
                        Words(htmlToText(it.groupValues[1]), lang = l, role = { bodySmall }, color = Muted, page = true)
                    }
                    prevParagraph = false
                }
                "hr" -> { HorizontalDivider(color = Line, modifier = Modifier.padding(vertical = Space.s2)); prevParagraph = false }
                else -> {
                    // tables, definition lists and the rest: their words, in order
                    val r = remember(b.html, emojis, link, quiet) { richFromHtml(b.html, emojis, link, quiet, onLink) }
                    Text(r.text, inlineContent = r.inline, style = MaterialTheme.typography.bodyMedium)
                    prevParagraph = false
                }
            }
        }
    }
}

private inline fun androidx.compose.ui.text.AnnotatedString.Builder.withStyleParagraph(indent: TextUnit, block: androidx.compose.ui.text.AnnotatedString.Builder.() -> Unit) {
    val i = pushStyle(ParagraphStyle(textIndent = TextIndent(firstLine = indent)))
    block()
    pop(i)
}
