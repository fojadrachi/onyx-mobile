package de.fojadrachi.onyx.sync

import android.content.Context
import androidx.core.content.edit
import de.fojadrachi.onyx.innertube.Song
import de.fojadrachi.onyx.player.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Zustand des Syncs für die Oberfläche. */
data class SyncUi(
    val code: String,
    val connected: Boolean = false,
    val state: SyncState? = null,
)

/**
 * Gemeinsam hören: verbindet sich mit dem Sync-Server und hält den eigenen Player im Gleichlauf
 * (alle 0,5 s und nach jedem neuen Stand), wie Onyx Desktop (view.rs: sync_step).
 */
class SyncManager(
    context: Context,
    private val scope: CoroutineScope,
    private val client: SyncClient,
    private val player: PlayerConnection,
    private val name: () -> String,
    private val events: MutableSharedFlow<String>,
    /** Sync gibt es nur mit Playtube-Konto: Token der Anmeldung oder null. */
    private val accountToken: () -> String? = { null },
) {
    private val prefs = context.getSharedPreferences("onyx_sync", Context.MODE_PRIVATE)
    private val _ui = MutableStateFlow<SyncUi?>(null)
    val ui: StateFlow<SyncUi?> = _ui.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private var conn: SyncClient.Connection? = null
    private var loop: Job? = null
    private val clock = Clock()

    // Merker gegen Doppelungen (wie SyncSession in view.rs)
    private var lastLoad: Pair<String, Long>? = null
    private var lastSeek = 0L
    private var endedSent = ""
    private var durSent = ""
    private var unplayableSent = ""
    private var quietUntil = 0L

    val active: Boolean get() = _ui.value != null
    val canControl: Boolean get() = _ui.value?.state?.canControl ?: false

    /** Nach einem Neustart als derselbe Teilnehmer wieder beitreten (nur angemeldet). */
    fun restore() {
        val code = prefs.getString("code", null) ?: return
        if (accountToken() == null) {
            prefs.edit { clear() }
            return
        }
        connect(code, prefs.getString("token", null))
    }

    private fun requireAccount(): String? = accountToken() ?: run {
        events.tryEmit(NEED_ACCOUNT)
        null
    }

    fun start() {
        if (active || _busy.value) return
        val account = requireAccount() ?: return
        _busy.value = true
        scope.launch {
            try {
                val created = client.create(name(), account)
                connect(created.code, created.token)
                quietUntil = now() + 3000
                // Was gerade läuft, kommt gleich in den Sync
                val st = player.state.value
                st.current?.let { song ->
                    send(itemMsg(song).put("t", "add"))
                    val pos = player.positionMs / 1000.0
                    if (pos > 2) send(JSONObject().put("t", "seek").put("pos", pos))
                    if (!st.playing) send(JSONObject().put("t", "pause"))
                }
            } catch (e: Exception) {
                de.fojadrachi.onyx.diag.Diag.line("Sync starten fehlgeschlagen: ${e.message}")
                events.tryEmit(
                    if (e.message == SyncClient.ACCOUNT_REQUIRED) endedText(SyncClient.ACCOUNT_REQUIRED)
                    else "Sync konnte nicht gestartet werden: ${e.message}",
                )
            } finally {
                _busy.value = false
            }
        }
    }

    /** Beitreten mit Code oder Einladungslink. */
    fun join(input: String) {
        val code = SyncLogic.normalizeCode(input) ?: run {
            events.tryEmit("Ungültiger Sync-Code")
            return
        }
        if (_ui.value?.code == code) return
        requireAccount() ?: return
        _busy.value = true
        scope.launch {
            try {
                if (!client.exists(code)) {
                    events.tryEmit("Diesen Sync gibt es nicht (mehr)")
                    return@launch
                }
                if (active) leave()
                connect(code, null)
            } catch (e: Exception) {
                de.fojadrachi.onyx.diag.Diag.line("Sync nicht erreichbar: ${e.message}")
                events.tryEmit("Sync nicht erreichbar: ${e.message}")
            } finally {
                _busy.value = false
            }
        }
    }

    private fun connect(code: String, token: String?) {
        conn?.close()
        prefs.edit { putString("code", code); putString("token", token) }
        _ui.value = SyncUi(code)
        conn = client.Connection(scope, code, name(), token, accountToken) { ev -> scope.launch { onEvent(ev) } }
        loop?.cancel()
        loop = scope.launch {
            while (isActive) {
                step()
                delay(500)
            }
        }
    }

    private fun onEvent(ev: SyncEvent) {
        when (ev) {
            SyncEvent.Connected -> _ui.update { it?.copy(connected = true) }
            SyncEvent.Disconnected -> _ui.update { it?.copy(connected = false) }
            is SyncEvent.Welcome -> prefs.edit { putString("token", ev.token) }
            is SyncEvent.Pong -> clock.add(ev.c, ev.s, ev.r)
            is SyncEvent.State -> {
                clock.hint(ev.state.serverNow)
                _ui.update { it?.copy(state = ev.state, connected = true) }
                step()
            }
            is SyncEvent.Ended -> {
                events.tryEmit(endedText(ev.reason))
                finish()
            }
            is SyncEvent.Error -> {
                de.fojadrachi.onyx.diag.Diag.line("Sync-Fehler: ${ev.error}")
                events.tryEmit("Sync: ${errorText(ev.error)}")
            }
        }
    }

    /** Eigenen Player an den Sync angleichen. */
    private fun step() {
        val st = _ui.value?.state ?: return
        if (now() < quietUntil) return
        val ps = player.state.value
        val video = player.currentId
        val local = Local(
            videoId = video,
            pos = player.positionMs / 1000.0,
            paused = !player.playWhenReady,
            loading = player.isLoading,
            finished = ps.ended,
        )
        val want = SyncLogic.target(st, clock.serverNow())
        for (s in SyncLogic.decide(want, local)) {
            when (s) {
                is Step.Load -> {
                    val w = want!!
                    val recent = lastLoad?.let { it.first == w.item.videoId && now() - it.second < 12_000 } ?: false
                    if (!recent) {
                        lastLoad = w.item.videoId to now()
                        player.load(song(w.item), (s.pos * 1000).toLong(), s.play)
                    }
                }
                is Step.Seek -> if (now() - lastSeek > 3000) {
                    lastSeek = now()
                    player.seekTo((s.pos * 1000).toLong())
                }
                Step.Play -> player.resume()
                Step.Pause -> player.pause()
            }
        }
        if (want != null && video == want.item.videoId) {
            // Ende melden (der Server prüft selbst, ob es stimmt)
            if (local.finished && endedSent != want.item.id) {
                endedSent = want.item.id
                send(JSONObject().put("t", "ended").put("itemId", want.item.id))
            }
            // Länge nachliefern, falls der Server sie nicht kennt
            val dur = player.durationMs / 1000.0
            if (want.item.dur == null && dur >= 1 && durSent != want.item.id) {
                durSent = want.item.id
                send(JSONObject().put("t", "duration").put("itemId", want.item.id).put("dur", Math.round(dur)))
            }
        }
    }

    fun reportUnplayable(videoId: String) {
        val cur = _ui.value?.state?.current ?: return
        if (cur.videoId != videoId || unplayableSent == cur.id) return
        unplayableSent = cur.id
        send(JSONObject().put("t", "unplayable").put("itemId", cur.id))
    }

    // ------------------------------------------------------------------ Befehle

    fun add(songs: List<Song>) {
        when (songs.size) {
            0 -> return
            1 -> {
                send(itemMsg(songs[0]).put("t", "add"))
                events.tryEmit("„${songs[0].title}“ zum Sync hinzugefügt")
            }
            else -> {
                val arr = JSONArray()
                songs.take(100).forEach { arr.put(itemMsg(it)) }
                send(JSONObject().put("t", "addMany").put("items", arr))
                events.tryEmit("${minOf(songs.size, 100)} Songs zum Sync hinzugefügt")
            }
        }
    }

    private fun control(msg: JSONObject) {
        if (!canControl) {
            events.tryEmit("Nur der Host darf den Sync steuern")
            return
        }
        send(msg)
    }

    fun toggle() = control(JSONObject().put("t", if (_ui.value?.state?.playback?.paused != false) "play" else "pause"))
    fun skip() = control(JSONObject().put("t", "skip"))
    fun previous() = control(JSONObject().put("t", "previous"))
    fun seek(sec: Double) = control(JSONObject().put("t", "seek").put("pos", sec))
    fun jump(itemId: String) = control(JSONObject().put("t", "jump").put("itemId", itemId))
    fun remove(itemId: String) = send(JSONObject().put("t", "remove").put("itemId", itemId))
    fun move(itemId: String, to: Int) = control(JSONObject().put("t", "move").put("itemId", itemId).put("to", to))
    fun setAllControl(on: Boolean) = send(JSONObject().put("t", "settings").put("allControl", on))

    fun rename(newName: String) = conn?.rename(newName)

    fun leave() {
        send(JSONObject().put("t", "leave"))
        finish()
    }

    fun end() {
        send(JSONObject().put("t", "end"))
        finish()
    }

    private fun finish() {
        val c = conn
        conn = null
        loop?.cancel()
        loop = null
        // Abmelden kurz verzögert schließen, damit „leave“/„end“ noch rausgeht
        scope.launch {
            delay(800)
            c?.close()
        }
        prefs.edit { clear() }
        _ui.value = null
        lastLoad = null
        endedSent = ""; durSent = ""; unplayableSent = ""
    }

    private fun send(msg: JSONObject) {
        conn?.send(msg)
    }

    private fun itemMsg(s: Song) = SyncLogic.itemJson(s.id, s.title, s.artist, s.thumbnail, s.duration)

    private fun now() = System.currentTimeMillis()

    companion object {
        const val NEED_ACCOUNT = "Für den Sync brauchst du ein Playtube-Konto"

        fun song(i: Item) = Song(i.videoId, i.title, i.artist, i.thumb.ifEmpty { null }, (i.dur ?: 0.0).toInt())

        fun endedText(reason: String) = when (reason) {
            "host_ended" -> "Der Host hat den Sync beendet"
            "host_left" -> "Der Host hat den Sync verlassen"
            "expired" -> "Der Sync ist abgelaufen"
            "kicked" -> "Du wurdest aus dem Sync entfernt"
            "not_found" -> "Diesen Sync gibt es nicht (mehr)"
            "full" -> "Der Sync ist voll"
            "left" -> "Du hast den Sync verlassen"
            SyncClient.ACCOUNT_REQUIRED -> "Deine Anmeldung gilt nicht mehr. Melde dich neu an, um im Sync mitzuhören"
            else -> "Sync beendet"
        }

        fun errorText(e: String) = when (e) {
            "not_allowed", "forbidden" -> "Nur der Host darf das"
            else -> e
        }
    }
}
