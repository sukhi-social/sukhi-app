package social.sukhi.shell.data

import java.util.Locale

/*
 * When to offer a translation, ported from web-next's server/translate.ts so the app and the web
 * agree: only when pressed, never for your own or a direct post, never for a language you read;
 * a language you are learning gets the folded "訳をひらく" instead.
 */

/** The languages the server can translate into (SukhiFedi.Translate.targets). */
val TRANSLATE_TARGETS = listOf("ja", "ko", "en")

private val scripts = listOf(
    "kana" to Regex("[\\u3040-\\u30FF\\u31F0-\\u31FF\\uFF66-\\uFF9F]"),
    "hangul" to Regex("[\\u1100-\\u11FF\\u3130-\\u318F\\uAC00-\\uD7AF]"),
    "han" to Regex("[\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uF900-\\uFAFF]"),
    "ru" to Regex("[\\u0400-\\u04FF]"),
    "ar" to Regex("[\\u0600-\\u06FF]"),
    "th" to Regex("[\\u0E00-\\u0E7F]"),
    "he" to Regex("[\\u0590-\\u05FF]"),
    "hi" to Regex("[\\u0900-\\u097F]"),
    "el" to Regex("[\\u0370-\\u03FF]"),
    "en" to Regex("[A-Za-z\\u00C0-\\u024F]"),
)

/** The words of a post, without tags, links, @ and #, and :emoji:. */
fun plainWords(text: String): String = text
    .replace(Regex("https?://\\S+"), " ")
    .replace(Regex("(^|\\s)[@#]\\S+"), " ")
    .replace(Regex(":[A-Za-z0-9_+-]+:"), " ")
    .replace(Regex("\\s+"), " ").trim()

class LangGuess(val lang: String?, val letters: Int)

/** A guess at the language from its script, as the web makes it. Kanji alone can't be decided. */
fun guessLang(plain: String): LangGuess {
    val text = plainWords(plain)
    val counts = scripts.associate { (name, re) -> name to re.findAll(text).count() }
    val letters = counts.values.sum()
    val kana = counts["kana"] ?: 0; val hangul = counts["hangul"] ?: 0; val han = counts["han"] ?: 0
    if (kana > 0 && kana >= hangul) return LangGuess("ja", letters)
    if (hangul > 0) return LangGuess("ko", letters)
    val best = counts.filterKeys { it !in setOf("kana", "hangul", "han") }.maxByOrNull { it.value }?.takeIf { it.value > 0 }
    if (han > 0 && han >= (best?.value ?: 0)) return LangGuess(null, letters)
    return LangGuess(best?.key, letters)
}

/** "ja-JP" / "zh_CN" / "KO" → "ja" / "zh" / "ko". */
fun baseLang(v: String?): String? = Regex("^([A-Za-z]{2,3})(?:[-_]|$)").find(v.orEmpty().trim())?.groupValues?.get(1)?.lowercase()

/** A language's name in itself: 日本語, 한국어, English. */
fun endonym(code: String): String = runCatching { Locale(code).let { it.getDisplayLanguage(it) } }.getOrNull()?.takeIf { it.isNotBlank() } ?: code

class TranslatePrefs(val reads: List<String>, val learns: List<String>, val deeplKey: Boolean, val target: String)

fun translatePrefs(me: Account?, uiLang: String): TranslatePrefs {
    val src = me?.source
    val own = src?.translate_reads.orEmpty().mapNotNull(::baseLang)
    val reads = own.ifEmpty { listOf(uiLang) } // nothing chosen: only the screen's language counts as read
    val target = reads.firstOrNull { it in TRANSLATE_TARGETS } ?: uiLang.takeIf { it in TRANSLATE_TARGETS } ?: "ja"
    return TranslatePrefs(reads, src?.translate_learns.orEmpty().mapNotNull(::baseLang),
        src?.translate_engine == "deepl" && !src.translate_deepl_key_hint.isNullOrBlank(), target)
}

enum class TranslateOffer { None, Ask, Learn }

fun translateOffer(s: Status, plain: String, me: Account?, prefs: TranslatePrefs, serverHasEngine: Boolean): TranslateOffer {
    if (me == null || s.account.id == me.id || s.visibility == "direct") return TranslateOffer.None
    // No engine here, but your own DeepL key can still translate.
    if (!serverHasEngine && !prefs.deeplKey) return TranslateOffer.None
    val g = guessLang(plain)
    if (g.letters < 3) return TranslateOffer.None
    val lang = baseLang(s.language) ?: g.lang
    if (lang != null && lang in prefs.reads) return TranslateOffer.None
    if (lang != null && lang in prefs.learns) return TranslateOffer.Learn
    return TranslateOffer.Ask
}

/** The server's refusal words → what to say (title, body) and whether the settings can help. */
fun translateProblem(code: String?): Triple<String, String, Boolean> = when (code) {
    "busy" -> Triple("いま、訳し役が混んでいます", "少しあとで、もう一度「訳を見る」を押してください。原文は、このまま読めます。", false)
    "no_key" -> Triple("DeepL のキーが入っていません", "訳し役に DeepL を選んでいますが、キーがまだです。設定で入れるか、この場所の訳し役に戻してください。", true)
    "key_rejected" -> Triple("DeepL がキーを受けつけませんでした", "キーが合っているか、設定で確かめてください。", true)
    "quota" -> Triple("DeepL の今月の分を使いきりました", "来月まで待つか、設定で、この場所の訳し役に変えてください。", true)
    "too_long" -> Triple("この投稿は、長くて訳せません", "3000 字までです。途中までの訳は、まちがいのもとなので出しません。", false)
    "unsupported_language" -> Triple("このことばは、まだ訳せません", "訳せるのは、いまのところ 日本語・한국어・English です。", false)
    "translation_disabled" -> Triple("この場所には、訳し役がいません", "設定で、自分の DeepL のキーを使うこともできます。", true)
    "not_translatable" -> Triple("この投稿は、訳しません", "宛先を絞った投稿は、本文をどこにも送りません。", false)
    "engine_unavailable" -> Triple("訳し役が応えていません", "少しあとで、もう一度。原文は、このまま読めます。", false)
    else -> Triple("訳せませんでした", "少しあとで、もう一度どうぞ。", false)
}
