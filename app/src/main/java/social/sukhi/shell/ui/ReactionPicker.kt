package social.sukhi.shell.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import social.sukhi.shell.AppViewModel
import social.sukhi.shell.data.CustomEmoji

/** A few everyday glyphs, so a plain reaction needs no keyboard. */
private val quick = listOf("👍", "❤️", "😆", "🎉", "🙏", "😢", "😮", "👀")

/**
 * Pick an emoji to react with: what you used lately, a few everyday ones, then this server's
 * custom emoji by category (as the web's picker). The search box finds a custom emoji by name;
 * any other emoji typed into it (from the keyboard) can be sent as it is.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReactionPicker(vm: AppViewModel, pick: (String) -> Unit, close: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadCustomEmojis() }
    var q by remember { mutableStateOf("") }
    val all = vm.customEmojis
    val byCode = remember(all) { all.associateBy { ":${it.shortcode}:" } }
    val query = q.trim().trim(':').lowercase()
    val found = remember(all, query) {
        if (query.isEmpty()) emptyList() else all.filter { e -> e.shortcode.lowercase().contains(query) || e.aliases.any { it.lowercase().contains(query) } }
    }
    // Something typed that is not a name: an emoji from the keyboard.
    val typed = q.trim().takeIf { it.isNotEmpty() && it.length <= 16 && it.none { ch -> ch.isLetterOrDigit() && ch.code < 128 } && !it.startsWith(":") }
    val groups = remember(all) { all.groupBy { it.category }.entries.sortedBy { it.key == null } }
    val choose = { name: String -> close(); pick(name) }

    ModalBottomSheet(onDismissRequest = close, containerColor = Paper) {
        Column(Modifier.navigationBarsPadding().padding(bottom = Space.s2)) {
            OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = Space.s4), singleLine = true,
                placeholder = { Text("絵文字をさがす") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                shape = RoundedCornerShape(Radius.sm), colors = sukhiFieldColors())
            LazyVerticalGrid(GridCells.Adaptive(52.dp), Modifier.fillMaxWidth().heightIn(max = 440.dp), contentPadding = PaddingValues(horizontal = Space.s3, vertical = Space.s2)) {
                fun head(t: String) = item(span = { GridItemSpan(maxLineSpan) }) { SectionHead(t, Modifier.padding(start = 0.dp)) }
                if (query.isNotEmpty() || typed != null) {
                    if (typed != null) item { GlyphCell(typed) { choose(typed) } }
                    items(found, key = { "f" + it.shortcode }) { e -> CustomCell(e) { choose(":${e.shortcode}:") } }
                    if (found.isEmpty() && typed == null) item(span = { GridItemSpan(maxLineSpan) }) { Text("見つかりませんでした", color = Muted, modifier = Modifier.padding(Space.s4)) }
                } else {
                    // Remote custom emoji can't be drawn without their image here, so those are left out.
                    val recent = vm.recentReactions.filter { byCode[it] != null || !it.startsWith(":") }
                    if (recent.isNotEmpty()) {
                        head("最近使った")
                        items(recent, key = { "r$it" }) { name ->
                            val e = byCode[name]
                            if (e != null) CustomCell(e) { choose(name) } else GlyphCell(name) { choose(name) }
                        }
                    }
                    head("よく使う")
                    items(quick, key = { "q$it" }) { g -> GlyphCell(g) { choose(g) } }
                    if (all.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Text("このサーバのカスタム絵文字は、まだ読みこんでいないか、ありません。ふつうの絵文字は、上の欄にキーボードから入れられます。",
                            color = Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = Space.s2))
                    }
                    groups.forEach { (cat, list) ->
                        head(cat ?: "ほか")
                        items(list, key = { "c" + it.shortcode }) { e -> CustomCell(e) { choose(":${e.shortcode}:") } }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomCell(e: CustomEmoji, onClick: () -> Unit) {
    Box(Modifier.size(52.dp).clip(RoundedCornerShape(Radius.sm)).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = ":${e.shortcode}:" }, Alignment.Center) {
        Box(Modifier.size(32.dp)) { EmojiImage(e.image, e.shortcode) }
    }
}

@Composable
private fun GlyphCell(g: String, onClick: () -> Unit) {
    Box(Modifier.size(52.dp).clip(RoundedCornerShape(Radius.sm)).clickable(role = Role.Button, onClick = onClick), Alignment.Center) {
        Text(g, fontSize = 26.sp, lineHeight = 30.sp, letterSpacing = 0.sp)
    }
}
