package social.sukhi.shell.data

import android.content.Context

/** Small private key-value store: the OAuth client, the token, and the account's name. */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("sukhi", Context.MODE_PRIVATE)
    var clientId: String? get() = p.getString("client_id", null); set(v) = p.edit().putString("client_id", v).apply()
    var clientSecret: String? get() = p.getString("client_secret", null); set(v) = p.edit().putString("client_secret", v).apply()
    var token: String? get() = p.getString("token", null); set(v) = p.edit().putString("token", v).apply()
    var pendingState: String? get() = p.getString("state", null); set(v) = p.edit().putString("state", v).apply()
    fun logout() = p.edit().remove("token").apply()
}
