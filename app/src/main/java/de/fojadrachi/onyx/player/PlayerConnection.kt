package de.fojadrachi.onyx.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import de.fojadrachi.onyx.download.DownloadStore
import de.fojadrachi.onyx.innertube.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Was die Oberfläche vom Player wissen muss. */
data class PlayerState(
    val current: Song? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val queue: List<Song> = emptyList(),
    val index: Int = -1,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    /** Zu Ende gespielt (Player steht am Ende). */
    val ended: Boolean = false,
)

/** Verbindung der App zum Player-Dienst (MediaController). */
class PlayerConnection(private val context: Context, private val store: DownloadStore) {
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    fun connect() {
        if (controller != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = update()
            })
            update()
            pending.toList().forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(context))
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else {
            pending += block
            connect()
        }
    }

    private fun update() {
        val c = controller ?: return
        val items = (0 until c.mediaItemCount).map { MediaItems.song(c.getMediaItemAt(it)) }
        _state.value = PlayerState(
            current = c.currentMediaItem?.let(MediaItems::song),
            playing = c.isPlaying,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            queue = items,
            index = c.currentMediaItemIndex,
            shuffle = c.shuffleModeEnabled,
            repeat = c.repeatMode,
            ended = c.playbackState == Player.STATE_ENDED,
        )
    }

    private fun item(song: Song): MediaItem = MediaItems.from(song, store.cover(song.id)?.let(Uri::fromFile))

    // ------------------------------------------------------------------ Position

    val positionMs: Long get() = controller?.currentPosition ?: 0
    val durationMs: Long get() = controller?.duration?.takeIf { it > 0 } ?: ((state.value.current?.duration ?: 0) * 1000L)
    val playWhenReady: Boolean get() = controller?.playWhenReady ?: false
    val isLoading: Boolean get() = controller?.let { it.playbackState == Player.STATE_BUFFERING && it.currentPosition < 500 } ?: false
    val currentId: String? get() = controller?.currentMediaItem?.mediaId

    // ------------------------------------------------------------------ Befehle

    fun play(songs: List<Song>, start: Int = 0, shuffle: Boolean = false) = withController { c ->
        if (songs.isEmpty()) return@withController
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(songs.map(::item), if (shuffle) (songs.indices).random() else start.coerceIn(songs.indices), 0)
        c.prepare()
        c.play()
    }

    fun playNext(song: Song) = withController { c ->
        if (c.mediaItemCount == 0) return@withController play(listOf(song))
        c.addMediaItem(c.currentMediaItemIndex + 1, item(song))
    }

    fun enqueue(songs: List<Song>) = withController { c ->
        if (c.mediaItemCount == 0) return@withController play(songs)
        c.addMediaItems(songs.map(::item))
    }

    fun toggle() = withController { c -> if (c.isPlaying) c.pause() else { if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() } }
    fun pause() = withController { it.pause() }
    fun resume() = withController { c -> if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() }
    fun next() = withController { it.seekToNext() }
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController { it.seekTo(ms) }
    fun skipTo(index: Int) = withController { c -> if (index in 0 until c.mediaItemCount) { c.seekTo(index, 0); c.play() } }
    fun remove(index: Int) = withController { c -> if (index in 0 until c.mediaItemCount) c.removeMediaItem(index) }
    fun move(from: Int, to: Int) = withController { c -> if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) c.moveMediaItem(from, to) }
    fun setShuffle(on: Boolean) = withController { it.shuffleModeEnabled = on }
    fun cycleRepeat() = withController { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** Für den Sync: genau diesen Song laden, an Position [posMs] und je nach [play] starten. */
    fun load(song: Song, posMs: Long, play: Boolean) = withController { c ->
        c.shuffleModeEnabled = false
        c.repeatMode = Player.REPEAT_MODE_OFF
        c.setMediaItem(item(song), posMs)
        c.prepare()
        c.playWhenReady = play
    }

    fun stop() = withController { c -> c.stop(); c.clearMediaItems() }
}
