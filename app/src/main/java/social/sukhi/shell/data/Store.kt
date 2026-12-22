package social.sukhi.shell.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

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
    var defaultVisibility: String get() = p.getString("visibility", "public") ?: "public"; set(v) = p.edit().putString("visibility", v).apply()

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
        p.edit().remove("token").remove(k("seen_notif")).remove(k("pushed_notif")).remove("active").apply()
        accounts = accounts.filter { it.id != id }
        return accounts.firstOrNull()
    }
}

/** Mastodon ids are decimal snowflakes: compare by length, then lexically. */
fun idNewer(a: String, b: String?): Boolean =
    b == null || a.length > b.length || (a.length == b.length && a > b)
