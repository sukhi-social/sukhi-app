package social.sukhi.shell

import android.content.Intent
import android.graphics.Color
import androidx.activity.SystemBarStyle
import android.net.Uri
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
        handle(intent)
        setContent { SukhiTheme { SukhiApp(vm, openUrl = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i == null) return
        val pushed = i.getStringExtra(social.sukhi.shell.notify.Push.EXTRA_ACCOUNT)
        if (pushed != null) { i.removeExtra(social.sukhi.shell.notify.Push.EXTRA_ACCOUNT); vm.openFromPush(pushed); return }
        val u = i.data ?: return
        if (u.scheme == "social.sukhi.shell" && u.host == "callback") {
            u.getQueryParameter("code")?.let { vm.finishLogin(it, u.getQueryParameter("state")) }
        }
    }
}
