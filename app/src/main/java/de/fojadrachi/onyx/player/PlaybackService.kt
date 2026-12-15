package de.fojadrachi.onyx.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import de.fojadrachi.onyx.MainActivity
import de.fojadrachi.onyx.OnyxApplication
import de.fojadrachi.onyx.innertube.InnerTube
import de.fojadrachi.onyx.innertube.InnerTubeException
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Eigener Player (Media3/ExoPlayer) als Dienst: spielt im Hintergrund, zeigt die Wiedergabe in der
 * Benachrichtigung und auf dem Sperrbildschirm und reagiert auf Kopfhörer- und Bluetooth-Tasten.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val app get() = application as OnyxApplication

    /** Wiederholversuche nach abgelaufener Adresse je Song. */
    private val retries = HashMap<String, Int>()
    private var radioLoading = false

    override fun onCreate() {
        super.onCreate()
        val http = OkHttpDataSource.Factory(app.http)
        val upstream = DefaultDataSource.Factory(this, http)
        val resolving = ResolvingDataSource.Factory(upstream) { spec ->
            val uri = spec.uri
            if (uri.scheme != MediaItems.SCHEME) return@Factory spec
            val id = uri.lastPathSegment ?: return@Factory spec
            app.downloads.store.file(id)?.let { return@Factory spec.withUri(Uri.fromFile(it)) }
            val stream = try {
                runBlocking { app.streams.get(id) }
            } catch (e: InnerTubeException) {
                throw IOException(e.message, e)
            }
            spec.buildUpon().setUri(stream.url).setHttpRequestHeaders(mapOf("User-Agent" to stream.userAgent)).build()
        }
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(Listener(player))

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
    }

    private inner class Listener(private val player: ExoPlayer) : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            val item = player.currentMediaItem ?: return
            val id = item.mediaId
            val tries = retries[id] ?: 0
            val http = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
            Log.w(TAG, "Fehler bei $id (HTTP $http): ${error.message}")
            de.fojadrachi.onyx.diag.Diag.line("Player: Fehler bei $id (HTTP $http, Versuch $tries): ${error.errorCodeName} ${error.message}")
            // Abgelaufene oder abgelehnte Adresse: neu holen (bei 403 über den nächsten Player-Client) und an
            // derselben Stelle weiterspielen (wie Onyx Desktop)
            val rejected = http == 403 || http == 410
            if (tries < InnerTube.PLAYER_CLIENTS.size && (rejected || error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)) {
                retries[id] = tries + 1
                app.streams.invalidate(id, rejectedByServer = http == 403)
                val pos = player.currentPosition
                player.prepare()
                player.seekTo(pos)
                player.play()
                return
            }
            app.events.tryEmit("„${item.mediaMetadata.title}“ lässt sich nicht abspielen: ${rootMessage(error)}")
            app.sync.reportUnplayable(id)
            if (!app.sync.active && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            maybeExtendRadio(player)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) player.currentMediaItem?.mediaId?.let { retries.remove(it) }
        }
    }

    /** Endet die Warteschlange bald, kommen passende Songs nach (wie „Autoplay“ in YouTube Music). */
    private fun maybeExtendRadio(player: ExoPlayer) {
        if (app.sync.active || !app.settings.autoplay || radioLoading) return
        if (player.mediaItemCount == 0 || player.mediaItemCount - player.currentMediaItemIndex > 2) return
        val last = player.getMediaItemAt(player.mediaItemCount - 1).mediaId
        val known = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
        radioLoading = true
        scope.launch {
            try {
                val next = app.innerTube.next(last).songs.filter { it.id !in known }.take(25)
                player.addMediaItems(next.map { MediaItems.from(it) })
            } catch (e: Exception) {
                Log.w(TAG, "Radio: ${e.message}")
                de.fojadrachi.onyx.diag.Diag.line("Radio fehlgeschlagen: ${e.message}")
            } finally {
                radioLoading = false
            }
        }
    }

    private fun rootMessage(e: Throwable): String {
        var c: Throwable = e
        while (c.cause != null && c.cause !== c) c = c.cause!!
        return c.message ?: e.message ?: "Fehler"
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "OnyxPlayer"
    }
}
