package de.fojadrachi.onyx.pc

import android.os.Build
import de.fojadrachi.onyx.diag.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Geräteauswahl wie bei Spotify: „Dieses Handy“ oder ein Onyx-PC im WLAN. Ist ein PC gewählt,
 * steuert der Player ihn und zeigt dessen Stand ([state], jede Sekunde abgefragt).
 * Steuern geht nur mit demselben Playtube-Konto wie am PC: Für jede Verbindung holt die App beim
 * Sync-Server ein Einmal-Ticket ([ticket]), das der PC dort prüfen lässt. Das Konto-Token bleibt auf dem Handy.
 */
class PcRemote(
    private val scope: CoroutineScope,
    private val events: MutableSharedFlow<String>,
    /** Neues Einmal-Ticket; null = nicht mit Playtube-Konto angemeldet. */
    private val ticket: suspend () -> String?,
) {
    private val _selected = MutableStateFlow<PcDevice?>(null)
    /** Gesteuerter PC, null = dieses Handy. */
    val selected: StateFlow<PcDevice?> = _selected.asStateFlow()

    private val _state = MutableStateFlow<PcState?>(null)
    val state: StateFlow<PcState?> = _state.asStateFlow()

    private val _found = MutableStateFlow<List<PcDevice>>(emptyList())
    val found: StateFlow<List<PcDevice>> = _found.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private var connection: PcProtocol.Connection? = null
    private var poller: Job? = null

    /** PCs im WLAN suchen. */
    fun scan() {
        if (_scanning.value) return
        _scanning.value = true
        scope.launch {
            _found.value = withContext(Dispatchers.IO) { PcProtocol.discover() }
            _scanning.value = false
        }
    }

    /** PC wählen und verbinden (Ticket vom Server, dann "hello"). */
    fun select(device: PcDevice) {
        disconnect()
        scope.launch {
            val t = try {
                ticket()
            } catch (e: Exception) {
                events.tryEmit("Sync-Server nicht erreichbar: ${e.message}")
                return@launch
            }
            if (t == null) {
                events.tryEmit(NEED_ACCOUNT)
                return@launch
            }
            try {
                val (conn, name) = withContext(Dispatchers.IO) {
                    val c = PcProtocol.Connection.open(device)
                    try {
                        val reply = c.request("hello") {
                            put("ticket", t)
                            put("device", "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(60))
                        }
                        c to reply.optString("name", device.name).ifBlank { device.name }
                    } catch (e: Exception) {
                        c.close()
                        throw e
                    }
                }
                val dev = device.copy(name = name)
                connection = conn
                _selected.value = dev
                events.tryEmit("Steuert jetzt $name")
                poll(dev)
            } catch (e: PcProtocol.RemoteException) {
                events.tryEmit("PC: ${e.message}")
            } catch (e: Exception) {
                Diag.line("PC-Steuerung: Verbindung zu ${device.host}:${device.port} fehlgeschlagen: ${e.javaClass.simpleName}: ${e.message}")
                events.tryEmit("PC nicht erreichbar – läuft Onyx dort mit eingeschalteter Handy-Steuerung?")
            }
        }
    }

    /** Zurück zu „Dieses Handy“. */
    fun disconnect() {
        poller?.cancel()
        poller = null
        connection?.let { c -> scope.launch(Dispatchers.IO) { c.close() } }
        connection = null
        _selected.value = null
        _state.value = null
    }
    private fun poll(device: PcDevice) {
        poller = scope.launch {
            var failures = 0
            while (isActive) {
                val c = connection ?: break
                try {
                    val reply = withContext(Dispatchers.IO) { c.request("status") }
                    _state.value = PcProtocol.parseState(reply)
                    failures = 0
                } catch (e: Exception) {
                    failures++
                    if (failures >= 3) {
                        Diag.line("PC-Steuerung: Verbindung zu ${device.name} verloren: ${e.message}")
                        events.tryEmit("Verbindung zu ${device.name} verloren")
                        disconnect()
                        break
                    }
                }
                delay(1_000)
            }
        }
    }

    /** Befehl an den PC (siehe remote.rs am PC), danach den Stand sofort neu holen. */
    fun command(cmd: String, fill: JSONObject.() -> Unit = {}) {
        val c = connection ?: return
        scope.launch {
            try {
                val reply = withContext(Dispatchers.IO) {
                    c.request(cmd, fill)
                    c.request("status")
                }
                _state.value = PcProtocol.parseState(reply)
            } catch (e: PcProtocol.RemoteException) {
                events.tryEmit("PC: ${e.message}")
            } catch (_: Exception) {
                // Verbindungsfehler meldet die Abfrage
            }
        }
    }

    fun seekTo(seconds: Double) {
        val pos = _state.value?.position ?: return
        command("seek") { put("value", (seconds - pos).coerceIn(-3600.0, 3600.0)) }
    }

    fun setVolume(percent: Int) {
        _state.value = _state.value?.copy(volume = percent)
        command("set_volume") { put("value", percent.coerceIn(0, 100)) }
    }

    companion object {
        const val NEED_ACCOUNT = "Zum Steuern des PCs mit deinem Playtube-Konto anmelden (dasselbe wie in Onyx am PC)"
    }
}
