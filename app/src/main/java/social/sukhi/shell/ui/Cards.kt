package social.sukhi.shell.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import social.sukhi.shell.AppViewModel
import social.sukhi.shell.data.*

@Composable
fun Avatar(url: String, size: Int = 44, onClick: (() -> Unit)? = null) {
    AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(size.dp).clip(CircleShape).background(Chip).let { if (onClick != null) it.clickable(onClick = onClick) else it })
}

/** Turn a tapped link into the right place: a profile, a tag, or the browser. */
fun linkHandler(s: Status, vm: AppViewModel, openUrl: (String) -> Unit): (String) -> Unit = { url ->
    val mention = s.mentions.firstOrNull { it.url == url }
    val tag = s.tags.firstOrNull { it.url == url }?.name
        ?: Regex("""^https?://[^/]+/tags/([^/?#]+)""").find(url)?.groupValues?.get(1)
    when {
        mention != null && mention.id.isNotBlank() -> vm.openProfileById(mention.id)
        tag != null -> vm.openTag(tag)
        else -> openUrl(url)
    }
}

@Composable
fun RichBody(html: String, emojis: List<Emoji>, onLink: (String) -> Unit, maxLines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier) {
    val r = remember(html, emojis) { richFromHtml(html, emojis, onLink) }
    Text(r.text, inlineContent = r.inline, fontSize = 16.sp, lineHeight = 23.sp, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

@Composable
fun StatusCard(s0: Status, vm: AppViewModel, openUrl: (String) -> Unit, inThread: Boolean = false) {
    if (vm.isDeleted(s0)) return
    val boosted = s0.reblog != null
    val s = vm.patched(s0.reblog ?: s0)
    val onLink = remember(s) { linkHandler(s, vm, openUrl) }
    Column(Modifier.fillMaxWidth().clickable { vm.openThread(s) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (boosted) {
            Row(Modifier.padding(start = 56.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Repeat, null, tint = Muted, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                EmojiText("${s0.account.name} がブースト", s0.account.emojis, color = Muted, fontSize = 13.sp)
            }
        }
        Row {
            Avatar(s.account.avatar) { vm.openProfile(s.account) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { vm.openProfile(s.account) }) {
                        EmojiText(s.account.name, s.account.emojis, fontWeight = FontWeight.Bold)
                        Text("@${s.account.acct}", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    visibilityIcon(s.visibility)?.let { Icon(it, null, tint = Muted, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
                    Text(ago(s.created_at) + if (s.edited_at != null) "・編集済み" else "", color = Muted, fontSize = 13.sp)
                    StatusMenu(s, vm, openUrl)
                }
                Spacer(Modifier.height(4.dp))
                Body(s, inThread, onLink)
                Media(s, vm)
                s.poll?.let { Poll(s, it, vm) }
                s.card?.takeIf { s.media_attachments.isEmpty() && it.url.isNotBlank() }?.let { c ->
                    Spacer(Modifier.height(8.dp))
                    OutlinedCard(onClick = { openUrl(c.url) }, border = BorderStroke(1.dp, Line), colors = CardDefaults.outlinedCardColors(containerColor = Paper)) {
                        c.image?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(140.dp)) }
                        Column(Modifier.padding(12.dp)) {
                            Text(c.provider_name.ifBlank { c.url }, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(c.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (c.description.isNotBlank()) Text(c.description, color = Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Act(Icons.Outlined.ChatBubbleOutline, s.replies_count, false, "返信") { vm.compose(s) }
                    Act(Icons.Outlined.Repeat, s.reblogs_count, s.reblogged, "ブースト") { vm.toggle(s, "boost") }
                    Act(if (s.favourited) Icons.Filled.Star else Icons.Outlined.StarBorder, s.favourites_count, s.favourited, "お気に入り") { vm.toggle(s, "fav") }
                    Act(if (s.bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, 0, s.bookmarked, "ブックマーク") { vm.toggle(s, "bookmark") }
                }
            }
        }
    }
    HorizontalDivider(color = Line)
}

private fun visibilityIcon(v: String) = when (v) {
    "unlisted" -> Icons.Outlined.LockOpen; "private" -> Icons.Outlined.Lock; "direct" -> Icons.Outlined.Mail; else -> null
}

@Composable
private fun StatusMenu(s: Status, vm: AppViewModel, openUrl: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val mine = vm.me?.id == s.account.id
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.MoreVert, "メニュー", tint = Muted, modifier = Modifier.size(18.dp)) }
        DropdownMenu(open, { open = false }) {
            s.url?.let { u ->
                DropdownMenuItem(text = { Text("ブラウザで開く") }, onClick = { open = false; openUrl(u) })
                DropdownMenuItem(text = { Text("リンクを共有") }, onClick = {
                    open = false
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, u), null))
                })
            }
            DropdownMenuItem(text = { Text("本文をコピー") }, onClick = { open = false; clip.setText(AnnotatedString(htmlToText(s.content))) })
            if (mine) {
                DropdownMenuItem(text = { Text("編集") }, onClick = { open = false; vm.editStatus(s) })
                DropdownMenuItem(text = { Text("削除", color = Color(0xFFB3261E)) }, onClick = { open = false; confirm = true })
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("この投稿を消しますか") }, text = { Text("もとにはもどせません") },
        confirmButton = { TextButton(onClick = { confirm = false; vm.delete(s) }) { Text("消す", color = Color(0xFFB3261E)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("やめる", color = Muted) } },
        containerColor = Paper,
    )
}

@Composable
private fun Body(s: Status, expandedByDefault: Boolean, onLink: (String) -> Unit) {
    var cw by remember(s.id) { mutableStateOf(s.spoiler_text.isBlank()) }
    var expanded by remember(s.id) { mutableStateOf(expandedByDefault) }
    val long = remember(s.content) { isLong(htmlToText(s.content)) }
    if (s.spoiler_text.isNotBlank()) {
        EmojiText(s.spoiler_text, s.emojis, fontWeight = FontWeight.SemiBold, maxLines = 4)
        TextButton(onClick = { cw = !cw }, contentPadding = PaddingValues(0.dp)) { Text(if (cw) "たたむ" else "ひらく", color = Accent) }
    }
    if (!cw) return
    RichBody(s.content, s.emojis, onLink, maxLines = if (long && !expanded) 7 else Int.MAX_VALUE)
    if (long && !expanded) TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(0.dp)) { Text("続きを読む", color = Accent) }
}

@Composable
private fun Media(s: Status, vm: AppViewModel) {
    val media = s.media_attachments
    if (media.isEmpty()) return
    var shown by remember(s.id) { mutableStateOf(!s.sensitive) }
    Spacer(Modifier.height(8.dp))
    if (!shown) {
        Box(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)).background(Chip).clickable { shown = true }, Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.VisibilityOff, null, tint = Muted)
                Text("センシティブな内容(${media.size}件)", color = Muted, fontSize = 13.sp)
                Text("タップで見る", color = Accent, fontSize = 13.sp)
            }
        }
        return
    }
    val audio = media.filter { it.type == "audio" }
    val visual = media.filter { it.type != "audio" }.take(4)
    visual.chunked(2).forEachIndexed { row, items ->
        Row(Modifier.fillMaxWidth().padding(top = if (row > 0) 4.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items.forEachIndexed { i, m ->
                Box(Modifier.weight(1f).height(if (visual.size == 1) 240.dp else 140.dp).clip(RoundedCornerShape(12.dp)).background(Chip)
                    .clickable { vm.push(social.sukhi.shell.Screen.Viewer(media, media.indexOf(m).coerceAtLeast(0))) }) {
                    AsyncImage(model = m.preview_url ?: m.url, contentDescription = m.description, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    if (m.type == "video" || m.type == "gifv") Box(Modifier.align(Alignment.Center).size(44.dp).background(Color(0x88000000), CircleShape), Alignment.Center) {
                        Icon(Icons.Filled.PlayArrow, "再生", tint = Color.White)
                    }
                    if (!m.description.isNullOrBlank()) Text("ALT", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                }
            }
            if (items.size == 1 && visual.size > 1) Spacer(Modifier.weight(1f))
        }
    }
    audio.forEach { m ->
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(12.dp)).background(Chip).clickable { vm.push(social.sukhi.shell.Screen.Viewer(media, media.indexOf(m))) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.PlayArrow, null, tint = Accent); Spacer(Modifier.width(8.dp)); Text(m.description?.takeIf { it.isNotBlank() } ?: "音声", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Poll(s: Status, poll: social.sukhi.shell.data.Poll, vm: AppViewModel) {
    val closed = poll.expired || poll.voted
    var picked by remember(poll.id) { mutableStateOf(setOf<Int>()) }
    val total = poll.options.sumOf { it.votes_count ?: 0 }.coerceAtLeast(1)
    Spacer(Modifier.height(8.dp))
    poll.options.forEachIndexed { i, o ->
        if (closed) {
            val n = o.votes_count ?: 0
            Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(8.dp)).background(Chip)) {
                Box(Modifier.matchParentSize()) { Box(Modifier.fillMaxWidth(n / total.toFloat()).fillMaxHeight().background(Color(0xFFF3D2B4))) }
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (i in poll.own_votes) { Icon(Icons.Filled.Check, null, tint = Accent, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
                    Text(o.title, Modifier.weight(1f)); Text("${n * 100 / total}%", color = Muted)
                }
            }
        } else {
            val on = i in picked
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(8.dp)).background(if (on) Color(0xFFF3D2B4) else Chip)
                .clickable { picked = if (poll.multiple) (if (on) picked - i else picked + i) else setOf(i) }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (on) Icons.Filled.CheckCircle else Icons.Outlined.Circle, null, tint = if (on) Accent else Muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp)); Text(o.title)
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!closed) TextButton(enabled = picked.isNotEmpty(), onClick = { vm.vote(s, poll, picked.sorted()) }) { Text("投票する", color = Accent) }
        Text("${poll.voters_count ?: poll.votes_count}人" + if (poll.expired) "・終了" else "", color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun Act(icon: androidx.compose.ui.graphics.vector.ImageVector, n: Int, on: Boolean, label: String, click: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = click).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = label, tint = if (on) Accent else Muted, modifier = Modifier.size(20.dp))
        if (n > 0) { Spacer(Modifier.width(4.dp)); Text("$n", color = if (on) Accent else Muted, fontSize = 13.sp) }
    }
}
