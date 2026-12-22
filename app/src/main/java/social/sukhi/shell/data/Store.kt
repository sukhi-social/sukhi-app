package social.sukhi.shell.data

import android.content.Context

/** Small private key-value store: the OAuth client, the token, and a few settings. */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("sukhi", Context.MODE_PRIVATE)
    var clientId: String? get() = p.getString("client_id", null); set(v) = p.edit().putString("client_id", v).apply()
    var clientSecret: String? get() = p.getString("client_secret", null); set(v) = p.edit().putString("client_secret", v).apply()
    var token: String? get() = p.getString("token", null); set(v) = p.edit().putString("token", v).apply()
    var pendingState: String? get() = p.getString("state", null); set(v) = p.edit().putString("state", v).apply()

    /** Newest notification id the person has looked at (drives the unread badge). */
    var seenNotif: String? get() = p.getString("seen_notif", null); set(v) = p.edit().putString("seen_notif", v).apply()
    /** Newest notification id the background poller has already announced. */
    var pushedNotif: String? get() = p.getString("pushed_notif", null); set(v) = p.edit().putString("pushed_notif", v).apply()
    var notifyEnabled: Boolean get() = p.getBoolean("notify", true); set(v) = p.edit().putBoolean("notify", v).apply()
    var defaultVisibility: String get() = p.getString("visibility", "public") ?: "public"; set(v) = p.edit().putString("visibility", v).apply()

    fun logout() = p.edit().remove("token").remove("seen_notif").remove("pushed_notif").apply()
}

/** Mastodon ids are decimal snowflakes: compare by length, then lexically. */
fun idNewer(a: String, b: String?): Boolean =
    b == null || a.length > b.length || (a.length == b.length && a > b)
