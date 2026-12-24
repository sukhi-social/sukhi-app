@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package social.sukhi.shell.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import social.sukhi.shell.AppViewModel
import social.sukhi.shell.Feed
import social.sukhi.shell.Screen
import social.sukhi.shell.data.*

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, statusBar: Boolean = true, actions: @Composable RowScope.() -> Unit = {}) {
    // The roof: plain ink and bold, as the web's name in the bar. The orange is kept for what you press.
    Row(Modifier.fillMaxWidth().background(Paper).let { if (statusBar) it.statusBarsPadding() else it }.heightIn(min = 56.dp).padding(start = if (onBack != null) Space.s1 else Space.s4, end = Space.s1),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "もどる", tint = Ink) }
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = if (bigText) 2 else 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
    Hairline()
}

/**
 * A feed as a column that pulls to refresh and shows its state at the bottom. It does not load more
 * by itself on purpose: the next page comes when you press "もっと読む", so a list has an end you
 * can reach and leave.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> FeedList(feed: Feed<T>, modifier: Modifier = Modifier, header: (LazyListScope.() -> Unit)? = null, empty: String = "まだなにもありません",
                 state: LazyListState = rememberLazyListState(), row: @Composable (T) -> Unit) {
    PullToRefreshBox(isRefreshing = feed.loading && (feed.items.isEmpty() || state.firstVisibleItemIndex == 0), onRefresh = feed::refresh, modifier = modifier) {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
            header?.invoke(this)
            items(feed.items, key = { feed.keyOf(it) }) { row(it) }
            item {
                when {
                    feed.error != null -> Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("読み込めませんでした", color = Muted)
                        Text(feed.error.orEmpty(), color = Muted, fontSize = 12.sp, maxLines = 2)
                        TextButton(onClick = { if (feed.items.isEmpty()) feed.refresh() else feed.more() }) { Text("もういちど", color = Accent) }
                    }
                    feed.loading && feed.items.isNotEmpty() -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator(color = Accent, modifier = Modifier.size(24.dp)) }
                    feed.loaded && feed.items.isEmpty() -> Text(empty, color = Muted, modifier = Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center)
                    feed.ended && feed.items.isNotEmpty() -> Text("ここまで", color = Muted, modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center)
                    feed.items.isNotEmpty() -> Box(Modifier.fillMaxWidth().padding(Space.s6), Alignment.Center) { QuietButton("もっと読む", feed::more) }
                }
            }
        }
    }
}

/** A quiet line across a list: where the new part ends, or where you were. */
@Composable
fun MarkLine(text: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.s4, vertical = Space.s2), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = SukhiTheme.colors.borderStrong)
        Text(text, color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = Space.s2))
        HorizontalDivider(Modifier.weight(1f), color = SukhiTheme.colors.borderStrong)
    }
}

@Composable
fun StatusFeedScreen(vm: AppViewModel, title: String, feed: Feed<Status>, openUrl: (String) -> Unit, empty: String = "まだなにもありません") {
    LaunchedEffect(feed) { feed.ensure() }
    Column(Modifier.fillMaxSize()) {
        TopBar(title, vm::pop)
        FeedList(feed, Modifier.weight(1f), empty = empty) { StatusCard(it, vm, openUrl) }
    }
}

@Composable
fun ThreadScreen(vm: AppViewModel, s: Status, openUrl: (String) -> Unit) {
    val items = remember(s.id) { mutableStateListOf(s) }
    var focus by remember(s.id) { mutableIntStateOf(0) }
    val state = rememberLazyListState()
    LaunchedEffect(s.id) {
        // The post we were handed may be a bare copy: a notification's comes without its counts,
        // your marks or its reactions. Ask for the post itself beside the thread, and use that.
        val fresh = async { runCatching { vm.api.status(s.id) }.getOrNull() }
        runCatching { vm.api.context(s.id) }.onSuccess { c ->
            items.clear(); items.addAll(c.ancestors + s + c.descendants); focus = c.ancestors.size
            if (focus > 0) state.scrollToItem(focus)
        }
        fresh.await()?.let { f -> val i = items.indexOfFirst { it.id == f.id }; if (i >= 0) items[i] = f }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("投稿", vm::pop)
        LazyColumn(Modifier.fillMaxSize(), state = state) {
            items(items, key = { it.id }) { x -> StatusCard(x, vm, openUrl, inThread = x.id == s.id) }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }
}

/**
 * An article, read whole in the app: its title, who wrote it and when, each language it is in,
 * and the text. Below, its post, for the replies and reactions. If it can't be had, the browser.
 */
@Composable
fun ArticleScreen(vm: AppViewModel, at: Screen.Article, openUrl: (String) -> Unit) {
    val key = at.id ?: at.url.orEmpty()
    var doc by remember(key) { mutableStateOf(at.url?.let { vm.articles[it] }) }
    var failed by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        if (doc != null) return@LaunchedEffect
        doc = runCatching { vm.api.article(at.id, at.url) }.getOrNull()
        failed = doc == null
    }
    val d = doc
    var lang by remember(key, d) { mutableStateOf(d?.language) }
    Column(Modifier.fillMaxSize()) {
        TopBar("記事", vm::pop) {
            val link = d?.post?.url ?: at.url
            if (link != null) IconButton(onClick = { openUrl(link) }) { Icon(Icons.Outlined.OpenInBrowser, "ブラウザでひらく", tint = Muted) }
        }
        when {
            d != null -> {
                val v = d.versions.firstOrNull { it.language == lang }
                val title = v?.title ?: d.title
                val body = v?.content ?: d.content
                val onLink = remember(d.post) { linkHandler(d.post, vm, openUrl) }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.s4, vertical = Space.s3)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                    Spacer(Modifier.height(Space.s3))
                    Row(Modifier.fillMaxWidth().clickable { vm.openProfile(d.post.account) }, verticalAlignment = Alignment.CenterVertically) {
                        Avatar(d.post.account.avatar)
                        Spacer(Modifier.width(Space.s3))
                        Column(Modifier.weight(1f)) {
                            EmojiText(d.post.account.name, d.post.account.emojis, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("@${d.post.account.acct}・${ago(d.post.created_at)}", color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (d.versions.size > 1) Languages(d.versions, lang) { lang = it }
                    Spacer(Modifier.height(Space.s4))
                    ArticleBody(body, lang ?: d.language, d.post.emojis, onLink)
                    Spacer(Modifier.height(Space.s5))
                    QuietButton("返信とリアクションを見る", { vm.openThread(d.post) }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(80.dp))
                }
            }
            failed -> Column(Modifier.fillMaxWidth().padding(Space.s5)) {
                Text("この記事を、アプリでは読めませんでした。", color = Muted)
                at.url?.let { u -> TextButton(onClick = { vm.pop(); openUrl(u) }, contentPadding = PaddingValues(0.dp)) { Text("ブラウザでひらく", color = Accent) } }
            }
            else -> Box(Modifier.fillMaxWidth().padding(Space.s6), Alignment.Center) { CircularProgressIndicator(color = Accent) }
        }
    }
}

@Composable
fun ProfileScreen(vm: AppViewModel, start: Account, openUrl: (String) -> Unit) {
    var account by remember(start.id) { mutableStateOf(start) }
    var rel by remember(start.id) { mutableStateOf<Relationship?>(null) }
    var tab by rememberSaveable(start.id) { mutableIntStateOf(0) }
    val mine = vm.me?.id == start.id
    val feeds = remember(start.id) { listOf("posts", "all", "media").map { k -> vm.feed<Status>({ it.id }) { c -> vm.api.accountStatuses(start.id, k, c) } } }
    LaunchedEffect(start.id) {
        runCatching { account = vm.api.account(start.id) }
        if (!mine) runCatching { rel = vm.api.relationship(start.id) }
    }
    LaunchedEffect(tab, start.id) { feeds[tab].ensure() }
    val onLink = remember(account) { { url: String -> openUrl(url) } }
    Column(Modifier.fillMaxSize()) {
        val ask = remember(start.id) { SafetyAsk() }
        TopBar("@${account.acct}", vm::pop) {
            if (mine) IconButton({ vm.push(Screen.Settings) }) { Icon(Icons.Outlined.Settings, "設定", tint = Muted) }
            else Box {
                var menu by remember { mutableStateOf(false) }
                IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "メニュー", tint = Muted) }
                DropdownMenu(menu, { menu = false }) { SafetyMenuItems(vm, account, rel, ask, closeMenu = { menu = false }) { rel = it } }
            }
        }
        SafetyDialogs(vm, ask) { rel = it }
        FeedList(feeds[tab], Modifier.weight(1f), empty = "投稿はありません", header = {
            item {
                Column {
                    Box(Modifier.fillMaxWidth().height(110.dp).background(Chip)) {
                        if (account.header.isNotBlank()) AsyncImage(account.header, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Row(Modifier.padding(horizontal = 16.dp).offset(y = (-28).dp), verticalAlignment = Alignment.Bottom) {
                        Box(Modifier.background(Paper, Radius.avatar).padding(3.dp)) { Avatar(account.avatar, 72) }
                        Spacer(Modifier.weight(1f))
                        if (!mine) {
                            val r = rel
                            val on = r?.following == true || r?.requested == true
                            val label = when { r?.following == true -> "フォロー中"; r?.requested == true -> "リクエスト済み"; else -> "フォロー" }
                            if (r?.blocking == true) QuietButton("ブロックを解く", { vm.block(account, false) { rel = it } }, Modifier.padding(bottom = Space.s1))
                            else if (on) QuietButton(label, { vm.follow(account, false) { rel = it } }, Modifier.padding(bottom = Space.s1), enabled = r != null)
                            else PrimaryButton(label, { vm.follow(account, true) { rel = it } }, Modifier.padding(bottom = Space.s1), enabled = r != null)
                        }
                    }
                    Column(Modifier.padding(horizontal = 16.dp).offset(y = (-20).dp)) {
                        EmojiText(account.name, account.emojis, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                        FlowRow(verticalArrangement = Arrangement.Center) {
                            Text("@${account.acct}", color = Muted, fontSize = 14.sp)
                            if (rel?.followed_by == true) Text("　フォローされています", color = Muted, fontSize = 12.sp)
                            if (account.locked) Icon(Icons.Outlined.Lock, null, tint = Muted, modifier = Modifier.padding(start = 6.dp).size(14.dp))
                        }
                        if (account.note.isNotBlank()) { Spacer(Modifier.height(8.dp)); RichBody(account.note, account.emojis, onLink) }
                        val big = bigText
                        account.fields.filter { it.name.isNotBlank() }.forEach { f ->
                            // large text: the label goes above its value instead of in a narrow column beside it
                            if (big) Column(Modifier.padding(top = 6.dp)) {
                                Text(f.name, color = Muted, fontSize = 13.sp)
                                RichBody(f.value, account.emojis, onLink)
                            } else Row(Modifier.padding(top = 6.dp)) {
                                Text(f.name, color = Muted, fontSize = 13.sp, modifier = Modifier.width(88.dp))
                                Box(Modifier.weight(1f)) { RichBody(f.value, account.emojis, onLink) }
                            }
                        }
                        FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text("${account.statuses_count} 投稿", fontSize = 13.sp, color = Muted)
                            Text("${account.following_count} フォロー", fontSize = 13.sp, color = Muted)
                            Text("${account.followers_count} フォロワー", fontSize = 13.sp, color = Muted)
                        }
                    }
                    TabRow(tab, containerColor = Paper, contentColor = Accent, modifier = Modifier.offset(y = (-8).dp)) {
                        listOf("投稿", "返信つき", "メディア").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
                    }
                }
            }
        }) { StatusCard(it, vm, openUrl) }
    }
}

@Composable
fun SearchScreen(vm: AppViewModel, openUrl: (String) -> Unit) {
    var q by rememberSaveable { mutableStateOf(vm.searchFor.orEmpty()) }
    var result by remember { mutableStateOf<SearchResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val go = {
        if (q.isNotBlank()) { busy = true; err = null
            scope.launch { try { result = vm.api.search(q.trim()) } catch (e: Exception) { err = e.message } finally { busy = false } } }
    }
    // opened from an MFM search box: search at once for its words
    LaunchedEffect(Unit) { if (vm.searchFor != null) { vm.searchFor = null; go() } }
    Column(Modifier.fillMaxSize()) {
        TopBar("さがす", vm::pop)
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(Space.s3), singleLine = true, placeholder = { Text("ひと・ことば・#タグ") },
            shape = androidx.compose.foundation.shape.RoundedCornerShape(Radius.sm), colors = sukhiFieldColors(),
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { go() }))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
        err?.let { Text(it, color = Muted, modifier = Modifier.padding(16.dp)) }
        val r = result
        LazyColumn(Modifier.fillMaxSize()) {
            if (r != null) {
                if (r.accounts.isEmpty() && r.hashtags.isEmpty() && r.statuses.isEmpty() && !busy) item { Text("見つかりませんでした", color = Muted, modifier = Modifier.padding(24.dp)) }
                if (r.accounts.isNotEmpty()) { item { Section("ひと") }; items(r.accounts, key = { "a" + it.id }) { a -> AccountRow(a) { vm.openProfile(a) } } }
                if (r.hashtags.isNotEmpty()) { item { Section("タグ") }; items(r.hashtags, key = { "t" + it.name }) { t ->
                    Text("#${t.name}", Modifier.fillMaxWidth().clickable { vm.openTag(t.name) }.padding(Space.s4), color = Accent); Hairline() } }
                if (r.statuses.isNotEmpty()) { item { Section("投稿") }; items(r.statuses, key = { "s" + it.id }) { StatusCard(it, vm, openUrl) } }
            }
        }
    }
}

@Composable
private fun Section(t: String) = SectionHead(t)

@Composable
fun AccountRow(a: Account, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(a.avatar, 44)
        Spacer(Modifier.width(12.dp))
        Column {
            EmojiText(a.name, a.emojis, fontWeight = FontWeight.Bold)
            Text("@${a.acct}", color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Hairline()
}

@Composable
fun SettingsScreen(vm: AppViewModel, openUrl: (String) -> Unit, askNotify: () -> Unit) {
    val ctx = LocalContext.current
    var vMenu by remember { mutableStateOf(false) }
    val names = mapOf("public" to "公開", "unlisted" to "未収載", "private" to "フォロワーのみ", "direct" to "指名した人だけ")
    // The rows grew past one screen (more so with large text), so the whole page scrolls.
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("設定", vm::pop)
        vm.me?.let { me ->
            Row(Modifier.fillMaxWidth().clickable { vm.openProfile(me) }.padding(Space.s4), verticalAlignment = Alignment.CenterVertically) {
                Avatar(me.avatar, 48); Spacer(Modifier.width(Space.s3))
                Column { EmojiText(me.name, me.emojis, fontWeight = FontWeight.Bold); Text("@${me.acct}", color = Muted, style = MaterialTheme.typography.bodyMedium) }
            }
            Hairline()
        }
        ChoiceRow(null, "通知をとどける", "アプリを閉じていても15分ごとに確かめます", { val on = !vm.notifyEnabled; vm.chooseNotify(on); if (on) askNotify() }) {
            Switch(vm.notifyEnabled, { on -> vm.chooseNotify(on); if (on) askNotify() }, colors = sukhiSwitchColors())
        }
        if (vm.notifyEnabled) {
            val act = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
            val dist = remember(vm.pushOn) { social.sukhi.shell.notify.Push.current(act ?: return@remember null)?.let { social.sukhi.shell.notify.Push.label(act, it) } }
            val sub = when {
                vm.pushOn && dist != null -> "${dist}で、返信とフォローのリクエストをすぐに届けます"
                else -> "返信とフォローのリクエストだけ、ntfy などの配信アプリで、すぐに届けます"
            }
            ChoiceRow(null, "すぐに届ける", sub, { act?.let { vm.choosePush(it, !vm.pushOn) } }) {
                Switch(vm.pushOn, { on -> act?.let { vm.choosePush(it, on) } }, colors = sukhiSwitchColors())
            }
        }
        AppIconRow(vm)
        ChoiceRow(null, "配信の時系列を表示しない", "投稿が外へ出ていくようすを、下に出しません。この端末だけの設定です。", { vm.chooseDeliveryOff(!vm.deliveryOff) }) {
            Switch(vm.deliveryOff, { vm.chooseDeliveryOff(it) }, colors = sukhiSwitchColors())
        }
        Box {
            ChoiceRow(null, "投稿の公開範囲", names[vm.defaultVisibility] ?: vm.defaultVisibility, { vMenu = true })
            DropdownMenu(vMenu, { vMenu = false }) { names.forEach { (k, v) -> DropdownMenuItem(text = { Text(v) }, onClick = { vm.chooseVisibility(k); vMenu = false }) } }
        }
        ChoiceRow(null, "ミュート・ブロック", "している人の一覧と、解くところ", { vm.push(Screen.Muted) })
        ChoiceRow(null, "アカウントの設定をブラウザで開く", hostOf(vm.server), { openUrl("${vm.server}/settings/profile") })
        if (vm.limits.sukhi) ChoiceRow(null, "訳の設定をブラウザで開く", "読めることば・学んでいることば・訳し役", { openUrl("${vm.server}/settings/translation") })
        ChoiceRow(null, if (vm.accounts.size > 1) "このアカウントからログアウト" else "ログアウト",
            if (vm.accounts.size > 1) "ほかのアカウントに切り替わります" else null, { vm.logout() }, titleColor = Danger)
        val v = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() }
        Text("sukhi $v", color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(Space.s4))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ViewerScreen(vm: AppViewModel, v: Screen.Viewer) {
    val pager = rememberPagerState(v.index.coerceIn(0, (v.media.size - 1).coerceAtLeast(0))) { v.media.size }
    var zoomed by remember { mutableStateOf(false) }
    // Lies over the screen below, so it takes every touch that its own parts don't use.
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed) { page ->
            val m = v.media[page]
            when (m.type) {
                "video", "gifv", "audio" -> VideoPage(m, active = pager.currentPage == page)
                else -> ZoomImage(m) { zoomed = it }
            }
        }
        IconButton(vm::pop, Modifier.statusBarsPadding().padding(8.dp).background(Color(0x66000000), CircleShape)) { Icon(Icons.Filled.Close, "閉じる", tint = Color.White) }
        val m = v.media.getOrNull(pager.currentPage)
        Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp)) {
            if (v.media.size > 1) Text("${pager.currentPage + 1} / ${v.media.size}", color = Color.White, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            if (!m?.description.isNullOrBlank()) Text(m?.description.orEmpty(), color = Color.White, fontSize = 14.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp).background(Color(0x88000000), androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).padding(8.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ZoomImage(m: Media, onZoom: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val tf = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 6f)
        off = if (scale <= 1f) androidx.compose.ui.geometry.Offset.Zero else off + pan
        onZoom(scale > 1.01f)
    }
    AsyncImage(m.url.ifBlank { m.preview_url }, m.description, contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize().transformable(tf, canPan = { scale > 1f })
            .graphicsLayer(scaleX = scale, scaleY = scale, translationX = off.x, translationY = off.y))
}

@Composable
private fun VideoPage(m: Media, active: Boolean) {
    val ctx = LocalContext.current
    val player = remember(m.id) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(m.url)); prepare()
            if (m.type == "gifv") { repeatMode = Player.REPEAT_MODE_ONE; volume = 0f }
        }
    }
    // "Remove animations" on the phone: nothing moves until you press play, a GIF included, so it
    // gets the controls a GIF otherwise goes without. As on the web, which never starts one by itself.
    val still = remember(m.id) { !android.animation.ValueAnimator.areAnimatorsEnabled() }
    LaunchedEffect(active) { if (!active) player.playWhenReady = false else if (!still) player.playWhenReady = true }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView({ PlayerView(it).apply { this.player = player; useController = m.type != "gifv" || still; if (m.type == "audio") controllerShowTimeoutMs = 0 } }, Modifier.fillMaxSize())
}

/** The people you muted or blocked, each with a way to undo it. */
@Composable
fun MutedScreen(vm: AppViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val feeds = remember { listOf(vm.feed<Account>({ it.id }) { c -> vm.api.mutes(c) }, vm.feed<Account>({ it.id }) { c -> vm.api.blocks(c) }) }
    LaunchedEffect(tab) { feeds[tab].ensure() }
    Column(Modifier.fillMaxSize()) {
        TopBar("ミュート・ブロック", vm::pop)
        SukhiTabs(listOf("ミュート", "ブロック"), tab, { tab = it })
        Hairline()
        FeedList(feeds[tab], Modifier.weight(1f), empty = if (tab == 0) "ミュートしている人はいません" else "ブロックしている人はいません") { a ->
            Row(Modifier.fillMaxWidth().clickable { vm.openProfile(a) }.padding(start = Space.s4, end = Space.s3, top = Space.s3, bottom = Space.s3), verticalAlignment = Alignment.CenterVertically) {
                Avatar(a.avatar, 40)
                Spacer(Modifier.width(Space.s3))
                Column(Modifier.weight(1f)) {
                    EmojiText(a.name, a.emojis, fontWeight = FontWeight.Bold)
                    Text("@${a.acct}", color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                QuietButton("解く", {
                    val f = feeds[tab]
                    val done: (Relationship) -> Unit = { f.remove { it.id == a.id } }
                    if (tab == 0) vm.mute(a, false, done) else vm.block(a, false, done)
                })
            }
            Hairline()
        }
    }
}

/** "ホーム画面のアイコン": the three icons side by side, as they will look, the one in use marked. */
@Composable
private fun AppIconRow(vm: AppViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var icon by remember { mutableStateOf(social.sukhi.shell.AppIcon.current(ctx)) }
    var open by remember { mutableStateOf(false) }
    ChoiceRow(null, "ホーム画面のアイコン", icon.label, { open = true }) { IconPreview(icon, 32.dp) }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("ホーム画面のアイコン") },
        text = {
            Column {
                Text("ホーム画面に出るまで、少しかかることがあります。", color = Muted, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(Space.s3))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s3), verticalArrangement = Arrangement.spacedBy(Space.s2)) {
                    social.sukhi.shell.AppIcon.entries.forEach { a ->
                        val on = a == icon
                        Column(
                            Modifier.clip(RoundedCornerShape(Radius.sm))
                                .background(if (on) FillActive else Color.Transparent)
                                .selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton) {
                                    if (!on) { social.sukhi.shell.AppIcon.choose(ctx, a); icon = a; vm.toast = "アイコンを「${a.label}」にしました" }
                                    open = false
                                }
                                .padding(Space.s2),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            IconPreview(a, 56.dp)
                            Spacer(Modifier.height(Space.s1))
                            Text(a.label, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("とじる", color = Muted) } },
        containerColor = Sheet,
    )
}

/** The icon drawn as the launcher would: its ground in a circle, and the star of ic_fg. */
@Composable
private fun IconPreview(a: social.sukhi.shell.AppIcon, size: androidx.compose.ui.unit.Dp) =
    StarMark(size, Color(a.ground), Color(a.star), Modifier.border(1.dp, Line, CircleShape))
