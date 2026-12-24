package social.sukhi.shell.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import social.sukhi.shell.AppViewModel
import social.sukhi.shell.TRIP_STAGES

private val stageWords = mapOf(
    "received" to "リクエストを受けました",
    "signing" to "署名しました",
    "queued" to "キューに割り当てました",
    "sending" to "配信中です",
    "done" to "フローを完了しました",
)

/** The small card that follows the post you just sent on its way out (see AppViewModel.Trip). */
@Composable
fun TripCard(vm: AppViewModel, modifier: Modifier = Modifier) {
    val t = vm.trip ?: return
    val stage = TRIP_STAGES[t.stage]
    Surface(
        modifier.widthIn(max = 360.dp).fillMaxWidth(),
        shape = RoundedCornerShape(Radius.card), color = Sheet, border = BorderStroke(1.dp, Line), shadowElevation = 2.dp,
    ) {
        // the 隠す button keeps its own touch room on the right; the words and the bar end where it does
        Column(Modifier.padding(start = Space.s4, end = Space.s1, top = Space.s1, bottom = Space.s4)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("配信のようす", color = Muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = vm::hideTrip) { Text("隠す", color = Muted) }
            }
            // Read out as it changes, politely: one line for each step, no more.
            Column(Modifier.padding(end = Space.s3).semantics { liveRegion = LiveRegionMode.Polite }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stageWords[stage] ?: "", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    t.percent?.let { Text("$it%", color = Muted, style = MaterialTheme.typography.bodyMedium) }
                }
                if (t.delayed) Text("すこし遅れています", color = SukhiTheme.colors.accentStrong, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(Space.s2))
            val whole = if (t.done) 1f else (t.stage + (t.percent ?: 0) / 100f) / (TRIP_STAGES.size - 1)
            LinearProgressIndicator(
                progress = { whole.coerceIn(0f, 1f) },
                modifier = Modifier.padding(end = Space.s3).fillMaxWidth().height(4.dp),
                color = Accent, trackColor = FillActive, drawStopIndicator = {},
            )
        }
    }
}
