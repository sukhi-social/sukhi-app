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
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import social.sukhi.shell.data.*

@Composable
fun Avatar(url: String, size: Int = 40, onClick: (() -> Unit)? = null) {
    AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(size.dp).clip(Radius.avatar).background(FillSoft).let { if (onClick != null) it.clickable(onClick = onClick) else it })
}

/** Turn a tapped link into the right place: a profile, a tag, or the browser. */
fun linkHandler(s: Status, vm: AppViewModel, openUrl: (String) -> Unit): (String) -> Unit = { url ->
    val mention = s.mentions.firstOrNull { it.url == url }
    val tag = s.tags.firstOrNull { it.url == url }?.name
        ?: Regex("""^https?://[^/]+/tags/([^/?#]+)""").find(url)?.groupValues?.get(1)
    when {
        mention != null && mention.id.isNotBlank() -> vm.openProfileById(mention.id)
        tag != null -> vm.openTag(tag)
        // a profile's address (https://host/@name, as MFM mentions are): open it here, if the server finds it
        profileRe.matches(url) -> profileRe.find(url)!!.groupValues.let { g -> vm.openAcct(g[2] + (g[3].ifEmpty { "@" + g[1] }), url, openUrl) }
        else -> vm.openLink(url, openUrl)
    }
}

private val profileRe = Regex("""^https://([^/]+)/@([A-Za-z0-9_.-]+)(@[^/?#]+)?/?$""")

@Composable
fun RichBody(html: String, emojis: List<Emoji>, onLink: (String) -> Unit, maxLines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier) {
    val link = Accent
    val r = remember(html, emojis, link) { richFromHtml(html, emojis, link, onLink) }
    Text(r.text, inlineContent = r.inline, style = MaterialTheme.typography.bodyLarge, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatusCard(s0: Status, vm: AppViewModel, openUrl: (String) -> Unit, inThread: Boolean = false) {
    if (vm.isDeleted(s0)) return
    val boosted = s0.reblog != null
    val s = vm.patched(s0.reblog ?: s0)
    val onLink = remember(s) { linkHandler(s, vm, openUrl) }
    // For TalkBack, a post is one stop: it reads the whole post at once, and what you can do with
    // it is in the actions menu (swipe up then right, or the three-finger tap), as Android suggests
    // for list items. The parts that would only repeat it (name, body, counts, buttons) are cleared;
    // pictures, a poll and a link card keep their own stops, since they hold more to do.
    var menuOpen by remember(s.id) { mutableStateOf(false) }
    var picking by remember(s.id) { mutableStateOf(false) }
    var cwOpen by remember(s.id) { mutableStateOf(s.spoiler_text.isBlank()) }
    // a post written in several languages: the one being read (it starts as the one shown first)
    var lang by remember(s.id) { mutableStateOf(s.language) }
    val shown = remember(s, lang) { s.inLanguage(lang) }
    val said = describe(shown, vm, cwOpen, if (boosted) s0.account.name else null)
    val acts = statusActions(s, vm, onLink, cwOpen, { cwOpen = it }, { picking = true }, { menuOpen = true }) +
        s.variants.filter { it.language != lang }.map { v -> CustomAccessibilityAction("${langName(v.language)}で読む") { lang = v.language; true } }
    Column(
        Modifier.fillMaxWidth().clickable(onClickLabel = "投稿をひらく") { vm.openThread(s) }
            .semantics { contentDescription = said; customActions = acts }
            .padding(start = Space.s4, end = Space.s3, top = Space.s3, bottom = Space.s1),
    ) {
        if (boosted) {
            Row(Modifier.padding(start = 52.dp, bottom = Space.s1).clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Repeat, null, tint = Muted, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(Space.s1))
                EmojiText("${s0.account.name} がブースト", s0.account.emojis, color = Muted, fontSize = 12.sp)
            }
        }
        Row {
            Box(Modifier.clearAndSetSemantics {}) { Avatar(s.account.avatar) { vm.openProfile(s.account) } }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                // who and when on one line, as on the web: the name keeps its place (up to half),
                // the @handle gives way first, the time stays at the right.
                val big = bigText
                Row(Modifier.clearAndSetSemantics {}, verticalAlignment = if (big) Alignment.Top else Alignment.CenterVertically) {
                    val time = ago(s.created_at) + if (s.edited_at != null) "・編集済み" else ""
                    if (big) Column(Modifier.weight(1f).clickable { vm.openProfile(s.account) }) {
                        // large text: the name has the first line to itself, the handle and time the next
                        EmojiText(s.account.name, s.account.emojis, fontWeight = FontWeight.Bold, maxLines = 2)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("@${s.account.acct}", color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            visibilityIcon(s.visibility)?.let { Icon(it, null, tint = Muted, modifier = Modifier.padding(start = Space.s1).size(14.dp)) }
                            Text(time, color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, modifier = Modifier.padding(start = Space.s1))
                        }
                    } else {
                        Row(Modifier.weight(1f).clickable { vm.openProfile(s.account) }, verticalAlignment = Alignment.CenterVertically) {
                            EmojiText(s.account.name, s.account.emojis, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false).widthIn(max = 180.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("@${s.account.acct}", color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                        visibilityIcon(s.visibility)?.let { Icon(it, null, tint = Muted, modifier = Modifier.padding(start = Space.s1).size(14.dp)) }
                        Text(time, color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = Space.s1))
                    }
                    StatusMenu(s, vm, openUrl, menuOpen) { menuOpen = it }
                }
                Column(Modifier.clearAndSetSemantics {}) {
                    Body(shown, vm, inThread, onLink, cwOpen) { cwOpen = it }
                    if (s.variants.size > 1) Languages(s.variants, lang) { lang = it }
                    Translate(shown, vm, onLink, openUrl)
                }
                // an article shows its title and opening; the whole of it opens here, not in the browser
                if (s.article) TextButton(onClick = { vm.openArticle(s.id) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.clearAndSetSemantics {}) {
                    Icon(Icons.Outlined.Article, null, tint = Accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("記事を読む", color = Accent)
                }
                Media(s, vm)
                s.poll?.let { Poll(s, it, vm) }
                s.card?.takeIf { s.media_attachments.isEmpty() && it.url.isNotBlank() }?.let { c ->
                    Spacer(Modifier.height(8.dp))
                    OutlinedCard(onClick = { c.article_id?.let(vm::openArticle) ?: onLink(c.url) }, shape = RoundedCornerShape(Radius.card), border = BorderStroke(1.dp, Line), colors = CardDefaults.outlinedCardColors(containerColor = Sheet)) {
                        c.image?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(140.dp)) }
                        Column(Modifier.padding(12.dp)) {
                            Text(c.provider_name.ifBlank { c.url }, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(c.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (c.description.isNotBlank()) Text(c.description, color = Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Column(Modifier.clearAndSetSemantics {}) {
                Reactions(s.reactions) { r -> vm.react(s, r.name, !r.me) }
                // the bookmark goes to the far end, as on the web: it is for you, not a reply to them.
                val chips: @Composable () -> Unit = {
                    ActChip(Icons.Outlined.ChatBubbleOutline, s.replies_count, false, "返信") { vm.compose(s) }
                    ActChip(Icons.Outlined.Repeat, s.reblogs_count, s.reblogged, "ブースト") { vm.toggle(s, "boost") }
                    ActChip(if (s.favourited) Icons.Filled.Star else Icons.Outlined.StarBorder, s.favourites_count, s.favourited, "お気に入り") { vm.toggle(s, "fav") }
                    if (vm.limits.reactions) ActChip(Icons.Outlined.AddReaction, 0, false, "リアクション") { picking = true } // sukhi's own API, or Misskey's
                }
                val mark: @Composable () -> Unit = {
                    ActChip(if (s.bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, 0, s.bookmarked, "ブックマーク") { vm.toggle(s, "bookmark") }
                }
                // large text: the chips wrap (the bookmark simply comes last) instead of running off the edge
                if (big) FlowRow(Modifier.fillMaxWidth().offset(x = (-4).dp)) { chips(); mark() }
                else Row(Modifier.fillMaxWidth().offset(x = (-4).dp), verticalAlignment = Alignment.CenterVertically) {
                    chips()
                    Spacer(Modifier.weight(1f))
                    mark()
                }
                }
                if (picking) ReactionPicker(vm, { name -> vm.react(s, name, true) }) { picking = false }
            }
        }
    }
    Hairline()
}

/** Emoji reactions (custom ones drawn from their image), in the server's order: most first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Reactions(list: List<Reaction>, toggle: (Reaction) -> Unit) {
    if (list.isEmpty()) return
    FlowRow(Modifier.padding(top = Space.s2), horizontalArrangement = Arrangement.spacedBy(Space.s1), verticalArrangement = Arrangement.spacedBy(Space.s1)) {
        list.forEach { r ->
            ReactionChip(r.count, r.me, r.label, onClick = { toggle(r) }) {
                val img = r.image
                when {
                    r.custom && img != null -> Box(Modifier.size(20.dp)) { EmojiImage(img, r.label) }
                    r.custom -> Text(r.name, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1)
                    else -> Text(r.name, fontSize = 16.sp, lineHeight = 20.sp, letterSpacing = 0.sp)
                }
            }
        }
    }
}

private fun visibilityIcon(v: String) = when (v) {
    "unlisted" -> Icons.Outlined.LockOpen; "private" -> Icons.Outlined.Lock; "direct" -> Icons.Outlined.Mail; else -> null
}

@Composable
private fun StatusMenu(s: Status, vm: AppViewModel, openUrl: (String) -> Unit, open: Boolean, setOpen: (Boolean) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val mine = vm.me?.id == s.account.id
    val ask = remember { SafetyAsk() }
    Box {
        IconButton(onClick = { setOpen(true) }, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.MoreVert, "メニュー", tint = Muted, modifier = Modifier.size(18.dp)) }
        DropdownMenu(open, { setOpen(false) }) {
            s.url?.let { u ->
                DropdownMenuItem(text = { Text("ブラウザで開く") }, onClick = { setOpen(false); openUrl(u) })
                DropdownMenuItem(text = { Text("リンクをコピー") }, onClick = { setOpen(false); clip.setText(AnnotatedString(u)) })
                DropdownMenuItem(text = { Text("リンクを共有") }, onClick = {
                    setOpen(false)
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, u), null))
                })
            }
            DropdownMenuItem(text = { Text("本文をコピー") }, onClick = { setOpen(false); clip.setText(AnnotatedString(htmlToText(s.content))) })
            if (mine) {
                if (vm.limits.editing) DropdownMenuItem(text = { Text("編集") }, onClick = { setOpen(false); vm.editStatus(s) })
                DropdownMenuItem(text = { Text("削除", color = Danger) }, onClick = { setOpen(false); confirm = true })
            } else SafetyMenuItems(vm, s.account, null, ask, status = s, closeMenu = { setOpen(false) })
        }
    }
    SafetyDialogs(vm, ask)
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("この投稿を消しますか") }, text = { Text("もとにはもどせません") },
        confirmButton = { TextButton(onClick = { confirm = false; vm.delete(s) }) { Text("消す", color = Danger) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("やめる", color = Muted) } },
        containerColor = Sheet,
    )
}

@Composable
private fun Body(s: Status, vm: AppViewModel, expandedByDefault: Boolean, onLink: (String) -> Unit, cw: Boolean, setCw: (Boolean) -> Unit) {
    var expanded by remember(s.id) { mutableStateOf(expandedByDefault) }
    val long = remember(s.content) { isLong(htmlToText(s.content)) }
    if (s.spoiler_text.isNotBlank()) {
        EmojiText(s.spoiler_text, s.emojis, fontWeight = FontWeight.SemiBold, maxLines = 4)
        TextButton(onClick = { setCw(!cw) }, contentPadding = PaddingValues(0.dp)) { Text(if (cw) "たたむ" else "ひらく", color = Accent) }
    }
    if (!cw) return
    // a Misskey-family post: its MFM source, drawn with every mark that stands still
    if (!s.mfm.isNullOrBlank()) MfmBody(remember(s, vm, onLink) { MfmPost(s, vm, onLink) }, collapsed = long && !expanded)
    else RichBody(s.content, s.emojis, onLink, maxLines = if (long && !expanded) 7 else Int.MAX_VALUE)
    if (long && !expanded) TextButton(onClick = { expanded = true }, contentPadding = PaddingValues(0.dp)) { Text("続きを読む", color = Accent) }
}

/** A language's own name for itself ("English", "한국어"), from a BCP 47 tag. */
fun langName(tag: String?): String {
    if (tag.isNullOrBlank()) return "もとのことば"
    val l = java.util.Locale.forLanguageTag(tag)
    return l.getDisplayName(l).takeIf { it.isNotBlank() && it != tag } ?: tag
}

/**
 * A post written in several languages: one pill each, to read it in another. Under them, when the
 * version being read is a translation, how it was made (as the server says; "unknown" says nothing),
 * and that the original changed since, if it did. TalkBack gets the same as actions on the post.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Languages(variants: List<ContentVariant>, lang: String?, pick: (String?) -> Unit) {
    FlowRow(Modifier.padding(top = Space.s2), horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalArrangement = Arrangement.spacedBy(Space.s1)) {
        variants.forEach { v -> SukhiTab(langName(v.language), v.language == lang, { pick(v.language) }) }
    }
    val v = variants.firstOrNull { it.language == lang } ?: return
    val how = when (v.translation) {
        "HUMAN" -> if (v.byAuthor) "書いた人の訳" else "人の訳"
        "MACHINE" -> "機械翻訳"
        "MACHINE_REVIEWED" -> "機械翻訳を人が見直したもの"
        else -> null
    }
    val note = listOfNotNull(how, if (v.stale) "訳のあとで、もとの投稿が変わっています" else null).joinToString("・")
    if (note.isNotEmpty()) Text(note, color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = Space.s1))
}

/**
 * "訳を見る" under a post in a language you don't read, as on the web. Nothing is sent until you
 * press it. A language you are learning gets "訳をひらく" and a nudge to read it yourself first.
 */
@Composable
private fun Translate(s: Status, vm: AppViewModel, onLink: (String) -> Unit, openUrl: (String) -> Unit) {
    val offer = remember(s.id, s.content, vm.me, vm.limits) { vm.translateOffer(s) }
    if (offer == TranslateOffer.None) return
    when (val t = vm.translations[s.id]) {
        null, AppViewModel.Translated.Loading -> {
            val loading = t != null
            if (offer == TranslateOffer.Learn) {
                val lang = baseLang(s.language) ?: guessLang(htmlToText(s.content)).lang
                Text("${lang?.let(::endonym) ?: "このことば"}を学んでいます。まず自分で読んでみて、わからなければ。", color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = Space.s1))
            }
            TextButton(onClick = { vm.translate(s) }, enabled = !loading, contentPadding = PaddingValues(0.dp)) {
                Icon(Icons.Outlined.Translate, null, tint = Accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (loading) "訳しています…" else if (offer == TranslateOffer.Learn) "訳をひらく" else "訳を見る", color = Accent)
            }
        }
        is AppViewModel.Translated.Done -> Column(
            Modifier.padding(top = Space.s2).fillMaxWidth().clip(RoundedCornerShape(Radius.sm)).background(FillSoft).padding(12.dp),
        ) {
            val from = t.t.detected_source_language?.let(::baseLang)?.let(::endonym)
            val who = listOfNotNull(from?.let { "${it}から" }, t.t.provider).joinToString("・")
            Text("訳(機械翻訳)" + if (who.isNotEmpty()) "・$who" else "", color = Muted, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(Space.s1))
            if (t.t.spoiler_text.isNotBlank()) Text(t.t.spoiler_text, fontWeight = FontWeight.SemiBold)
            RichBody(t.t.content, s.emojis, onLink)
            TextButton(onClick = { vm.closeTranslation(s) }, contentPadding = PaddingValues(0.dp)) { Text("訳をとじる", color = Accent) }
        }
        is AppViewModel.Translated.Failed -> {
            val (title, body, settings) = translateProblem(t.code)
            Column(Modifier.padding(top = Space.s2).fillMaxWidth().clip(RoundedCornerShape(Radius.sm)).background(FillSoft).padding(12.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(body, color = Muted, style = MaterialTheme.typography.bodyMedium)
                Row {
                    if (settings && vm.limits.sukhi) TextButton(onClick = { openUrl("${vm.server}/settings/translation") }) { Text("設定をひらく", color = Accent) }
                    TextButton(onClick = { vm.closeTranslation(s) }) { Text("あとで", color = Muted) }
                }
            }
        }
    }
}

@Composable
private fun Media(s: Status, vm: AppViewModel) {
    val media = s.media_attachments
    if (media.isEmpty()) return
    var shown by remember(s.id) { mutableStateOf(!s.sensitive) }
    Spacer(Modifier.height(8.dp))
    if (!shown) {
        Box(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(Radius.sm)).background(FillActive).clickable(onClickLabel = "見る") { shown = true }, Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.VisibilityOff, null, tint = Muted)
                Text("センシティブな内容(${media.size}件)", color = Muted, style = MaterialTheme.typography.bodyMedium)
                Text("タップで見る", color = Accent, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
            }
        }
        return
    }
    val audio = media.filter { it.type == "audio" }
    val visual = media.filter { it.type != "audio" }.take(4)
    visual.chunked(2).forEachIndexed { row, items ->
        Row(Modifier.fillMaxWidth().padding(top = if (row > 0) 4.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items.forEachIndexed { i, m ->
                val open = { vm.push(social.sukhi.shell.Screen.Viewer(media, media.indexOf(m).coerceAtLeast(0))) }
                val kind = when (m.type) { "video" -> "動画"; "gifv" -> "GIF"; else -> "画像" }
                val n = visual.indexOf(m) + 1
                Box(Modifier.weight(1f).height(if (visual.size == 1) 240.dp else 140.dp).clip(RoundedCornerShape(Radius.sm)).background(FillSoft)
                    .clickable(onClick = open)
                    // one stop per picture: what it is, which of how many, and its description (or that it has none)
                    .clearAndSetSemantics {
                        contentDescription = "$kind ${n}/${visual.size}、" + (m.description?.takeIf { it.isNotBlank() } ?: "説明なし")
                        onClick(label = "大きく見る") { open(); true }
                    }) {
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
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(Radius.sm)).background(FillSoft).clickable { vm.push(social.sukhi.shell.Screen.Viewer(media, media.indexOf(m))) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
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
            Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(Radius.sm)).background(FillSoft)) {
                Box(Modifier.matchParentSize()) { Box(Modifier.fillMaxWidth(n / total.toFloat()).fillMaxHeight().background(if (i in poll.own_votes) Chip else FillActive)) }
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (i in poll.own_votes) { Icon(Icons.Filled.Check, null, tint = Accent, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
                    Text(o.title, Modifier.weight(1f)); Text("${n * 100 / total}%", color = Muted)
                }
            }
        } else {
            val on = i in picked
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).heightIn(min = TapMin).clip(RoundedCornerShape(Radius.sm)).background(if (on) Chip else FillSoft)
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

// ── What TalkBack hears ─────────────────────────────────────────────────────────────────────────

private val visibilityWords = mapOf("unlisted" to "未収載", "private" to "フォロワーのみ", "direct" to "ダイレクト")

/** The links in a post, as (address, what they read as), in order: mentions, tags and the rest. */
private fun links(html: String): List<Pair<String, String>> =
    Regex("<a\\s[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { m ->
        m.groupValues[1].replace("&amp;", "&") to htmlToText(m.groupValues[2]).ifBlank { m.groupValues[1] }
    }.distinctBy { it.first }.toList()

/** The whole post in one breath, in the order the eye reads it. */
private fun describe(s: Status, vm: AppViewModel, cwOpen: Boolean, booster: String?): String = buildList {
    booster?.let { add("${it} がブースト") }
    add(buildString {
        append(s.account.name.ifBlank { s.account.username }); append("、"); append(ago(s.created_at))
        if (s.edited_at != null) append("、編集済み")
        visibilityWords[s.visibility]?.let { append("、"); append(it) }
    })
    if (s.spoiler_text.isNotBlank()) {
        add("注意書き: ${s.spoiler_text}")
        if (!cwOpen) add("本文はたたまれています")
    }
    if (cwOpen) htmlToText(s.content).takeIf { it.isNotBlank() }?.let(::add)
    (vm.translations[s.id] as? AppViewModel.Translated.Done)?.let { add("訳: " + htmlToText(it.t.content)) }
    s.media_attachments.takeIf { it.isNotEmpty() }?.let { m ->
        val kind = if (m.all { it.type == "image" }) "画像" else "添付"
        add("$kind${m.size}件" + if (s.sensitive) "、センシティブ" else "") // each picture says its own description at its stop
    }
    if (s.poll != null) add("投票があります")
    s.reactions.takeIf { it.isNotEmpty() }?.let { r -> add("リアクション " + r.joinToString("、") { "${it.label} ${it.count}" + if (it.me) "(自分も)" else "" }) }
    listOfNotNull(
        s.replies_count.takeIf { it > 0 }?.let { "返信$it" },
        s.reblogs_count.takeIf { it > 0 }?.let { "ブースト$it" },
        s.favourites_count.takeIf { it > 0 }?.let { "お気に入り$it" },
    ).takeIf { it.isNotEmpty() }?.let { add(it.joinToString("、")) }
    listOfNotNull("ブースト済み".takeIf { s.reblogged }, "お気に入り済み".takeIf { s.favourited }, "ブックマーク済み".takeIf { s.bookmarked })
        .takeIf { it.isNotEmpty() }?.let { add(it.joinToString("、")) }
}.joinToString("。")

/** Everything the buttons, links and menu of a post do, as TalkBack actions. */
private fun statusActions(
    s: Status, vm: AppViewModel, onLink: (String) -> Unit, cwOpen: Boolean, setCw: (Boolean) -> Unit,
    react: () -> Unit, menu: () -> Unit,
): List<CustomAccessibilityAction> = buildList {
    fun act(label: String, f: () -> Unit) = add(CustomAccessibilityAction(label) { f(); true })
    if (s.article) act("記事を読む") { vm.openArticle(s.id) }
    act("返信") { vm.compose(s) }
    act(if (s.reblogged) "ブーストをやめる" else "ブースト") { vm.toggle(s, "boost") }
    act(if (s.favourited) "お気に入りから外す" else "お気に入り") { vm.toggle(s, "fav") }
    if (vm.limits.reactions) act("リアクションを付ける", react)
    s.reactions.forEach { r -> act(if (r.me) "${r.label} を外す" else "${r.label} を自分も付ける") { vm.react(s, r.name, !r.me) } }
    act(if (s.bookmarked) "ブックマークを外す" else "ブックマーク") { vm.toggle(s, "bookmark") }
    if (s.spoiler_text.isNotBlank()) act(if (cwOpen) "本文をたたむ" else "本文をひらく") { setCw(!cwOpen) }
    if (vm.translateOffer(s) != TranslateOffer.None) {
        if (vm.translations[s.id] is AppViewModel.Translated.Done || vm.translations[s.id] is AppViewModel.Translated.Failed) act("訳をとじる") { vm.closeTranslation(s) }
        else act("訳を見る") { vm.translate(s) }
    }
    act("${s.account.name.ifBlank { s.account.username }} のプロフィール") { vm.openProfile(s.account) }
    if (cwOpen) links(s.content).take(6).forEach { (url, text) -> act("リンク $text") { onLink(url) } }
    act("メニュー", menu)
}
