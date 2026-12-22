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
    /** The server this account lives on. Saved before there were several: sukhi.social. */
    val origin: String = ORIGIN,
    /** How that server is spoken to: [MASTODON] (sukhi-fedi too) or [MISSKEY]. */
    val kind: String = MASTODON,
) {
    /**
     * What this device files the account under. Ids are only unique on one server, so an account
     * elsewhere carries its server too; sukhi.social's keep the bare id they always had.
     */
    val key: String get() = if (origin == ORIGIN) id else "${hostOf(origin)}/$id"
    /** "@name@server", the whole address, for telling accounts on two servers apart. */
    val handle: String get() = if ('@' in acct) "@$acct" else "@$acct@${hostOf(origin)}"
}

/** "https://example.social" → "example.social". */
fun hostOf(origin: String): String = origin.removePrefix("https://").removePrefix("http://").trimEnd('/')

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
    /** This app as registered on [origin] (each server gives its own). sukhi.social's are the ones kept before. */
    fun client(origin: String): Pair<String, String>? {
        val s = if (origin == ORIGIN) "" else ":" + hostOf(origin)
        val id = p.getString("client_id$s", null); val secret = p.getString("client_secret$s", null)
        return if (id != null && secret != null) id to secret else null
    }
    fun keepClient(origin: String, id: String, secret: String) {
        val s = if (origin == ORIGIN) "" else ":" + hostOf(origin)
        p.edit().putString("client_id$s", id).putString("client_secret$s", secret).apply()
    }
    var token: String? get() = p.getString("token", null); set(v) = p.edit().putString("token", v).apply()
    /** The server of the account in use. */
    var origin: String get() = p.getString("origin", null) ?: ORIGIN; set(v) = p.edit().putString("origin", v).apply()
    var pendingState: String? get() = p.getString("state", null); set(v) = p.edit().putString("state", v).apply()
    /** The server a sign-in in the browser is for, until it comes back. */
    var pendingOrigin: String? get() = p.getString("pending_origin", null); set(v) = p.edit().putString("pending_origin", v).apply()
    /** How the server of the account in use is spoken to ([MASTODON] or [MISSKEY]). */
    var kind: String get() = p.getString("kind", null) ?: MASTODON; set(v) = p.edit().putString("kind", v).apply()
    /** Servers signed in to before, newest first, to offer again. */
    var knownServers: List<String>
        get() = p.getString("servers", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        set(v) = p.edit().putString("servers", v.distinct().take(8).joinToString("\n")).apply()

    /** Key ([SavedAccount.key]) of the account in use. "" while a new sign-in has a token but no account yet. */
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
        val saved = SavedAccount(a.id, a.acct, a.display_name.ifBlank { a.username }, a.avatar, a.emojis, t, origin, kind)
        val list = accounts
        accounts = if (list.any { it.key == saved.key }) list.map { if (it.key == saved.key) saved else it } else list + saved
        activeId = saved.key
        knownServers = listOf(origin) + knownServers
        if (upgrading) {
            if (seenNotif == null) seenNotif = legacySeen
            if (pushedNotif == null) pushedNotif = legacyPushed
            p.edit().remove("seen_notif").remove("pushed_notif").apply()
        }
    }

    /** A new sign-in got a token; its account isn't known yet. */
    fun beginNew() { activeId = "" }

    fun use(a: SavedAccount) { token = a.token; origin = a.origin; kind = a.kind; activeId = a.key }

    /** Sign the account in use out. Returns another account to use, if there is one. */
    fun forget(): SavedAccount? {
        val id = activeId
        if (id != null) p.edit().remove("push_endpoint:$id").remove("push_shown:$id").apply()
        p.edit().remove("token").remove(k("seen_notif")).remove(k("pushed_notif")).remove(k("drafts")).remove(k("recent_reactions")).remove("active").apply()
        accounts = accounts.filter { it.key != id }
        return accounts.firstOrNull()
    }
}

/** Mastodon ids are decimal snowflakes: compare by length, then lexically. */
fun idNewer(a: String, b: String?): Boolean =
    b == null || a.length > b.length || (a.length == b.length && a > b)
