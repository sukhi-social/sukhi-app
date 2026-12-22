package social.sukhi.shell

import android.content.Intent
import android.graphics.Color
import androidx.activity.SystemBarStyle
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import social.sukhi.shell.ui.SukhiApp
import social.sukhi.shell.ui.SukhiTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            // follows the device's light / dark, as SukhiTheme does
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        // only on a fresh start: after turning the phone, the share or sign-in was already handled
        if (savedInstanceState == null) handle(intent)
        setContent { SukhiTheme { SukhiApp(vm, openUrl = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** A share from another app: its words (a page title and link, say) and pictures. */
    private fun shared(i: Intent) {
        val text = i.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        val subject = i.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
        val words = if (subject.isNotEmpty() && !text.contains(subject)) listOf(subject, text).filter { it.isNotEmpty() }.joinToString("\n") else text
        @Suppress("DEPRECATION")
        val media: List<Uri> = when {
            i.action == Intent.ACTION_SEND_MULTIPLE ->
                (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)).orEmpty()
            else -> listOfNotNull(if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        }
        vm.share(words, media.filter { (contentResolver.getType(it) ?: i.type ?: "").startsWith("image/") })
    }

    private fun handle(i: Intent?) {
        if (i == null) return
        if (i.action == Intent.ACTION_SEND || i.action == Intent.ACTION_SEND_MULTIPLE) {
            shared(i)
            i.action = null // so turning the phone doesn't open it again
            return
        }
        val pushed = i.getStringExtra(social.sukhi.shell.notify.Push.EXTRA_ACCOUNT)
        if (pushed != null) { i.removeExtra(social.sukhi.shell.notify.Push.EXTRA_ACCOUNT); vm.openFromPush(pushed); return }
        val u = i.data ?: return
        if (u.scheme == "social.sukhi.shell" && u.host == "callback") {
            u.getQueryParameter("code")?.let { vm.finishLogin(it, u.getQueryParameter("state")) }
            // Misskey's MiAuth comes back with the session the app named
            ?: u.getQueryParameter("session")?.let { vm.finishMiAuth(it) }
        }
    }
}
