package social.sukhi.shell

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.launch
import social.sukhi.shell.data.*

/** One scrolling list: loads a page, appends the next on demand, keeps the error. */
class Feed<T>(private val scope: kotlinx.coroutines.CoroutineScope, private val idOf: (T) -> String, private val fetch: suspend (String?) -> List<T>) {
    val items = mutableStateListOf<T>()
    fun keyOf(t: T): String = idOf(t)
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var ended by mutableStateOf(false); private set

    fun refresh() = run(reset = true)
    fun more() { if (!ended && !loading && items.isNotEmpty()) run(reset = false) }

    private fun run(reset: Boolean) {
        if (loading) return
        loading = true; error = null
        scope.launch {
            try {
                val page = fetch(if (reset) null else items.lastOrNull()?.let(idOf))
                if (reset) { items.clear(); ended = false }
                // A server that ignores max_id sends the same page again: only take what is new,
                // and stop when nothing is.
                val seen = items.mapTo(HashSet(), idOf)
                val fresh = page.filter { seen.add(idOf(it)) }
                if (fresh.isEmpty()) ended = true
                items.addAll(fresh)
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally { loading = false }
        }
    }

    fun replace(match: (T) -> Boolean, with: (T) -> T) {
        val i = items.indexOfFirst(match)
        if (i >= 0) items[i] = with(items[i])
    }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    val api = Api(store)

    var loggedIn by mutableStateOf(api.loggedIn); private set
    var me by mutableStateOf<Account?>(null); private set
    var loginError by mutableStateOf<String?>(null)

    val home = Feed<Status>(viewModelScope, { it.id }) { api.home(it) }
    val notifications = Feed<Notification>(viewModelScope, { it.id }) { api.notifications(it) }
    val rooms = Feed<Conversation>(viewModelScope, { it.id }) { api.conversations(it) }

    var thread by mutableStateOf<Status?>(null)
    val threadItems = mutableStateListOf<Status>()
    var composing by mutableStateOf<Pair<Boolean, Status?>?>(null) // (open, replyTo)

    init { if (loggedIn) onLoggedIn() }

    private fun onLoggedIn() {
        loggedIn = true
        viewModelScope.launch { runCatching { me = api.me() }.onFailure { if ((it as? ApiException)?.code == 401) logout() } }
        home.refresh(); notifications.refresh(); rooms.refresh()
    }

    /** Start the browser login; returns the URL to open. */
    suspend fun beginLogin(): String? = try {
        val state = UUID.randomUUID().toString().replace("-", "")
        store.pendingState = state
        loginError = null
        api.authorizeUrl(state)
    } catch (e: Exception) { loginError = e.message; null }

    fun finishLogin(code: String, state: String?) {
        if (state != store.pendingState) { loginError = "state が合いません"; return }
        store.pendingState = null
        viewModelScope.launch {
            try { api.exchange(code); onLoggedIn() } catch (e: Exception) { loginError = e.message }
        }
    }

    fun logout() { store.logout(); loggedIn = false; me = null; home.items.clear(); notifications.items.clear(); rooms.items.clear() }

    private fun updated(s: Status) {
        home.replace({ it.id == s.id || it.reblog?.id == s.id }) { old -> if (old.reblog?.id == s.id) old.copy(reblog = s) else s }
        val i = threadItems.indexOfFirst { it.id == s.id }
        if (i >= 0) threadItems[i] = s
    }

    fun toggle(s: Status, what: String) = viewModelScope.launch {
        runCatching {
            updated(when (what) {
                "fav" -> api.favourite(s.id, !s.favourited)
                "boost" -> api.reblog(s.id, !s.reblogged)
                else -> api.bookmark(s.id, !s.bookmarked)
            })
        }
    }

    fun openThread(s: Status) {
        thread = s
        threadItems.clear(); threadItems.add(s)
        viewModelScope.launch {
            runCatching { api.context(s.id) }.onSuccess { c ->
                threadItems.clear(); threadItems.addAll(c.ancestors + s + c.descendants)
            }
        }
    }

    fun send(text: String, replyTo: Status?, onDone: (String?) -> Unit) = viewModelScope.launch {
        try { api.post(text, replyTo = replyTo?.id); home.refresh(); onDone(null) } catch (e: Exception) { onDone(e.message ?: "送れませんでした") }
    }
}
