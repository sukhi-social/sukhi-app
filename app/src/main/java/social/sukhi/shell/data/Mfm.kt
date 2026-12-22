package social.sukhi.shell.data

/*
 * MFM (Misskey Flavored Markdown), read into a tree, following mfm-js's grammar: the same marks,
 * the same places they may start, the same nesting limit. sukhi-fedi hands Misskey-family posts'
 * source over as Status.mfm; this turns it into nodes, and ui/Mfm.kt draws them.
 *
 * Nothing here draws or decides how things look. A function the app won't animate ($[spin] and
 * the like) is still read as a Fn node; the drawing side keeps only its text.
 */

sealed interface MfmNode {
    // blocks: each takes whole lines
    data class Quote(val children: List<MfmNode>) : MfmNode
    data class Center(val children: List<MfmNode>) : MfmNode
    data class CodeBlock(val code: String, val lang: String?) : MfmNode
    data class MathBlock(val formula: String) : MfmNode
    data class Search(val query: String, val content: String) : MfmNode

    // inline
    data class Text(val text: String) : MfmNode
    data class Bold(val children: List<MfmNode>) : MfmNode
    data class Italic(val children: List<MfmNode>) : MfmNode
    data class Strike(val children: List<MfmNode>) : MfmNode
    data class Small(val children: List<MfmNode>) : MfmNode
    data class InlineCode(val code: String) : MfmNode
    data class MathInline(val formula: String) : MfmNode
    data class Mention(val username: String, val host: String?, val acct: String) : MfmNode
    data class Hashtag(val tag: String) : MfmNode
    data class Url(val url: String, val brackets: Boolean = false) : MfmNode
    data class Link(val silent: Boolean, val url: String, val children: List<MfmNode>) : MfmNode
    data class EmojiCode(val name: String) : MfmNode
    data class Fn(val name: String, val args: Map<String, String>, val children: List<MfmNode>) : MfmNode
    data class Plain(val text: String) : MfmNode
}

val MfmNode.isBlock: Boolean
    get() = this is MfmNode.Quote || this is MfmNode.Center || this is MfmNode.CodeBlock || this is MfmNode.MathBlock || this is MfmNode.Search

/** The text a reader would hear: marks gone, functions reduced to their content. */
fun mfmToPlain(nodes: List<MfmNode>): String = buildString {
    fun walk(n: MfmNode) {
        when (n) {
            is MfmNode.Text -> append(n.text)
            is MfmNode.Plain -> append(n.text)
            is MfmNode.InlineCode -> append(n.code)
            is MfmNode.MathInline -> append(n.formula)
            is MfmNode.CodeBlock -> { append(n.code); append('\n') }
            is MfmNode.MathBlock -> { append(n.formula); append('\n') }
            is MfmNode.Search -> { append(n.content); append('\n') }
            is MfmNode.Mention -> append(n.acct)
            is MfmNode.Hashtag -> { append('#'); append(n.tag) }
            is MfmNode.Url -> append(n.url)
            is MfmNode.EmojiCode -> { append(':'); append(n.name); append(':') }
            is MfmNode.Quote -> { n.children.forEach(::walk); append('\n') }
            is MfmNode.Center -> { n.children.forEach(::walk); append('\n') }
            is MfmNode.Bold -> n.children.forEach(::walk)
            is MfmNode.Italic -> n.children.forEach(::walk)
            is MfmNode.Strike -> n.children.forEach(::walk)
            is MfmNode.Small -> n.children.forEach(::walk)
            is MfmNode.Link -> n.children.forEach(::walk)
            is MfmNode.Fn -> n.children.forEach(::walk)
        }
    }
    nodes.forEach(::walk)
}.trim()

/** Read MFM [source] into nodes. Never fails: what isn't a mark is text. */
fun parseMfm(source: String): List<MfmNode> = MfmParser(source.replace("\r\n", "\n")).full()

private class MfmParser(val s: String) {
    private val nestLimit = 20

    fun full(): List<MfmNode> = parse(0, s.length, 0, inLink = false).let(::merge)

    // ── helpers ──────────────────────────────────────────────────────────────────────────────

    private fun lineStart(i: Int) = i == 0 || s[i - 1] == '\n'
    private fun at(i: Int, t: String) = s.startsWith(t, i)
    private fun isAlnum(c: Char) = c.isLetterOrDigit() && c.code < 0x80
    /** A mark that needs a word boundary (mentions, tags, *italic*) may not follow a letter or digit. */
    private fun boundaryBefore(i: Int) = i == 0 || !isAlnum(s[i - 1])

    private fun merge(list: List<MfmNode>): List<MfmNode> {
        val out = ArrayList<MfmNode>()
        for (n in list) {
            val last = out.lastOrNull()
            if (n is MfmNode.Text && last is MfmNode.Text) out[out.size - 1] = MfmNode.Text(last.text + n.text) else out.add(n)
        }
        return out
    }

    /** One result: a node and where reading goes on. */
    private class Hit(val node: MfmNode, val end: Int)

    // ── the main loop ─────────────────────────────────────────────────────────────────────────

    /** Read s[from, to) into nodes. [depth] counts the marks around; past the limit, marks are text. */
    fun parse(from: Int, to: Int, depth: Int, inLink: Boolean): List<MfmNode> {
        val out = ArrayList<MfmNode>()
        val text = StringBuilder()
        fun flush() { if (text.isNotEmpty()) { out.add(MfmNode.Text(text.toString())); text.clear() } }
        var i = from
        while (i < to) {
            val hit = if (depth >= nestLimit) null else tryAt(i, to, depth, inLink)
            if (hit != null) {
                flush(); out.add(hit.node); i = hit.end
                // a block takes the line break that ends it
                if (hit.node.isBlock && i < to && s[i] == '\n') i++
            } else { text.append(s[i]); i++ }
        }
        flush()
        return merge(out)
    }

    private fun tryAt(i: Int, to: Int, depth: Int, inLink: Boolean): Hit? {
        val c = s[i]
        if (lineStart(i)) {
            when {
                c == '>' -> quote(i, to, depth, inLink)?.let { return it }
                c == '`' && at(i, "```") -> codeBlock(i, to)?.let { return it }
                c == '\\' && at(i, "\\[") -> mathBlock(i, to)?.let { return it }
                c == '<' && at(i, "<center>") -> center(i, to, depth, inLink)?.let { return it }
            }
            search(i, to)?.let { return it }
        }
        return when (c) {
            '$' -> if (at(i, "$[")) fn(i, to, depth, inLink) else null
            '*' -> if (at(i, "***")) null else if (at(i, "**")) wrap(i, to, "**", "**", depth, inLink, ::bold) else italicAsterisk(i, to)
            '_' -> if (at(i, "__")) boldUnder(i, to) else italicUnder(i, to)
            '~' -> if (at(i, "~~")) strike(i, to, depth, inLink) else null
            '<' -> when {
                at(i, "<b>") -> wrap(i, to, "<b>", "</b>", depth, inLink, ::bold)
                at(i, "<i>") -> wrap(i, to, "<i>", "</i>", depth, inLink) { MfmNode.Italic(it) }
                at(i, "<s>") -> wrap(i, to, "<s>", "</s>", depth, inLink) { MfmNode.Strike(it) }
                at(i, "<small>") -> wrap(i, to, "<small>", "</small>", depth, inLink) { MfmNode.Small(it) }
                at(i, "<plain>") -> plain(i, to)
                at(i, "<https://") || at(i, "<http://") -> angleUrl(i, to)
                else -> null
            }
            '`' -> inlineCode(i, to)
            '\\' -> if (at(i, "\\(")) mathInline(i, to) else null
            ':' -> emojiCode(i, to)
            '@' -> if (inLink) null else mention(i, to)
            '#' -> if (inLink) null else hashtag(i, to)
            '[', '?' -> if (inLink) null else link(i, to, depth)
            'h' -> if (inLink) null else url(i, to)
            else -> null
        }
    }

    private fun bold(children: List<MfmNode>): MfmNode = MfmNode.Bold(children)

    /** open … close, with the inside read as marks too. */
    private fun wrap(i: Int, to: Int, open: String, close: String, depth: Int, inLink: Boolean, make: (List<MfmNode>) -> MfmNode): Hit? {
        val start = i + open.length
        val end = findClose(start, to, close)?.takeIf { it > start } ?: return null
        return Hit(make(parse(start, end, depth + 1, inLink)), end + close.length)
    }

    /**
     * Where [close] ends a mark that began before [from]: the first one not inside a $[ … ], a
     * `code` span or a <plain>, so "**a $[x2 **b**] c**" is one bold with a big b inside.
     */
    private fun findClose(from: Int, to: Int, close: String): Int? {
        var p = from
        while (p < to) {
            when {
                s.startsWith(close, p) && p + close.length <= to -> return p
                at(p, "$[") -> {
                    var level = 0; var q = p + 2
                    while (q < to) { if (at(q, "$[")) { level++; q += 2; continue }; if (s[q] == ']') { if (level == 0) break; level-- }; q++ }
                    p = if (q < to) q + 1 else p + 2
                }
                s[p] == '`' -> { val q = s.indexOf('`', p + 1); p = if (q in p + 1 until to && '\n' !in s.substring(p, q)) q + 1 else p + 1 }
                at(p, "<plain>") -> { val q = s.indexOf("</plain>", p); p = if (q in p until to) q + "</plain>".length else p + 1 }
                else -> p++
            }
        }
        return null
    }

    // ── blocks ───────────────────────────────────────────────────────────────────────────────

    private fun lineEnd(i: Int, to: Int) = s.indexOf('\n', i).let { if (it < 0 || it > to) to else it }

    /** "> " lines in a run; the inside is read again, so a quote can hold any mark. */
    private fun quote(i: Int, to: Int, depth: Int, inLink: Boolean): Hit? {
        val lines = ArrayList<String>()
        var p = i
        while (p < to && s[p] == '>') {
            val e = lineEnd(p, to)
            var body = s.substring(p + 1, e)
            if (body.startsWith(' ')) body = body.substring(1)
            lines.add(body)
            // go on while the next line is quoted too; otherwise stop before this line's break
            if (e + 1 < to && s[e + 1] == '>') p = e + 1 else { p = e; break }
        }
        if (lines.isEmpty()) return null
        val joined = lines.joinToString("\n")
        val inner = MfmParser(joined).parse(0, joined.length, depth + 1, inLink)
        if (inner.isEmpty()) return null // an empty quote ("> " alone) isn't one
        return Hit(MfmNode.Quote(inner), p)
    }

    private fun codeBlock(i: Int, to: Int): Hit? {
        val first = lineEnd(i, to)
        val lang = s.substring(i + 3, first).trim().takeIf { it.isNotEmpty() && !it.contains('`') }
        if (first >= to) return null
        val close = Regex("(^|\n)```[ \t]*(\n|$)").find(s.substring(first + 1, to)) ?: return null
        val bodyEnd = first + 1 + close.range.first
        val end = first + 1 + close.range.last + 1
        val code = s.substring(first + 1, bodyEnd)
        val after = if (s.getOrNull(end - 1) == '\n') end - 1 else end
        return Hit(MfmNode.CodeBlock(code, lang), after)
    }

    private fun mathBlock(i: Int, to: Int): Hit? {
        val close = s.indexOf("\\]", i + 2).takeIf { it in i + 2 until to } ?: return null
        val end = close + 2
        // the closing mark ends its line
        if (end < to && s[end] != '\n') return null
        val f = s.substring(i + 2, close).trim('\n')
        if (f.isBlank()) return null
        return Hit(MfmNode.MathBlock(f.trim()), end)
    }

    private fun center(i: Int, to: Int, depth: Int, inLink: Boolean): Hit? {
        val start = i + "<center>".length
        val close = s.indexOf("</center>", start).takeIf { it in start until to } ?: return null
        val end = close + "</center>".length
        if (end < to && s[end] != '\n') return null
        var a = start; var b = close
        if (a < b && s[a] == '\n') a++
        if (b > a && s[b - 1] == '\n') b--
        return Hit(MfmNode.Center(parse(a, b, depth + 1, inLink)), end)
    }

    private val searchRe = Regex("^(.+?)[ \u3000](検索|search|Search|SEARCH|\\[検索]|\\[search]|\\[Search]|\\[SEARCH])$")

    /** "words 検索" or "words [Search]" as a whole line: a search box. */
    private fun search(i: Int, to: Int): Hit? {
        val e = lineEnd(i, to)
        val line = s.substring(i, e)
        val m = searchRe.find(line) ?: return null
        return Hit(MfmNode.Search(m.groupValues[1], line), e)
    }

    // ── inline marks ─────────────────────────────────────────────────────────────────────────

    /** $[name.arg,key=value content] */
    private fun fn(i: Int, to: Int, depth: Int, inLink: Boolean): Hit? {
        var p = i + 2
        val nameStart = p
        while (p < to && (s[p].isLetterOrDigit() || s[p] == '_')) p++
        if (p == nameStart) return null
        val name = s.substring(nameStart, p)
        val args = LinkedHashMap<String, String>()
        if (p < to && s[p] == '.') {
            p++
            val argStart = p
            while (p < to && s[p] != ' ' && s[p] != '\u3000' && s[p] != '\n' && s[p] != ']') p++
            s.substring(argStart, p).split(',').filter { it.isNotEmpty() }.forEach { a ->
                val k = a.substringBefore('='); val v = if ('=' in a) a.substringAfter('=') else ""
                if (k.isNotEmpty()) args[k] = v
            }
        }
        if (p >= to || (s[p] != ' ' && s[p] != '\u3000' && s[p] != '\n')) return null
        val contentStart = p + 1
        // the matching ']': count the $[ … ] pairs inside
        var level = 0; var q = contentStart
        while (q < to) {
            when {
                at(q, "$[") -> { level++; q += 2; continue }
                s[q] == ']' -> { if (level == 0) break; level-- }
            }
            q++
        }
        if (q >= to) return null
        return Hit(MfmNode.Fn(name, args, parse(contentStart, q, depth + 1, inLink)), q + 1)
    }

    /** *word* only (letters, digits, spaces), and not inside a word. */
    private fun italicAsterisk(i: Int, to: Int): Hit? = alnumWrap(i, to, '*') { MfmNode.Italic(listOf(MfmNode.Text(it))) }
    private fun italicUnder(i: Int, to: Int): Hit? = alnumWrap(i, to, '_') { MfmNode.Italic(listOf(MfmNode.Text(it))) }
    private fun boldUnder(i: Int, to: Int): Hit? {
        val start = i + 2
        var p = start
        while (p < to && (isAlnum(s[p]) || s[p] == ' ' || s[p] == '\t')) p++
        if (p == start || !at(p, "__")) return null
        return Hit(MfmNode.Bold(listOf(MfmNode.Text(s.substring(start, p)))), p + 2)
    }

    private fun alnumWrap(i: Int, to: Int, mark: Char, make: (String) -> MfmNode): Hit? {
        if (!boundaryBefore(i)) return null
        val start = i + 1
        var p = start
        while (p < to && (isAlnum(s[p]) || s[p] == ' ' || s[p] == '\t')) p++
        if (p == start || p >= to || s[p] != mark) return null
        return Hit(make(s.substring(start, p)), p + 1)
    }

    private fun strike(i: Int, to: Int, depth: Int, inLink: Boolean): Hit? {
        val start = i + 2
        val end = findClose(start, to, "~~")?.takeIf { it > start } ?: return null
        if (s.substring(start, end).contains('\n')) return null
        return Hit(MfmNode.Strike(parse(start, end, depth + 1, inLink)), end + 2)
    }

    private fun plain(i: Int, to: Int): Hit? {
        var start = i + "<plain>".length
        val close = s.indexOf("</plain>", start).takeIf { it in start until to } ?: return null
        var end = close
        if (start < end && s[start] == '\n') start++
        if (end > start && s[end - 1] == '\n') end--
        return Hit(MfmNode.Plain(s.substring(start, end)), close + "</plain>".length)
    }

    private fun inlineCode(i: Int, to: Int): Hit? {
        val start = i + 1
        var p = start
        while (p < to && s[p] != '`' && s[p] != '´' && s[p] != '\n') p++
        if (p == start || p >= to || s[p] != '`') return null
        return Hit(MfmNode.InlineCode(s.substring(start, p)), p + 1)
    }

    private fun mathInline(i: Int, to: Int): Hit? {
        val start = i + 2
        val close = s.indexOf("\\)", start).takeIf { it in start + 1 until to } ?: return null
        val f = s.substring(start, close)
        if ('\n' in f) return null
        return Hit(MfmNode.MathInline(f), close + 2)
    }

    private fun emojiCode(i: Int, to: Int): Hit? {
        if (i > 0 && (isAlnum(s[i - 1]))) return null
        val start = i + 1
        var p = start
        while (p < to && (isAlnum(s[p]) || s[p] == '_' || s[p] == '+' || s[p] == '-')) p++
        if (p == start || p >= to || s[p] != ':') return null
        if (p + 1 < to && isAlnum(s[p + 1])) return null
        return Hit(MfmNode.EmojiCode(s.substring(start, p)), p + 1)
    }

    private fun mention(i: Int, to: Int): Hit? {
        if (!boundaryBefore(i)) return null
        var p = i + 1
        val uStart = p
        while (p < to && (isAlnum(s[p]) || s[p] == '_' || s[p] == '-' || s[p] == '.')) p++
        // a username neither starts nor ends with "-" or "."
        var uEnd = p
        while (uEnd > uStart && (s[uEnd - 1] == '-' || s[uEnd - 1] == '.')) uEnd--
        if (uEnd == uStart || s[uStart] == '-' || s[uStart] == '.') return null
        val user = s.substring(uStart, uEnd)
        var host: String? = null
        var end = uEnd
        if (uEnd == p && p < to && s[p] == '@') {
            var h = p + 1
            val hStart = h
            while (h < to && (isAlnum(s[h]) || s[h] == '-' || s[h] == '.' || s[h] == '_' || (s[h].code >= 0x80 && s[h].isLetterOrDigit()))) h++
            var hEnd = h
            while (hEnd > hStart && (s[hEnd - 1] == '-' || s[hEnd - 1] == '.')) hEnd--
            if (hEnd > hStart && s[hStart] != '-' && s[hStart] != '.') { host = s.substring(hStart, hEnd); end = hEnd }
        }
        return Hit(MfmNode.Mention(user, host, if (host != null) "@$user@$host" else "@$user"), end)
    }

    private fun hashtag(i: Int, to: Int): Hit? {
        if (!boundaryBefore(i)) return null
        val start = i + 1
        var p = start
        // stops at spaces and the marks MFM leaves out of a tag; brackets must pair
        val stops = " \u3000\t\n.,!?'\"#:/【】<>[]()「」（）"
        while (p < to && s[p] !in stops) p++
        val tag = s.substring(start, p)
        if (tag.isEmpty() || tag.all { it.isDigit() }) return null
        return Hit(MfmNode.Hashtag(tag), p)
    }

    private val urlChars = Regex("[A-Za-z0-9.,/:%#@\$&?!~=+\\-_*'();\\[\\]\\p{L}\\p{N}]")

    private fun url(i: Int, to: Int): Hit? {
        if (!(at(i, "https://") || at(i, "http://"))) return null
        var p = i + if (at(i, "https://")) 8 else 7
        val bodyStart = p
        var paren = 0; var bracket = 0
        while (p < to) {
            val c = s[p]
            if (!urlChars.matches(c.toString())) break
            if (c == '(') paren++
            if (c == ')') { if (paren == 0) break; paren-- }
            if (c == '[') bracket++
            if (c == ']') { if (bracket == 0) break; bracket-- }
            p++
        }
        // a sentence's last mark isn't part of the address
        while (p > bodyStart && s[p - 1] in ".,!?:;") p--
        if (p == bodyStart) return null
        return Hit(MfmNode.Url(s.substring(i, p)), p)
    }

    private fun angleUrl(i: Int, to: Int): Hit? {
        val close = s.indexOf('>', i).takeIf { it in i + 1 until to } ?: return null
        val u = s.substring(i + 1, close)
        if (u.any { it == ' ' || it == '\n' || it == '<' }) return null
        return Hit(MfmNode.Url(u, brackets = true), close + 1)
    }

    /** [label](url) and the silent ?[label](url) */
    private fun link(i: Int, to: Int, depth: Int): Hit? {
        val silent = s[i] == '?'
        val open = if (silent) i + 1 else i
        if (open >= to || s[open] != '[') return null
        val labelStart = open + 1
        val labelEnd = s.indexOf("](", labelStart).takeIf { it in labelStart + 1 until to } ?: return null
        if (s.substring(labelStart, labelEnd).contains('\n')) return null
        val urlStart = labelEnd + 2
        val urlEnd = s.indexOf(')', urlStart).takeIf { it in urlStart + 1 until to } ?: return null
        val u = s.substring(urlStart, urlEnd).let { if (it.startsWith('<') && it.endsWith('>')) it.substring(1, it.length - 1) else it }
        if (!(u.startsWith("https://") || u.startsWith("http://")) || u.any { it == ' ' || it == '\n' }) return null
        return Hit(MfmNode.Link(silent, u, parse(labelStart, labelEnd, depth + 1, inLink = true)), urlEnd + 1)
    }
}
