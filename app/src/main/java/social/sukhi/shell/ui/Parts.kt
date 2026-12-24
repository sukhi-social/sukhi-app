@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package social.sukhi.shell.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp

/*
 * The few shapes every screen is built from, as web-next draws them (components.css / app.css).
 * Plain Compose only, so the desktop preview can draw them too.
 */

/** A hairline between rows. Cards have no shadow; the line is the whole edge. */
@Composable
fun Hairline(modifier: Modifier = Modifier) = HorizontalDivider(modifier, thickness = 1.dp, color = Line)

/** A small bold head over a group ("何をしますか", "ひと"). */
@Composable
fun SectionHead(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(start = Space.s4, end = Space.s4, top = Space.s4, bottom = Space.s1), color = Muted, style = MaterialTheme.typography.labelMedium)

/**
 * One of a few places to look (ホーム / ローカル / みんな). web-next's nav.tabs: a soft orange
 * pill, and the current one filled with the deep orange.
 */
@Composable
fun SukhiTab(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, lang: String? = null) {
    val c = SukhiTheme.colors
    Box(
        modifier.minimumInteractiveComponentSize()
            .heightIn(min = 40.dp)
            .clip(Radius.pill)
            .background(if (selected) c.accentStrong else c.accentSoft)
            .selectable(selected, onClick = onClick, role = Role.Tab)
            .padding(horizontal = Space.s4),
        contentAlignment = Alignment.Center,
    ) {
        // a language's own name is set in that language's letters and spacing ("English" in Nunito)
        Text(label, color = if (selected) c.onAccent else c.text, style = if (lang != null) typeIn(lang).bodyMedium else MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
    }
}

@Composable
fun SukhiTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    // Large text: the pills wrap onto a second line rather than run off the edge.
    if (bigText) FlowRow(
        modifier.fillMaxWidth().padding(horizontal = Space.s4, vertical = Space.s1),
        horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalArrangement = Arrangement.spacedBy(Space.s1),
    ) {
        labels.forEachIndexed { i, t -> SukhiTab(t, selected == i, { onSelect(i) }) }
        trailing()
    } else Row(modifier.fillMaxWidth().padding(horizontal = Space.s4, vertical = Space.s1), horizontalArrangement = Arrangement.spacedBy(Space.s2), verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { i, t -> SukhiTab(t, selected == i, { onSelect(i) }) }
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/**
 * The door to a timeline's filters, as the web's filter chip. While any filter is on it says how
 * many, on the darker wash, so a list that is narrowed never looks like the whole of it.
 */
@Composable
fun FilterButton(on: Int, onClick: () -> Unit, icon: ImageVector) {
    val c = SukhiTheme.colors
    Row(
        Modifier.minimumInteractiveComponentSize().heightIn(min = 40.dp).clip(Radius.pill)
            .background(if (on > 0) c.fillActive else c.fillSoft)
            .border(1.dp, if (on > 0) c.fillActiveEdge else Color.Transparent, Radius.pill)
            .clickable(onClick = onClick, role = Role.Button, onClickLabel = "フィルターをひらく")
            .padding(horizontal = Space.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (on > 0) c.text else c.textMuted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Space.s1))
        Text(if (on > 0) "フィルター $on" else "フィルター", style = MaterialTheme.typography.bodyMedium, color = c.text,
            fontWeight = if (on > 0) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
    }
}

/**
 * Reply, boost, star, bookmark under a post. The look stays small (a 32dp pill on a soft
 * wash) and the press area is 48dp, as the web does on touch screens. What you did shows as
 * a darker wash and a firmer edge, not as a second colour.
 */
@Composable
fun ActChip(icon: ImageVector, count: Int, on: Boolean, label: String, onClick: () -> Unit) {
    val c = SukhiTheme.colors
    Box(Modifier.minimumInteractiveComponentSize().clickable(onClick = onClick, role = Role.Button), contentAlignment = Alignment.Center) {
        Row(
            Modifier.heightIn(min = 32.dp).widthIn(min = 40.dp).clip(Radius.pill)
                .background(if (on) c.fillActive else c.fillSoft)
                .border(1.dp, if (on) c.fillActiveEdge else Color.Transparent, Radius.pill)
                .padding(horizontal = Space.s3),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = label, tint = if (on) c.text else c.textMuted, modifier = Modifier.size(18.dp))
            if (count > 0) {
                Spacer(Modifier.width(Space.s1))
                Text("$count", color = if (on) c.text else c.textMuted, style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

/** The one thing to press on a screen: a pill in the deep orange. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = SukhiTheme.colors
    Button(onClick, modifier.heightIn(min = TapMin), enabled = enabled, shape = Radius.pill,
        colors = ButtonDefaults.buttonColors(containerColor = c.accentStrong, contentColor = c.onAccent, disabledContainerColor = c.fillActive, disabledContentColor = c.textMuted),
        contentPadding = PaddingValues(horizontal = Space.s6)) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

/** Everything else you press: a pill outline in the control edge. [danger] for "this undoes". */
@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false) {
    val c = SukhiTheme.colors
    OutlinedButton(onClick, modifier.heightIn(min = TapMin), enabled = enabled, shape = Radius.pill,
        border = BorderStroke(1.dp, if (danger) c.danger else c.control),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = c.surface, contentColor = if (danger) c.danger else c.text),
        contentPadding = PaddingValues(horizontal = Space.s5)) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

/** Text fields: surface inside, the control edge, the deep orange when focused. */
@Composable
fun sukhiFieldColors(): TextFieldColors {
    val c = SukhiTheme.colors
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = c.surface, unfocusedContainerColor = c.surface,
        focusedBorderColor = c.accentStrong, unfocusedBorderColor = c.control,
        cursorColor = c.accentStrong, focusedLeadingIconColor = c.textMuted, unfocusedLeadingIconColor = c.textMuted,
        focusedPlaceholderColor = c.textMuted, unfocusedPlaceholderColor = c.textMuted,
    )
}

@Composable
fun sukhiSwitchColors(): SwitchColors {
    val c = SukhiTheme.colors
    return SwitchDefaults.colors(checkedTrackColor = c.accentStrong, checkedThumbColor = c.onAccent, uncheckedBorderColor = c.control, uncheckedThumbColor = c.control, uncheckedTrackColor = c.surface)
}

/** A place to go, with a word on what is there (きょう, 設定). */
@Composable
fun ChoiceRow(icon: ImageVector?, title: String, sub: String?, onClick: () -> Unit, titleColor: Color = Color.Unspecified, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = Space.s4, vertical = Space.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(Space.s4))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = titleColor)
            if (!sub.isNullOrBlank()) Text(sub, color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
    Hairline(Modifier.padding(horizontal = Space.s4))
}

/**
 * One emoji reaction under a post, as the web's .reaction-chip: a small pill on a soft wash, the
 * one you added on a darker wash with a firmer edge. Read aloud as "blobcat 3".
 */
@Composable
fun ReactionChip(count: Int, me: Boolean, label: String, onClick: (() -> Unit)? = null, emoji: @Composable () -> Unit) {
    val c = SukhiTheme.colors
    Row(
        Modifier.clearAndSetSemantics {
            contentDescription = "$label $count" + if (me) "、自分も" else ""
            if (onClick != null) onClick(if (me) "外す" else "自分も付ける") { onClick(); true }
        }
            .let { if (onClick != null) it.minimumInteractiveComponentSize() else it }
            .heightIn(min = 28.dp).clip(Radius.pill)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .background(if (me) c.fillActive else c.fillSoft)
            .border(1.dp, if (me) c.fillActiveEdge else Color.Transparent, Radius.pill)
            .padding(horizontal = Space.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.heightIn(min = 20.dp), contentAlignment = Alignment.Center) { emoji() }
        if (count > 0) {
            Spacer(Modifier.width(Space.s1))
            Text("$count", color = if (me) c.text else c.textMuted, style = MaterialTheme.typography.bodySmall,
                fontWeight = if (me) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

class NavItem(val label: String, val icon: ImageVector, val count: Int = 0)

/**
 * The thumb bar. As the web's .nav-bottom: the surface colour with a hairline on top, the
 * current place in the deep orange and bold, no pill behind it. An unread count is a plain
 * number beside the label, not a red dot.
 */
@Composable
fun SukhiNavBar(items: List<NavItem>, selected: Int?, onSelect: (Int) -> Unit) {
    val c = SukhiTheme.colors
    Column(Modifier.fillMaxWidth().background(c.surface)) {
        HorizontalDivider(thickness = 1.dp, color = c.border)
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Space.s1, vertical = Space.s1)) {
            items.forEachIndexed { i, it ->
                val on = selected == i
                val tint = if (on) c.accentStrong else c.textMuted
                Column(
                    Modifier.weight(1f).heightIn(min = 56.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(Radius.card))
                        .selectable(on, onClick = { onSelect(i) }, role = Role.Tab).padding(vertical = Space.s2),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(it.icon, null, tint = tint, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(Space.s1))
                    Text(if (it.count > 0) "${it.label} ${minOf(it.count, 99)}" else it.label, color = tint, style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (on || it.count > 0) FontWeight.Bold else FontWeight.Medium, maxLines = if (bigText) 2 else 1, overflow = TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

/**
 * A top that moves out of the way while you read down a list and comes back as soon as you
 * scroll up, by the same distance your finger moves (no animation to wait for). The status bar
 * keeps its place, so nothing slides under the clock.
 */
@Composable
fun HidingTop(top: @Composable () -> Unit, content: @Composable () -> Unit) {
    var height by remember { mutableIntStateOf(0) }
    var hidden by remember { mutableFloatStateOf(0f) }
    val conn = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (height == 0) return Offset.Zero
                val was = hidden
                hidden = (hidden - available.y).coerceIn(0f, height.toFloat())
                return Offset(0f, was - hidden)
            }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().nestedScroll(conn)) {
        Box(
            Modifier.fillMaxWidth().clipToBounds().layout { m, c ->
                val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                height = p.height
                val shown = (p.height - hidden.roundToInt()).coerceIn(0, p.height)
                layout(p.width, shown) { p.place(0, shown - p.height) }
            },
        ) { top() }
        Box(Modifier.weight(1f)) { content() }
    }
}

/** The app's mark: the star of the launcher icon on a round ground, drawn (no image to load). */
@Composable
fun StarMark(size: androidx.compose.ui.unit.Dp, ground: Color, star: Color, modifier: Modifier = Modifier) {
    val pts = listOf(54f to 30f, 58f to 44f, 72f to 44f, 61f to 52f, 65f to 66f, 54f to 58f, 43f to 66f, 47f to 52f, 36f to 44f, 50f to 44f)
    androidx.compose.foundation.Canvas(modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape).background(ground)) {
        // a launcher's mask shows about the middle 72 of the icon's 108
        val k = this.size.width / 72f
        val path = androidx.compose.ui.graphics.Path().apply {
            pts.forEachIndexed { i, (x, y) -> if (i == 0) moveTo((x - 18f) * k, (y - 18f) * k) else lineTo((x - 18f) * k, (y - 18f) * k) }
            close()
        }
        drawPath(path, star)
    }
}
