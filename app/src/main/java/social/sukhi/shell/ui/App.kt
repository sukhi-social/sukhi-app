package social.sukhi.shell.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.util.Calendar
import kotlinx.coroutines.launch
import social.sukhi.shell.AppViewModel
import social.sukhi.shell.Screen
import social.sukhi.shell.data.*
import social.sukhi.shell.notify.Poller

private enum class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Today("きょう", Icons.Outlined.WbSunny), Home("ホーム", Icons.Outlined.Home), Rooms("ふたりの部屋", Icons.Outlined.Groups), Notifications("通知", Icons.Outlined.Notifications)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SukhiApp(vm: AppViewModel, openUrl: (String) -> Unit) {
    if (!vm.loggedIn) { Login(vm, openUrl); return }
    if (vm.addingAccount) { BackHandler { vm.addingAccount = false }; Login(vm, openUrl, onCancel = { vm.addingAccount = false }); return }
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    val top = vm.stack.lastOrNull()
    // The image viewer lies over the screen it was opened from. Swapping that screen out for it (as
    // the other pushes do) threw its list away, so closing a picture sent the feed back to the top.
    val viewer = top as? Screen.Viewer
    val base = vm.stack.lastOrNull { it !is Screen.Viewer }
    val snack = remember { SnackbarHostState() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val askNotify = { if (Build.VERSION.SDK_INT >= 33 && !Poller.canShow(ctx)) perm.launch(Manifest.permission.POST_NOTIFICATIONS) }
    LaunchedEffect(vm.loggedIn) { if (vm.notifyEnabled) askNotify() }

    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(life) { life.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.resumed() } }
    LaunchedEffect(vm.toast) { vm.toast?.let { snack.showSnackbar(it); vm.toast = null } }
    LaunchedEffect(tab, vm.notifications.items.firstOrNull()?.id) { if (tab == Tab.Notifications && base == null) vm.markNotificationsSeen() }

    LaunchedEffect(vm.wantNotifications) { if (vm.wantNotifications) { vm.stack.clear(); tab = Tab.Notifications; vm.wantNotifications = false } }

    BackHandler(enabled = top != null) { vm.pop() }
    BackHandler(enabled = top == null && tab != Tab.Today) { tab = Tab.Today }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = Paper,
        contentWindowInsets = WindowInsets(0, 0, 0, 0), // each screen pads its own status bar; Scaffold adding it too doubled the top gap
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            SukhiNavBar(
                items = Tab.entries.map { t -> NavItem(t.label, t.icon, if (t == Tab.Notifications && tab != t) vm.unread else 0) },
                selected = if (base == null) tab.ordinal else null,
                onSelect = { i -> vm.stack.clear(); tab = Tab.entries[i] },
            )
        },
        floatingActionButton = {
            if (base == null && tab == Tab.Home) ExtendedFloatingActionButton(
                onClick = { vm.compose() }, shape = Radius.pill, containerColor = Accent, contentColor = SukhiTheme.colors.onAccent,
                elevation = FloatingActionButtonDefaults.elevation(2.dp, 2.dp, 2.dp, 2.dp),
                icon = { Icon(Icons.Outlined.Edit, null) }, text = { Text("書く", style = MaterialTheme.typography.labelLarge) },
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (val top = base) {
                is Screen.Thread -> ThreadScreen(vm, top.status, openUrl)
                is Screen.Profile -> ProfileScreen(vm, top.account, openUrl)
                is Screen.Tag -> { val f = remember(top.name) { vm.feed<Status>({ it.id }) { c -> vm.api.tagTimeline(top.name, c) } }; StatusFeedScreen(vm, "#${top.name}", f, openUrl) }
                Screen.Search -> SearchScreen(vm, openUrl)
                Screen.Bookmarks -> { val f = remember { vm.feed<Status>({ it.id }) { c -> vm.api.bookmarks(c) } }; StatusFeedScreen(vm, "ブックマーク", f, openUrl, "ブックマークはまだありません") }
                Screen.Favourites -> { val f = remember { vm.feed<Status>({ it.id }) { c -> vm.api.favourites(c) } }; StatusFeedScreen(vm, "お気に入り", f, openUrl, "お気に入りはまだありません") }
                Screen.Settings -> SettingsScreen(vm, openUrl, askNotify)
                Screen.Muted -> MutedScreen(vm)
                is Screen.Viewer -> {}
                is Screen.Article -> ArticleScreen(vm, top, openUrl)
                null -> when (tab) {
                    Tab.Today -> TodayScreen(vm, openUrl, go = { tab = it })
                    Tab.Home -> HomeScreen(vm, openUrl)
                    Tab.Rooms -> { LaunchedEffect(Unit) { vm.rooms.refresh() }; Column { TopBar("ふたりの部屋", null); FeedList(vm.rooms, Modifier.weight(1f), empty = "まだ部屋はありません") { c -> RoomRow(c, vm) { c.last_status?.let(vm::openThread) } } } }
                    Tab.Notifications -> NotificationsScreen(vm)
                }
            }
            // Above the 書く button where it shows, so neither hides the other.
            TripCard(vm, Modifier.align(Alignment.BottomCenter).padding(start = Space.s4, end = Space.s4, bottom = if (base == null && tab == Tab.Home) 88.dp else Space.s4))
        }
    }
    viewer?.let { ViewerScreen(vm, it) }
    }
    // keyed, so a share that arrives while writing starts its own sheet (the one before is kept as a draft)
    vm.composing?.let { c -> key(c) { Composer(vm, c) { vm.composing = null } } }
}

@Composable
private fun HomeScreen(vm: AppViewModel, openUrl: (String) -> Unit) {
    var kind by rememberSaveable { mutableIntStateOf(0) }
    val feed = when (kind) { 0 -> vm.home; 1 -> vm.local; else -> vm.federated }
    LaunchedEffect(kind) { feed.ensure() }
    var filtering by remember { mutableStateOf(false) }
    // The roof and the tabs step aside while you read down, and come back when you scroll up.
    HidingTop(top = {
        Column(Modifier.background(Paper)) {
            TopBar("ホーム", null, statusBar = false) { IconButton({ vm.push(Screen.Search) }) { Icon(Icons.Outlined.Search, "さがす", tint = Muted) } }
            SukhiTabs(listOf("ホーム", "ローカル", "みんな"), kind, { kind = it }) {
                FilterButton(vm.filters[kind].size, { filtering = true }, Icons.Outlined.Tune)
            }
            Hairline()
        }
    }) { Column(Modifier.fillMaxSize()) {
        val empty = if (vm.filters[kind].isEmpty()) "まだなにもありません" else "この絞りこみに合う投稿は、まだありません"
        val homeState = rememberLazyListState()
        if (kind == 0) HomeMarker(vm, homeState)
        val at = vm.homeMarkerAtOpen
        if (kind == 0) FeedList(feed, Modifier.weight(1f), empty = empty, state = homeState) { s ->
            // The line sits just above the post you were at last time; what is above it came since.
            if (s.id == at && feed.items.firstOrNull()?.id != at) MarkLine("前に読んでいたところ")
            StatusCard(s, vm, openUrl)
        }
        else FeedList(feed, Modifier.weight(1f), empty = empty) { StatusCard(it, vm, openUrl) }
    } }
    if (filtering) FilterSheet(vm, kind) { filtering = false }
}

/**
 * Home comes back to where you were (the server's home marker, so the web and other devices
 * agree), once, when that post is in what has loaded. After that, where you are is kept: the
 * post at the top of the screen, a moment after scrolling stops.
 */
@Composable
private fun HomeMarker(vm: AppViewModel, state: androidx.compose.foundation.lazy.LazyListState) {
    val items = vm.home.items
    LaunchedEffect(vm.homeMarkerAtOpen, vm.home.loaded, items.size) {
        if (vm.homeRestored || !vm.home.loaded) return@LaunchedEffect
        val at = vm.homeMarkerAtOpen ?: return@LaunchedEffect
        val i = items.indexOfFirst { it.id == at }
        if (i > 0) state.scrollToItem(i)
        vm.homeRestoreDone() // not in the first page either: start from the top, and keep from here
    }
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex }.collectLatest { i ->
            kotlinx.coroutines.delay(1500)
            items.getOrNull(i)?.let { vm.homeAt(it.id) }
        }
    }
}

/** A timeline's filters. They apply as you flip them; home can also keep them as where it starts. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(vm: AppViewModel, kind: Int, close: () -> Unit) {
    val on = vm.filters[kind]
    val shown = TimelineFilter.entries.filter { kind == 0 || it != TimelineFilter.HideBoosts } // only home mixes in boosts
    ModalBottomSheet(onDismissRequest = close, containerColor = Paper) {
        Column(Modifier.navigationBarsPadding().padding(bottom = Space.s4)) {
            SectionHead("フィルター")
            shown.forEach { f ->
                val v = f in on
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(v, role = Role.Switch) { vm.setFilters(kind, if (it) on + f else on - f) }
                    .padding(horizontal = Space.s4), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.label, Modifier.weight(1f))
                    Switch(v, null, colors = sukhiSwitchColors())
                }
                Hairline(Modifier.padding(horizontal = Space.s4))
            }
            if (kind == 0) {
                val saved = vm.homeDefault
                val words = if (saved.isEmpty()) "なし" else TimelineFilter.entries.filter { it in saved }.joinToString("・") { it.label }
                Text(if (saved == on && saved.isNotEmpty()) "いまの絞りこみが、ホームのデフォルトです。" else "ホームのデフォルト: $words",
                    color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = Space.s4, end = Space.s4, top = Space.s4))
                Text("ホームを開いたとき、最初にかかる絞りこみです。", color = Muted, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = Space.s4))
                FlowRow(Modifier.padding(horizontal = Space.s4, vertical = Space.s3), horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
                    QuietButton("これをデフォルトにする", { vm.saveHomeDefault(on) }, enabled = on != saved && vm.me != null)
                    if (saved.isNotEmpty()) QuietButton("デフォルトを外す", { vm.saveHomeDefault(null) })
                }
            }
        }
    }
}

@Composable
private fun NotificationsScreen(vm: AppViewModel) {
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val seenAtOpen = remember { vm.seenNotif }
    Column(Modifier.fillMaxSize()) {
        TopBar("通知", null) {
            Box {
                IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "メニュー", tint = Muted) }
                DropdownMenu(menu, { menu = false }) { DropdownMenuItem(text = { Text("すべて消す") }, onClick = { menu = false; confirm = true }) }
            }
        }
        SukhiTabs(listOf("すべて", "返信"), if (vm.mentionsOnly) 1 else 0, { vm.chooseMentionsOnly(it == 1) })
        Hairline()
        // As the web: a line where the notifications you hadn't seen end.
        val items = vm.notifications.items
        val lastNew = remember(items.size, items.firstOrNull()?.id, seenAtOpen) {
            if (seenAtOpen == null) null else items.indexOfLast { idNewer(it.id, seenAtOpen) }.takeIf { it in 0 until items.size - 1 }?.let { items[it].id }
        }
        FeedList(vm.notifications, Modifier.weight(1f), empty = "まだ通知はありません") { n ->
            NotificationRow(n, unread = idNewer(n.id, seenAtOpen), vm)
            if (n.id == lastNew) MarkLine("新しい通知は、ここまで")
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, containerColor = Sheet,
        title = { Text("通知をすべて消しますか") },
        confirmButton = { TextButton({ confirm = false; vm.clearNotifications() }) { Text("消す", color = Danger) } },
        dismissButton = { TextButton({ confirm = false }) { Text("やめる", color = Muted) } },
    )
}

@Composable
private fun TodayScreen(vm: AppViewModel, openUrl: (String) -> Unit, go: (Tab) -> Unit) {
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val greet = when (hour) { in 0..4 -> "夜おそくまで、おつかれさまです"; in 5..10 -> "おはようございます"; in 11..17 -> "こんにちは"; else -> "こんばんは" }
    val unread = vm.unread
    // As web-next's きょう: a greeting, what came since last time, then where to go. No feed here.
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        var switching by remember { mutableStateOf(false) }
        TopBar("sukhi.social", null) {
            IconButton({ switching = true }) { Icon(Icons.Outlined.SwitchAccount, "アカウントを切り替える", tint = Muted) }
            val me = vm.me
            IconButton({ me?.let(vm::openProfile) }, enabled = me != null, modifier = Modifier.semantics { contentDescription = "自分のプロフィール" }) {
                if (me != null) Avatar(me.avatar, 30) else Icon(Icons.Outlined.AccountCircle, null, tint = Muted)
            }
        }
        if (switching) AccountSwitcher(vm, openUrl) { switching = false }
        Column(Modifier.padding(horizontal = Space.s4, vertical = Space.s5)) {
            Text(greet, style = MaterialTheme.typography.headlineMedium)
            vm.me?.let { EmojiText(it.name, it.emojis, color = Muted, modifier = Modifier.padding(top = 2.dp)) }
            Spacer(Modifier.height(Space.s4))
            Text("前に来てから", color = Muted, style = MaterialTheme.typography.labelMedium)
            Text(if (unread > 0) "新しい反応が $unread 件" else "新しいものはありません", modifier = Modifier.padding(top = Space.s1))
        }
        SectionHead("何をしますか")
        ChoiceRow(Icons.Outlined.Home, "ホーム", "投稿を読む", { go(Tab.Home) })
        ChoiceRow(Icons.Outlined.Edit, "書く", "投稿を書く", { vm.compose() })
        ChoiceRow(Icons.Outlined.Notifications, "通知", "反応してくれた人", { go(Tab.Notifications) })
        ChoiceRow(Icons.Outlined.Groups, "ふたりの部屋", "二人だけで話す", { go(Tab.Rooms) })
        ChoiceRow(Icons.Outlined.Search, "さがす", "ひと・ことば・タグ", { vm.push(Screen.Search) })
        ChoiceRow(Icons.Outlined.BookmarkBorder, "ブックマーク", "あとで読む", { vm.push(Screen.Bookmarks) })
        ChoiceRow(Icons.Outlined.StarBorder, "お気に入り", "星をつけた投稿", { vm.push(Screen.Favourites) })
        vm.me?.let { me -> ChoiceRow(Icons.Outlined.Person, "プロフィール", "@${me.acct}", { vm.openProfile(me) }) }
        Spacer(Modifier.height(Space.s6))
    }
}

/** The accounts signed in on this device: pick one to move to it, or add another through the browser. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountSwitcher(vm: AppViewModel, openUrl: (String) -> Unit, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val current = vm.me?.id
    // with accounts on two servers, each says which: "@me@example.social"
    val servers = vm.accounts.map { it.origin }.distinct().size
    ModalBottomSheet(onDismissRequest = close, containerColor = Paper) {
        Column(Modifier.navigationBarsPadding().padding(bottom = Space.s4)) {
            SectionHead("アカウント")
            vm.accounts.forEach { a ->
                val on = a.id == current && a.origin == vm.server
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).selectable(on, onClick = { close(); vm.switchTo(a) }).padding(horizontal = Space.s4, vertical = Space.s2),
                    verticalAlignment = Alignment.CenterVertically) {
                    Avatar(a.avatar, 40)
                    Spacer(Modifier.width(Space.s3))
                    Column(Modifier.weight(1f)) {
                        EmojiText(a.name.ifBlank { a.acct }, a.emojis, fontWeight = FontWeight.Bold)
                        Text(if (servers > 1) a.handle else "@${a.acct}", color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (on) Icon(Icons.Filled.Check, "いまのアカウント", tint = Accent)
                }
                Hairline(Modifier.padding(horizontal = Space.s4))
            }
            ChoiceRow(Icons.Outlined.PersonAdd, "アカウントを足す", "このサーバーでも、ほかのサーバーでも", {
                close(); vm.addingAccount = true
            })
        }
    }
}

@Composable
private fun RoomRow(c: Conversation, vm: AppViewModel, click: () -> Unit) {
    val other = c.accounts.firstOrNull()?.let(vm::withEmojis)
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(other?.avatar.orEmpty())
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            EmojiText(other?.name ?: "(だれか)", other?.emojis.orEmpty(), fontWeight = if (c.unread) FontWeight.Bold else FontWeight.Normal)
            Text(c.last_status?.let { htmlToText(it.content) }.orEmpty(), color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (c.unread) Box(Modifier.size(10.dp).background(SukhiTheme.colors.accent, CircleShape))
    }
    Hairline()
}

@Composable
private fun NotificationRow(n: Notification, unread: Boolean, vm: AppViewModel) {
    val (icon, what) = when (n.type) {
        "favourite" -> Icons.Filled.Star to "があなたの投稿をお気に入りにしました"
        "reblog" -> Icons.Filled.Repeat to "があなたの投稿をブーストしました"
        "follow" -> Icons.Filled.PersonAdd to "があなたをフォローしました"
        "mention" -> Icons.Filled.ChatBubble to "があなたに返信しました"
        "follow_request" -> Icons.Filled.PersonAdd to "がフォローをリクエストしました"
        "follow_request_accepted" -> Icons.Filled.PersonAdd to "がフォローのリクエストを受けました"
        "reaction" -> Icons.Filled.AddReaction to "が ${n.reaction?.let { r -> if (r.startsWith(':')) r.trim(':').substringBefore('@') else r } ?: ""} でリアクションしました"
        "poll" -> Icons.Filled.Poll to "の投票が終わりました"
        "update" -> Icons.Filled.Edit to "が投稿を編集しました"
        "status" -> Icons.Filled.Notifications to "が投稿しました"
        else -> Icons.Filled.Notifications to "から通知があります"
    }
    val open = { if (n.status != null) vm.openThread(n.status) else vm.openProfile(n.account) }
    Row(Modifier.fillMaxWidth().background(if (unread) Chip else Color.Transparent).clickable(onClick = open).padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)) {
        Box {
            Avatar(n.account.avatar, 40) { vm.openProfile(n.account) }
            Icon(icon, null, tint = SukhiTheme.colors.onAccent, modifier = Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp).size(18.dp).background(Accent, CircleShape).padding(3.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            // Name on its own line: beside the sentence it was squeezed down to "…" when the name was long or all emoji.
            val who = vm.withEmojis(n.account)
            EmojiText(who.name, who.emojis, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(what, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
            n.status?.let { Text(htmlToText(it.content), color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
            Text(ago(n.created_at), color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp))
            if (n.type == "follow_request") Row(Modifier.padding(top = Space.s2), horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                PrimaryButton("許可", { vm.answerFollowRequest(n, true) })
                QuietButton("断る", { vm.answerFollowRequest(n, false) })
            }
        }
        IconButton({ vm.dismiss(n) }, Modifier.size(36.dp)) { Icon(Icons.Filled.Close, "消す", tint = Muted, modifier = Modifier.size(16.dp)) }
    }
    Hairline()
}

/**
 * Signing in: choose a server (sukhi.social, one used before, or any address), see what it says
 * about itself, then sign in in the browser. The password goes to the server's own page, never
 * to this app. [onCancel] when adding an account over the app.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Login(vm: AppViewModel, openUrl: (String) -> Unit, onCancel: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    var typed by rememberSaveable { mutableStateOf(hostOf(vm.knownServers.first())) }
    var busy by remember { mutableStateOf(false) }
    val origin = remember(typed) { serverOrigin(typed) }
    // what the typed server says about itself; asked a moment after typing stops
    var info by remember { mutableStateOf<ServerInfo?>(null) }
    var looking by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(origin) {
        info = null; asked = null
        if (vm.codeSent != null) vm.forgetCode()
        if (origin == null) return@LaunchedEffect
        delay(500)
        looking = true
        info = vm.lookServer(origin)
        asked = origin; looking = false
    }
    val c = SukhiTheme.colors
    // drawn on its own, outside any Surface: the text colour has to be said, or it stays black in the dark
    CompositionLocalProvider(LocalContentColor provides Ink) {
    Column(Modifier.fillMaxSize().background(Paper).systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Space.s5, vertical = Space.s4)) {
        if (onCancel != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onCancel) { Text("やめる", color = Muted) }
        }
        Spacer(Modifier.height(if (onCancel != null) Space.s4 else 48.dp))
        StarMark(64.dp, c.accent, Color.White, Modifier.clearAndSetSemantics {})
        Spacer(Modifier.height(Space.s4))
        Text(if (onCancel != null) "アカウントを足す" else "sukhi へようこそ", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(Space.s2))
        Text("サーバーをえらんで、ログインします。", color = Muted)

        Spacer(Modifier.height(Space.s6))
        Text("サーバー", style = MaterialTheme.typography.labelLarge, color = Muted)
        Spacer(Modifier.height(Space.s2))
        OutlinedTextField(
            typed, { typed = it }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("sukhi.social") },
            supportingText = { Text("アドレスか、@name@server のどちらでも", color = Muted) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onGo = { info?.takeIf { it.kind != HACKERSPUB }?.let { i -> busy = true; scope.launch { vm.beginLogin(i.origin, i.kind)?.let(openUrl); busy = false } } }),
            shape = RoundedCornerShape(Radius.sm), colors = sukhiFieldColors(),
        )
        // the servers used before, and sukhi.social, a tap away
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalArrangement = Arrangement.spacedBy(Space.s1)) {
            vm.knownServers.forEach { o -> SukhiTab(hostOf(o), origin == o, { typed = hostOf(o) }) }
        }

        Spacer(Modifier.height(Space.s4))
        val i = info
        when {
            typed.isBlank() -> {}
            origin == null -> Text("サーバーのアドレスの形ではないみたいです。", color = Danger, style = MaterialTheme.typography.bodyMedium)
            looking || (asked != origin) -> Text("サーバーをたずねています…", color = Muted, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            i == null -> Text("このサーバーには、つながりませんでした。アドレスを確かめてください。", color = Danger, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            else -> ServerCard(i)
        }

        Spacer(Modifier.height(Space.s5))
        if (i != null && i.kind == HACKERSPUB) CodeLogin(vm, i)
        else {
            PrimaryButton(if (i != null) "${i.domain} でログイン" else "ログイン", enabled = i != null && !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                val o = i ?: return@PrimaryButton
                busy = true
                scope.launch { vm.beginLogin(o.origin, o.kind)?.let(openUrl); busy = false }
            })
            Spacer(Modifier.height(Space.s2))
            Text("ブラウザがひらきます。パスワードは、そのサーバーのページに入れます。このアプリには渡りません。", color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        if (i != null && i.registrations) TextButton(onClick = { openUrl(i.signUp) }, contentPadding = PaddingValues(0.dp)) {
            Text("${i.domain} でアカウントをつくる", color = Accent)
        }
        vm.loginError?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = Space.s4)) }
    }
    }
}

/**
 * Hackers' Pub's way in: a username or email, then the six letters the server mails. Nothing
 * here is a password; the code works once, for a little while.
 */
@Composable
private fun CodeLogin(vm: AppViewModel, i: ServerInfo) {
    val scope = rememberCoroutineScope()
    var who by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val sent = vm.codeSent
    if (sent == null) {
        Text("ユーザー名かメールアドレス", style = MaterialTheme.typography.labelLarge, color = Muted)
        Spacer(Modifier.height(Space.s2))
        fun send() { if (who.isBlank() || busy) return; busy = true; scope.launch { vm.sendCode(i.origin, who); busy = false } }
        OutlinedTextField(
            who, { who = it }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("username") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Send, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onSend = { send() }),
            shape = RoundedCornerShape(Radius.sm), colors = sukhiFieldColors(),
        )
        Spacer(Modifier.height(Space.s3))
        PrimaryButton(if (busy) "送っています…" else "コードをメールで送る", enabled = who.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth(), onClick = { send() })
        Spacer(Modifier.height(Space.s2))
        Text("${i.domain} から、ログイン用のコードがメールで届きます。", color = Muted, style = MaterialTheme.typography.bodySmall)
    } else {
        Text("${sent.name.ifBlank { sent.handle }} さんのメールに、6文字のコードを送りました。", fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (sent.handle.isNotBlank()) Text(sent.handle, color = Muted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(Space.s3))
        fun finish() { if (code.isBlank() || busy) return; busy = true; scope.launch { vm.finishCode(code); busy = false } }
        OutlinedTextField(
            code, { code = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(6) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("コード") }, placeholder = { Text("ABC123") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onDone = { finish() }),
            shape = RoundedCornerShape(Radius.sm), colors = sukhiFieldColors(),
        )
        Spacer(Modifier.height(Space.s3))
        PrimaryButton(if (busy) "たしかめています…" else "ログイン", enabled = code.length == 6 && !busy, modifier = Modifier.fillMaxWidth(), onClick = { finish() })
        Spacer(Modifier.height(Space.s2))
        Text("メールにあるリンクは、パソコンのブラウザで入るときのものです。アプリではコードを入れてください。", color = Muted, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { code = ""; vm.forgetCode() }, contentPadding = PaddingValues(0.dp)) { Text("べつのアカウントにする", color = Accent) }
    }
}

/** A server as it introduces itself: its picture, name, a few lines, and whether it is sukhi. */
@Composable
private fun ServerCard(i: ServerInfo) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(Sheet).border(1.dp, Line, RoundedCornerShape(Radius.card)).padding(Space.s4)
        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // a picture that is missing or doesn't load leaves the star, not an empty square; a picture
            // sits on white, as icons are drawn for it (a dark "好" on clear would vanish in the dark)
            var broken by remember(i.thumbnail) { mutableStateOf(false) }
            val thumb = i.thumbnail?.takeIf { it.isNotBlank() && !broken }
            if (thumb != null) AsyncImage(thumb, null, contentScale = ContentScale.Crop, onError = { broken = true },
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(Radius.sm)).background(Color.White))
            else StarMark(48.dp, FillSoft, Muted)
            Spacer(Modifier.width(Space.s3))
            Column(Modifier.weight(1f)) {
                Text(i.title.ifBlank { i.domain }, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(i.domain, color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        val about = htmlToText(i.description)
        if (about.isNotBlank()) Text(about, color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = Space.s2))
        i.activeMonth?.takeIf { it > 0 }?.let { Text("この30日で $it 人", color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = Space.s1)) }
        // not sukhi: say once what won't be there, so its absence later isn't a surprise
        if (i.kind == MISSKEY) Text("Misskey 系のサーバーです。リアクションも MFM もそのまま使えます。投稿の編集と、ふたりの部屋はありません。", style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = Space.s2).clip(RoundedCornerShape(Radius.sm)).background(FillSoft).padding(Space.s2))
        else if (i.kind == HACKERSPUB) Text("Hackers' Pub のサーバーです。パスワードではなく、メールに届くコードで入ります。リアクションと投稿の編集は使えます。アンケートを出すことと、ふたりの部屋はありません。", style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = Space.s2).clip(RoundedCornerShape(Radius.sm)).background(FillSoft).padding(Space.s2))
        else if (!i.sukhi) Text("sukhi のサーバーではないので、リアクションを付けるなど、sukhi だけの機能は出ません。", style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = Space.s2).clip(RoundedCornerShape(Radius.sm)).background(FillSoft).padding(Space.s2))
    }
}
