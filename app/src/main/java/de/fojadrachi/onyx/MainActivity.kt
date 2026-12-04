package de.fojadrachi.onyx

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.fojadrachi.onyx.data.Links
import de.fojadrachi.onyx.data.Playlist
import de.fojadrachi.onyx.data.Track
import de.fojadrachi.onyx.ui.Actions
import de.fojadrachi.onyx.ui.OnyxApp
import de.fojadrachi.onyx.ui.OnyxTheme
import de.fojadrachi.onyx.ui.OnyxViewModel

class MainActivity : ComponentActivity() {

    private val vm: OnyxViewModel by viewModels()

    private val consentLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        vm.onConsentResult(r.resultCode == Activity.RESULT_OK, r.data)
    }

    private val actions = object : Actions {
        override fun signIn() = vm.signIn()
        override fun signOut() = vm.signOut()
        override fun refresh() = vm.loadLibrary()
        override fun open(p: Playlist) = vm.openPlaylist(p)
        override fun openLikes() = vm.openLikes()
        override fun close() = vm.closePlaylist()
        override fun dismissError() = vm.dismissError()
        override fun play(track: Track?, playlist: Playlist) = openInYouTubeMusic(track, playlist)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            LaunchedEffect(state.consent) {
                val pi = state.consent ?: return@LaunchedEffect
                vm.consentLaunched()
                consentLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            }
            OnyxTheme { OnyxApp(state, actions) }
        }
    }

    /** Song oder ganze Playlist in der YouTube-Music-App öffnen (sonst im Browser). */
    private fun openInYouTubeMusic(track: Track?, playlist: Playlist) {
        val uri = Links.musicUrl(track?.videoId, playlist.id).toUri()
        val intent = Intent(Intent.ACTION_VIEW, uri).setPackage(Links.YT_MUSIC_PACKAGE)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        }
    }
}
