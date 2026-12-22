package social.sukhi.shell.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import social.sukhi.shell.data.*

@Composable
fun Avatar(url: String, size: Int = 44) {
    AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(size.dp).clip(CircleShape))
}

@Composable
fun StatusCard(s0: Status, onOpen: (Status) -> Unit, onReply: (Status) -> Unit, onToggle: (Status, String) -> Unit, openUrl: (String) -> Unit, inThread: Boolean = false) {
    val boosted = s0.reblog != null
    val s = s0.reblog ?: s0
    Column(Modifier.fillMaxWidth().clickable { onOpen(s) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (boosted) {
            Text("${s0.account.name} がブースト", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 56.dp, bottom = 4.dp))
        }
        Row {
            Avatar(s.account.avatar)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.account.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp))
                    Text(ago(s.created_at), color = Muted, fontSize = 13.sp)
                }
                Text("@${s.account.acct}", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Body(s, expandedByDefault = inThread)
                s.media_attachments.filter { it.type == "image" || it.type == "gifv" }.take(4).forEach { m ->
                    Spacer(Modifier.height(8.dp))
                    AsyncImage(model = m.preview_url ?: m.url, contentDescription = m.description, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).clip(RoundedCornerShape(12.dp)))
                }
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
                    Act(Icons.Outlined.ChatBubbleOutline, s.replies_count, false) { onReply(s) }
                    Act(Icons.Outlined.Repeat, s.reblogs_count, s.reblogged) { onToggle(s, "boost") }
                    Act(if (s.favourited) Icons.Filled.Star else Icons.Outlined.StarBorder, s.favourites_count, s.favourited) { onToggle(s, "fav") }
                    Act(if (s.bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, 0, s.bookmarked) { onToggle(s, "bookmark") }
                }
            }
        }
    }
    HorizontalDivider(color = Line)
}

@Composable
private fun Body(s: Status, expandedByDefault: Boolean) {
    var cw by remember(s.id) { mutableStateOf(s.spoiler_text.isBlank()) }
    var expanded by remember(s.id) { mutableStateOf(expandedByDefault) }
    val text = remember(s.content) { htmlToText(s.content) }
    if (s.spoiler_text.isNotBlank()) {
        Text(s.spoiler_text, fontWeight = FontWeight.SemiBold)
        TextButton(onClick = { cw = !cw }, contentPadding = PaddingValues(0.dp)) { Text(if (cw) "たたむ" else "ひらく", color = Accent) }
    }
    if (!cw) return
    val long = isLong(text)
    Text(text, fontSize = 16.sp, lineHeight = 23.sp, maxLines = if (long && !expanded) 7 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
    if (long && !expanded) TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(0.dp)) { Text("続きを読む", color = Accent) }
}

@Composable
private fun Act(icon: androidx.compose.ui.graphics.vector.ImageVector, n: Int, on: Boolean, click: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = click).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = if (on) Accent else Muted, modifier = Modifier.size(20.dp))
        if (n > 0) { Spacer(Modifier.width(4.dp)); Text("$n", color = if (on) Accent else Muted, fontSize = 13.sp) }
    }
}
