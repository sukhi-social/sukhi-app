package social.sukhi.shell

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import social.sukhi.shell.data.*
import social.sukhi.shell.notify.Poller
import social.sukhi.shell.notify.Push
import social.sukhi.shell.ui.htmlToText

/** One scrolling list: loads a page, appends the next on demand, keeps the error. */
class Feed<T>(private val scope: CoroutineScope, private val idOf: (T) -> String, private val fetch: suspend (String?) -> Page<T>) {
    val items = mutableStateListOf<T>()
    fun keyOf(t: T): String = idOf(t)
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var ended by mutableStateOf(false); private set
    var loaded by mutableStateOf(false); private set
    private var cursor: String? = null
    var onRefreshed: (() -> Unit)? = null
    /** Called with each batch of new items as soon as it arrives (used to warm image caches). */
    var onFresh: ((List<T>) -> Unit)? = null

    fun refresh() = run(reset = true)
    fun more() { if (!ended && !loading && items.isNotEmpty()) run(reset = false) }
    fun ensure() { if (!loaded && !loading) refresh() }
    /** Empty the list, and drop a page still on its way (it was for the account we left). */
    fun clear() { gen++; items.clear(); loaded = false; ended = false; cursor = null; loading = false; error = null }
    private var gen = 0

    private fun run(reset: Boolean) {
        if (loading) return
        loading = true; error = null
        val g = ++gen
        scope.launch {
            try {
                val page = fetch(if (reset) null else cursor)
                if (g != gen) return@launch
                if (reset) { items.clear(); ended = false }
                // A server that ignores max_id sends the same page again: only take what is new,
                // and stop when nothing is.
                val seen = items.mapTo(HashSet(), idOf)
                val fresh = page.items.filter { seen.add(idOf(it)) }
                if (fresh.isEmpty() || page.next == null) ended = true
                cursor = page.next
                items.addAll(fresh)
                onFresh?.invoke(fresh)
                loaded = true
                if (reset) onRefreshed?.invoke()
            } catch (e: Exception) {
                if (g == gen) error = e.message ?: e.javaClass.simpleName
            } finally { if (g == gen) loading = false }
        }
    }

    fun replace(match: (T) -> Boolean, with: (T) -> T) {
        val i = items.indexOfFirst(match)
        if (i >= 0) items[i] = with(items[i])
    }
    fun remove(match: (T) -> Boolean) { items.removeAll(match) }
}

sealed interface Screen {
    data class Thread(val status: Status) : Screen
    data class Profile(val account: Account) : Screen
    data class Tag(val name: String) : Screen
    data object Search : Screen
    data object Bookmarks : Screen
    data object Favourites : Screen
    data object Settings : Screen
    data object Muted : Screen
    data class Viewer(val media: List<Media>, val index: Int) : Screen
    /** An article to read in the app, by its post's id or by its address. */
    data class Article(val id: String?, val url: String?) : Screen
}

/** [sharedText] and [sharedMedia]: what another app handed us through its share button. */
class Compose(val reply: Status? = null, val edit: Status? = null, val sharedText: String? = null, val sharedMedia: List<android.net.Uri> = emptyList())

class AppViewModel(private val app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    /** The API of the account in use: Mastodon's, or Misskey's for a Misskey account. */
    var api: Api = Api.of(store); private set

    var loggedIn by mutableStateOf(api.loggedIn); private set
    var me by mutableStateOf<Account?>(null); private set
    var loginError by mutableStateOf<String?>(null)
    var limits by mutableStateOf(Limits()); private set
    /** The server of the account in use, as "https://example.social". */
    var server by mutableStateOf(store.origin); private set
    /** The sign-in screen is open over the app, to add an account (on this server or another). */
    var addingAccount by mutableStateOf(false)
    /** Servers signed in to on this device before, to offer on the sign-in screen. */
    val knownServers: List<String> get() = (store.knownServers + store.accounts.map { it.origin } + ORIGIN).distinct()
    /** Ask [origin] about itself, for the sign-in screen. Null if it doesn't answer as a server. */
    suspend fun lookServer(origin: String): ServerInfo? = detectServer(store, origin)
    var toast by mutableStateOf<String?>(null)
    /** Every account signed in on this device; [me] is the one in use. */
    var accounts by mutableStateOf(store.accounts); private set

    fun <T> feed(idOf: (T) -> String, fetch: suspend (String?) -> Page<T>) =
        Feed(viewModelScope, idOf, fetch).also { f -> f.onFresh = { batch -> prefetch(batch) } }

    // Prefetch: fetch the small images a batch of items will need before they scroll into view.
    private val warmed = HashSet<String>()
    private val prefetchGate = kotlinx.coroutines.sync.Semaphore(4)

    private fun prefetch(batch: List<Any?>) {
        val emoji = LinkedHashSet<String>(); val images = LinkedHashSet<String>()
        fun acct(a: Account?) { a ?: return; images += a.avatar; a.emojis.forEach { emoji += it.url } }
        fun status(s: Status?) {
            s ?: return
            acct(s.account); s.emojis.forEach { emoji += it.url }; s.poll?.emojis?.forEach { emoji += it.url }
            s.media_attachments.take(4).forEach { m -> if (m.type != "audio") (m.preview_url ?: m.url).takeIf { it.isNotBlank() }?.let { images += it } }
            s.card?.image?.let { images += it }
            s.reactions.forEach { r -> r.image?.let { emoji += it } }
            status(s.reblog)
        }
        batch.forEach { x ->
            when (x) {
                is Status -> status(x)
                is Notification -> { acct(x.account); status(x.status) }
                is Conversation -> { x.accounts.forEach(::acct); status(x.last_status) }
            }
        }
        val ctx = app
        // Keep only URLs not warmed before.
        synchronized(warmed) { emoji.retainAll { warmed.add(it) }; images.retainAll { warmed.add(it) } }
        emoji.forEach { u -> viewModelScope.launch { prefetchGate.acquire(); try { social.sukhi.shell.ui.EmojiCache.load(ctx, u) } finally { prefetchGate.release() } } }
        images.forEach { u -> if (u.isNotBlank()) ctx.imageLoader.enqueue(coil.request.ImageRequest.Builder(ctx).data(u).build()) }
    }

    // Filters per timeline (0 home, 1 local, 2 everyone). Home starts from your saved default.
    val filters = mutableStateListOf(emptySet<TimelineFilter>(), emptySet(), emptySet())
    private var homeFilterTouched = false

    val home = feed<Status>({ it.id }) { api.home(it, filters[0]) }
    val local = feed<Status>({ it.id }) { api.publicTimeline(true, it, filters[1]) }
    val federated = feed<Status>({ it.id }) { api.publicTimeline(false, it, filters[2]) }
    private fun timeline(i: Int) = when (i) { 0 -> home; 1 -> local; else -> federated }

    /** Your saved starting filter for home. */
    val homeDefault: Set<TimelineFilter> get() = TimelineFilter.parse(me?.source?.home_filter)

    fun setFilters(i: Int, on: Set<TimelineFilter>) {
        val v = if (i == 0) on else on - TimelineFilter.HideBoosts // only home mixes in boosts
        if (filters[i] == v) return
        if (i == 0) homeFilterTouched = true
        filters[i] = v
        timeline(i).clear(); timeline(i).refresh()
    }

    /** Make [on] (or nothing, when null) what home starts with. */
    fun saveHomeDefault(on: Set<TimelineFilter>?) = viewModelScope.launch {
        runCatching { api.saveHomeFilter(on.orEmpty()) }
            .onSuccess { a -> me = a; toast = if (on.isNullOrEmpty()) "ホームのデフォルトを、外しました。" else "ホームのデフォルトを、この絞りこみにしました。" }
            .onFailure { toast = "保存できませんでした" }
    }
    var mentionsOnly by mutableStateOf(false)
    val notifications = feed<Notification>({ it.id }) { api.notifications(mentionsOnly, it) }
    val rooms = feed<Conversation>({ it.id }) { api.conversations(it) }

    /** Newest notification the person has seen; anything above it is unread. */
    var seenNotif by mutableStateOf(store.seenNotif); private set
    val unread: Int get() = notifications.items.count { idNewer(it.id, seenNotif) }

    val stack = mutableStateListOf<Screen>()
    var composing by mutableStateOf<Compose?>(null)

    /** Fresh copies of statuses we changed (fav, vote, edit), shown until a list is reloaded. */
    private val patches = mutableStateMapOf<String, Status>()
    fun patched(s: Status): Status = patches[s.id] ?: s
    private val deleted = mutableStateMapOf<String, Boolean>()
    fun isDeleted(s: Status) = deleted[s.id] == true

    var notifyEnabled by mutableStateOf(store.notifyEnabled); private set
    var deliveryOff by mutableStateOf(store.deliveryOff); private set

    // "すぐに届ける": UnifiedPush (see notify/Push.kt). Only replies and follow requests come this way.
    var pushOn by mutableStateOf(store.pushOn); private set
    private fun pushRefresh() { if (pushOn) limits.vapid?.let { Push.refresh(app, it, store.accounts) } }
    fun choosePush(activity: android.app.Activity, on: Boolean) {
        if (!on) { Push.stop(app); pushOn = false; store.pushOn = false; return }
        val key = limits.vapid ?: run { toast = "この場所では、まだすぐには届けられません"; return }
        if (Push.distributors(app).isEmpty()) { toast = "ntfy などの配信アプリを入れると使えます"; return }
        Push.start(activity, key, store.accounts) { ok ->
            pushOn = ok; store.pushOn = ok
            if (!ok) toast = "配信アプリを選べませんでした"
        }
    }

    /** A push was tapped: show that account's notifications. */
    var wantNotifications by mutableStateOf(false)
    /** Words to search for when the search screen opens (an MFM search box was tapped). */
    var searchFor by mutableStateOf<String?>(null)
    fun openFromPush(accountId: String) {
        if (accountId != store.activeId) store.accounts.firstOrNull { it.key == accountId }?.let(::switchTo)
        wantNotifications = true
    }
    fun chooseDeliveryOff(off: Boolean) { deliveryOff = off; store.deliveryOff = off; if (off) hideTrip() }

    /**
     * The trip of the post you just sent, shown in a small card (not inside the post), as the web
     * does: the stages step one at a time about 0.3 s apart so a fast delivery is still readable,
     * the percent jumps to the real value and reads 100% before "done", and the card stays 10 s
     * after "done". We look at the post every 1.5 s until it is done or late, for 2 minutes at most.
     */
    data class Trip(val statusId: String, val stage: Int, val percent: Int?, val delayed: Boolean, val done: Boolean)
    var trip by mutableStateOf<Trip?>(null); private set
    private var tripJob: kotlinx.coroutines.Job? = null
    fun hideTrip() { tripJob?.cancel(); trip = null }

    private fun follow(s: Status) {
        if (deliveryOff || s.delivery_progress == null) return
        tripJob?.cancel()
        tripJob = viewModelScope.launch {
            var target = s.delivery_progress
            var delayed = s.delivery == "delayed"
            var shown = 0
            var asked = 0L
            val started = System.currentTimeMillis()
            trip = Trip(s.id, 0, null, delayed, false)
            while (true) {
                val goal = TRIP_STAGES.indexOf(target?.stage).coerceAtLeast(0)
                if (shown < goal) shown++
                val sending = TRIP_STAGES[shown] == "sending"
                val pct = when {
                    shown == goal && sending -> target?.percent
                    sending && goal > shown -> 100 // passing through on its way to done
                    else -> null
                }
                val done = TRIP_STAGES[shown] == "done"
                trip = Trip(s.id, shown, if (done) 100 else pct, delayed, done)
                if (done) { kotlinx.coroutines.delay(10_000); trip = null; return@launch }
                val now = System.currentTimeMillis()
                if (shown == goal) {
                    // Out of time: a late trip stays until 隠す (saying so is the point); any other just goes.
                    if (now - started > 120_000) { if (!delayed) trip = null; return@launch }
                    if (now - asked >= 1_500) {
                        asked = now
                        runCatching { api.status(s.id) }.getOrNull()?.let { t ->
                            target = t.delivery_progress ?: target
                            delayed = t.delivery == "delayed"
                            if (t.delivery == "delivered" && target?.stage != "done") target = DeliveryProgress("done")
                        }
                    }
                }
                kotlinx.coroutines.delay(300)
            }
        }
    }
    var defaultVisibility by mutableStateOf(store.defaultVisibility); private set

    private fun onLoggedIn() {
        api = Api.of(store)
        loggedIn = true
        server = store.origin; addingAccount = false
        val asked = store.token // a switch while this is on its way must not file the answer under the next token
        viewModelScope.launch {
            runCatching { api.me() }
                .onSuccess { a ->
                    if (store.token != asked) return@onSuccess
                    me = a; store.keep(a); accounts = store.accounts; seenNotif = store.seenNotif; recentReactions = store.recentReactions
                    pushRefresh() // a new sign-in gets its own endpoint
                    // Home opens with the filter you saved, unless you have already picked one here.
                    val d = TimelineFilter.parse(a.source?.home_filter)
                    if (!homeFilterTouched && d != filters[0]) { filters[0] = d; home.clear(); home.refresh() }
                }
                .onFailure { if ((it as? ApiException)?.code == 401 && store.token == asked) logout() }
        }
        viewModelScope.launch { limits = api.limits(); pushRefresh() }
        home.refresh(); notifications.refresh(); rooms.refresh(); loadMarkers()
        Poller.schedule(app, notifyEnabled)
    }

    /** Called when the app comes back to the front. */
    fun resumed() {
        if (loggedIn && !notifications.loading) notifications.refresh()
        if (loggedIn) loadMarkers()
    }

    // Read positions, shared with the web through the server's markers.
    // Notifications: the newest one you have seen (the web keeps the same mark), so opening them
    // in either place clears the count in both. Home: where you were in the list when you left.
    /** Home's marker as it was when the app opened, to come back to it once. Null once used. */
    var homeMarkerAtOpen by mutableStateOf<String?>(null); private set
    private var homeMarker: String? = null
    var homeRestored by mutableStateOf(false); private set
    private var markersAsked = false

    private fun loadMarkers() = viewModelScope.launch {
        val asked = store.token
        val m = runCatching { api.markers() }.getOrNull() ?: return@launch
        if (store.token != asked) return@launch
        m.notifications?.last_read_id?.takeIf { it.isNotBlank() }?.let { id ->
            if (idNewer(id, seenNotif)) { seenNotif = id; store.seenNotif = id }
        }
        if (!markersAsked) {
            markersAsked = true
            homeMarker = m.home?.last_read_id?.takeIf { it.isNotBlank() }
            homeMarkerAtOpen = homeMarker
            if (homeMarker == null) homeRestored = true
        }
    }

    fun markNotificationsSeen() {
        val top = notifications.items.firstOrNull()?.id ?: return
        if (idNewer(top, seenNotif)) {
            seenNotif = top; store.seenNotif = top
            viewModelScope.launch { runCatching { api.saveMarker("notifications", top) } }
        }
    }

    /** The list came back to where you left it (or there was nowhere to come back to). */
    fun homeRestoreDone() { homeRestored = true }

    /** Where home is now; sent a moment after the scrolling stops, and only once restored. */
    fun homeAt(id: String) {
        if (!homeRestored || id == homeMarker) return
        homeMarker = id
        viewModelScope.launch { runCatching { api.saveMarker("home", id) } }
    }

    /**
     * Start the browser login on [origin]; returns the URL to open. Mastodon-API servers use OAuth;
     * Misskey uses MiAuth, where the app names a session and the browser allows it.
     */
    suspend fun beginLogin(origin: String, kind: String = MASTODON): String? = try {
        val state = UUID.randomUUID().toString().replace("-", "")
        store.pendingState = state
        store.pendingOrigin = origin
        loginError = null
        if (kind == MISSKEY) MisskeyApi(store, null, origin).miAuthUrl(state)
        else Api(store, origin = origin).authorizeUrl(state)
    } catch (e: Exception) { loginError = "このサーバーに、アプリを登録できませんでした(${e.message})"; null }

    /** Hackers' Pub: where the mailed code went (token, whose account), while it is awaited. */
    var codeSent by mutableStateOf<HackersPubApi.Challenge?>(null); private set
    private var codeOrigin: String? = null

    /** Ask [origin] (Hackers' Pub) to mail a sign-in code to [who], a username or an email address. */
    suspend fun sendCode(origin: String, who: String) {
        loginError = null
        try { codeSent = HackersPubApi(store, null, origin).sendCode(who); codeOrigin = origin }
        catch (e: Exception) { loginError = e.message ?: "コードを頼めませんでした" }
    }

    fun forgetCode() { codeSent = null; codeOrigin = null; loginError = null }

    /** The code from the mail: the session it buys becomes the account in use. */
    suspend fun finishCode(code: String) {
        val c = codeSent ?: return
        val origin = codeOrigin ?: return
        loginError = null
        try { HackersPubApi(store, null, origin).finishCode(c.token, code); codeSent = null; codeOrigin = null; store.beginNew(); reset(); onLoggedIn() }
        catch (e: Exception) { loginError = e.message ?: "ログインできませんでした" }
    }

    /** MiAuth came back with its session: ask Misskey for the token. */
    fun finishMiAuth(session: String) {
        if (session != store.pendingState) { loginError = "セッションが合いません"; return }
        store.pendingState = null
        viewModelScope.launch {
            try { MisskeyApi(store, null, store.pendingOrigin ?: return@launch).finishMiAuth(session); store.pendingOrigin = null; store.beginNew(); reset(); onLoggedIn() }
            catch (e: Exception) { if (loggedIn && !addingAccount) toast = "ログインできませんでした" else loginError = "ログインできませんでした(${e.message})" }
        }
    }

    fun finishLogin(code: String, state: String?) {
        if (state != store.pendingState) { loginError = "state が合いません"; return }
        store.pendingState = null
        viewModelScope.launch {
            // Adding an account while signed in: the token in use only changes once the new one is in hand.
            try { Api(store, origin = store.pendingOrigin ?: ORIGIN).exchange(code); store.pendingOrigin = null; store.beginNew(); reset(); onLoggedIn() }
            catch (e: Exception) { if (loggedIn && !addingAccount) toast = "ログインできませんでした" else loginError = "ログインできませんでした(${e.message})" }
        }
    }

    /** Move to another account signed in on this device. */
    fun switchTo(a: SavedAccount) {
        if (a.key == store.activeId) return
        store.use(a); reset(); onLoggedIn()
    }

    /** Sign the account in use out; if another is signed in, carry on as that one. */
    fun logout() {
        if (pushOn) store.activeId?.takeIf { it.isNotEmpty() }?.let { Push.forget(app, it) }
        val next = store.forget()
        accounts = store.accounts
        reset()
        if (next != null) { store.use(next); onLoggedIn() }
        else { Poller.schedule(app, false); loggedIn = false }
    }

    /** Forget everything shown for the account that was in use. */
    private fun reset() {
        me = null; seenNotif = store.seenNotif
        homeFilterTouched = false; for (i in filters.indices) filters[i] = emptySet()
        recentReactions = store.recentReactions
        homeMarkerAtOpen = null; homeMarker = null; homeRestored = false; markersAsked = false
        listOf(home, local, federated, notifications, rooms).forEach { it.clear() }
        stack.clear(); patches.clear(); deleted.clear(); composing = null
        // what belongs to one server: its emoji, translations of its posts, a trip under way
        customEmojis = emptyList(); translations.clear(); hideTrip(); fullAccounts.clear(); limits = Limits()
    }

    /**
     * Some lists (conversations) send accounts without their custom emoji, which leaves ":name:" showing.
     * Fetch the full account once and show that when it arrives.
     */
    private val fullAccounts = mutableStateMapOf<String, Account>()
    private val loadingAccounts = HashSet<String>()
    fun withEmojis(a: Account): Account {
        if (a.emojis.isNotEmpty() || !a.display_name.contains(':')) return a
        fullAccounts[a.id]?.let { return it }
        if (loadingAccounts.add(a.id)) viewModelScope.launch { runCatching { api.account(a.id) }.onSuccess { fullAccounts[a.id] = it } }
        return a
    }

    // navigation
    fun push(s: Screen) { if (stack.lastOrNull() != s) stack.add(s) }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    fun openThread(s: Status) = push(Screen.Thread(s))
    fun openArticle(id: String) = push(Screen.Article(id, null))

    /** Whether this server keeps articles the app can read (Hackers' Pub). */
    val readsArticles: Boolean get() = api is HackersPubApi

    /**
     * A link that may be an article (Hackers' Pub's own shape, /@name/year/slug): ask the server,
     * and read it here if it is one; anything else goes to the browser as before.
     */
    fun openLink(url: String, openUrl: (String) -> Unit) {
        if (!readsArticles || !articleRe.matches(url)) { openUrl(url); return }
        viewModelScope.launch {
            val doc = runCatching { api.article(url = url) }.getOrNull()
            if (doc != null) { articles[url] = doc; push(Screen.Article(null, url)) } else openUrl(url)
        }
    }

    /** Articles already fetched, so opening one from a link doesn't ask twice. */
    val articles = mutableMapOf<String, ArticleDoc>()
    fun openProfile(a: Account) = push(Screen.Profile(a))
    fun openProfileById(id: String) = viewModelScope.launch {
        runCatching { api.account(id) }.onSuccess { openProfile(it) }.onFailure { toast = "開けませんでした" }
    }
    fun openTag(name: String) = push(Screen.Tag(name.removePrefix("#")))
    /** Open "name@host" as a profile here; if this server can't find it, the page in the browser. */
    fun openAcct(acct: String, url: String, openUrl: (String) -> Unit) = viewModelScope.launch {
        val here = if (acct.substringAfter('@') == hostOf(server)) acct.substringBefore('@') else acct
        runCatching { api.lookup(here) }.onSuccess { openProfile(it) }.onFailure { openUrl(url) }
    }

    // status actions
    private fun updated(s: Status) { patches[s.id] = s }

    fun toggle(s: Status, what: String) = viewModelScope.launch {
        try {
            updated(when (what) {
                "fav" -> api.favourite(s.id, !s.favourited)
                "boost" -> api.reblog(s.id, !s.reblogged)
                else -> api.bookmark(s.id, !s.bookmarked)
            })
        } catch (e: Exception) { toast = e.message ?: "うまくいきませんでした" }
    }

    fun vote(s: Status, poll: Poll, choices: List<Int>) = viewModelScope.launch {
        try { updated(s.copy(poll = api.vote(poll.id, choices))) } catch (e: Exception) { toast = e.message ?: "投票できませんでした" }
    }

    fun delete(s: Status) = viewModelScope.launch {
        try { api.delete(s.id); deleted[s.id] = true; toast = "消しました" } catch (e: Exception) { toast = e.message ?: "消せませんでした" }
    }

    fun follow(a: Account, on: Boolean, done: (Relationship) -> Unit) = viewModelScope.launch {
        try { done(api.follow(a.id, on)) } catch (e: Exception) { toast = e.message ?: "うまくいきませんでした" }
    }

    // Keeping yourself safe. Mute and block take the person's posts out of what is already loaded,
    // so they don't stay on screen until the next reload.
    private fun hideAccount(id: String) {
        listOf(home, local, federated).forEach { f -> f.remove { it.account.id == id || it.reblog?.account?.id == id } }
        notifications.remove { it.account.id == id }
    }

    fun mute(a: Account, on: Boolean, done: (Relationship) -> Unit = {}) = viewModelScope.launch {
        try {
            done(api.mute(a.id, on)); if (on) hideAccount(a.id)
            toast = if (on) "@${a.acct} をミュートしました" else "@${a.acct} のミュートを解きました"
        } catch (e: Exception) { toast = e.message ?: "うまくいきませんでした" }
    }

    fun block(a: Account, on: Boolean, done: (Relationship) -> Unit = {}) = viewModelScope.launch {
        try {
            done(api.block(a.id, on)); if (on) hideAccount(a.id)
            toast = if (on) "@${a.acct} をブロックしました" else "@${a.acct} のブロックを解きました"
        } catch (e: Exception) { toast = e.message ?: "うまくいきませんでした" }
    }

    fun report(a: Account, s: Status?, comment: String, done: (Boolean) -> Unit) = viewModelScope.launch {
        try { api.report(a.id, s?.id, comment.trim()); toast = "通報しました"; done(true) }
        catch (e: Exception) { toast = e.message ?: "通報できませんでした"; done(false) }
    }

    // Emoji reactions.
    var customEmojis by mutableStateOf<List<CustomEmoji>>(emptyList()); private set
    private var emojisLoading = false
    var recentReactions by mutableStateOf(store.recentReactions); private set

    fun loadCustomEmojis() {
        if (customEmojis.isNotEmpty() || emojisLoading) return
        emojisLoading = true
        viewModelScope.launch {
            runCatching { api.customEmojis() }.onSuccess { list -> customEmojis = list.filter { it.visible_in_picker } }
            emojisLoading = false
        }
    }

    // Translation: only when pressed, kept per post while the app is open (see data/Translate.kt).
    sealed interface Translated {
        data object Loading : Translated
        data class Done(val t: Translation) : Translated
        data class Failed(val code: String?) : Translated
    }
    val translations = mutableStateMapOf<String, Translated>()
    private val uiLang get() = baseLang(java.util.Locale.getDefault().language) ?: "ja"
    fun translateOffer(s: Status): TranslateOffer =
        translateOffer(s, htmlToText(s.spoiler_text + " " + s.content), me, translatePrefs(me, uiLang), limits.translation)
    fun translate(s: Status) {
        if (translations[s.id] is Translated.Loading) return
        translations[s.id] = Translated.Loading
        viewModelScope.launch {
            translations[s.id] = try { Translated.Done(api.translate(s.id, translatePrefs(me, uiLang).target)) }
            catch (e: ApiException) { Translated.Failed(e.message) }
            catch (e: Exception) { Translated.Failed(null) }
        }
    }
    fun closeTranslation(s: Status) { translations.remove(s.id) }

    /** React to [s] with [name] (or take it back). The server answers with the post as it is now. */
    fun react(s: Status, name: String, on: Boolean) = viewModelScope.launch {
        try {
            updated(api.react(s.id, name, on))
            if (on) { recentReactions = (listOf(name) + recentReactions.filter { it != name }).take(16); store.recentReactions = recentReactions }
        } catch (e: Exception) { toast = e.message ?: "リアクションできませんでした" }
    }

    // Drafts (see ComposeDraft).
    fun draftKey(c: Compose): String? = when { c.edit != null -> null; c.reply != null -> "reply:${c.reply.id}"; else -> "new" }
    fun draft(key: String) = store.draft(key)
    fun keepDraft(key: String, d: ComposeDraft) = store.keepDraft(key, d)
    fun dropDraft(key: String) = store.dropDraft(key)

    fun answerFollowRequest(n: Notification, accept: Boolean) = viewModelScope.launch {
        try { api.answerFollowRequest(n.account.id, accept); notifications.remove { it.id == n.id } } catch (e: Exception) { toast = e.message }
    }

    fun dismiss(n: Notification) = viewModelScope.launch {
        try { api.dismiss(n.id); notifications.remove { it.id == n.id } } catch (e: Exception) { toast = e.message }
    }

    fun clearNotifications() = viewModelScope.launch {
        try { api.clearNotifications(); notifications.clear() } catch (e: Exception) { toast = e.message }
    }

    fun chooseMentionsOnly(on: Boolean) { if (mentionsOnly != on) { mentionsOnly = on; notifications.clear(); notifications.refresh() } }

    fun chooseNotify(on: Boolean) { notifyEnabled = on; store.notifyEnabled = on; Poller.schedule(app, on) }
    fun chooseVisibility(v: String) { defaultVisibility = v; store.defaultVisibility = v }

    // composing
    fun compose(reply: Status? = null) { composing = Compose(reply = reply) }
    /** Another app shared text or pictures with us: open a new post with them in it. */
    fun share(text: String?, media: List<android.net.Uri>) {
        if (!loggedIn) { toast = "ログインしてから、もう一度共有してください"; return }
        if (text.isNullOrBlank() && media.isEmpty()) return
        stack.removeAll { it is Screen.Viewer }
        composing = Compose(sharedText = text?.takeIf { it.isNotBlank() }, sharedMedia = media)
    }
    fun editStatus(s: Status) { composing = Compose(edit = s) }

    suspend fun upload(uri: android.net.Uri, alt: String = ""): Media {
        val r = app.contentResolver
        val mime = r.getType(uri) ?: "application/octet-stream"
        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { r.openInputStream(uri)?.use { it.readBytes() } ?: error("読めませんでした") }
        return api.upload(name, mime, bytes, alt)
    }

    fun send(d: Api.Draft, key: String, editing: Status?, onDone: (String?) -> Unit) = viewModelScope.launch {
        try {
            if (editing != null) updated(api.edit(editing.id, d)) else { follow(api.post(d, key)); home.refresh() }
            onDone(null)
        } catch (e: Exception) { onDone(e.message ?: "送れませんでした") }
    }

    // Keep this last. Signing in writes to the state above before init returns (a server with no
    // markers answers without suspending), and a property declared below init doesn't exist yet.
    init {
        listOf(home, local, federated).forEach { it.onRefreshed = { patches.clear() } }
        if (loggedIn) onLoggedIn()
    }
}

val TRIP_STAGES = listOf("received", "signing", "queued", "sending", "done")

private val articleRe = Regex("""^https://[^/]+/@[^/?#]+/\d{4}/[^/?#]+(/[A-Za-z]{2,3}(-[A-Za-z0-9]+)*)?/?$""")
