package social.sukhi.shell.data

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

const val ORIGIN = "https://sukhi.social"
const val REDIRECT = "social.sukhi.shell://callback"
const val SCOPES = "read write follow push"
const val MASTODON = "mastodon"
const val MISSKEY = "misskey"

val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

class ApiException(val code: Int, msg: String) : Exception(msg)

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

/** One page of a list, and the cursor for the next (null at the end). */
class Page<T>(val items: List<T>, val next: String?)

class FilePart(val name: String, val mime: String, val bytes: ByteArray)

/**
 * [sukhi]: the server runs sukhi-fedi, so its own pages (translation settings) are there.
 * [reactions]: emoji reactions can be added (sukhi-fedi and Misskey). [editing]: posts can be edited.
 */
class Limits(val chars: Int = 500, val media: Int = 4, val translation: Boolean = false, val vapid: String? = null, val sukhi: Boolean = true,
             val reactions: Boolean = sukhi, val editing: Boolean = true)

/** A server as it introduces itself. [sukhi]: it runs sukhi-fedi, so reactions and the rest are there. */
class ServerInfo(val origin: String, val domain: String, val title: String, val description: String, val thumbnail: String?, val sukhi: Boolean, val activeMonth: Int?, val registrations: Boolean,
                 val kind: String = MASTODON) {
    /** Where to sign up: sukhi's own page, Misskey's front page, or Mastodon's form. */
    val signUp: String get() = origin + when { sukhi -> "/join"; kind == MISSKEY -> "/"; kind == HACKERSPUB -> "/sign"; else -> "/auth/sign_up" }
}

/**
 * Ask [origin] what it is: a Mastodon-API server (Mastodon, sukhi-fedi and kin), Misskey (and its
 * forks), or Hackers' Pub. Null when it answers as none of them.
 */
suspend fun detectServer(store: Store, origin: String): ServerInfo? =
    runCatching { Api(store, origin = origin).serverInfo() }.getOrNull()
        ?: runCatching { MisskeyApi(store, null, origin).serverInfo() }.getOrNull()
        ?: runCatching { HackersPubApi(store, null, origin).serverInfo() }.getOrNull()

/**
 * What someone typed as a server, made into an address: "example.social", "https://example.social/about",
 * "@me@example.social" and "me@example.social" all mean https://example.social. Null if it can't be one.
 */
fun serverOrigin(typed: String): String? {
    var t = typed.trim().lowercase()
    t = t.removePrefix("https://").removePrefix("http://")
    t = t.substringBefore('/').substringBefore('?').substringBefore('#')
    if ('@' in t) t = t.substringAfterLast('@')
    t = t.trimEnd('.')
    // a name with at least one dot, letters, digits and hyphens (IDN as typed is left to the system)
    if (!Regex("^(?=.{3,253}$)([a-z0-9\\p{L}]([a-z0-9\\p{L}-]*[a-z0-9\\p{L}])?\\.)+[a-z0-9\\p{L}-]{2,}(:[0-9]{1,5})?$").matches(t)) return null
    return "https://$t"
}

class Resp(val body: String, val link: String?)

private val nextRe = Regex("""<[^>]*[?&]max_id=([^&>]+)[^>]*>;\s*rel="next"""")

/** Plain Mastodon-compatible client for sukhi.social's gateway. */
/**
 * One server's API. By default the server and token of the account in use; [token] and [origin]
 * speak as one saved account instead (pushes in the background), or to a server being signed in to.
 */
open class Api(protected val store: Store, private val token: String? = null, private val origin: String? = null) {
    companion object {
        /**
         * The API to speak to a server of [kind] ("mastodon", the default, "misskey" or "hackerspub"). Defaults:
         * the account in use. sukhi-fedi, Mastodon and the like all answer the Mastodon API.
         */
        fun of(store: Store, token: String? = null, origin: String? = null, kind: String? = null): Api =
            when (kind ?: (if (origin == null) store.kind else MASTODON)) {
                MISSKEY -> MisskeyApi(store, token, origin)
                HACKERSPUB -> HackersPubApi(store, token, origin)
                else -> Api(store, token, origin)
            }
    }
    /** The token this API speaks with. */
    protected val bearer: String? get() = token ?: store.token
    val base: String get() = origin ?: store.origin
    protected suspend fun raw(
        method: String, path: String, form: List<Pair<String, String>> = emptyList(),
        file: FilePart? = null, auth: Boolean = true, idem: String? = null, jsonBody: String? = null,
    ): Resp = withContext(Dispatchers.IO) {
        val c = URL(base + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = if (file != null) 120_000 else 20_000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "sukhi-android/1")
            if (auth) bearer?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            idem?.let { c.setRequestProperty("Idempotency-Key", it) }
            if (method == "POST" || method == "PUT" || method == "PATCH") {
                c.doOutput = true
                if (jsonBody != null) {
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(jsonBody.toByteArray()) }
                } else if (file != null) {
                    val b = "----sukhi" + UUID.randomUUID().toString().replace("-", "")
                    c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$b")
                    val out = ByteArrayOutputStream()
                    fun w(s: String) = out.write(s.toByteArray())
                    form.forEach { (k, v) -> w("--$b\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n") }
                    w("--$b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${file.name.replace("\"", "")}\"\r\nContent-Type: ${file.mime}\r\n\r\n")
                    out.write(file.bytes); w("\r\n--$b--\r\n")
                    val bytes = out.toByteArray()
                    c.setFixedLengthStreamingMode(bytes.size)
                    c.outputStream.use { it.write(bytes) }
                } else {
                    c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    c.outputStream.use { it.write(form.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }.toByteArray()) }
                }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) throw ApiException(code, errorText(text))
            Resp(text, c.getHeaderField("Link"))
        } finally {
            c.disconnect()
        }
    }

    private fun errorText(body: String): String = runCatching {
        when (val e = json.parseToJsonElement(body).jsonObject["error"]) {
            is kotlinx.serialization.json.JsonPrimitive -> e.contentOrNull
            // Misskey: {"error": {"message": …, "code": …}}; the code is what callers can match
            is JsonObject -> e["code"]?.jsonPrimitive?.contentOrNull ?: e["message"]?.jsonPrimitive?.contentOrNull
            else -> null
        }
    }.getOrNull() ?: body.take(200)

    private suspend fun call(method: String, path: String, form: Map<String, String>, auth: Boolean = true): String =
        raw(method, path, form.toList(), auth = auth).body

    private suspend fun <T> one(ser: KSerializer<T>, method: String, path: String, form: List<Pair<String, String>> = emptyList(), idem: String? = null): T =
        json.decodeFromString(ser, raw(method, path, form, idem = idem).body)

    private suspend fun <T> page(ser: KSerializer<T>, path: String, cursor: String?, extra: String = "", idOf: (T) -> String): Page<T> {
        val sep = if ('?' in path) "&" else "?"
        val r = raw("GET", path + sep + "limit=20" + (cursor?.let { "&max_id=${enc(it)}" } ?: "") + extra)
        val items = json.decodeFromString(ListSerializer(ser), r.body)
        val next = if (r.link != null) nextRe.find(r.link)?.groupValues?.get(1) else items.lastOrNull()?.let(idOf)
        return Page(items, next)
    }

    val loggedIn get() = store.token != null

    /** Register this app on this server once; the id and secret are kept per server. */
    open suspend fun ensureClient(): Pair<String, String> {
        store.client(base)?.let { return it }
        val r = json.decodeFromString(AppReg.serializer(), call("POST", "/api/v1/apps", mapOf(
            "client_name" to "sukhi (Android)", "redirect_uris" to REDIRECT, "scopes" to SCOPES, "website" to ORIGIN,
        ), auth = false))
        store.keepClient(base, r.client_id, r.client_secret)
        return r.client_id to r.client_secret
    }

    open suspend fun authorizeUrl(state: String): String {
        val (id, _) = ensureClient()
        return "$base/oauth/authorize?client_id=${enc(id)}&redirect_uri=${enc(REDIRECT)}&response_type=code&scope=${enc(SCOPES)}&state=${enc(state)}"
    }

    /** Trade the browser's code for a token, which becomes the one in use, on this server. */
    open suspend fun exchange(code: String) {
        val (id, secret) = ensureClient()
        val t = json.decodeFromString(TokenResp.serializer(), call("POST", "/oauth/token", mapOf(
            "grant_type" to "authorization_code", "code" to code, "client_id" to id, "client_secret" to secret, "redirect_uri" to REDIRECT,
        ), auth = false))
        store.token = t.access_token
        store.origin = base
        store.kind = MASTODON
    }

    /** What a server says about itself, before signing in: to show it, and to know whether it is sukhi. */
    open suspend fun serverInfo(): ServerInfo {
        val o = json.parseToJsonElement(raw("GET", "/api/v2/instance", auth = false).body).jsonObject
        fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull.orEmpty()
        // the square site icon (Mastodon 4.3+, sukhi) suits the little tile better than the wide thumbnail
        val icon = runCatching {
            (o["icon"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it as? JsonObject }
                ?.maxByOrNull { it["size"]?.jsonPrimitive?.contentOrNull?.substringBefore('x')?.toIntOrNull() ?: 0 }
                ?.get("src")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        val thumb = icon?.takeIf { it.isNotBlank() } ?: o["thumbnail"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
        val users = o["usage"]?.jsonObject?.get("users")?.jsonObject?.get("active_month")?.jsonPrimitive?.intOrNull
        val reg = o["registrations"]?.jsonObject?.get("enabled")?.jsonPrimitive?.contentOrNull == "true"
        return ServerInfo(base, s("domain").ifBlank { hostOf(base) }, s("title"), s("description"), thumb, s("version").contains("sukhi-fedi"), users, reg)
    }

    open suspend fun me(): Account = one(Account.serializer(), "GET", "/api/v1/accounts/verify_credentials")

    /** Server limits; the defaults stand when the instance doesn't say. */
    open suspend fun limits(): Limits = runCatching {
        val root = json.parseToJsonElement(raw("GET", "/api/v2/instance").body).jsonObject
        val o = root["configuration"]?.jsonObject
        Limits(
            chars = o?.get("statuses")?.jsonObject?.get("max_characters")?.jsonPrimitive?.intOrNull ?: 500,
            media = o?.get("statuses")?.jsonObject?.get("max_media_attachments")?.jsonPrimitive?.intOrNull ?: 4,
            sukhi = root?.get("version")?.jsonPrimitive?.contentOrNull?.contains("sukhi-fedi") ?: true,
            translation = o?.get("translation")?.jsonObject?.get("enabled")?.jsonPrimitive?.contentOrNull == "true",
            vapid = o?.get("vapid")?.jsonObject?.get("public_key")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
        )
    }.getOrDefault(Limits())

    // timelines
    open suspend fun home(c: String?, on: Set<TimelineFilter> = emptySet()) = page(Status.serializer(), "/api/v1/timelines/home", c, TimelineFilter.query(on)) { it.id }
    open suspend fun publicTimeline(local: Boolean, c: String?, on: Set<TimelineFilter> = emptySet()) =
        page(Status.serializer(), "/api/v1/timelines/public", c, (if (local) "&local=true" else "") + TimelineFilter.query(on - TimelineFilter.HideBoosts)) { it.id }

    /** Save the home timeline's starting filter (sukhi's own field); returns your account with it. */
    open suspend fun saveHomeFilter(on: Set<TimelineFilter>): Account =
        one(Account.serializer(), "PATCH", "/api/v1/accounts/update_credentials", listOf("home_filter" to TimelineFilter.join(on)))
    open suspend fun tagTimeline(tag: String, c: String?) = page(Status.serializer(), "/api/v1/timelines/tag/${enc(tag)}", c) { it.id }
    open suspend fun bookmarks(c: String?) = page(Status.serializer(), "/api/v1/bookmarks", c) { it.id }
    open suspend fun favourites(c: String?) = page(Status.serializer(), "/api/v1/favourites", c) { it.id }
    open suspend fun accountStatuses(id: String, kind: String, c: String?) = page(Status.serializer(), "/api/v1/accounts/$id/statuses", c,
        when (kind) { "posts" -> "&exclude_replies=true"; "media" -> "&only_media=true"; else -> "" }) { it.id }
    open suspend fun notifications(mentionsOnly: Boolean, c: String?) = page(Notification.serializer(), "/api/v1/notifications", c,
        if (mentionsOnly) "&types[]=mention" else "") { it.id }
    open suspend fun notificationsSince(sinceId: String?): List<Notification> =
        json.decodeFromString(ListSerializer(Notification.serializer()), raw("GET", "/api/v1/notifications?limit=30" + (sinceId?.let { "&since_id=${enc(it)}" } ?: "")).body)
    open suspend fun conversations(c: String?) = page(Conversation.serializer(), "/api/v1/conversations", c) { it.id }

    open suspend fun context(id: String): StatusContext = one(StatusContext.serializer(), "GET", "/api/v1/statuses/$id/context")
    open suspend fun status(id: String): Status = one(Status.serializer(), "GET", "/api/v1/statuses/$id")

    // notifications
    open suspend fun dismiss(id: String) { raw("POST", "/api/v1/notifications/${enc(id)}/dismiss") }
    open suspend fun clearNotifications() { raw("POST", "/api/v1/notifications/clear") }
    open suspend fun answerFollowRequest(accountId: String, accept: Boolean) {
        raw("POST", "/api/v1/follow_requests/$accountId/" + if (accept) "authorize" else "reject")
    }

    // accounts
    open suspend fun account(id: String): Account = one(Account.serializer(), "GET", "/api/v1/accounts/$id")
    open suspend fun lookup(acct: String): Account = one(Account.serializer(), "GET", "/api/v1/accounts/lookup?acct=${enc(acct)}")
    open suspend fun relationship(id: String): Relationship? =
        json.decodeFromString(ListSerializer(Relationship.serializer()), raw("GET", "/api/v1/accounts/relationships?id[]=$id").body).firstOrNull()
    /** Translate a post into [lang]; a refusal comes back as an ApiException whose message is the server's word (busy, quota, …). */
    open suspend fun translate(id: String, lang: String): Translation = one(Translation.serializer(), "POST", "/api/v1/statuses/$id/translate", listOf("lang" to lang))
    /**
     * Ask the server to push to this device. Only replies and follow requests ever do (the server
     * decides; see SukhiFedi.Addons.WebPush), and an alert we leave out counts as off, so we name
     * both. JSON, because the form fallback can't carry the nested keys.
     */
    open suspend fun pushSubscribe(endpoint: String, p256dh: String, auth: String) {
        val body = buildJsonObject {
            putJsonObject("subscription") {
                put("endpoint", endpoint)
                putJsonObject("keys") { put("p256dh", p256dh); put("auth", auth) }
            }
            putJsonObject("data") { putJsonObject("alerts") { put("mention", true); put("follow_request", true) } }
        }
        raw("POST", "/api/v1/push/subscription", jsonBody = body.toString())
    }
    open suspend fun pushUnsubscribe() { raw("DELETE", "/api/v1/push/subscription") }
    open suspend fun markers(): Markers = one(Markers.serializer(), "GET", "/api/v1/markers?timeline[]=home&timeline[]=notifications")
    /** Move one timeline's marker ("home" or "notifications") to [id]. */
    open suspend fun saveMarker(timeline: String, id: String) { raw("POST", "/api/v1/markers", listOf("$timeline[last_read_id]" to id)) }
    open suspend fun customEmojis(): List<CustomEmoji> = json.decodeFromString(ListSerializer(CustomEmoji.serializer()), raw("GET", "/api/v1/custom_emojis", auth = false).body)
    /** Add or take back an emoji reaction (sukhi's own; a glyph, or ":shortcode:" / ":shortcode@host:"). */
    open suspend fun react(id: String, emoji: String, on: Boolean): Status =
        one(Status.serializer(), if (on) "PUT" else "DELETE", "/api/v1/sukhi/statuses/$id/react/" + enc(emoji).replace("+", "%20"))
    open suspend fun mute(id: String, on: Boolean): Relationship = one(Relationship.serializer(), "POST", "/api/v1/accounts/$id/" + if (on) "mute" else "unmute")
    open suspend fun block(id: String, on: Boolean): Relationship = one(Relationship.serializer(), "POST", "/api/v1/accounts/$id/" + if (on) "block" else "unblock")
    open suspend fun mutes(c: String?) = page(Account.serializer(), "/api/v1/mutes", c) { it.id }
    open suspend fun blocks(c: String?) = page(Account.serializer(), "/api/v1/blocks", c) { it.id }
    /** Tell this server's moderators. One post can go with it; the comment may be empty. */
    open suspend fun report(accountId: String, statusId: String?, comment: String) {
        raw("POST", "/api/v1/reports", listOfNotNull("account_id" to accountId, statusId?.let { "status_ids" to it }, "comment" to comment))
    }
    open suspend fun follow(id: String, on: Boolean): Relationship = one(Relationship.serializer(), "POST", "/api/v1/accounts/$id/" + if (on) "follow" else "unfollow")

    open suspend fun search(q: String): SearchResult = one(SearchResult.serializer(), "GET", "/api/v2/search?q=${enc(q)}&resolve=true&limit=10")

    // status actions
    private suspend fun act(id: String, verb: String): Status = one(Status.serializer(), "POST", "/api/v1/statuses/$id/$verb")
    open suspend fun favourite(id: String, on: Boolean) = act(id, if (on) "favourite" else "unfavourite")
    open suspend fun reblog(id: String, on: Boolean) = act(id, if (on) "reblog" else "unreblog")
    open suspend fun bookmark(id: String, on: Boolean) = act(id, if (on) "bookmark" else "unbookmark")
    open suspend fun vote(pollId: String, choices: List<Int>): Poll =
        one(Poll.serializer(), "POST", "/api/v1/polls/$pollId/votes", choices.map { "choices[]" to "$it" })
    open suspend fun delete(id: String) { raw("DELETE", "/api/v1/statuses/$id") }
    open suspend fun source(id: String): StatusSource = one(StatusSource.serializer(), "GET", "/api/v1/statuses/$id/source")

    class Draft(
        val text: String, val visibility: String, val replyTo: String? = null, val cw: String = "", val sensitive: Boolean = false,
        val mediaIds: List<String> = emptyList(), val pollOptions: List<String> = emptyList(), val pollMultiple: Boolean = false, val pollExpiresIn: Int = 86400,
    )

    private fun form(d: Draft): List<Pair<String, String>> = buildList {
        add("status" to d.text); add("visibility" to d.visibility)
        d.replyTo?.let { add("in_reply_to_id" to it) }
        if (d.cw.isNotBlank()) add("spoiler_text" to d.cw)
        if (d.sensitive) add("sensitive" to "true")
        d.mediaIds.forEach { add("media_ids[]" to it) }
        if (d.pollOptions.size >= 2) {
            d.pollOptions.forEach { add("poll[options][]" to it) }
            add("poll[expires_in]" to "${d.pollExpiresIn}"); if (d.pollMultiple) add("poll[multiple]" to "true")
        }
    }

    open suspend fun post(d: Draft, key: String): Status = one(Status.serializer(), "POST", "/api/v1/statuses", form(d), idem = key)
    open suspend fun edit(id: String, d: Draft): Status = one(Status.serializer(), "PUT", "/api/v1/statuses/$id", form(d).filter { it.first != "visibility" && it.first != "in_reply_to_id" })

    open suspend fun describe(mediaId: String, text: String) { raw("PUT", "/api/v1/media/$mediaId", listOf("description" to text)) }

    /** An article, whole, by its post's id or its address; null where the server keeps no articles. */
    open suspend fun article(id: String? = null, url: String? = null): ArticleDoc? = null

    open suspend fun upload(name: String, mime: String, bytes: ByteArray, description: String = ""): Media =
        json.decodeFromString(Media.serializer(), raw("POST", "/api/v2/media", if (description.isBlank()) emptyList() else listOf("description" to description), file = FilePart(name, mime, bytes)).body)
}
