package social.sukhi.shell.data

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

const val HACKERSPUB = "hackerspub"

/*
 * Hackers' Pub (and any server running its code) speaks only GraphQL, at /graphql. There is no
 * OAuth and no password: you give your username or email, the server mails a six-letter code,
 * and the code buys a session whose id is the bearer token. This class answers the same questions
 * as [Api] by asking that GraphQL, and hands back Mastodon-shaped objects.
 *
 * Ids are the server's global ids (for posts and actors alike), so they go straight back into
 * node(id:). Lists are Relay connections; a page's cursor is the connection's endCursor.
 *
 * Where Hackers' Pub has no such thing, the answer is plain: no conversations, no markers, no
 * follow requests to answer, no list of custom emoji to pick from (the ones already on a post can
 * still be added). The star (お気に入り) is a ❤️ reaction. Posts are written in Markdown.
 */
class HackersPubApi(store: Store, token: String?, origin: String?) : Api(store, token, origin) {

    // ── speaking GraphQL ─────────────────────────────────────────────────────────────────────

    /** Run [query]; the data, or an ApiException with the first error's words. */
    private suspend fun gql(query: String, vars: JsonObjectBuilder.() -> Unit = {}, auth: Boolean = true): JsonObject {
        val body = buildJsonObject { put("query", query); putJsonObject("variables") { vars() } }
        val text = raw("POST", "/graphql", auth = auth, jsonBody = body.toString()).body
        val o = json.parseToJsonElement(text).jsonObject
        val errors = o["errors"].arr()
        val data = o["data"] as? JsonObject
        if (errors.isNotEmpty() && (data == null || data.values.all { it is JsonNull })) {
            val e = errors.first().obj()
            val code = e.o("extensions").str("code")
            throw ApiException(if (code == "UNAUTHENTICATED") 401 else 400, e.str("message") ?: code ?: "error")
        }
        return data ?: throw ApiException(500, "no data")
    }

    /** A mutation's answer is a union: the payload, or one of its errors, named by __typename. */
    private fun payload(r: JsonObject?, want: String): JsonObject {
        val t = r.str("__typename")
        if (t == want) return r!!
        throw ApiException(if (t == "NotAuthenticatedError") 401 else 400, when (t) {
            "ActorSuspendedError" -> "このアカウントは、いま止められています"
            "InvalidInputError" -> "受けつけてもらえませんでした(${r.str("inputPath")})"
            "OrganizationPermissionError" -> "この操作はできません"
            null -> "返事がありませんでした"
            else -> t
        })
    }

    private fun JsonElement?.obj() = this as? JsonObject
    private fun JsonElement?.arr() = (this as? JsonArray).orEmpty()
    private fun JsonObject?.str(k: String) = (this?.get(k) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject?.int(k: String) = (this?.get(k) as? JsonPrimitive)?.intOrNull ?: 0
    private fun JsonObject?.bool(k: String) = (this?.get(k) as? JsonPrimitive)?.booleanOrNull == true
    private fun JsonObject?.o(k: String) = this?.get(k) as? JsonObject
    private fun JsonObject?.nodes(k: String) = o(k)?.get("edges").arr().mapNotNull { it.obj()?.o("node") }
    private fun JsonObject?.end(k: String) = o(k)?.o("pageInfo")?.let { if (it.bool("hasNextPage")) it.str("endCursor") else null }

    // ── what is asked for, every time ────────────────────────────────────────────────────────

    private val actorFields = "id username handle handleHost name rawName avatarUrl headerUrl bio url iri local automaticallyApprovesFollowers type fields { name value }"
    /**
     * What every language version brings. Asked once, on the interface: one branch per kind of post
     * would count three times against the server's limit on how much a query may ask.
     */
    private val variantFields = "language default summary name content translation { kind byAuthor freshness }"

    private val postFields = """
        __typename id published updated url iri content summary sensitive visibility language
        actor { ...A }
        media { id type url thumbnailUrl alt sensitive }
        hashtags { name href }
        engagementStats { replies shares reactions }
        viewerHasShared viewerHasBookmarked
        reactionGroups {
          ... on EmojiReactionGroup { emoji reactors { totalCount viewerHasReacted } }
          ... on CustomEmojiReactionGroup { customEmoji { id name imageUrl } reactors { totalCount viewerHasReacted } }
        }
        replyTarget { id }
        quotedPost { url iri }
        link { url title description siteName image { url } article { id } }
        ... on Question { poll { closed ends multiple viewerHasVoted options { index title viewerHasVoted votes { totalCount } } } }
        ... on Article { name excerpt }
        contentVariants { $variantFields }
    """.trimIndent()

    /** A post and, for a share, the post shared. GraphQL lets no fragment hold itself, so two. */
    private val fragments = """
        fragment A on Actor { $actorFields }
        fragment Q on Post { $postFields }
        fragment P on Post { ...Q sharedPost { ...Q } }
    """.trimIndent()

    /** An actor with the numbers a profile shows. */
    private val fullActor = "$actorFields followers { totalCount } followees { totalCount } account { postCount }"

    // ── what Hackers' Pub sends, made Mastodon-shaped ────────────────────────────────────────

    private fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>")

    private fun actor(o: JsonObject): Account {
        val username = o.str("username").orEmpty()
        val host = o.str("handleHost")
        val local = o.bool("local")
        val display = o.str("rawName") ?: o.str("name")?.let { Regex("<[^>]+>").replace(it, "") }.orEmpty()
        return Account(
            id = o.str("id").orEmpty(), username = username,
            acct = if (local || host == null) username else "$username@$host",
            display_name = display, avatar = o.str("avatarUrl").orEmpty(),
            url = o.str("url") ?: o.str("iri").orEmpty(), note = o.str("bio").orEmpty(),
            header = o.str("headerUrl").orEmpty(),
            locked = o["automaticallyApprovesFollowers"] != null && !o.bool("automaticallyApprovesFollowers"),
            bot = o.str("type") in setOf("SERVICE", "APPLICATION"),
            followers_count = o.o("followers").int("totalCount"), following_count = o.o("followees").int("totalCount"),
            statuses_count = o.o("account").int("postCount"),
            fields = o["fields"].arr().mapNotNull { it.obj() }.map { Field(it.str("name").orEmpty(), it.str("value").orEmpty()) },
        )
    }

    private fun visibilityOf(v: String?) = when (v) { "UNLISTED" -> "unlisted"; "FOLLOWERS" -> "private"; "DIRECT", "NONE" -> "direct"; else -> "public" }
    private fun visibilityTo(v: String) = when (v) { "unlisted" -> "UNLISTED"; "private" -> "FOLLOWERS"; "direct" -> "DIRECT"; else -> "PUBLIC" }

    /** A custom emoji's id, by the name the app shows (":name:"), for adding one already on a post. */
    private val emojiIds = mutableMapOf<String, String>()

    private fun reactions(o: JsonObject): List<Reaction> = o["reactionGroups"].arr().mapNotNull { it.obj() }.mapNotNull { g ->
        val r = g.o("reactors")
        val count = r.int("totalCount"); val me = r.bool("viewerHasReacted")
        g.str("emoji")?.let { return@mapNotNull Reaction(it, count, me) }
        val ce = g.o("customEmoji") ?: return@mapNotNull null
        val name = ":${ce.str("name").orEmpty().trim(':')}:"
        ce.str("id")?.let { emojiIds[name] = it }
        Reaction(name, count, me, ce.str("imageUrl"))
    }.sortedByDescending { it.count }

    private fun media(m: JsonObject): Media {
        val type = m.str("type").orEmpty()
        return Media(m.str("id").orEmpty(), when { type.startsWith("video/") -> "video"; type.startsWith("audio/") -> "audio"; else -> "image" },
            m.str("url").orEmpty(), m.str("thumbnailUrl"), m.str("alt"))
    }

    private fun post(o: JsonObject): Status {
        val a = actor(o.o("actor") ?: JsonObject(emptyMap()))
        o.o("sharedPost")?.let { shared ->
            return Status(id = o.str("id").orEmpty(), created_at = o.str("published").orEmpty(), account = a, reblog = post(shared),
                visibility = visibilityOf(o.str("visibility")))
        }
        val reactionList = reactions(o)
        val stats = o.o("engagementStats")
        val variants = variants(o)
        // the version in the reader's language comes first, else the one the author marked as the default
        val first = variants.firstOrNull { baseLang(it.language) == readerLang } ?: variants.firstOrNull { it.isDefault }
        // an article shows as its title and opening lines; the whole of it is a tap away (url)
        val title = o.str("name")
        val content = if (o.str("__typename") == "Article")
            "<p><b>${esc(title.orEmpty())}</b></p><p>${esc(o.str("excerpt").orEmpty())}</p>"
        else o.str("content").orEmpty()
        val shownContent = first?.content?.takeIf { it.isNotBlank() } ?: content
        val quote = o.o("quotedPost")?.let { q -> (q.str("url") ?: q.str("iri"))?.let { "<p>RE: <a href=\"$it\">$it</a></p>" } }.orEmpty()
        val poll = o.o("poll")?.let { p ->
            val options = p["options"].arr().mapNotNull { it.obj() }.sortedBy { it.int("index") }
            Poll(
                id = o.str("id").orEmpty(), expires_at = p.str("ends"), expired = p.bool("closed"), multiple = p.bool("multiple"),
                votes_count = options.sumOf { it.o("votes").int("totalCount") }, voted = p.bool("viewerHasVoted"),
                own_votes = options.filter { it.bool("viewerHasVoted") }.map { it.int("index") },
                options = options.map { PollOption(it.str("title").orEmpty(), it.o("votes").int("totalCount")) },
            )
        }
        val card = o.o("link")?.let { l ->
            Card(l.str("url").orEmpty(), l.str("title").orEmpty(), l.str("description").orEmpty(), l.o("image").str("url"), l.str("siteName").orEmpty(),
                article_id = l.o("article").str("id"))
        }
        return Status(
            id = o.str("id").orEmpty(), created_at = o.str("published").orEmpty(),
            content = shownContent + quote,
            spoiler_text = (first?.summary ?: o.str("summary"))?.takeIf { o.str("__typename") != "Article" }.orEmpty(),
            sensitive = o.bool("sensitive") || o["media"].arr().any { it.obj().bool("sensitive") },
            visibility = visibilityOf(o.str("visibility")), account = a,
            media_attachments = o["media"].arr().mapNotNull { it.obj()?.let(::media) },
            card = card, url = o.str("url") ?: o.str("iri"),
            in_reply_to_id = o.o("replyTarget").str("id"),
            replies_count = stats.int("replies"), reblogs_count = stats.int("shares"),
            favourites_count = 0,
            favourited = reactionList.any { it.me && it.name == HEART },
            reblogged = o.bool("viewerHasShared"), bookmarked = o.bool("viewerHasBookmarked"),
            tags = o["hashtags"].arr().mapNotNull { it.obj() }.map { Tag(it.str("name").orEmpty().removePrefix("#"), it.str("href").orEmpty()) },
            poll = poll, edited_at = o.str("updated")?.takeIf { it != o.str("published") },
            language = first?.language ?: o.str("language"), reactions = reactionList,
            // the quote link and nothing else is added to each version, so switching keeps it
            variants = if (variants.size > 1) variants.map { it.copy(content = it.content + quote) } else emptyList(),
            article = o.str("__typename") == "Article",
        )
    }

    /** About the first 280 letters of an HTML text, as plain words. */
    private fun excerpt(html: String): String {
        // a block's end is a space between words; an inline tag (a mention, a link, its face) is nothing,
        // so "(@name)" stays "(@name)" and not "( @ name )"
        val t = html.replace(Regex("(?i)<(br|/p|/div|/li|/h[1-6]|/blockquote|/pre|/tr|/td)\\b[^>]*>"), " ")
            .replace(Regex("""<span class="name">"""), " ")
            .replace(Regex("<[^>]+>"), "").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()
        return if (t.length <= 280) t else t.take(280).trimEnd() + "…"
    }

    private val readerLang: String get() = java.util.Locale.getDefault().language

    private fun variants(o: JsonObject): List<ContentVariant> {
        val article = o.str("__typename") == "Article"
        return o["contentVariants"].arr().mapNotNull { it.obj() }.map { v ->
            val t = v.o("translation")
            ContentVariant(
                language = v.str("language"),
                // an article shows as its title and opening lines, as above
                content = if (article) "<p><b>${esc(v.str("name") ?: o.str("name").orEmpty())}</b></p><p>${esc(excerpt(v.str("content").orEmpty()))}</p>"
                          else v.str("content").orEmpty(),
                summary = v.str("summary")?.takeIf { !article && it.isNotBlank() },
                isDefault = v.bool("default"),
                translation = t?.str("kind"), byAuthor = t.bool("byAuthor"), stale = t?.str("freshness") == "SOURCE_CHANGED",
            )
        }.filter { it.content.isNotBlank() }
    }

    /**
     * A notification's post is asked for by id only, then all of them at once (nodes): asking for
     * the whole post under each kind of notification costs the server too much to answer.
     */
    private val notificationFields = """
        __typename id uuid created
        actors(first: 1) { edges { node { ...A } } }
        ... on MentionNotification { post { id } }
        ... on ReplyNotification { post { id } }
        ... on QuoteNotification { post { id } }
        ... on ShareNotification { post { id } }
        ... on PollEndedNotification { post { id } }
        ... on ReactNotification { emoji customEmoji { name imageUrl } post { id } }
    """.trimIndent()

    private fun notification(o: JsonObject, posts: Map<String, Status>): Notification? {
        val type = when (o.str("__typename")) {
            "FollowNotification" -> "follow"
            "MentionNotification", "ReplyNotification", "QuoteNotification" -> "mention"
            "ShareNotification" -> "reblog"
            "ReactNotification" -> "reaction"
            "PollEndedNotification" -> "poll"
            else -> return null // invitations, organisations and the like have no place here
        }
        val status = o.o("post").str("id")?.let { posts[it] }
        val from = o.nodes("actors").firstOrNull()?.let(::actor) ?: status?.account ?: return null
        val reaction = o.str("emoji") ?: o.o("customEmoji")?.str("name")?.let { ":${it.trim(':')}:" }
        // the uuid, not the global id: uuids (v7) sort by time, which is how the app tells what is new
        return Notification(o.str("uuid") ?: o.str("id").orEmpty(), type, o.str("created").orEmpty(), from, status, reaction = reaction)
    }

    private fun postPage(conn: JsonObject?): Page<Status> {
        val items = conn?.get("edges").arr().mapNotNull { it.obj()?.o("node")?.let(::post) }
        val info = conn.o("pageInfo")
        return Page(items, if (info.bool("hasNextPage")) info.str("endCursor") else null)
    }

    // ── signing in, by a code in the mail ────────────────────────────────────────────────────

    /** Where a code went: the token to finish with, and whose account it is. */
    class Challenge(val token: String, val name: String, val handle: String)

    /**
     * Ask the server to mail a code to [who] (a username, or an email address). The mail also
     * carries a link to the server's own sign-in page, in case it is opened on a computer.
     */
    suspend fun sendCode(who: String): Challenge {
        val email = Regex("^[^@\\s]+@[^@\\s]+$").matches(who.trim())
        val field = if (email) "loginByEmail(email: \$who" else "loginByUsername(username: \$who"
        val q = """
            mutation(${'$'}who: String!, ${'$'}locale: Locale!, ${'$'}verifyUrl: URITemplate!) {
              r: $field, locale: ${'$'}locale, verifyUrl: ${'$'}verifyUrl) {
                __typename
                ... on LoginChallenge { token account { name handle } }
                ... on LoginRateLimitedError { retryAfter }
              }
            }
        """.trimIndent()
        val r = gql(q, auth = false, vars = {
            put("who", who.trim().removePrefix("@").substringBefore('@').takeUnless { email } ?: who.trim())
            put("locale", java.util.Locale.getDefault().toLanguageTag().ifBlank { "ja" })
            put("verifyUrl", "$base/sign/in/{token}?code={code}")
        }).o("r")
        return when (r.str("__typename")) {
            "LoginChallenge" -> Challenge(r.str("token").orEmpty(), r.o("account").str("name").orEmpty(), r.o("account").str("handle").orEmpty())
            "AccountNotFoundError" -> throw ApiException(404, "そのアカウントは、見つかりませんでした")
            "EmailLoginUnavailableError" -> throw ApiException(403, "このアカウントは、パスキーでだけ入れる設定です。メールのコードでは入れません")
            "LoginEmailDeliveryFailedError" -> throw ApiException(502, "メールを送れませんでした。すこし待って、もういちど")
            "LoginRateLimitedError" -> throw ApiException(429, "続けて頼みすぎました。${r.int("retryAfter").coerceAtLeast(1)}秒ほど待ってください")
            else -> throw ApiException(400, "コードを頼めませんでした")
        }
    }

    /** The code from the mail, for the challenge: the session becomes the token in use. */
    suspend fun finishCode(token: String, code: String) {
        val r = gql("""
            mutation(${'$'}token: UUID!, ${'$'}code: String!) {
              r: completeLoginChallenge(token: ${'$'}token, code: ${'$'}code) { __typename ... on Session { id } ... on AccountBannedError { since } }
            }
        """.trimIndent(), auth = false, vars = { put("token", token); put("code", code.trim().uppercase()) }).o("r")
        when (r.str("__typename")) {
            "Session" -> { store.token = r.str("id"); store.origin = base; store.kind = HACKERSPUB }
            "AccountBannedError" -> throw ApiException(403, "このアカウントは、止められています")
            else -> throw ApiException(401, "コードが合いませんでした。もういちど確かめてください")
        }
    }

    override suspend fun serverInfo(): ServerInfo {
        // only this server's GraphQL knows this field; another GraphQL (or none) answers with an error
        val d = gql("{ webPushVapidPublicKey }", auth = false)
        if (!d.containsKey("webPushVapidPublicKey")) error("not hackers' pub")
        val meta = runCatching { nodeInfo() }.getOrNull()
        return ServerInfo(base, hostOf(base), meta?.str("nodeName") ?: "Hackers' Pub", meta?.str("nodeDescription").orEmpty(),
            runCatching { appIcon() }.getOrNull() ?: "$base/apple-icon-180.png", sukhi = false, activeMonth = null, registrations = false, kind = HACKERSPUB)
    }

    /** A PNG icon the web app's manifest names (the favicon is SVG, which the app can't draw). */
    private suspend fun appIcon(): String? {
        val m = json.parseToJsonElement(raw("GET", "/manifest.json", auth = false).body).jsonObject
        val src = m["icons"].arr().mapNotNull { it.obj() }
            .filter { it.str("type") == "image/png" || it.str("src").orEmpty().endsWith(".png") }
            // the smallest that is still sharp at the tile's size
            .sortedBy { it.str("sizes")?.substringBefore('x')?.toIntOrNull()?.let { n -> if (n >= 96) n else 10_000 - n } ?: 20_000 }
            .firstOrNull()?.str("src") ?: return null
        return when {
            src.startsWith("https://") -> src
            src.startsWith("//") || ':' in src -> null
            src.startsWith("/") -> base + src
            else -> "$base/$src" // relative to /manifest.json
        }
    }

    /** The server's nodeinfo metadata (its name and a line about it), if it says. */
    private suspend fun nodeInfo(): JsonObject? {
        val well = json.parseToJsonElement(raw("GET", "/.well-known/nodeinfo", auth = false).body).jsonObject
        val href = well["links"].arr().mapNotNull { it.obj()?.str("href") }.lastOrNull() ?: return null
        val path = href.removePrefix(base)
        if (path == href) return null // somewhere else; not followed
        return json.parseToJsonElement(raw("GET", path, auth = false).body).jsonObject.o("metadata")
    }

    override suspend fun limits(): Limits {
        val vapid = runCatching { gql("{ webPushVapidPublicKey }", auth = false).str("webPushVapidPublicKey") }.getOrNull()
        return Limits(chars = 10000, media = 10, translation = false, vapid = vapid, sukhi = false, reactions = true, editing = true)
    }

    // ── you ──────────────────────────────────────────────────────────────────────────────────

    override suspend fun me(): Account {
        val v = gql("query { viewer { actor { $fullActor } } }").o("viewer")?.o("actor") ?: throw ApiException(401, "ログインが切れました")
        return actor(v)
    }

    override suspend fun saveHomeFilter(on: Set<TimelineFilter>): Account = me()

    // ── timelines ────────────────────────────────────────────────────────────────────────────

    private suspend fun timeline(field: String, c: String?, on: Set<TimelineFilter>, local: Boolean = false): Page<Status> {
        val q = """
            query(${'$'}after: String, ${'$'}local: Boolean, ${'$'}noShares: Boolean) {
              t: $field(first: 20, after: ${'$'}after, local: ${'$'}local, withoutShares: ${'$'}noShares) { edges { node { ...P } } pageInfo { endCursor hasNextPage } }
            }
            $fragments
        """.trimIndent()
        val p = postPage(gql(q, vars = { c?.let { put("after", it) }; put("local", local); put("noShares", TimelineFilter.HideBoosts in on) }).o("t"))
        return Page(p.items.filter { s ->
            val t = s.reblog ?: s
            (TimelineFilter.OnlyMedia !in on || t.media_attachments.isNotEmpty()) &&
                (TimelineFilter.HideSensitive !in on || !(t.sensitive || t.spoiler_text.isNotBlank()))
        }, p.next)
    }

    override suspend fun home(c: String?, on: Set<TimelineFilter>) = timeline("personalTimeline", c, on)
    override suspend fun publicTimeline(local: Boolean, c: String?, on: Set<TimelineFilter>) = timeline("publicTimeline", c, on, local)

    private suspend fun searchPosts(query: String, c: String?): Page<Status> = postPage(gql("""
        query(${'$'}q: String!, ${'$'}after: String) { t: searchPost(query: ${'$'}q, first: 20, after: ${'$'}after) { edges { node { ...P } } pageInfo { endCursor hasNextPage } } }
        $fragments
    """.trimIndent(), vars = { put("q", query); c?.let { put("after", it) } }).o("t"))

    override suspend fun tagTimeline(tag: String, c: String?) = searchPosts("#$tag", c)

    override suspend fun bookmarks(c: String?): Page<Status> = postPage(gql("""
        query(${'$'}after: String) { t: bookmarks(first: 20, after: ${'$'}after) { edges { node { ...P } } pageInfo { endCursor hasNextPage } } }
        $fragments
    """.trimIndent(), vars = { c?.let { put("after", it) } }).o("t"))

    /** Hackers' Pub keeps no list of the posts you reacted to. */
    override suspend fun favourites(c: String?): Page<Status> = Page(emptyList(), null)

    override suspend fun accountStatuses(id: String, kind: String, c: String?): Page<Status> {
        val p = postPage(gql("""
            query(${'$'}id: ID!, ${'$'}after: String) { n: node(id: ${'$'}id) { ... on Actor { posts(first: 20, after: ${'$'}after) { edges { node { ...P } } pageInfo { endCursor hasNextPage } } } } }
            $fragments
        """.trimIndent(), vars = { put("id", id); c?.let { put("after", it) } }).o("n")?.o("posts"))
        val items = when (kind) {
            "posts" -> p.items.filter { it.in_reply_to_id == null }
            "media" -> p.items.filter { (it.reblog ?: it).media_attachments.isNotEmpty() }
            else -> p.items
        }
        return Page(items, p.next)
    }

    // ── notifications ────────────────────────────────────────────────────────────────────────

    private suspend fun notificationPage(first: Int, c: String?): Pair<List<Notification>, String?> {
        val conn = gql("""
            query(${'$'}after: String) { viewer { notifications(first: $first, after: ${'$'}after) { edges { node { $notificationFields } } pageInfo { endCursor hasNextPage } } } }
            fragment A on Actor { $actorFields }
        """.trimIndent(), vars = { c?.let { put("after", it) } }).o("viewer")?.o("notifications")
        val info = conn.o("pageInfo")
        val raw = conn?.get("edges").arr().mapNotNull { it.obj()?.o("node") }
        val ids = raw.mapNotNull { it.o("post").str("id") }.distinct()
        val posts = if (ids.isEmpty()) emptyMap() else gql("query(${'$'}ids: [ID!]!) { l: nodes(ids: ${'$'}ids) { ...P } }\n$fragments",
            vars = { putJsonArray("ids") { ids.forEach { add(it) } } })["l"].arr().mapNotNull { it.obj()?.let(::post) }.associateBy { it.id }
        return raw.mapNotNull { notification(it, posts) } to (if (info.bool("hasNextPage")) info.str("endCursor") else null)
    }

    override suspend fun notifications(mentionsOnly: Boolean, c: String?): Page<Notification> {
        val (list, next) = notificationPage(20, c)
        return Page(if (mentionsOnly) list.filter { it.type == "mention" } else list, next)
    }

    /** The newest ones down to [sinceId]; the ids carry no order, so the list stops where it is met. */
    override suspend fun notificationsSince(sinceId: String?): List<Notification> =
        notificationPage(30, null).first.takeWhile { it.id != sinceId }

    override suspend fun conversations(c: String?): Page<Conversation> = Page(emptyList(), null)

    override suspend fun dismiss(id: String) {}
    override suspend fun clearNotifications() { gql("mutation { markNotificationsAsRead }") }
    /** Follow requests are answered on the web; the app has no such list here. */
    override suspend fun answerFollowRequest(accountId: String, accept: Boolean) {}

    // ── posts ────────────────────────────────────────────────────────────────────────────────

    override suspend fun context(id: String): StatusContext {
        val n = gql("""
            query(${'$'}id: ID!) { n: node(id: ${'$'}id) { ... on Post {
              ancestors(first: 10) { edges { node { ...P } } }
              descendants(first: 15) { edges { node { ...P } } }
            } } }
            $fragments
        """.trimIndent(), vars = { put("id", id) }).o("n")
        return StatusContext(n.nodes("ancestors").map(::post).sortedBy { it.created_at }, n.nodes("descendants").map(::post).sortedBy { it.created_at })
    }

    override suspend fun status(id: String): Status =
        gql("query(${'$'}id: ID!) { n: node(id: ${'$'}id) { ...P } }\n$fragments", vars = { put("id", id) }).o("n")?.let(::post)
            ?: throw ApiException(404, "見つかりませんでした")

    /**
     * An article whole. By id, or by address (postByUrl, which also fetches one from another
     * server). Null when it isn't an article, so the caller can open the address in the browser.
     */
    override suspend fun article(id: String?, url: String?): ArticleDoc? {
        val full = "... on Article { name whole: contentVariants { $variantFields } }"
        val n = when {
            id != null -> gql("query(${'$'}id: ID!) { n: node(id: ${'$'}id) { ...P $full } }\n$fragments", vars = { put("id", id) }).o("n")
            url != null -> gql("query(${'$'}u: String!) { n: postByUrl(url: ${'$'}u) { ...P $full } }\n$fragments", vars = { put("u", url) }).o("n")
            else -> null
        } ?: return null
        if (n.str("__typename") != "Article") return null
        val versions = n["whole"].arr().mapNotNull { it.obj() }.map { v ->
            val t = v.o("translation")
            ContentVariant(language = v.str("language"), content = v.str("content").orEmpty(), summary = v.str("summary"), isDefault = v.bool("default"),
                translation = t?.str("kind"), byAuthor = t.bool("byAuthor"), stale = t?.str("freshness") == "SOURCE_CHANGED", title = v.str("name"))
        }.filter { it.content.isNotBlank() }
        val first = versions.firstOrNull { baseLang(it.language) == readerLang } ?: versions.firstOrNull { it.isDefault } ?: versions.firstOrNull()
        return ArticleDoc(post(n), first?.title ?: n.str("name").orEmpty(), first?.content ?: n.str("content").orEmpty(), first?.language,
            if (versions.size > 1) versions else emptyList())
    }

    // ── accounts ─────────────────────────────────────────────────────────────────────────────

    override suspend fun account(id: String): Account =
        gql("query(${'$'}id: ID!) { n: node(id: ${'$'}id) { ... on Actor { $fullActor } } }", vars = { put("id", id) }).o("n")?.let(::actor)
            ?: throw ApiException(404, "見つかりませんでした")

    override suspend fun lookup(acct: String): Account {
        val h = acct.removePrefix("@")
        return gql("query(${'$'}h: String!) { a: actorByHandle(handle: ${'$'}h, allowLocalHandle: true) { $fullActor } }",
            vars = { put("h", if ('@' in h) "@$h" else h) }).o("a")?.let(::actor) ?: throw ApiException(404, "見つかりませんでした")
    }

    override suspend fun relationship(id: String): Relationship? {
        val a = gql("query(${'$'}id: ID!) { n: node(id: ${'$'}id) { ... on Actor { viewerFollowState followsViewer viewerBlocks viewerMutes } } }",
            vars = { put("id", id) }).o("n") ?: return null
        return Relationship(id, following = a.str("viewerFollowState") == "ACCEPTED", followed_by = a.bool("followsViewer"),
            requested = a.str("viewerFollowState") == "PENDING", blocking = a.bool("viewerBlocks"), muting = a.bool("viewerMutes"))
    }

    private suspend fun actorAct(mutation: String, payloadType: String, id: String) {
        val r = gql("mutation(${'$'}id: ID!) { r: $mutation(input: { actorId: ${'$'}id }) { __typename ... on InvalidInputError { inputPath } } }",
            vars = { put("id", id) }).o("r")
        payload(r, payloadType)
    }

    override suspend fun follow(id: String, on: Boolean): Relationship {
        if (on) actorAct("followActor", "FollowActorPayload", id) else actorAct("unfollowActor", "UnfollowActorPayload", id)
        return relationship(id) ?: Relationship(id, following = on)
    }
    override suspend fun mute(id: String, on: Boolean): Relationship {
        if (on) actorAct("muteActor", "MuteActorPayload", id) else actorAct("unmuteActor", "UnmuteActorPayload", id)
        return relationship(id) ?: Relationship(id, muting = on)
    }
    override suspend fun block(id: String, on: Boolean): Relationship {
        if (on) actorAct("blockActor", "BlockActorPayload", id) else actorAct("unblockActor", "UnblockActorPayload", id)
        return relationship(id) ?: Relationship(id, blocking = on)
    }

    private suspend fun myActors(field: String, c: String?): Page<Account> {
        val conn = gql("""
            query(${'$'}after: String) { viewer { actor { l: $field(first: 30, after: ${'$'}after) { edges { node { $actorFields } } pageInfo { endCursor hasNextPage } } } } }
        """.trimIndent(), vars = { c?.let { put("after", it) } }).o("viewer")?.o("actor")
        return Page(conn.nodes("l").map(::actor), conn.end("l"))
    }
    override suspend fun mutes(c: String?) = myActors("mutedActors", c)
    override suspend fun blocks(c: String?) = myActors("blockedActors", c)

    /** One report, about the post when there is one, otherwise about the person. */
    override suspend fun report(accountId: String, statusId: String?, comment: String) {
        val r = gql("""
            mutation(${'$'}id: ID!, ${'$'}reason: String!) { r: reportContent(targetId: ${'$'}id, reason: ${'$'}reason) { __typename ... on InvalidInputError { inputPath } } }
        """.trimIndent(), vars = { put("id", statusId ?: accountId); put("reason", comment.ifBlank { "(通報)" }) }).o("r")
        when (r.str("__typename")) {
            "Flag", "DuplicateReportError" -> {}
            else -> payload(r, "Flag")
        }
    }

    override suspend fun search(q: String): SearchResult {
        val people = runCatching {
            gql("query(${'$'}p: String!) { l: searchActorsByHandle(prefix: ${'$'}p, limit: 10) { $actorFields } }", vars = { put("p", q.removePrefix("@")) })["l"]
                .arr().mapNotNull { it.obj()?.let(::actor) }
        }.getOrDefault(emptyList())
        val posts = runCatching { searchPosts(q, null).items.take(10) }.getOrDefault(emptyList())
        return SearchResult(people, posts, emptyList())
    }

    override suspend fun translate(id: String, lang: String): Translation = throw ApiException(501, "engine_unavailable")

    // ── push, markers, emoji ─────────────────────────────────────────────────────────────────

    override suspend fun pushSubscribe(endpoint: String, p256dh: String, auth: String) {
        val r = gql("""
            mutation(${'$'}e: String!, ${'$'}k: String!, ${'$'}a: String!) {
              r: registerPushNotificationTarget(input: { service: WEB_PUSH, endpoint: ${'$'}e, p256dh: ${'$'}k, auth: ${'$'}a }) { __typename ... on InvalidInputError { inputPath } }
            }
        """.trimIndent(), vars = { put("e", endpoint); put("k", p256dh); put("a", auth) }).o("r")
        payload(r, "RegisterPushNotificationTargetPayload")
    }
    override suspend fun pushUnsubscribe() {}

    override suspend fun markers(): Markers = Markers()
    override suspend fun saveMarker(timeline: String, id: String) {}

    /** No list of the server's emoji is offered; the glyphs are always there. */
    override suspend fun customEmojis(): List<CustomEmoji> = emptyList()

    override suspend fun react(id: String, emoji: String, on: Boolean): Status {
        val custom = emoji.length > 2 && emoji.startsWith(':') && emoji.endsWith(':')
        val emojiId = if (custom) emojiIds[emoji] ?: throw ApiException(400, "この絵文字では、リアクションできません") else null
        val m = if (on) "addReactionToPost" else "removeReactionFromPost"
        val r = gql("""
            mutation(${'$'}id: ID!, ${'$'}e: String, ${'$'}c: ID) { r: $m(input: { postId: ${'$'}id, emoji: ${'$'}e, customEmojiId: ${'$'}c }) { __typename ... on InvalidInputError { inputPath } } }
        """.trimIndent(), vars = { put("id", id); if (emojiId != null) put("c", emojiId) else put("e", emoji) }).o("r")
        payload(r, if (on) "AddReactionToPostPayload" else "RemoveReactionFromPostPayload")
        return status(id)
    }

    // ── a post's buttons ─────────────────────────────────────────────────────────────────────

    override suspend fun favourite(id: String, on: Boolean): Status = react(id, HEART, on)

    private suspend fun postAct(mutation: String, payloadType: String, id: String) {
        val r = gql("mutation(${'$'}id: ID!) { r: $mutation(input: { postId: ${'$'}id }) { __typename ... on InvalidInputError { inputPath } } }",
            vars = { put("id", id) }).o("r")
        payload(r, payloadType)
    }

    override suspend fun reblog(id: String, on: Boolean): Status {
        if (on) postAct("sharePost", "SharePostPayload", id) else postAct("unsharePost", "UnsharePostPayload", id)
        return status(id)
    }

    override suspend fun bookmark(id: String, on: Boolean): Status {
        if (on) postAct("bookmarkPost", "BookmarkPostPayload", id) else postAct("unbookmarkPost", "UnbookmarkPostPayload", id)
        return status(id)
    }

    /** A poll's id here is its post's. */
    override suspend fun vote(pollId: String, choices: List<Int>): Poll {
        val r = gql("""
            mutation(${'$'}id: ID!, ${'$'}c: [Int!]!) { r: voteOnPoll(input: { questionId: ${'$'}id, optionIndices: ${'$'}c }) { __typename ... on InvalidInputError { inputPath } } }
        """.trimIndent(), vars = { put("id", pollId); putJsonArray("c") { choices.forEach { add(it) } } }).o("r")
        payload(r, "VoteOnPollPayload")
        return status(pollId).poll ?: Poll(pollId)
    }

    override suspend fun delete(id: String) {
        val r = gql("mutation(${'$'}id: ID!) { r: deletePost(input: { id: ${'$'}id }) { __typename ... on InvalidInputError { inputPath } } }", vars = { put("id", id) }).o("r")
        payload(r, "DeletePostPayload")
    }

    override suspend fun source(id: String): StatusSource {
        val n = gql("query(${'$'}id: ID!) { n: node(id: ${'$'}id) { ... on Note { rawContent } ... on Post { summary } } }", vars = { put("id", id) }).o("n")
        return StatusSource(n.str("rawContent").orEmpty(), n.str("summary").orEmpty())
    }

    // ── writing ──────────────────────────────────────────────────────────────────────────────

    /** Words for each picture, kept until the post goes (Hackers' Pub takes them with the post). */
    private val alts = mutableMapOf<String, String>()

    private fun language(text: String) =
        guessLang(text).lang?.takeIf { it.length in 2..3 } ?: java.util.Locale.getDefault().language.ifBlank { "ja" }

    override suspend fun post(d: Draft, key: String): Status {
        if (d.pollOptions.size >= 2) throw ApiException(400, "このサーバーでは、アンケートをアプリから出せません")
        // no field for a warning here: it goes first, as its own line
        val text = if (d.cw.isNotBlank()) "${d.cw.trim()}\n\n${d.text}" else d.text
        val r = gql("""
            mutation(${'$'}input: CreateNoteInput!) { r: createNote(input: ${'$'}input) { __typename ... on CreateNotePayload { note { ...P } } ... on InvalidInputError { inputPath } } }
            $fragments
        """.trimIndent(), vars = {
            putJsonObject("input") {
                put("content", text); put("language", language(text)); put("visibility", visibilityTo(d.visibility))
                d.replyTo?.let { put("replyTargetId", it) }
                putJsonArray("media") { d.mediaIds.forEach { m -> addJsonObject { put("mediumId", m); put("alt", alts[m].orEmpty()) } } }
                put("clientMutationId", key)
            }
        }).o("r")
        d.mediaIds.forEach { alts.remove(it) }
        return post(payload(r, "CreateNotePayload").o("note") ?: error("not posted"))
    }

    override suspend fun edit(id: String, d: Draft): Status {
        val r = gql("""
            mutation(${'$'}id: ID!, ${'$'}c: Markdown!, ${'$'}l: Locale!) { r: updateNote(input: { noteId: ${'$'}id, content: ${'$'}c, language: ${'$'}l }) { __typename ... on UpdateNotePayload { note { id } } ... on InvalidInputError { inputPath } } }
        """.trimIndent(), vars = { put("id", id); put("c", d.text); put("l", language(d.text)) }).o("r")
        payload(r, "UpdateNotePayload")
        return status(id)
    }

    override suspend fun describe(mediaId: String, text: String) { alts[mediaId] = text }

    /**
     * A picture: the server hands out a place to put it (and the headers to send), the bytes go
     * there, and finishing gives the medium whose uuid goes with the post.
     */
    override suspend fun upload(name: String, mime: String, bytes: ByteArray, description: String): Media {
        val start = payload(gql("""
            mutation(${'$'}len: Int!, ${'$'}type: MediaType!) { r: startMediumUpload(input: { contentLength: ${'$'}len, contentType: ${'$'}type }) {
              __typename ... on StartMediumUploadPayload { uploadId uploadUrl method headers { name value } } ... on InvalidInputError { inputPath } } }
        """.trimIndent(), vars = { put("len", bytes.size); put("type", mime) }).o("r"), "StartMediumUploadPayload")
        val url = start.str("uploadUrl") ?: error("no upload url")
        // only to this server, or a place it names over https
        if (!url.startsWith("https://") && !url.startsWith(base)) throw ApiException(400, "アップロード先が安全ではありません")
        withContext(Dispatchers.IO) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = start.str("method") ?: "PUT"
                c.connectTimeout = 15_000; c.readTimeout = 120_000; c.doOutput = true
                start["headers"].arr().mapNotNull { it.obj() }.forEach { h -> c.setRequestProperty(h.str("name"), h.str("value")) }
                if (url.startsWith(base)) bearer?.let { c.setRequestProperty("Authorization", "Bearer $it") }
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
                if (c.responseCode !in 200..299) throw ApiException(c.responseCode, "アップロードできませんでした")
            } finally { c.disconnect() }
        }
        val done = payload(gql("""
            mutation(${'$'}id: UUID!) { r: finishMediumUpload(input: { uploadId: ${'$'}id }) { __typename ... on FinishMediumUploadPayload { medium { uuid type url } } ... on InvalidInputError { inputPath } } }
        """.trimIndent(), vars = { put("id", start.str("uploadId").orEmpty()) }).o("r"), "FinishMediumUploadPayload").o("medium")
        val uuid = done.str("uuid") ?: error("no medium")
        if (description.isNotBlank()) alts[uuid] = description
        val t = done.str("type").orEmpty()
        return Media(uuid, if (t.startsWith("video/")) "video" else "image", done.str("url").orEmpty(), done.str("url"), description.ifBlank { null })
    }

    companion object {
        const val HEART = "❤️"
    }
}
