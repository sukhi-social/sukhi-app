package social.sukhi.shell.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Accent = Color(0xFFA8501A)
val Paper = Color(0xFFFFFAF4)
val Ink = Color(0xFF3B2A20)
val Muted = Color(0xFF8A7466)
val Chip = Color(0xFFFCEBDA)
val Line = Color(0xFFF0E2D4)

@Composable
fun SukhiTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = lightColorScheme(
        primary = Accent, onPrimary = Color.White, background = Paper, onBackground = Ink,
        surface = Paper, onSurface = Ink, surfaceVariant = Chip, onSurfaceVariant = Muted,
        secondaryContainer = Chip, onSecondaryContainer = Accent, outlineVariant = Line,
    ),
    content = content,
)
