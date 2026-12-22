package social.sukhi.shell.ui

import androidx.core.text.HtmlCompat
import java.time.Duration
import java.time.Instant

/** Post HTML to plain text, keeping line and paragraph breaks. */
fun htmlToText(html: String): String =
    HtmlCompat.fromHtml(
        html.replace(Regex("<br\\s*/?>"), "\n").replace("</p>", "\n\n").replace(Regex("\\s*\n\\s*\n\\s*\n+"), "\n\n"),
        HtmlCompat.FROM_HTML_MODE_COMPACT,
    ).toString().trim()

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
