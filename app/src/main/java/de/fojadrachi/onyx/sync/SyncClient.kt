@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.fojadrachi.onyx.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

sealed interface SyncEvent {
    data object Connected : SyncEvent
    data object Disconnected : SyncEvent
    data class Welcome(val token: String) : SyncEvent
    data class State(val state: SyncState) : SyncEvent
    data class Pong(val c: Double, val s: Double, val r: Double) : SyncEvent
    /** Sync vorbei: "host_ended", "host_left", "expired", "kicked", "left", "not_found", "full", "account_required" */
    data class Ended(val reason: String) : SyncEvent
    data class Error(val error: String) : SyncEvent
}

/** REST-Aufrufe und WebSocket zum Sync-Server (wie src/sync.rs, Client „android“). */
class SyncClient(private val http: OkHttpClient, private val server: String = SyncLogic.SERVER) {

    data class Created(val code: String, val token: String)

    /** Neuen Sync anlegen; [accountToken] weist das Playtube-Konto nach (Authorization: Bearer). */
    suspend fun create(name: String, accountToken: String? = null): Created = withContext(Dispatchers.IO) {
        val body = JSONObject().put("name", name).put("client", CLIENT).toString().toRequestBody(JSON)
        val req = Request.Builder().url("$server/api/jam").post(body)
            .apply { accountToken?.let { header("Authorization", "Bearer $it") } }
            .build()
        http.newCall(req).execute().use { res ->
            if (res.code == 401) error(ACCOUNT_REQUIRED)
            if (!res.isSuccessful) error("HTTP ${res.code}")
            val o = JSONObject(res.body?.string().orEmpty())
            Created(o.getString("code"), o.getString("token"))
        }
    }

    /** Gibt es den Sync? (false = unbekannt oder abgelaufen) */
    suspend fun exists(code: String): Boolean = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("$server/api/jam/$code").build()).execute().use { res ->
            if (res.code == 404) return@use false
            if (!res.isSuccessful) error("HTTP ${res.code}")
            true
        }
    }

    /** Laufende Verbindung; baut sie bei Abbrüchen selbst wieder auf. */
    inner class Connection(
        scope: CoroutineScope,
        private val code: String,
        @Volatile private var name: String,
        @Volatile private var token: String?,
        /** Konto-Token fürs hello: der Server lässt nur Playtube-Konten mithören. */
        private val account: () -> String?,
        private val onEvent: (SyncEvent) -> Unit,
    ) {
        private val outgoing = Channel<JSONObject>(Channel.UNLIMITED)
        @Volatile private var socket: WebSocket? = null
        private val job: Job = scope.launch(Dispatchers.IO) { run() }

        fun send(msg: JSONObject) {
            outgoing.trySend(msg)
        }

        /** Anzeigenamen ändern; erneutes hello mit Token behält den Teilnehmer. */
        fun rename(newName: String) {
            name = newName
            if (token != null) send(hello())
        }

        fun close() {
            job.cancel()
            socket?.close(1000, null)
        }

        private fun hello() = JSONObject().put("t", "hello").put("name", name).put("client", CLIENT)
            .put("token", token ?: JSONObject.NULL).put("account", account() ?: JSONObject.NULL)

        private suspend fun run() {
            var wait = 1000L
            val url = server.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/api/jam/$code/ws"
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                val closed = Channel<Boolean>(1)
                val listener = object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send(hello().toString())
                        onEvent(SyncEvent.Connected)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val v = runCatching { JSONObject(text) }.getOrNull() ?: return
                        when (v.optString("t")) {
                            "pong" -> onEvent(SyncEvent.Pong(v.optDouble("c"), v.optDouble("s"), System.currentTimeMillis().toDouble()))
                            "welcome" -> {
                                token = v.optString("token").ifEmpty { null }
                                onEvent(SyncEvent.Welcome(token.orEmpty()))
                            }
                            "state" -> onEvent(SyncEvent.State(SyncLogic.state(v)))
                            "ended" -> {
                                onEvent(SyncEvent.Ended(v.optString("reason", "ended")))
                                closed.trySend(true)
                                webSocket.close(1000, null)
                            }
                            "error" -> {
                                val e = v.optString("error", "error")
                                if (e in setOf("not_found", "kicked", "full", ACCOUNT_REQUIRED)) {
                                    onEvent(SyncEvent.Ended(e))
                                    closed.trySend(true)
                                    webSocket.close(1000, null)
                                } else onEvent(SyncEvent.Error(e))
                            }
                        }
                    }

                    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                        closed.trySend(false)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        closed.trySend(false)
                    }
                }
                val ws = http.newWebSocket(Request.Builder().url(url).build(), listener)
                socket = ws
                var pings = 0
                var finished = false
                // Senden und Pingen, bis die Verbindung zu ist
                while (true) {
                    val done: Boolean? = select {
                        closed.onReceive { it }
                        outgoing.onReceive { msg ->
                            ws.send(msg.toString())
                            null
                        }
                        // Anfangs schnell hintereinander (Zeitabgleich), danach alle 15 s
                        onTimeout(if (pings < 6) 800L else 15_000L) {
                            pings++
                            ws.send(JSONObject().put("t", "ping").put("c", System.currentTimeMillis().toDouble()).toString())
                            null
                        }
                    }
                    if (done != null) {
                        finished = done
                        break
                    }
                }
                if (finished) return
                onEvent(SyncEvent.Disconnected)
                delay(wait)
                wait = (wait * 2).coerceAtMost(20_000)
            }
        }
    }

    companion object {
        const val CLIENT = "android"
        /** Der Server lässt nur mit gültigem Playtube-Konto in den Sync. */
        const val ACCOUNT_REQUIRED = "account_required"
        private val JSON = "application/json".toMediaType()
    }
}
