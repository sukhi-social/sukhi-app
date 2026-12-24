package social.sukhi.shell.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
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

/*
 * An article's HTML, read as a page rather than a post: one block at a time (paragraphs,
 * headings, lists, quotes, code, pictures), each paragraph indented as its language sets type.
 *
 * - Japanese, Chinese, Korean: every paragraph's first line in by one full-width letter (1em),
 *   the first paragraph too, as in a book.
 * - Other languages (English and the rest): the first paragraph after a heading, a picture or the
 *   start stays flush; each one after another paragraph goes in by 1.5em, the book convention.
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

/** List items as lines that start with a bullet, or a number for an ordered list. */
private fun listToHtml(inner: String, ordered: Boolean): String {
    var n = 0
    return Regex("""<li\b[^>]*>([\s\S]*?)(?=<li\b|$)""").findAll(inner.replace(Regex("</li>"), "")).joinToString("<br>") { m ->
        n++
        (if (ordered) "$n. " else "・ ") + m.groupValues[1].replace(Regex("</?(p|ul|ol)\\b[^>]*>"), " ").trim()
    }
}

@Composable
fun ArticleBody(html: String, lang: String?, emojis: List<Emoji>, onLink: (String) -> Unit) {
    val list = remember(html) { blocks(html) }
    val link = Accent
    val quiet = Muted
    Column(verticalArrangement = Arrangement.spacedBy(Space.s3)) {
        var prevParagraph = false
        list.forEach { b ->
            when (b.tag) {
                "p" -> {
                    val indent = paragraphIndent(lang, prevParagraph)
                    val r = remember(b.html, emojis, link, quiet) { richFromHtml(b.html, emojis, link, quiet, onLink) }
                    // the indent is a paragraph style, so it holds for the first line of each paragraph in the block
                    val styled = remember(r, indent) {
                        buildAnnotatedString {
                            withStyleParagraph(indent) { append(r.text) }
                        }
                    }
                    Text(styled, inlineContent = r.inline, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 1.75.em))
                    prevParagraph = true
                }
                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    val r = remember(b.html, emojis, link, quiet) { richFromHtml(b.html, emojis, link, quiet, onLink) }
                    val style = when (b.tag) { "h1", "h2" -> MaterialTheme.typography.titleLarge; "h3" -> MaterialTheme.typography.titleMedium; else -> MaterialTheme.typography.titleSmall }
                    Text(r.text, inlineContent = r.inline, style = style, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = Space.s3).semantics { heading() })
                    prevParagraph = false
                }
                "ul", "ol" -> {
                    val r = remember(b.html, emojis, link, quiet) { richFromHtml(listToHtml(b.html, b.tag == "ol"), emojis, link, quiet, onLink) }
                    Text(r.text, inlineContent = r.inline, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 1.6.em,
                        textIndent = TextIndent(firstLine = 0.em, restLine = 1.2.em)), modifier = Modifier.padding(start = Space.s2))
                    prevParagraph = false
                }
                "blockquote" -> {
                    val r = remember(b.html, emojis, link, quiet) { richFromHtml(b.html, emojis, link, quiet, onLink) }
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(Line))
                        Spacer(Modifier.width(Space.s3))
                        Text(r.text, inlineContent = r.inline, color = Muted, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 1.7.em))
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
                        Text(htmlToText(it.groupValues[1]), color = Muted, style = MaterialTheme.typography.bodySmall)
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
