package social.sukhi.shell.data

/*
 * Which language a piece of text is set in. The letters are chosen, and spaced, by the text's own
 * language, not the phone's: a Korean post on a Japanese phone is still Korean.
 */

/** The app's own words are written in Japanese, whatever the phone is set to. */
const val UI_LANG = "ja"

enum class Script { Japanese, Hangul, Other }

/** The script a letter belongs to; null for what any of them can hold (spaces, punctuation, emoji). */
fun scriptOf(c: Char): Script? = when (c) {
    // 々〆〇, kana, kanji, halfwidth kana
    in '\u3005'..'\u3007', in '\u3040'..'\u30FF', in '\u31F0'..'\u31FF', in '\u3400'..'\u4DBF',
    in '\u4E00'..'\u9FFF', in '\uF900'..'\uFAFF', in '\uFF66'..'\uFF9F' -> Script.Japanese
    in '\u1100'..'\u11FF', in '\u3130'..'\u318F', in '\uA960'..'\uA97F', in '\uAC00'..'\uD7FF' -> Script.Hangul
    else -> if (c.isLetterOrDigit()) Script.Other else null
}

/**
 * The language to set [text] in: "ja", "zh", "ko", or another two-letter code. What the post says
 * it is in ([declared]) holds as long as a fair part of it is written that way: a quarter for
 * Japanese, Chinese or Korean, half for the rest, since Latin words turn up inside the others all
 * the time. Many posts carry only their author's default. Otherwise the script there is most of
 * decides. A kana, kanji or hangul letter counts as two Latin ones, about what it says and takes up.
 * Addresses, @names, #tags and :emoji: are not counted.
 */
fun textLang(declared: String?, text: String): String {
    val said = baseLang(declared)
    var ja = 0; var ko = 0; var other = 0; var kana = false
    for (c in plainWords(text)) when (scriptOf(c)) {
        Script.Japanese -> { ja += 2; if (c in '\u3040'..'\u30FF') kana = true }
        Script.Hangul -> ko += 2
        Script.Other -> if (c.isLetter()) other++
        null -> {}
    }
    val all = ja + ko + other
    if (all == 0) return said ?: UI_LANG
    val share = when (said) { null -> 0; "ja", "zh" -> ja; "ko" -> ko; else -> other }
    val fair = if (said == "ja" || said == "zh" || said == "ko") 4 else 2
    if (said != null && share * fair >= all) return said
    return when {
        ja >= ko && ja >= other -> if (said == "zh" && !kana) "zh" else "ja"
        ko >= other -> "ko"
        else -> said?.takeIf { it !in setOf("ja", "zh", "ko") } ?: "en"
    }
}

class ScriptRun(val script: Script, val start: Int, val end: Int)

private const val OPEN = "([{“‘"
private const val CLOSE = ")]}”’"

/** A run with the other half of a pair it already holds one half of, right at its edge: “stable” and not “stable + ”. */
private fun paired(text: CharSequence, r: ScriptRun): ScriptRun {
    val opened = ArrayDeque<Int>(); val closed = ArrayList<Int>()
    for (i in r.start until r.end) {
        val o = OPEN.indexOf(text[i]); val c = CLOSE.indexOf(text[i])
        if (o >= 0) opened.addLast(o) else if (c >= 0) { if (opened.lastOrNull() == c) opened.removeLast() else if (opened.isEmpty()) closed += c }
    }
    var start = r.start; var end = r.end
    while (end < text.length && opened.isNotEmpty() && CLOSE.indexOf(text[end]) == opened.last()) { opened.removeLast(); end++ }
    for (c in closed) if (start > 0 && OPEN.indexOf(text[start - 1]) == c) start-- else break
    return if (start == r.start && end == r.end) r else ScriptRun(r.script, start, end)
}

/** [text] as runs of one script each. What sits inside a run (a space between two words) goes with it. */
fun scriptRuns(text: CharSequence): List<ScriptRun> {
    val out = ArrayList<ScriptRun>()
    var script: Script? = null; var start = 0; var end = 0
    text.forEachIndexed { i, c ->
        val s = scriptOf(c) ?: return@forEachIndexed
        if (s != script) {
            script?.let { out += ScriptRun(it, start, end) }
            script = s; start = i
        }
        end = i + 1
    }
    script?.let { out += ScriptRun(it, start, end) }
    return out.map { paired(text, it) }
}
