package social.sukhi.shell.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** One account this device is signed in to, with its own token. */
@Serializable
data class SavedAccount(
    val id: String,
    val acct: String,
    val name: String = "",
    val avatar: String = "",
    val emojis: List<Emoji> = emptyList(),
    val token: String,
)

/** Where a distributor delivers this account's pushes, and whether the server has been told. */
@Serializable
data class PushTarget(val url: String, val p256dh: String, val auth: String, val sent: Boolean = false)

/** A post being written, kept so a slip of the finger (or the system closing the app) loses nothing. */
@Serializable
data class ComposeDraft(
    val text: String = "",
    val cw: String = "",
    val cwOn: Boolean = false,
    val visibility: String? = null,
    val sensitive: Boolean = false,
    /** Only what has finished uploading; a picture still on its way can't be kept. */
    val media: List<Media> = emptyList(),
    val poll: List<String> = emptyList(),
    val pollMultiple: Boolean = false,
    val at: Long = 0,
)

/**
 * Small private key-value store: the OAuth client, the accounts and their tokens, and a few settings.
 * [token] is always the account in use; the others wait in [accounts]. What is read per person
 * (seen and announced notifications) is kept under that account's id.
 */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("sukhi", Context.MODE_PRIVATE)
    var clientId: String? get() = p.getString("client_id", null); set(v) = p.edit().putString("client_id", v).apply()
    var clientSecret: String? get() = p.getString("client_secret", null); set(v) = p.edit().putString("client_secret", v).apply()
    var token: String? get() = p.getString("token", null); set(v) = p.edit().putString("token", v).apply()
    var pendingState: String? get() = p.getString("state", null); set(v) = p.edit().putString("state", v).apply()

    /** Id of the account in use. "" while a new sign-in has a token but no account yet. */
    var activeId: String? get() = p.getString("active", null); set(v) = p.edit().putString("active", v).apply()

    var accounts: List<SavedAccount>
        get() = p.getString("accounts", null)?.let { runCatching { json.decodeFromString(ListSerializer(SavedAccount.serializer()), it) }.getOrNull() }.orEmpty()
        set(v) = p.edit().putString("accounts", json.encodeToString(ListSerializer(SavedAccount.serializer()), v)).apply()

    private fun k(base: String) = activeId?.let { "$base:$it" } ?: base

    /** Newest notification id the person has looked at (drives the unread badge). */
    var seenNotif: String? get() = p.getString(k("seen_notif"), null); set(v) = p.edit().putString(k("seen_notif"), v).apply()
    /** Newest notification id the background poller has already announced. */
    var pushedNotif: String? get() = p.getString(k("pushed_notif"), null); set(v) = p.edit().putString(k("pushed_notif"), v).apply()
    var notifyEnabled: Boolean get() = p.getBoolean("notify", true); set(v) = p.edit().putBoolean("notify", v).apply()
    /** "配信の時系列を表示しない": this device only, as on the web. */
    var deliveryOff: Boolean get() = p.getBoolean("delivery_off", false); set(v) = p.edit().putBoolean("delivery_off", v).apply()
    /** "すぐに届ける": pushes through a UnifiedPush distributor (ntfy and the like), for this device. */
    var pushOn: Boolean get() = p.getBoolean("push_on", false); set(v) = p.edit().putBoolean("push_on", v).apply()
    /** The endpoint a distributor gave this account, kept until the server has it. Keyed by account id, not the one in use. */
    fun pushEndpoint(accountId: String): PushTarget? = p.getString("push_endpoint:$accountId", null)?.let { runCatching { json.decodeFromString(PushTarget.serializer(), it) }.getOrNull() }
    fun keepPushEndpoint(accountId: String, t: PushTarget?) {
        if (t == null) p.edit().remove("push_endpoint:$accountId").apply() else p.edit().putString("push_endpoint:$accountId", json.encodeToString(PushTarget.serializer(), t)).apply()
    }
    /** Notifications a push already announced, so the 15-minute check doesn't announce them again. */
    fun pushShown(accountId: String): List<String> = p.getString("push_shown:$accountId", null)?.split(',')?.filter { it.isNotBlank() }.orEmpty()
    fun markPushShown(accountId: String, id: String) {
        p.edit().putString("push_shown:$accountId", (pushShown(accountId).filter { it != id } + id).takeLast(50).joinToString(",")).apply()
    }
    var defaultVisibility: String get() = p.getString("visibility", "public") ?: "public"; set(v) = p.edit().putString("visibility", v).apply()

    /** Drafts of the account in use, by what they answer: "new", or "reply:<status id>". */
    private var drafts: Map<String, ComposeDraft>
        get() = p.getString(k("drafts"), null)?.let { runCatching { json.decodeFromString(MapSerializer(String.serializer(), ComposeDraft.serializer()), it) }.getOrNull() }.orEmpty()
        set(v) = p.edit().putString(k("drafts"), json.encodeToString(MapSerializer(String.serializer(), ComposeDraft.serializer()), v)).apply()

    fun draft(key: String): ComposeDraft? = drafts[key]
    fun keepDraft(key: String, d: ComposeDraft) {
        // A handful is plenty; the oldest go first.
        drafts = (drafts + (key to d)).entries.sortedByDescending { it.value.at }.take(20).associate { it.key to it.value }
    }
    fun dropDraft(key: String) { if (key in drafts) drafts = drafts - key }

    /** Emoji this account reacted with lately, newest first. */
    var recentReactions: List<String>
        get() = p.getString(k("recent_reactions"), null)?.let { runCatching { json.decodeFromString(ListSerializer(String.serializer()), it) }.getOrNull() }.orEmpty()
        set(v) = p.edit().putString(k("recent_reactions"), json.encodeToString(ListSerializer(String.serializer()), v)).apply()

    /** Keep [a] with the token in use, and make it the account in use. */
    fun keep(a: Account) {
        val t = token ?: return
        val upgrading = activeId == null // signed in before there were several accounts
        val legacySeen = if (upgrading) p.getString("seen_notif", null) else null
        val legacyPushed = if (upgrading) p.getString("pushed_notif", null) else null
        val saved = SavedAccount(a.id, a.acct, a.display_name.ifBlank { a.username }, a.avatar, a.emojis, t)
        val list = accounts
        accounts = if (list.any { it.id == a.id }) list.map { if (it.id == a.id) saved else it } else list + saved
        activeId = a.id
        if (upgrading) {
            if (seenNotif == null) seenNotif = legacySeen
            if (pushedNotif == null) pushedNotif = legacyPushed
            p.edit().remove("seen_notif").remove("pushed_notif").apply()
        }
    }

    /** A new sign-in got a token; its account isn't known yet. */
    fun beginNew() { activeId = "" }

    fun use(a: SavedAccount) { token = a.token; activeId = a.id }

    /** Sign the account in use out. Returns another account to use, if there is one. */
    fun forget(): SavedAccount? {
        val id = activeId
        if (id != null) p.edit().remove("push_endpoint:$id").remove("push_shown:$id").apply()
        p.edit().remove("token").remove(k("seen_notif")).remove(k("pushed_notif")).remove(k("drafts")).remove(k("recent_reactions")).remove("active").apply()
        accounts = accounts.filter { it.id != id }
        return accounts.firstOrNull()
    }
}

/** Mastodon ids are decimal snowflakes: compare by length, then lexically. */
fun idNewer(a: String, b: String?): Boolean =
    b == null || a.length > b.length || (a.length == b.length && a > b)
