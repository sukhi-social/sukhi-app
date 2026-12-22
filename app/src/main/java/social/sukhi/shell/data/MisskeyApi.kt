package social.sukhi.shell.data

import kotlinx.serialization.json.*

/*
 * Misskey and its forks (Sharkey, CherryPick, Firefish …) speak their own API: every call is a
 * POST of JSON to /api/<endpoint>, the token goes in as "i", and posts are "notes". This class
 * answers the same questions as [Api] by asking Misskey, and hands back Mastodon-shaped objects,
 * so the rest of the app needs no second set of screens.
 *
 * Where Misskey has no such thing, the answer is plain about it: no conversations, no markers,
 * no editing (Limits.editing), no single notification to dismiss. A note keeps its MFM source in
 * Status.mfm, so it is drawn with all its marks (ui/MfmView.kt).
 *
 * The star (お気に入り) is a ❤ reaction, as most Misskey clients do; bookmarks are Misskey's
 * favourites ("お気に入り" there), which are private, as bookmarks are.
 */
class MisskeyApi(store: Store, token: String?, origin: String?) : Api(store, token, origin) {

    // ── speaking Misskey ─────────────────────────────────────────────────────────────────────

    private suspend fun call(endpoint: String, auth: Boolean = true, body: JsonObjectBuilder.() -> Unit = {}): JsonElement {
        val b = buildJsonObject { if (auth) bearer?.let { put("i", it) }; body() }
        val text = raw("POST", "/api/$endpoint", auth = auth, jsonBody = b.toString()).body
        return if (text.isBlank()) JsonNull else json.parseToJsonElement(text)
    }

    private fun JsonElement?.obj() = this as? JsonObject
    private fun JsonElement?.arr() = (this as? JsonArray).orEmpty()
    private fun JsonObject?.str(k: String) = (this?.get(k) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject?.int(k: String) = (this?.get(k) as? JsonPrimitive)?.intOrNull ?: 0
    private fun JsonObject?.bool(k: String) = (this?.get(k) as? JsonPrimitive)?.booleanOrNull == true
    private fun JsonObject?.o(k: String) = this?.get(k) as? JsonObject

    /** A page of notes, with the last id as the cursor (Misskey's untilId). */
    private suspend fun notes(endpoint: String, c: String?, extra: JsonObjectBuilder.() -> Unit = {}): Page<Status> {
        val list = call(endpoint) { put("limit", 20); c?.let { put("untilId", it) }; extra() }.arr().mapNotNull { it.obj()?.let(::note) }
        return Page(list, list.lastOrNull()?.id)
    }

    // ── what Misskey sends, made Mastodon-shaped ─────────────────────────────────────────────

    private fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("\n", "<br>")

    /** Misskey's plain text as the little HTML the rest of the app reads (links stay words; the MFM is drawn from source). */
    private fun html(t: String?) = t?.let { "<p>${esc(it)}</p>" }.orEmpty()

    private val codeRe = Regex(":([A-Za-z0-9_+-]+):")

    /**
     * The custom emoji a text uses. A remote note or user brings its own ({name: url}); one of this
     * server's is served at /emoji/<name>.webp.
     */
    private fun emojis(text: String, given: JsonObject?, local: Boolean): List<Emoji> =
        codeRe.findAll(text).map { it.groupValues[1] }.distinct().mapNotNull { code ->
            val u = given.str(code) ?: if (local) "$base/emoji/$code.webp" else null
            u?.let { Emoji(code, it) }
        }.toList()

    private fun user(o: JsonObject): Account {
        val host = o.str("host")
        val username = o.str("username").orEmpty()
        val name = o.str("name").orEmpty()
        val description = o.str("description").orEmpty()
        val fields = o["fields"].arr().mapNotNull { it.obj() }.map { Field(it.str("name").orEmpty(), esc(it.str("value").orEmpty())) }
        return Account(
            id = o.str("id").orEmpty(), username = username, acct = if (host == null) username else "$username@$host",
            display_name = name, avatar = o.str("avatarUrl").orEmpty(),
            url = o.str("url") ?: "$base/@$username" + (host?.let { "@$it" } ?: ""),
            note = html(description), emojis = emojis(name + " " + description, o.o("emojis"), host == null),
            header = o.str("bannerUrl").orEmpty(), locked = o.bool("isLocked"), bot = o.bool("isBot"),
            followers_count = o.int("followersCount"), following_count = o.int("followingCount"), statuses_count = o.int("notesCount"),
            fields = fields,
        )
    }

    private fun visibilityOf(v: String?) = when (v) { "home" -> "unlisted"; "followers" -> "private"; "specified" -> "direct"; else -> "public" }
    private fun visibilityTo(v: String) = when (v) { "unlisted" -> "home"; "private" -> "followers"; "direct" -> "specified"; else -> "public" }

    private fun media(f: JsonObject): Media {
        val mime = f.str("type").orEmpty()
        val type = when { mime.startsWith("video/") -> "video"; mime.startsWith("audio/") -> "audio"; mime == "image/gif" -> "image"; else -> "image" }
        return Media(f.str("id").orEmpty(), type, f.str("url").orEmpty(), f.str("thumbnailUrl"), f.str("comment"))
    }

    /** A reaction key as Misskey writes it (":name@.:" here, ":name@host:" elsewhere, or a glyph) and its image. */
    private fun reactions(o: JsonObject): List<Reaction> {
        val mine = o.str("myReaction")
        val images = o.o("reactionEmojis")
        return o.o("reactions")?.entries.orEmpty().map { (key, v) ->
            val count = (v as? JsonPrimitive)?.intOrNull ?: 0
            if (key.length > 2 && key.startsWith(':') && key.endsWith(':')) {
                val inner = key.trim(':')
                val name = inner.substringBefore('@'); val host = inner.substringAfter('@', ".")
                val local = host == "." || host.isEmpty()
                val url = if (local) "$base/emoji/$name.webp" else images.str("$name@$host")
                Reaction(if (local) ":$name:" else ":$name@$host:", count, key == mine, url)
            } else Reaction(key, count, key == mine)
        }.sortedByDescending { it.count }
    }

    private fun note(o: JsonObject): Status {
        val u = user(o.o("user") ?: JsonObject(emptyMap()))
        val text = o.str("text")
        val cw = o.str("cw")
        val renote = o.o("renote")
        // a renote with nothing of its own is a boost; one with words is a post that quotes
        if (renote != null && text == null && o["fileIds"].arr().isEmpty() && o.o("poll") == null) {
            return Status(id = o.str("id").orEmpty(), created_at = o.str("createdAt").orEmpty(), account = u, reblog = note(renote),
                visibility = visibilityOf(o.str("visibility")))
        }
        val files = o["files"].arr().mapNotNull { it.obj() }
        val poll = o.o("poll")?.let { p ->
            val choices = p["choices"].arr().mapNotNull { it.obj() }
            val expires = p.str("expiresAt")
            Poll(
                id = o.str("id").orEmpty(), expires_at = expires,
                expired = expires != null && runCatching { java.time.Instant.parse(expires).isBefore(java.time.Instant.now()) }.getOrDefault(false),
                multiple = p.bool("multiple"), votes_count = choices.sumOf { it.int("votes") },
                voted = choices.any { it.bool("isVoted") }, own_votes = choices.withIndex().filter { it.value.bool("isVoted") }.map { it.index },
                options = choices.map { PollOption(it.str("text").orEmpty(), it.int("votes")) },
            )
        }
        val host = o.o("user").str("host")
        val reactionList = reactions(o)
        val quoted = renote?.let { "\n\nRN: " + (it.str("url") ?: it.str("uri") ?: "$base/notes/${it.str("id")}") }.orEmpty()
        val body = text.orEmpty() + quoted
        return Status(
            id = o.str("id").orEmpty(), created_at = o.str("createdAt").orEmpty(),
            content = html(body), spoiler_text = cw.orEmpty(), sensitive = files.any { it.bool("isSensitive") },
            visibility = visibilityOf(o.str("visibility")), account = u,
            media_attachments = files.map(::media),
            url = o.str("url") ?: o.str("uri") ?: "$base/notes/${o.str("id")}",
            in_reply_to_id = o.str("replyId"),
            replies_count = o.int("repliesCount"), reblogs_count = o.int("renoteCount"),
            // the reactions show their own counts; the star counts nothing of its own here
            favourites_count = 0,
            favourited = o.str("myReaction") != null,
            emojis = emojis(body + " " + cw.orEmpty(), o.o("emojis"), host == null),
            tags = o["tags"].arr().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.map { Tag(it, "$base/tags/$it") },
            poll = poll, reactions = reactionList,
            mfm = body.takeIf { it.isNotBlank() },
        )
    }

    private fun notification(o: JsonObject): Notification? {
        val noteObj = o.o("note")
        val n = noteObj?.let(::note)
        val from = o.o("user")?.let(::user) ?: n?.account ?: return null
        val type = when (o.str("type")) {
            "follow" -> "follow"
            "mention", "reply", "quote" -> "mention"
            "renote" -> "reblog"
            "reaction" -> "reaction"
            "pollEnded" -> "poll"
            "receiveFollowRequest" -> "follow_request"
            "followRequestAccepted" -> "follow_request_accepted"
            else -> return null // app notices, achievements and the like have no place here
        }
        // a renote's notification points at the renote; what was renoted is yours
        val status = if (type == "reblog") n?.reblog ?: n else n
        return Notification(o.str("id").orEmpty(), type, o.str("createdAt").orEmpty(), from, status, reaction = o.str("reaction"))
    }

    // ── signing in (MiAuth) ──────────────────────────────────────────────────────────────────

    /** The page where someone allows this app: MiAuth, with the session id the app made. */
    fun miAuthUrl(session: String): String {
        val perms = listOf(
            "read:account", "write:account", "read:blocks", "write:blocks", "read:drive", "write:drive",
            "read:favorites", "write:favorites", "read:following", "write:following", "read:mutes", "write:mutes",
            "write:notes", "read:notifications", "write:notifications", "read:reactions", "write:reactions", "write:votes",
            "write:report-abuse",
        ).joinToString(",")
        return "$base/miauth/$session?name=sukhi&callback=${java.net.URLEncoder.encode(REDIRECT, "UTF-8")}&permission=$perms"
    }

    /** After the browser comes back: the token for that session, which becomes the one in use. */
    suspend fun finishMiAuth(session: String) {
        val r = call("miauth/$session/check", auth = false).obj()
        val t = r.str("token") ?: throw ApiException(401, "許可されませんでした")
        store.token = t; store.origin = base; store.kind = MISSKEY
    }

    override suspend fun serverInfo(): ServerInfo {
        val m = call("meta", auth = false) { put("detail", false) }.obj() ?: error("not misskey")
        // Misskey's own marker: a meta with these keys is no Mastodon
        if (m["maxNoteTextLength"] == null && m["disableRegistration"] == null) error("not misskey")
        return ServerInfo(base, hostOf(base), m.str("name").orEmpty(), m.str("description").orEmpty(),
            m.str("iconUrl") ?: m.str("bannerUrl"), sukhi = false, activeMonth = null, registrations = !m.bool("disableRegistration"), kind = MISSKEY)
    }

    override suspend fun limits(): Limits = runCatching {
        val m = call("meta", auth = false) { put("detail", false) }.obj()
        Limits(
            chars = m.int("maxNoteTextLength").takeIf { it > 0 } ?: 3000, media = 16,
            translation = m.bool("translatorAvailable"), vapid = m.str("swPublickey"), sukhi = false, reactions = true, editing = false,
        )
    }.getOrDefault(Limits(chars = 3000, media = 16, sukhi = false, reactions = true, editing = false))

    // ── you ──────────────────────────────────────────────────────────────────────────────────

    private var myId: String? = null
    override suspend fun me(): Account = user(call("i").obj() ?: error("no account")).also { myId = it.id }
    private suspend fun meId() = myId ?: me().id

    /** Misskey keeps no such setting; the filters still work, each time they are picked. */
    override suspend fun saveHomeFilter(on: Set<TimelineFilter>): Account = me()

    // ── timelines ────────────────────────────────────────────────────────────────────────────

    private fun JsonObjectBuilder.filters(on: Set<TimelineFilter>, boosts: Boolean) {
        if (TimelineFilter.OnlyMedia in on) put("withFiles", true)
        if (boosts && TimelineFilter.HideBoosts in on) put("withRenotes", false)
    }

    override suspend fun home(c: String?, on: Set<TimelineFilter>) = hideSensitive(notes("notes/timeline", c) { filters(on, true) }, on)
    override suspend fun publicTimeline(local: Boolean, c: String?, on: Set<TimelineFilter>) =
        hideSensitive(notes(if (local) "notes/local-timeline" else "notes/global-timeline", c) { filters(on, false) }, on)

    private fun hideSensitive(p: Page<Status>, on: Set<TimelineFilter>) =
        if (TimelineFilter.HideSensitive !in on) p
        else Page(p.items.filterNot { s -> (s.reblog ?: s).let { it.sensitive || it.spoiler_text.isNotBlank() } }, p.next)

    override suspend fun tagTimeline(tag: String, c: String?) = notes("notes/search-by-tag", c) { put("tag", tag) }

    /** Misskey's favourites, which are private: the app's bookmarks. */
    override suspend fun bookmarks(c: String?): Page<Status> {
        val list = call("i/favorites") { put("limit", 20); c?.let { put("untilId", it) } }.arr().mapNotNull { it.obj() }
        return Page(list.mapNotNull { f -> f.o("note")?.let(::note)?.copy(bookmarked = true) }, list.lastOrNull()?.str("id"))
    }

    /** The posts you reacted to: the app's お気に入り. */
    override suspend fun favourites(c: String?): Page<Status> {
        val id = meId()
        val list = call("users/reactions") { put("userId", id); put("limit", 20); c?.let { put("untilId", it) } }.arr().mapNotNull { it.obj() }
        return Page(list.mapNotNull { r -> r.o("note")?.let(::note) }, list.lastOrNull()?.str("id"))
    }

    override suspend fun accountStatuses(id: String, kind: String, c: String?) = notes("users/notes", c) {
        put("userId", id)
        when (kind) { "posts" -> put("withReplies", false); "media" -> put("withFiles", true); else -> put("withReplies", true) }
    }

    override suspend fun notifications(mentionsOnly: Boolean, c: String?): Page<Notification> {
        val raw = call("i/notifications") {
            put("limit", 20); c?.let { put("untilId", it) }
            if (mentionsOnly) putJsonArray("includeTypes") { add("mention"); add("reply"); add("quote") }
        }.arr().mapNotNull { it.obj() }
        return Page(raw.mapNotNull(::notification), raw.lastOrNull()?.str("id"))
    }

    override suspend fun notificationsSince(sinceId: String?): List<Notification> =
        call("i/notifications") { put("limit", 30); sinceId?.let { put("sinceId", it) } }.arr().mapNotNull { it.obj()?.let(::notification) }

    /** Misskey has no rooms of two; its direct notes arrive as mentions. */
    override suspend fun conversations(c: String?): Page<Conversation> = Page(emptyList(), null)

    override suspend fun context(id: String): StatusContext {
        val up = runCatching { call("notes/conversation") { put("noteId", id); put("limit", 30) }.arr().mapNotNull { it.obj()?.let(::note) } }.getOrDefault(emptyList())
        val down = runCatching { call("notes/children") { put("noteId", id); put("limit", 30) }.arr().mapNotNull { it.obj()?.let(::note) } }.getOrDefault(emptyList())
        // the conversation comes nearest first; a thread reads from its start
        return StatusContext(up.reversed(), down.sortedBy { it.created_at })
    }

    override suspend fun status(id: String): Status {
        val s = note(call("notes/show") { put("noteId", id) }.obj() ?: error("not found"))
        val state = runCatching { call("notes/state") { put("noteId", id) }.obj() }.getOrNull()
        return s.copy(bookmarked = state.bool("isFavorited"))
    }

    // ── notifications ────────────────────────────────────────────────────────────────────────

    /** Misskey can't put away one notification; it stays, and the list moves on. */
    override suspend fun dismiss(id: String) {}
    override suspend fun clearNotifications() { call("notifications/flush") }
    override suspend fun answerFollowRequest(accountId: String, accept: Boolean) {
        call(if (accept) "following/requests/accept" else "following/requests/reject") { put("userId", accountId) }
    }

    // ── accounts ─────────────────────────────────────────────────────────────────────────────

    override suspend fun account(id: String): Account = user(call("users/show") { put("userId", id) }.obj() ?: error("not found"))
    override suspend fun lookup(acct: String): Account {
        val a = acct.removePrefix("@")
        return user(call("users/show") { put("username", a.substringBefore('@')); if ('@' in a) put("host", a.substringAfter('@')) }.obj() ?: error("not found"))
    }

    override suspend fun relationship(id: String): Relationship? {
        val r = call("users/relation") { put("userId", id) }.let { (it as? JsonArray)?.firstOrNull() ?: it }.obj() ?: return null
        return Relationship(id, following = r.bool("isFollowing"), followed_by = r.bool("isFollowed"),
            requested = r.bool("hasPendingFollowRequestFromYou"), blocking = r.bool("isBlocking"), muting = r.bool("isMuted"))
    }

    override suspend fun follow(id: String, on: Boolean): Relationship {
        call(if (on) "following/create" else "following/delete") { put("userId", id) }
        return relationship(id) ?: Relationship(id)
    }
    override suspend fun mute(id: String, on: Boolean): Relationship {
        call(if (on) "mute/create" else "mute/delete") { put("userId", id) }
        return relationship(id) ?: Relationship(id, muting = on)
    }
    override suspend fun block(id: String, on: Boolean): Relationship {
        call(if (on) "blocking/create" else "blocking/delete") { put("userId", id) }
        return relationship(id) ?: Relationship(id, blocking = on)
    }
    override suspend fun mutes(c: String?): Page<Account> {
        val list = call("mute/list") { put("limit", 30); c?.let { put("untilId", it) } }.arr().mapNotNull { it.obj() }
        return Page(list.mapNotNull { it.o("mutee")?.let(::user) }, list.lastOrNull()?.str("id"))
    }
    override suspend fun blocks(c: String?): Page<Account> {
        val list = call("blocking/list") { put("limit", 30); c?.let { put("untilId", it) } }.arr().mapNotNull { it.obj() }
        return Page(list.mapNotNull { it.o("blockee")?.let(::user) }, list.lastOrNull()?.str("id"))
    }

    /** Misskey wants words with a report; the post's address goes with them. */
    override suspend fun report(accountId: String, statusId: String?, comment: String) {
        val note = statusId?.let { "\n$base/notes/$it" }.orEmpty()
        call("users/report-abuse") { put("userId", accountId); put("comment", (comment.ifBlank { "(通報)" } + note).trim()) }
    }

    override suspend fun search(q: String): SearchResult {
        val people = runCatching { call("users/search") { put("query", q); put("limit", 10) }.arr().mapNotNull { it.obj()?.let(::user) } }.getOrDefault(emptyList())
        val posts = runCatching { call("notes/search") { put("query", q); put("limit", 10) }.arr().mapNotNull { it.obj()?.let(::note) } }.getOrDefault(emptyList())
        val tags = runCatching { call("hashtags/search") { put("query", q.removePrefix("#")); put("limit", 10) }.arr().mapNotNull { (it as? JsonPrimitive)?.contentOrNull } }
            .getOrDefault(emptyList()).map { Tag(it, "$base/tags/$it") }
        return SearchResult(people, posts, tags)
    }

    override suspend fun translate(id: String, lang: String): Translation {
        val r = call("notes/translate") { put("noteId", id); put("targetLang", lang) }.obj() ?: throw ApiException(503, "engine_unavailable")
        return Translation(html(r.str("text")), "", r.str("sourceLang"), "Misskey")
    }

    // ── push, markers, emoji ─────────────────────────────────────────────────────────────────

    override suspend fun pushSubscribe(endpoint: String, p256dh: String, auth: String) {
        call("sw/register") { put("endpoint", endpoint); put("auth", auth); put("publickey", p256dh); put("sendReadMessage", false) }
    }
    override suspend fun pushUnsubscribe() {}

    /** Misskey keeps no reading place; each device keeps its own. */
    override suspend fun markers(): Markers = Markers()
    override suspend fun saveMarker(timeline: String, id: String) {}

    override suspend fun customEmojis(): List<CustomEmoji> =
        call("emojis", auth = false).obj()?.get("emojis").arr().mapNotNull { it.obj() }.map {
            CustomEmoji(it.str("name").orEmpty(), it.str("url").orEmpty(), null, true, it.str("category"),
                it["aliases"].arr().mapNotNull { a -> (a as? JsonPrimitive)?.contentOrNull })
        }

    /**
     * A reaction. Misskey takes one per person: a new one replaces the one before. Only this
     * server's emoji can be given (":name:"); another server's (":name@host:") is refused.
     */
    override suspend fun react(id: String, emoji: String, on: Boolean): Status {
        if (!on) { call("notes/reactions/delete") { put("noteId", id) }; return status(id) }
        if (emoji.startsWith(':') && '@' in emoji) throw ApiException(400, "ほかのサーバーの絵文字では、リアクションできません")
        try { call("notes/reactions/create") { put("noteId", id); put("reaction", emoji) } }
        catch (e: ApiException) {
            if (e.message != "ALREADY_REACTED") throw e
            call("notes/reactions/delete") { put("noteId", id) }
            call("notes/reactions/create") { put("noteId", id); put("reaction", emoji) }
        }
        return status(id)
    }

    // ── a post's buttons ─────────────────────────────────────────────────────────────────────

    override suspend fun favourite(id: String, on: Boolean): Status = react(id, "❤", on)

    override suspend fun reblog(id: String, on: Boolean): Status {
        if (on) call("notes/create") { put("renoteId", id) } else call("notes/unrenote") { put("noteId", id) }
        val s = status(id)
        // Misskey doesn't say whether you renoted; you just did (or took it back)
        return s.copy(reblogged = on)
    }

    override suspend fun bookmark(id: String, on: Boolean): Status {
        runCatching { call(if (on) "notes/favorites/create" else "notes/favorites/delete") { put("noteId", id) } }
            .onFailure { e -> if ((e as? ApiException)?.message !in setOf("ALREADY_FAVORITED", "NOT_FAVORITED")) throw e }
        return status(id).copy(bookmarked = on)
    }

    /** A poll's id here is its note's. */
    override suspend fun vote(pollId: String, choices: List<Int>): Poll {
        choices.forEach { c -> call("notes/polls/vote") { put("noteId", pollId); put("choice", c) } }
        return status(pollId).poll ?: Poll(pollId)
    }

    override suspend fun delete(id: String) { call("notes/delete") { put("noteId", id) } }

    override suspend fun source(id: String): StatusSource {
        val o = call("notes/show") { put("noteId", id) }.obj()
        return StatusSource(o.str("text").orEmpty(), o.str("cw").orEmpty())
    }

    override suspend fun post(d: Draft, key: String): Status {
        // Misskey marks each file sensitive, not the post
        if (d.sensitive) d.mediaIds.forEach { f -> runCatching { call("drive/files/update") { put("fileId", f); put("isSensitive", true) } } }
        val r = call("notes/create") {
            if (d.text.isNotBlank()) put("text", d.text)
            if (d.cw.isNotBlank()) put("cw", d.cw)
            put("visibility", visibilityTo(d.visibility))
            d.replyTo?.let { put("replyId", it) }
            if (d.mediaIds.isNotEmpty()) putJsonArray("fileIds") { d.mediaIds.forEach { add(it) } }
            if (d.pollOptions.size >= 2) putJsonObject("poll") {
                putJsonArray("choices") { d.pollOptions.forEach { add(it) } }
                put("multiple", d.pollMultiple); put("expiredAfter", d.pollExpiresIn * 1000L)
            }
        }.obj()
        return note(r.o("createdNote") ?: error("not posted"))
    }

    override suspend fun edit(id: String, d: Draft): Status = throw ApiException(400, "このサーバーでは、投稿を編集できません")

    override suspend fun describe(mediaId: String, text: String) { call("drive/files/update") { put("fileId", mediaId); put("comment", text) } }

    override suspend fun upload(name: String, mime: String, bytes: ByteArray, description: String): Media {
        val form = buildList { bearer?.let { add("i" to it) }; if (description.isNotBlank()) add("comment" to description) }
        val r = raw("POST", "/api/drive/files/create", form, file = FilePart(name, mime, bytes), auth = false).body
        return media(json.parseToJsonElement(r).jsonObject)
    }
}
