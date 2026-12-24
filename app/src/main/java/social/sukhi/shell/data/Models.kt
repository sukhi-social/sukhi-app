package social.sukhi.shell.data

import kotlinx.serialization.Serializable

@Serializable
data class Emoji(val shortcode: String, val url: String = "")

@Serializable
data class Field(val name: String = "", val value: String = "")

@Serializable
data class Mention(val id: String = "", val username: String = "", val acct: String = "", val url: String = "")

@Serializable
data class Tag(val name: String, val url: String = "")

@Serializable
data class PollOption(val title: String = "", val votes_count: Int? = null)

@Serializable
data class Poll(
    val id: String,
    val expires_at: String? = null,
    val expired: Boolean = false,
    val multiple: Boolean = false,
    val votes_count: Int = 0,
    val voters_count: Int? = null,
    val voted: Boolean = false,
    val own_votes: List<Int> = emptyList(),
    val options: List<PollOption> = emptyList(),
    val emojis: List<Emoji> = emptyList(),
)

@Serializable
data class Relationship(
    val id: String,
    val following: Boolean = false,
    val followed_by: Boolean = false,
    val requested: Boolean = false,
    val blocking: Boolean = false,
    val muting: Boolean = false,
)

@Serializable
data class SearchResult(
    val accounts: List<Account> = emptyList(),
    val statuses: List<Status> = emptyList(),
    val hashtags: List<Tag> = emptyList(),
)

@Serializable
data class StatusSource(val text: String = "", val spoiler_text: String = "")

@Serializable
data class Account(
    val id: String,
    val username: String = "",
    val acct: String = "",
    val display_name: String = "",
    val avatar: String = "",
    val url: String = "",
    val note: String = "",
    val emojis: List<Emoji> = emptyList(),
    val header: String = "",
    val locked: Boolean = false,
    val bot: Boolean = false,
    val followers_count: Int = 0,
    val following_count: Int = 0,
    val statuses_count: Int = 0,
    val fields: List<Field> = emptyList(),
    /** Only on your own account (verify_credentials). */
    val source: AccountSource? = null,
) {
    val name: String get() = display_name.ifBlank { username }
}

/** sukhi's own settings that come back with your account. */
@Serializable
data class AccountSource(
    /** The home timeline's starting filter: a comma list of [TimelineFilter] keys, "" = none. */
    val home_filter: String = "",
    /** Languages you read (no "see the translation" for them) and are learning (shown folded). */
    val translate_reads: List<String> = emptyList(),
    val translate_learns: List<String> = emptyList(),
    val translate_engine: String = "libre",
    val translate_deepl_key_hint: String? = null,
)

/** sukhi's timeline filters, in the order the web shows them. */
enum class TimelineFilter(val key: String, val label: String) {
    OnlyMedia("only_media", "画像・メディアのみ"),
    HideBoosts("hide_boosts", "RT（ブースト）を隠す"),
    HideSensitive("hide_sensitive", "センシティブ・CWを隠す");

    companion object {
        fun parse(s: String?): Set<TimelineFilter> = s.orEmpty().split(',').mapNotNull { k -> entries.firstOrNull { it.key == k.trim() } }.toSet()
        fun query(on: Set<TimelineFilter>): String = on.joinToString("") { "&${it.key}=1" }
        fun join(on: Set<TimelineFilter>): String = entries.filter { it in on }.joinToString(",") { it.key }
    }
}

@Serializable
data class Media(
    val id: String,
    val type: String = "image",
    val url: String = "",
    val preview_url: String? = null,
    val description: String? = null,
)

@Serializable
data class Card(
    val url: String = "",
    val title: String = "",
    val description: String = "",
    val image: String? = null,
    val provider_name: String = "",
    /** Hackers' Pub: the link is one of its articles, readable in the app (its post's id). */
    val article_id: String? = null,
)

@Serializable
data class Status(
    val id: String,
    val created_at: String = "",
    val content: String = "",
    val spoiler_text: String = "",
    val sensitive: Boolean = false,
    val visibility: String = "public",
    val account: Account,
    val reblog: Status? = null,
    val media_attachments: List<Media> = emptyList(),
    val card: Card? = null,
    val url: String? = null,
    val in_reply_to_id: String? = null,
    val replies_count: Int = 0,
    val reblogs_count: Int = 0,
    val favourites_count: Int = 0,
    val favourited: Boolean = false,
    val reblogged: Boolean = false,
    val bookmarked: Boolean = false,
    val emojis: List<Emoji> = emptyList(),
    val mentions: List<Mention> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val poll: Poll? = null,
    val edited_at: String? = null,
    val language: String? = null,
    /** Sukhi extension: the MFM source of a Misskey-family post, drawn in place of [content] (ui/Mfm.kt). */
    val mfm: String? = null,
    /**
     * Sukhi extension: how far your own post (from the last 2 days) has got on its way out,
     * "delivering" / "delivered" / "delayed", null for anyone else's. No hosts, no counts.
     */
    val delivery: String? = null,
    val delivery_progress: DeliveryProgress? = null,
    /** Sukhi extension (Pleroma's shape): emoji reactions other than the ⭐ favourite. */
    val reactions: List<Reaction> = emptyList(),
    /**
     * The same post in other languages (Hackers' Pub, and ActivityStreams' contentMap). Empty for a
     * post written in one; [content] is the version shown first.
     */
    val variants: List<ContentVariant> = emptyList(),
    /** Hackers' Pub: the post is an article; [content] is its title and opening, the rest is read in the app. */
    val article: Boolean = false,
) {
    /** This post as written in [lang] (a variant's tag), or as it is when there is no such version. */
    fun inLanguage(lang: String?): Status {
        val v = variants.firstOrNull { it.language == lang } ?: return this
        return copy(content = v.content, spoiler_text = v.summary ?: spoiler_text, language = v.language ?: language)
    }
}

/**
 * One language version of a post. [translation]: how it was made, when it is known to be a
 * translation (HUMAN, MACHINE, MACHINE_REVIEWED or UNKNOWN), else null. [stale]: the original
 * changed after this translation was last looked at.
 */
@Serializable
data class ContentVariant(
    val language: String? = null,
    val content: String = "",
    val summary: String? = null,
    val isDefault: Boolean = false,
    val translation: String? = null,
    val byAuthor: Boolean = false,
    val stale: Boolean = false,
    /** An article's title in this language. */
    val title: String? = null,
)

/** An article to read whole: its post (for the author, the counts and the thread) and each language version. */
class ArticleDoc(val post: Status, val title: String, val content: String, val language: String?, val versions: List<ContentVariant>)

/** The same trip as a small timeline: stage received → signing → queued → sending → done; percent (steps of 10) only while sending. */
@Serializable
data class DeliveryProgress(val stage: String = "", val percent: Int? = null)

/** Mastodon's Translation entity, as sukhi answers it. */
@Serializable
data class Translation(
    val content: String = "",
    val spoiler_text: String = "",
    val detected_source_language: String? = null,
    val provider: String? = null,
)

/** Where you left a timeline, kept on the server so every device (and the web) agrees. */
@Serializable
data class Marker(val last_read_id: String = "", val version: Int = 0)

@Serializable
data class Markers(val home: Marker? = null, val notifications: Marker? = null)

/** A custom emoji of this server, for the reaction picker. */
@Serializable
data class CustomEmoji(
    val shortcode: String,
    val url: String = "",
    val static_url: String? = null,
    val visible_in_picker: Boolean = true,
    val category: String? = null,
    val aliases: List<String> = emptyList(),
) {
    val image: String get() = static_url?.takeIf { it.isNotBlank() } ?: url
}

/** One emoji reaction on a post: a Unicode glyph, or a custom one (":blobcat@host:") with its image. */
@Serializable
data class Reaction(
    val name: String,
    val count: Int = 0,
    val me: Boolean = false,
    val url: String? = null,
    val static_url: String? = null,
) {
    val custom: Boolean get() = name.length > 2 && name.startsWith(':') && name.endsWith(':')
    /** The shortcode without colons or host, for reading aloud ("blobcat"). */
    val label: String get() = if (custom) name.trim(':').substringBefore('@') else name
    val image: String? get() = (url ?: static_url)?.takeIf { it.isNotBlank() }
}

@Serializable
data class Notification(
    val id: String,
    val type: String,
    val created_at: String = "",
    val account: Account,
    val status: Status? = null,
    /** For a "reaction" (Misskey, and Pleroma's emoji reactions): which emoji. */
    val reaction: String? = null,
)

@Serializable
data class Conversation(
    val id: String,
    val unread: Boolean = false,
    val accounts: List<Account> = emptyList(),
    val last_status: Status? = null,
)

@Serializable
data class StatusContext(val ancestors: List<Status> = emptyList(), val descendants: List<Status> = emptyList())

@Serializable
data class AppReg(val client_id: String, val client_secret: String)

@Serializable
data class TokenResp(val access_token: String)
