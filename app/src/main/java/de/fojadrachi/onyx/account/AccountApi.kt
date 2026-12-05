package de.fojadrachi.onyx.account

import de.fojadrachi.onyx.sync.SyncLogic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.IOException

/** Playtube-Konto (dasselbe wie in Playtube PC und Onyx Desktop). */
data class PlaytubeUser(
    val id: String,
    val name: String,
    val email: String = "",
    val share: Boolean = true,
    val admin: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("email", email).put("share", share).put("admin", admin)

    companion object {
        fun from(o: JSONObject?): PlaytubeUser? {
            if (o == null) return null
            val id = o.optString("id")
            val name = o.optString("name")
            if (id.isEmpty() || name.isEmpty()) return null
            return PlaytubeUser(id, name, o.optString("email"), o.optBoolean("share", true), o.optBoolean("admin", false))
        }
    }
}

data class AccountSession(val token: String, val user: PlaytubeUser)

/** Fehler mit dem Schlüssel des Servers („wrong_login“, „network“ …), siehe [AccountApi.errorText]. */
class AccountException(val key: String) : Exception(AccountApi.errorText(key))

/** Ergebnis der Prüfung einer gespeicherten Anmeldung. */
sealed interface TokenCheck {
    data class Valid(val user: PlaytubeUser) : TokenCheck
    data class SignedOut(val reason: String) : TokenCheck
    /** Server nicht erreichbar: Anmeldung behalten */
    data object Unknown : TokenCheck
}

/**
 * Konto-API auf dem Sync-Server (wie src/social.rs): REST mit `Authorization: Bearer <token>`,
 * Antworten mit `ok`/`error`. Die gespeicherte Anmeldung prüft der Live-Kanal `/api/social/ws`
 * (`auth` → `ready` oder `signedOut`).
 */
class AccountApi(private val http: OkHttpClient, private val server: String = SyncLogic.SERVER) {

    suspend fun login(login: String, password: String): AccountSession =
        session(call("POST", "/api/account/login", null, JSONObject().put("login", login.trim()).put("password", password).put("client", CLIENT)))

    suspend fun register(name: String, email: String, password: String): AccountSession =
        session(call("POST", "/api/account/register", null,
            JSONObject().put("name", name.trim()).put("email", email.trim()).put("password", password).put("client", CLIENT)))

    suspend fun resetRequest(email: String) {
        call("POST", "/api/account/reset-request", null, JSONObject().put("email", email.trim()))
    }

    /** Konto endgültig löschen (mit Passwort zur Bestätigung), wie in Playtube PC. */
    suspend fun deleteAccount(token: String, password: String) {
        call("DELETE", "/api/account", token, JSONObject().put("password", password))
    }

    suspend fun logout(token: String) {
        call("POST", "/api/account/logout", token, null)
    }

    /** REST-Aufruf; Fehler als [AccountException] mit dem Schlüssel des Servers. */
    suspend fun call(method: String, path: String, token: String?, body: JSONObject?): JSONObject = withContext(Dispatchers.IO) {
        val rb = (body ?: JSONObject()).toString().toRequestBody(JSON)
        val req = Request.Builder().url(server + path).header("User-Agent", USER_AGENT).apply {
            token?.let { header("Authorization", "Bearer $it") }
            when (method) {
                "GET" -> get()
                "PATCH" -> patch(rb)
                "DELETE" -> if (body != null) delete(rb) else delete()
                else -> post(rb)
            }
        }.build()
        val (status, text) = try {
            http.newCall(req).execute().use { it.code to it.body?.string().orEmpty() }
        } catch (e: IOException) {
            throw AccountException("network")
        }
        val value = runCatching { JSONObject(text) }.getOrNull()
        if (status in 200..299 && value?.optBoolean("ok", true) != false) return@withContext value ?: JSONObject()
        val err = value?.optString("error").orEmpty()
        throw AccountException(
            when {
                err.isNotEmpty() -> err
                status == 401 -> "unauthorized"
                status == 429 -> "rate_limited"
                else -> "failed"
            }
        )
    }

    /** Ist die gespeicherte Anmeldung noch gültig? */
    suspend fun check(token: String, timeoutMs: Long = 10_000): TokenCheck {
        val result = CompletableDeferred<TokenCheck>()
        val url = server.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/api/social/ws"
        val ws = http.newWebSocket(Request.Builder().url(url).header("User-Agent", USER_AGENT).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("t", "auth").put("token", token).put("client", CLIENT).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (o.optString("t")) {
                    "ready" -> PlaytubeUser.from(o.optJSONObject("user"))?.let { result.complete(TokenCheck.Valid(it)) }
                    "signedOut" -> result.complete(TokenCheck.SignedOut(o.optString("reason").ifEmpty { "unauthorized" }))
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                result.complete(TokenCheck.Unknown)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                result.complete(TokenCheck.Unknown)
            }
        })
        return try {
            withContext(Dispatchers.IO) { withTimeoutOrNull(timeoutMs) { result.await() } } ?: TokenCheck.Unknown
        } finally {
            ws.close(1000, null)
        }
    }

    private fun session(v: JSONObject): AccountSession {
        val token = v.optString("token")
        val user = PlaytubeUser.from(v.optJSONObject("user"))
        if (token.isEmpty() || user == null) throw AccountException("failed")
        return AccountSession(token, user)
    }

    companion object {
        const val CLIENT = "android"
        private const val USER_AGENT = "PlaytubeOnyx-Android"
        private val JSON = "application/json".toMediaType()

        /** Deutsche Meldung zu einem Fehlerschlüssel des Servers (wie social::error_text). */
        fun errorText(key: String): String = when (key) {
            "network" -> "Keine Verbindung zum Server."
            "banned" -> "Dieses Konto ist gesperrt."
            "not_found" -> "Gibt es auf dem Server (noch) nicht."
            "wrong_login" -> "Benutzername/E-Mail oder Passwort stimmt nicht."
            "wrong_password" -> "Das Passwort stimmt nicht."
            "locked" -> "Zu viele Fehlversuche. Das Konto ist 15 Minuten gesperrt – oder setze das Passwort zurück."
            "rate_limited" -> "Zu viele Versuche. Bitte warte eine Minute."
            "bad_name" -> "Benutzername: 3–20 Zeichen, nur A–Z, 0–9, _ . -"
            "bad_email" -> "Das ist keine gültige E-Mail-Adresse."
            "password_short" -> "Das Passwort ist zu kurz (mindestens 8 Zeichen)."
            "password_long" -> "Das Passwort ist zu lang."
            "password_mismatch" -> "Die Passwörter sind nicht gleich."
            "name_taken" -> "Dieser Benutzername ist schon vergeben."
            "email_taken" -> "Mit dieser E-Mail gibt es schon ein Konto – melde dich an oder setze das Passwort zurück."
            "mail_disabled" -> "Der Mailversand ist noch nicht eingerichtet. Bitte später noch einmal versuchen."
            "mail_failed" -> "Die E-Mail konnte nicht verschickt werden. Bitte später noch einmal versuchen."
            "unauthorized" -> "Bitte melde dich neu an."
            "session_expired" -> "Deine Anmeldung ist abgelaufen. Bitte melde dich neu an."
            "password_reset" -> "Dein Passwort wurde geändert. Bitte melde dich mit dem neuen an."
            "deleted" -> "Dein Konto ist gelöscht."
            else -> "Das hat nicht geklappt. Bitte versuch es noch einmal."
        }
    }
}
