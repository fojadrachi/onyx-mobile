package de.fojadrachi.onyx

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import de.fojadrachi.onyx.auth.LoginActivity
import de.fojadrachi.onyx.discord.DiscordPresence
import de.fojadrachi.onyx.sync.SyncLogic
import de.fojadrachi.onyx.ui.MainViewModel
import de.fojadrachi.onyx.ui.OnyxRoot
import de.fojadrachi.onyx.ui.OnyxTheme

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    private val login = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) vm.onLoggedIn()
    }

    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        (application as OnyxApplication).player.connect()
        // Discord-Status über die Discord-App auf dem Handy (Social SDK); ohne SDK/Discord bleibt er aus
        DiscordPresence.init(this)
        // Für die Wiedergabe-Benachrichtigung (ab Android 13 nötig)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        handleIntent(intent)
        setContent {
            OnyxTheme(gold = vm.gold) {
                OnyxRoot(vm, onLogin = { login.launch(Intent(this, LoginActivity::class.java)) }, onShare = ::share)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Einladungslinks (sync.fojadrachi.de/CODE, playtube://jam/CODE) treten dem Sync bei. */
    private fun handleIntent(intent: Intent?) {
        val data = intent?.dataString ?: return
        SyncLogic.inviteLinkCode(data)?.let { vm.joinSync(it) }
    }

    private fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, null))
    }
}
