package social.sukhi.shell.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import social.sukhi.shell.AppViewModel
import social.sukhi.shell.data.Account
import social.sukhi.shell.data.Relationship
import social.sukhi.shell.data.Status

/*
 * Keeping yourself safe: mute, block, report. Mute is quiet and undone in a tap, so it asks
 * nothing. Block cuts follows both ways, so it asks once. A report goes to this server's
 * moderators, with an optional word and the post it was about.
 */

/** What the menus open; held by the screen that shows them. */
class SafetyAsk {
    var block by mutableStateOf<Account?>(null)
    var report by mutableStateOf<Pair<Account, Status?>?>(null)
}

/**
 * The three items, for a person's menu. [rel] is what we know of you and them (null: not yet
 * known, so the items read "mute" and "block"); [onRel] gets the new one after a change.
 */
@Composable
fun SafetyMenuItems(vm: AppViewModel, a: Account, rel: Relationship?, ask: SafetyAsk, status: Status? = null, closeMenu: () -> Unit, onRel: (Relationship) -> Unit = {}) {
    val muting = rel?.muting == true
    val blocking = rel?.blocking == true
    HorizontalDivider(color = Line)
    DropdownMenuItem(text = { Text(if (muting) "@${a.acct} のミュートを解く" else "@${a.acct} をミュート") },
        onClick = { closeMenu(); vm.mute(a, !muting, onRel) })
    DropdownMenuItem(text = { Text(if (blocking) "@${a.acct} のブロックを解く" else "@${a.acct} をブロック", color = if (blocking) Color.Unspecified else Danger) },
        onClick = { closeMenu(); if (blocking) vm.block(a, false, onRel) else ask.block = a })
    DropdownMenuItem(text = { Text("通報", color = Danger) }, onClick = { closeMenu(); ask.report = a to status })
}

/** The block question and the report form, when a menu asked for them. */
@Composable
fun SafetyDialogs(vm: AppViewModel, ask: SafetyAsk, onRel: (Relationship) -> Unit = {}) {
    ask.block?.let { a ->
        AlertDialog(
            onDismissRequest = { ask.block = null }, containerColor = Sheet,
            title = { Text("@${a.acct} をブロックしますか") },
            text = { Text("おたがいのフォローが外れて、この人の投稿は見えなくなります。あとで解くこともできます。") },
            confirmButton = { TextButton({ ask.block = null; vm.block(a, true, onRel) }) { Text("ブロックする", color = Danger) } },
            dismissButton = { TextButton({ ask.block = null }) { Text("やめる", color = Muted) } },
        )
    }
    ask.report?.let { (a, s) ->
        var comment by remember(a.id, s?.id) { mutableStateOf("") }
        var busy by remember(a.id, s?.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) ask.report = null }, containerColor = Sheet,
            title = { Text("@${a.acct} を通報") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.s2)) {
                    Text("このサーバーの運営に知らせます。" + if (s != null) "この投稿もいっしょに送ります。" else "", color = Muted, style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(comment, { comment = it }, Modifier.fillMaxWidth(), minLines = 3,
                        placeholder = { Text("通報の理由があれば書いてください（任意）") },
                        shape = RoundedCornerShape(Radius.sm), colors = sukhiFieldColors())
                }
            },
            confirmButton = {
                TextButton({ busy = true; vm.report(a, s, comment) { ok -> busy = false; if (ok) ask.report = null } }, enabled = !busy) {
                    Text(if (busy) "送っています" else "通報する", color = Danger)
                }
            },
            dismissButton = { TextButton({ ask.report = null }, enabled = !busy) { Text("やめる", color = Muted) } },
        )
    }
}

