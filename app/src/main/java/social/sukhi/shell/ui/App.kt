package social.sukhi.shell.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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

private enum class Tab(val label: String) { Today("きょう"), Home("ホーム"), Rooms("ふたりの部屋"), Notifications("通知") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SukhiApp(vm: AppViewModel, openUrl: (String) -> Unit) {
    if (!vm.loggedIn) { Login(vm, openUrl); return }
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    val top = vm.stack.lastOrNull()
    val snack = remember { SnackbarHostState() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val askNotify = { if (Build.VERSION.SDK_INT >= 33 && !Poller.canShow(ctx)) perm.launch(Manifest.permission.POST_NOTIFICATIONS) }
    LaunchedEffect(vm.loggedIn) { if (vm.notifyEnabled) askNotify() }

    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(life) { life.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.resumed() } }
    LaunchedEffect(vm.toast) { vm.toast?.let { snack.showSnackbar(it); vm.toast = null } }
    LaunchedEffect(tab, vm.notifications.items.firstOrNull()?.id) { if (tab == Tab.Notifications && top == null) vm.markNotificationsSeen() }

    BackHandler(enabled = top != null) { vm.pop() }
    BackHandler(enabled = top == null && tab != Tab.Today) { tab = Tab.Today }

    Scaffold(
        containerColor = Paper,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (top !is Screen.Viewer) NavigationBar(containerColor = Paper) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t && top == null,
                        onClick = { vm.stack.clear(); tab = t },
                        icon = {
                            val icon = when (t) { Tab.Today -> Icons.Outlined.WbSunny; Tab.Home -> Icons.Outlined.Home; Tab.Rooms -> Icons.Outlined.Groups; Tab.Notifications -> Icons.Outlined.Notifications }
                            if (t == Tab.Notifications && vm.unread > 0 && tab != t) BadgedBox({ Badge(containerColor = Accent) { Text("${minOf(vm.unread, 99)}") } }) { Icon(icon, null) } else Icon(icon, null)
                        },
                        label = { Text(t.label, fontSize = 11.sp, maxLines = 1) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (top == null && tab == Tab.Home) FloatingActionButton(onClick = { vm.compose() }, containerColor = Accent, contentColor = Color.White) { Icon(Icons.Filled.Edit, "書く") }
        },
    ) { pad ->
        Box(Modifier.padding(if (top is Screen.Viewer) PaddingValues() else pad).fillMaxSize()) {
            when (top) {
                is Screen.Thread -> ThreadScreen(vm, top.status, openUrl)
                is Screen.Profile -> ProfileScreen(vm, top.account, openUrl)
                is Screen.Tag -> { val f = remember(top.name) { vm.feed<Status>({ it.id }) { c -> vm.api.tagTimeline(top.name, c) } }; StatusFeedScreen(vm, "#${top.name}", f, openUrl) }
                Screen.Search -> SearchScreen(vm, openUrl)
                Screen.Bookmarks -> { val f = remember { vm.feed<Status>({ it.id }) { c -> vm.api.bookmarks(c) } }; StatusFeedScreen(vm, "ブックマーク", f, openUrl, "ブックマークはまだありません") }
                Screen.Favourites -> { val f = remember { vm.feed<Status>({ it.id }) { c -> vm.api.favourites(c) } }; StatusFeedScreen(vm, "お気に入り", f, openUrl, "お気に入りはまだありません") }
                Screen.Settings -> SettingsScreen(vm, openUrl, askNotify)
                is Screen.Viewer -> ViewerScreen(vm, top)
                null -> when (tab) {
                    Tab.Today -> TodayScreen(vm, go = { tab = it })
                    Tab.Home -> HomeScreen(vm, openUrl)
                    Tab.Rooms -> { LaunchedEffect(Unit) { vm.rooms.refresh() }; Column { TopBar("ふたりの部屋", null); FeedList(vm.rooms, Modifier.weight(1f), empty = "まだ部屋はありません") { c -> RoomRow(c) { c.last_status?.let(vm::openThread) } } } }
                    Tab.Notifications -> NotificationsScreen(vm)
                }
            }
        }
    }
    vm.composing?.let { Composer(vm, it) { vm.composing = null } }
}

@Composable
private fun HomeScreen(vm: AppViewModel, openUrl: (String) -> Unit) {
    var kind by rememberSaveable { mutableIntStateOf(0) }
    val feed = when (kind) { 0 -> vm.home; 1 -> vm.local; else -> vm.federated }
    LaunchedEffect(kind) { feed.ensure() }
    Column(Modifier.fillMaxSize()) {
        TopBar("ホーム", null) { IconButton({ vm.push(Screen.Search) }) { Icon(Icons.Outlined.Search, "さがす", tint = Muted) } }
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ホーム", "ローカル", "みんな").forEachIndexed { i, t -> FilterChip(kind == i, { kind = i }, { Text(t) }) }
        }
        FeedList(feed, Modifier.weight(1f)) { StatusCard(it, vm, openUrl) }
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
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!vm.mentionsOnly, { vm.chooseMentionsOnly(false) }, { Text("すべて") })
            FilterChip(vm.mentionsOnly, { vm.chooseMentionsOnly(true) }, { Text("返信") })
        }
        FeedList(vm.notifications, Modifier.weight(1f), empty = "まだ通知はありません") { n -> NotificationRow(n, unread = idNewer(n.id, seenAtOpen), vm) }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, containerColor = Paper,
        title = { Text("通知をすべて消しますか") },
        confirmButton = { TextButton({ confirm = false; vm.clearNotifications() }) { Text("消す", color = Color(0xFFB3261E)) } },
        dismissButton = { TextButton({ confirm = false }) { Text("やめる", color = Muted) } },
    )
}

@Composable
private fun TodayScreen(vm: AppViewModel, go: (Tab) -> Unit) {
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val greet = when (hour) { in 4..10 -> "おはようございます"; in 11..17 -> "こんにちは"; else -> "こんばんは" }
    val unread = vm.unread
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("sukhi.social", null)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
            Text(greet, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            vm.me?.let { EmojiText(it.name, it.emojis, color = Muted, modifier = Modifier.padding(top = 4.dp)) }
            Spacer(Modifier.height(20.dp))
            Text("何をしますか", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        TodayRow(Icons.Outlined.Home, "ホーム", "投稿を読む") { go(Tab.Home) }
        TodayRow(Icons.Outlined.Edit, "書く", "投稿を書く") { vm.compose() }
        TodayRow(Icons.Outlined.Notifications, "通知", if (unread > 0) "新しい反応が ${unread} 件あります" else "反応してくれた人") { go(Tab.Notifications) }
        TodayRow(Icons.Outlined.Groups, "ふたりの部屋", "二人だけで話す") { go(Tab.Rooms) }
        TodayRow(Icons.Outlined.Search, "さがす", "ひと・ことば・タグ") { vm.push(Screen.Search) }
        TodayRow(Icons.Outlined.BookmarkBorder, "ブックマーク", "あとで読む") { vm.push(Screen.Bookmarks) }
        TodayRow(Icons.Outlined.StarBorder, "お気に入り", "星をつけた投稿") { vm.push(Screen.Favourites) }
        vm.me?.let { me -> TodayRow(Icons.Outlined.Person, "プロフィール", "@${me.acct}") { vm.openProfile(me) } }
        TodayRow(Icons.Outlined.Settings, "設定", "通知・公開範囲・ログアウト") { vm.push(Screen.Settings) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun TodayRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(16.dp))
        Column { Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold); Text(sub, color = Muted) }
    }
    HorizontalDivider(color = Line, modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun RoomRow(c: Conversation, click: () -> Unit) {
    val other = c.accounts.firstOrNull()
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(other?.avatar.orEmpty())
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            EmojiText(other?.name ?: "(だれか)", other?.emojis.orEmpty(), fontWeight = if (c.unread) FontWeight.Bold else FontWeight.Normal)
            Text(c.last_status?.let { htmlToText(it.content) }.orEmpty(), color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (c.unread) Box(Modifier.size(10.dp).background(Accent, CircleShape))
    }
    HorizontalDivider(color = Line)
}

@Composable
private fun NotificationRow(n: Notification, unread: Boolean, vm: AppViewModel) {
    val (icon, what) = when (n.type) {
        "favourite" -> Icons.Filled.Star to "があなたの投稿をお気に入りにしました"
        "reblog" -> Icons.Filled.Repeat to "があなたの投稿をブーストしました"
        "follow" -> Icons.Filled.PersonAdd to "があなたをフォローしました"
        "mention" -> Icons.Filled.ChatBubble to "があなたに返信しました"
        "follow_request" -> Icons.Filled.PersonAdd to "がフォローをリクエストしました"
        "poll" -> Icons.Filled.Poll to "の投票が終わりました"
        "update" -> Icons.Filled.Edit to "が投稿を編集しました"
        "status" -> Icons.Filled.Notifications to "が投稿しました"
        else -> Icons.Filled.Notifications to "から通知があります"
    }
    val open = { if (n.status != null) vm.openThread(n.status) else vm.openProfile(n.account) }
    Row(Modifier.fillMaxWidth().background(if (unread) Chip else Color.Transparent).clickable(onClick = open).padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)) {
        Box {
            Avatar(n.account.avatar, 40) { vm.openProfile(n.account) }
            Icon(icon, null, tint = Color.White, modifier = Modifier.align(Alignment.BottomEnd).size(18.dp).background(Accent, CircleShape).padding(3.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row { EmojiText(n.account.name, n.account.emojis, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false)); Text(" $what", fontWeight = FontWeight.SemiBold, maxLines = 2) }
            n.status?.let { Text(htmlToText(it.content), color = Muted, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)) }
            Text(ago(n.created_at), color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            if (n.type == "follow_request") Row {
                Button({ vm.answerFollowRequest(n, true) }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) { Text("許可") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton({ vm.answerFollowRequest(n, false) }) { Text("断る", color = Muted) }
            }
        }
        IconButton({ vm.dismiss(n) }, Modifier.size(36.dp)) { Icon(Icons.Filled.Close, "消す", tint = Muted, modifier = Modifier.size(16.dp)) }
    }
    HorizontalDivider(color = Line)
}

@Composable
private fun Login(vm: AppViewModel, openUrl: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("sukhi.social", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Accent)
        Spacer(Modifier.height(8.dp))
        Text("ブラウザでログインして、この端末に入ります", color = Muted)
        Spacer(Modifier.height(28.dp))
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch { vm.beginLogin()?.let(openUrl); busy = false }
        }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) { Text("ログイン") }
        vm.loginError?.let { Text(it, color = Color(0xFFB3261E), fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp)) }
    }
}
