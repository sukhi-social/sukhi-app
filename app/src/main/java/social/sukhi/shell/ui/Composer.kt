@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package social.sukhi.shell.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import social.sukhi.shell.AppViewModel
import social.sukhi.shell.Compose
import social.sukhi.shell.data.*

private class Attach(val uri: Uri?, media: Media? = null) {
    var media by mutableStateOf(media)
    var error by mutableStateOf<String?>(null)
    var alt by mutableStateOf(media?.description.orEmpty())
    val uploading get() = media == null && error == null
}

private val visibilities = listOf(
    Triple("public", "公開", Icons.Outlined.Public),
    Triple("unlisted", "未収載", Icons.Outlined.LockOpen),
    Triple("private", "フォロワーのみ", Icons.Outlined.Lock),
    Triple("direct", "指名した人だけ", Icons.Outlined.Mail),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Composer(vm: AppViewModel, c: Compose, close: () -> Unit) {
    val reply = c.reply; val editing = c.edit
    val scope = rememberCoroutineScope()
    val key = remember { UUID.randomUUID().toString() }
    // What was being written here last time (a new post, or a reply to this post), if anything.
    val draftKey = remember { vm.draftKey(c) }
    val saved = remember { draftKey?.let(vm::draft) }
    val startText = remember {
        when {
            reply != null -> (listOf(reply.account.acct) + reply.mentions.map { it.acct }).distinct()
                .filter { it != vm.me?.acct && it != vm.me?.username }.joinToString(" ") { "@$it" }.let { if (it.isBlank()) "" else "$it " }
            else -> ""
        }
    }
    val startVisibility = remember {
        editing?.visibility ?: reply?.visibility?.takeIf { it == "private" || it == "direct" || (it == "unlisted" && vm.defaultVisibility == "public") } ?: vm.defaultVisibility
    }
    // Shared from another app: a draft of a new post is kept, and what came is added after it.
    var text by remember {
        mutableStateOf(c.sharedText?.let { shared -> saved?.text?.trimEnd()?.takeIf { it.isNotEmpty() }?.let { "$it\n\n$shared" } ?: shared } ?: saved?.text ?: startText)
    }
    var cw by remember { mutableStateOf(saved?.cw.orEmpty()) }
    var cwOn by remember { mutableStateOf(saved?.cwOn ?: false) }
    var visibility by remember { mutableStateOf(saved?.visibility ?: startVisibility) }
    var sensitive by remember { mutableStateOf(editing?.sensitive ?: saved?.sensitive ?: false) }
    val attach = remember { mutableStateListOf<Attach>().also { l -> (editing?.media_attachments ?: saved?.media)?.forEach { l.add(Attach(null, it)) } } }
    val poll = remember { mutableStateListOf<String>().also { l -> saved?.poll?.let(l::addAll) } }
    var pollMultiple by remember { mutableStateOf(saved?.pollMultiple ?: false) }
    var restored by remember { mutableStateOf(saved != null) }
    var sent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var altFor by remember { mutableStateOf<Attach?>(null) }
    var vMenu by remember { mutableStateOf(false) }

    LaunchedEffect(editing?.id) {
        if (editing != null) runCatching { vm.api.source(editing.id) }.onSuccess { text = it.text; cw = it.spoiler_text; cwOn = it.spoiler_text.isNotBlank() }
            .onFailure { text = htmlToText(editing.content) }
    }

    val limit = vm.limits.chars
    val maxMedia = vm.limits.media
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) { uris ->
        uris.take((maxMedia - attach.size).coerceAtLeast(0)).forEach { u ->
            val a = Attach(u); attach.add(a)
            scope.launch { try { a.media = vm.upload(u) } catch (e: Exception) { a.error = e.message ?: "アップロードできませんでした" } }
        }
    }

    // Pictures shared from another app go up as if picked here; past the limit, the rest is left out and said so.
    LaunchedEffect(Unit) {
        if (c.sharedMedia.isEmpty()) return@LaunchedEffect
        val room = (maxMedia - attach.size).coerceAtLeast(0)
        if (poll.isNotEmpty()) { vm.toast = "投票と画像はいっしょにできないので、画像は入れませんでした"; return@LaunchedEffect }
        c.sharedMedia.take(room).forEach { u ->
            val a = Attach(u); attach.add(a)
            scope.launch { try { a.media = vm.upload(u) } catch (e: Exception) { a.error = e.message ?: "アップロードできませんでした" } }
        }
        if (c.sharedMedia.size > room) vm.toast = "添付は${maxMedia}件までなので、${room}件だけ入れました"
    }

    val over = text.length + (if (cwOn) cw.length else 0) > limit
    val ready = attach.none { it.uploading } && attach.none { it.error != null }
    val hasContent = text.isNotBlank() || attach.isNotEmpty()
    val pollOk = poll.isEmpty() || poll.count { it.isNotBlank() } >= 2

    // Anything written is kept as a draft: while typing (so the system closing the app loses
    // nothing), and when the sheet goes away by a tap outside, a swipe, Back or やめる.
    val dirty = text.trim() != startText.trim() || (cwOn && cw.isNotBlank()) || attach.any { it.media != null } || poll.any { it.isNotBlank() }
    fun current() = ComposeDraft(text, cw, cwOn, visibility, sensitive, attach.mapNotNull { it.media }, poll.toList(), pollMultiple, System.currentTimeMillis())
    if (draftKey != null) LaunchedEffect(text, cw, cwOn, visibility, sensitive, attach.count { it.media != null }, poll.toList(), pollMultiple) {
        delay(700)
        if (!sent) { if (dirty) vm.keepDraft(draftKey, current()) else vm.dropDraft(draftKey) }
    }
    val leave = {
        if (draftKey != null && !sent) {
            if (dirty) { vm.keepDraft(draftKey, current()); vm.toast = "下書きに残しました" } else vm.dropDraft(draftKey)
        }
        close()
    }

    val field = RoundedCornerShape(Radius.sm)
    val fc = sukhiFieldColors()
    ModalBottomSheet(onDismissRequest = leave, containerColor = Paper, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // One rhythm for the whole sheet: s3 between its parts, the page's s4 at the sides, room under
        // the handle at the top and above the system bar at the bottom.
        Column(Modifier.padding(horizontal = Space.s4).navigationBarsPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(top = Space.s1, bottom = Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s3)) {
            reply?.let { Text("${it.account.name} に返信", color = Muted, style = MaterialTheme.typography.bodySmall) }
            if (editing != null) Text("投稿を編集", color = Muted, style = MaterialTheme.typography.bodySmall)
            if (restored) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("下書きからつづけています", color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton({
                    text = startText; cw = ""; cwOn = false; visibility = startVisibility; sensitive = false
                    attach.clear(); poll.clear(); pollMultiple = false; restored = false
                    draftKey?.let(vm::dropDraft)
                }) { Text("下書きを捨てる", color = Danger, style = MaterialTheme.typography.bodySmall) }
            }
            if (cwOn) OutlinedTextField(cw, { cw = it }, Modifier.fillMaxWidth(), textStyle = typeIn(textLang(null, cw)).bodyLarge, singleLine = true, placeholder = { Text("注意書き(CW)") }, shape = field, colors = fc)
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 130.dp), textStyle = typeIn(textLang(null, text)).bodyLarge, placeholder = { Text("いまどうしてる？") }, shape = field, colors = fc)

            if (attach.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                items(attach) { a ->
                    Box(Modifier.size(84.dp).clip(RoundedCornerShape(Radius.sm)).background(FillSoft).clickable(enabled = a.media != null) { altFor = a }) {
                        AsyncImage(a.uri ?: a.media?.preview_url ?: a.media?.url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        when {
                            a.uploading -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), color = Accent, strokeWidth = 2.dp)
                            a.error != null -> Text("失敗", color = Color.White, modifier = Modifier.align(Alignment.Center).background(Danger.copy(alpha = 0.85f)).padding(Space.s1), fontSize = 12.sp)
                            a.alt.isBlank() -> Text("ALT +", color = Color.White, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomStart).padding(Space.s1).background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = Space.s1))
                            else -> Text("ALT", color = Color.White, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomStart).padding(Space.s1).background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = Space.s1))
                        }
                        if (editing == null || a.uri != null) IconButton({ attach.remove(a) }, Modifier.align(Alignment.TopEnd).size(28.dp)) {
                            Icon(Icons.Filled.Close, "外す", tint = Color.White, modifier = Modifier.background(Color(0x99000000), androidx.compose.foundation.shape.CircleShape).padding(3.dp))
                        }
                    }
                }
            }
            attach.firstOrNull { it.error != null }?.let { Text(it.error!!, color = Danger, style = MaterialTheme.typography.bodySmall) }

            if (poll.isNotEmpty() && editing == null) Column(verticalArrangement = Arrangement.spacedBy(Space.s2)) {
                poll.forEachIndexed { i, o ->
                    OutlinedTextField(o, { poll[i] = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("選択肢 ${i + 1}") }, shape = field, colors = fc,
                        trailingIcon = { if (poll.size > 2) IconButton({ poll.removeAt(i) }) { Icon(Icons.Filled.Close, "消す") } })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (poll.size < 4) TextButton({ poll.add("") }) { Text("選択肢を足す", color = Accent) }
                    Spacer(Modifier.weight(1f)); Text("複数選べる", color = Muted, style = MaterialTheme.typography.bodySmall); Spacer(Modifier.width(Space.s2)); Switch(pollMultiple, { pollMultiple = it }, colors = sukhiSwitchColors())
                }
            }

            val big = bigText
            val left = limit - text.length - (if (cwOn) cw.length else 0)
            // large text: the tools wrap, and the count of what is left gets its own line
            val tools: @Composable () -> Unit = {
                if (editing == null || true) IconButton({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, enabled = attach.size < maxMedia && poll.isEmpty() && editing == null) {
                    Icon(Icons.Outlined.Image, "画像や動画", tint = Accent)
                }
                IconButton({ if (poll.isEmpty()) { poll.addAll(listOf("", "")) } else poll.clear() }, enabled = attach.isEmpty() && editing == null) { Icon(Icons.Outlined.Poll, "投票", tint = Accent) }
                IconButton({ cwOn = !cwOn }) { Icon(Icons.Outlined.WarningAmber, "注意書き", tint = if (cwOn) Accent else Muted) }
                if (attach.isNotEmpty()) IconButton({ sensitive = !sensitive }) { Icon(if (sensitive) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, "センシティブ", tint = if (sensitive) Accent else Muted) }
                Box {
                    val cur = visibilities.first { it.first == visibility }
                    TextButton({ vMenu = true }, enabled = editing == null) { Icon(cur.third, null, tint = Accent, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(Space.s1)); Text(cur.second, color = Accent, style = MaterialTheme.typography.labelLarge) }
                    DropdownMenu(vMenu, { vMenu = false }) {
                        visibilities.forEach { (v, label, icon) -> DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, onClick = { visibility = v; vMenu = false }) }
                    }
                }
            }
            // the tools sit against the edge as icon buttons do (their own 48 holds the room), so the
            // first icon lines up with the field's left edge
            if (big) Column {
                FlowRow(Modifier.fillMaxWidth().offset(x = -Space.s3), verticalArrangement = Arrangement.Center) { tools() }
                Text("$left", color = if (left < 0) Danger else Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.End))
            } else Row(Modifier.fillMaxWidth().offset(x = -Space.s3), verticalAlignment = Alignment.CenterVertically) {
                tools()
                Spacer(Modifier.weight(1f))
                Text("$left", color = if (left < 0) Danger else Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.offset(x = Space.s3))
            }
            err?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = leave) { Text("やめる", color = Muted) }
                Spacer(Modifier.width(Space.s2))
                PrimaryButton(if (busy) "送っています" else if (editing != null) "保存" else "送る", enabled = hasContent && !over && ready && pollOk && !busy, onClick = {
                    busy = true; err = null
                    val d = Api.Draft(
                        text = text, visibility = visibility, replyTo = reply?.id, cw = if (cwOn) cw else "", sensitive = sensitive && attach.isNotEmpty(),
                        mediaIds = attach.mapNotNull { it.media?.id },
                        pollOptions = poll.filter { it.isNotBlank() },
                        pollMultiple = pollMultiple,
                    )
                    scope.launch {
                        attach.filter { it.alt.isNotBlank() && it.alt != it.media?.description }.forEach { a -> runCatching { vm.api.describe(a.media!!.id, a.alt) } }
                        vm.send(d, key, editing) { e ->
                            busy = false
                            if (e == null) { sent = true; draftKey?.let(vm::dropDraft); close() } else err = e
                        }
                    }
                })
            }
        }
    }

    altFor?.let { a ->
        var t by remember(a) { mutableStateOf(a.alt) }
        AlertDialog(
            onDismissRequest = { altFor = null }, containerColor = Sheet,
            title = { Text("画像の説明(ALT)") },
            text = { OutlinedTextField(t, { t = it }, Modifier.fillMaxWidth(), minLines = 3, placeholder = { Text("見えない人にも伝わるように") }, shape = RoundedCornerShape(Radius.sm), colors = sukhiFieldColors()) },
            confirmButton = { TextButton({ a.alt = t; altFor = null }) { Text("決める", color = Accent) } },
            dismissButton = { TextButton({ altFor = null }) { Text("やめる", color = Muted) } },
        )
    }
}
