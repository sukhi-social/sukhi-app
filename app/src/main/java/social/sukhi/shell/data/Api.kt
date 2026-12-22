package social.sukhi.shell.data

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.builtins.ListSerializer

const val ORIGIN = "https://sukhi.social"
const val REDIRECT = "social.sukhi.shell://callback"
const val SCOPES = "read write follow push"

val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

class ApiException(val code: Int, msg: String) : Exception(msg)

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

/** Plain Mastodon-compatible client for sukhi.social's gateway. */
class Api(private val store: Store) {
    private suspend fun call(method: String, path: String, form: Map<String, String> = emptyMap(), auth: Boolean = true): String =
        withContext(Dispatchers.IO) {
            val c = URL(ORIGIN + path).openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.connectTimeout = 15_000
                c.readTimeout = 20_000
                c.setRequestProperty("Accept", "application/json")
                c.setRequestProperty("User-Agent", "sukhi-android/1")
                if (auth) store.token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
                if (form.isNotEmpty() || method == "POST") {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    c.outputStream.use { it.write(form.entries.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }.toByteArray()) }
                }
                val code = c.responseCode
                val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
                if (code !in 200..299) throw ApiException(code, text.take(200))
                text
            } finally {
                c.disconnect()
            }
        }

    val loggedIn get() = store.token != null

    /** Register this app once; the id and secret are kept. */
    suspend fun ensureClient(): Pair<String, String> {
        val id = store.clientId; val secret = store.clientSecret
        if (id != null && secret != null) return id to secret
        val r = json.decodeFromString(AppReg.serializer(), call("POST", "/api/v1/apps", mapOf(
            "client_name" to "sukhi (Android)", "redirect_uris" to REDIRECT, "scopes" to SCOPES, "website" to ORIGIN,
        ), auth = false))
        store.clientId = r.client_id; store.clientSecret = r.client_secret
        return r.client_id to r.client_secret
    }

    suspend fun authorizeUrl(state: String): String {
        val (id, _) = ensureClient()
        return "$ORIGIN/oauth/authorize?client_id=${enc(id)}&redirect_uri=${enc(REDIRECT)}&response_type=code&scope=${enc(SCOPES)}&state=${enc(state)}"
    }

    suspend fun exchange(code: String) {
        val (id, secret) = ensureClient()
        val t = json.decodeFromString(TokenResp.serializer(), call("POST", "/oauth/token", mapOf(
            "grant_type" to "authorization_code", "code" to code, "client_id" to id, "client_secret" to secret, "redirect_uri" to REDIRECT,
        ), auth = false))
        store.token = t.access_token
    }

    suspend fun me(): Account = json.decodeFromString(Account.serializer(), call("GET", "/api/v1/accounts/verify_credentials"))

    private fun page(path: String, maxId: String?, extra: String = ""): String =
        path + "?limit=20" + (maxId?.let { "&max_id=${enc(it)}" } ?: "") + extra

    suspend fun home(maxId: String? = null): List<Status> =
        json.decodeFromString(ListSerializer(Status.serializer()), call("GET", page("/api/v1/timelines/home", maxId)))

    suspend fun notifications(maxId: String? = null): List<Notification> =
        json.decodeFromString(ListSerializer(Notification.serializer()), call("GET", page("/api/v1/notifications", maxId)))

    suspend fun conversations(maxId: String? = null): List<Conversation> =
        json.decodeFromString(ListSerializer(Conversation.serializer()), call("GET", page("/api/v1/conversations", maxId)))

    suspend fun context(id: String): StatusContext =
        json.decodeFromString(StatusContext.serializer(), call("GET", "/api/v1/statuses/$id/context"))

    suspend fun status(id: String): Status = json.decodeFromString(Status.serializer(), call("GET", "/api/v1/statuses/$id"))

    private suspend fun act(id: String, verb: String): Status =
        json.decodeFromString(Status.serializer(), call("POST", "/api/v1/statuses/$id/$verb"))
    suspend fun favourite(id: String, on: Boolean) = act(id, if (on) "favourite" else "unfavourite")
    suspend fun reblog(id: String, on: Boolean) = act(id, if (on) "reblog" else "unreblog")
    suspend fun bookmark(id: String, on: Boolean) = act(id, if (on) "bookmark" else "unbookmark")

    suspend fun post(text: String, visibility: String = "public", replyTo: String? = null): Status {
        val form = mutableMapOf("status" to text, "visibility" to visibility)
        replyTo?.let { form["in_reply_to_id"] = it }
        return json.decodeFromString(Status.serializer(), call("POST", "/api/v1/statuses", form))
    }
}
