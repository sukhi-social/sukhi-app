package social.sukhi.shell.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.background
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import kotlinx.coroutines.launch
import social.sukhi.shell.AppViewModel
import social.sukhi.shell.Feed
import social.sukhi.shell.data.*

private enum class Tab(val label: String) { Today("きょう"), Home("ホーム"), Rooms("ふたりの部屋"), Notifications("通知") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SukhiApp(vm: AppViewModel, openUrl: (String) -> Unit) {
    if (!vm.loggedIn) { Login(vm, openUrl); return }
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    val thread = vm.thread
    BackHandler(enabled = thread != null) { vm.thread = null }
    BackHandler(enabled = thread == null && tab != Tab.Today) { tab = Tab.Today }

    Scaffold(
        containerColor = Paper,
        bottomBar = {
            NavigationBar(containerColor = Paper) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t && thread == null,
                        onClick = { vm.thread = null; tab = t },
                        icon = { Icon(when (t) { Tab.Today -> Icons.Outlined.WbSunny; Tab.Home -> Icons.Outlined.Home; Tab.Rooms -> Icons.Outlined.Groups; Tab.Notifications -> Icons.Outlined.Notifications }, null) },
                        label = { Text(t.label, fontSize = 11.sp, maxLines = 1) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (thread == null && tab == Tab.Home) FloatingActionButton(onClick = { vm.composing = true to null }, containerColor = Accent, contentColor = androidx.compose.ui.graphics.Color.White) { Icon(Icons.Filled.Edit, "書く") }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val onReply = { s: Status -> vm.composing = true to s }
            when {
                thread != null -> ThreadScreen(vm, openUrl, onReply)
                tab == Tab.Today -> TodayScreen(vm, go = { tab = it }) 
                tab == Tab.Home -> FeedScreen("ホーム", vm.home) { s -> StatusCard(s, vm::openThread, onReply, vm::toggle, openUrl) }
                tab == Tab.Rooms -> FeedScreen("ふたりの部屋", vm.rooms) { c -> RoomRow(c) { c.last_status?.let(vm::openThread) } }
                else -> FeedScreen("通知", vm.notifications) { n -> NotificationRow(n) { n.status?.let(vm::openThread) } }
            }
        }
    }
    vm.composing?.let { (open, reply) -> if (open) Composer(vm, reply) { vm.composing = null } }
}

@Composable
private fun TopTitle(title: String) {
    Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Accent, modifier = Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp))
    HorizontalDivider(color = Line)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> FeedScreen(title: String, feed: Feed<T>, row: @Composable (T) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(state, feed.items.size) {
        snapshotFlowLast(state) { if (it >= feed.items.size - 4) feed.more() }
    }
    Column(Modifier.fillMaxSize()) {
        TopTitle(title)
        PullToRefreshBox(isRefreshing = feed.loading && feed.items.isEmpty() || feed.loading && state.firstVisibleItemIndex == 0, onRefresh = feed::refresh, modifier = Modifier.weight(1f)) {
            LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
                items(feed.items, key = { feed.keyOf(it) }) { row(it) }
                item {
                    when {
                        feed.error != null -> Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("読み込めませんでした", color = Muted); TextButton(onClick = { if (feed.items.isEmpty()) feed.refresh() else feed.more() }) { Text("もういちど", color = Accent) }
                        }
                        feed.loading && feed.items.isNotEmpty() -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator(color = Accent, modifier = Modifier.size(24.dp)) }
                        feed.ended && feed.items.isNotEmpty() -> Text("ここまで", color = Muted, modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
    }
}

private suspend fun snapshotFlowLast(state: LazyListState, f: (Int) -> Unit) {
    androidx.compose.runtime.snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { f(it) }
}

@Composable
private fun TodayScreen(vm: AppViewModel, go: (Tab) -> Unit) {
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val greet = when (hour) { in 4..10 -> "おはようございます"; in 11..17 -> "こんにちは"; else -> "こんばんは" }
    val unread = vm.notifications.items.size
    Column(Modifier.fillMaxSize()) {
        TopTitle("sukhi.social")
        Column(Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
            Text(greet, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            vm.me?.let { Text(it.name, color = Muted, modifier = Modifier.padding(top = 4.dp)) }
            Spacer(Modifier.height(20.dp))
            Text("何をしますか", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        TodayRow(Icons.Outlined.Home, "ホーム", "投稿を読む") { go(Tab.Home) }
        TodayRow(Icons.Outlined.Edit, "書く", "投稿を書く") { vm.composing = true to null }
        TodayRow(Icons.Outlined.Notifications, "通知", if (unread > 0) "新しい反応があります" else "反応してくれた人") { go(Tab.Notifications) }
        TodayRow(Icons.Outlined.Groups, "ふたりの部屋", "二人だけで話す") { go(Tab.Rooms) }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = vm::logout, modifier = Modifier.padding(8.dp)) { Text("ログアウト", color = Muted) }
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
            Text(other?.name ?: "(だれか)", fontWeight = if (c.unread) FontWeight.Bold else FontWeight.Normal)
            Text(c.last_status?.let { htmlToText(it.content) }.orEmpty(), color = Muted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (c.unread) Box(Modifier.size(10.dp).background(Accent, androidx.compose.foundation.shape.CircleShape))
    }
    HorizontalDivider(color = Line)
}

@Composable
private fun NotificationRow(n: Notification, click: () -> Unit) {
    val what = when (n.type) {
        "favourite" -> "があなたの投稿をお気に入りにしました"; "reblog" -> "があなたの投稿をブーストしました"
        "follow" -> "があなたをフォローしました"; "mention" -> "があなたに返信しました"; "follow_request" -> "がフォローをリクエストしました"
        "poll" -> "の投票が終わりました"; else -> "から通知があります"
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp)) {
        Avatar(n.account.avatar, 40)
        Spacer(Modifier.width(12.dp))
        Column {
            Text("${n.account.name} $what", fontWeight = FontWeight.SemiBold)
            n.status?.let { Text(htmlToText(it.content), color = Muted, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)) }
            Text(ago(n.created_at), color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
    HorizontalDivider(color = Line)
}

@Composable
private fun ThreadScreen(vm: AppViewModel, openUrl: (String) -> Unit, onReply: (Status) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.thread = null }) { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, "もどる") }
            Text("投稿", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        HorizontalDivider(color = Line)
        LazyColumn(Modifier.fillMaxSize()) {
            items(vm.threadItems, key = { it.id }) { s -> StatusCard(s, { if (it.id != vm.thread?.id) vm.openThread(it) }, onReply, vm::toggle, openUrl, inThread = true) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Composer(vm: AppViewModel, reply: Status?, close: () -> Unit) {
    var text by remember { mutableStateOf(reply?.let { "@${it.account.acct} " } ?: "") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = close, containerColor = Paper) {
        Column(Modifier.padding(16.dp).navigationBarsPadding().imePadding()) {
            reply?.let { Text("${it.account.name} に返信", color = Muted, fontSize = 13.sp) }
            OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp), placeholder = { Text("いまどうしてる？") })
            err?.let { Text(it, color = androidx.compose.ui.graphics.Color(0xFFB3261E), fontSize = 13.sp) }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = close) { Text("やめる", color = Muted) }
                Button(enabled = text.isNotBlank() && !busy, onClick = {
                    busy = true; err = null
                    vm.send(text, reply) { e -> busy = false; if (e == null) close() else err = e }
                }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) { Text(if (busy) "送っています" else "送る") }
            }
        }
    }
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
        vm.loginError?.let { Text(it, color = androidx.compose.ui.graphics.Color(0xFFB3261E), fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp)) }
    }
}
