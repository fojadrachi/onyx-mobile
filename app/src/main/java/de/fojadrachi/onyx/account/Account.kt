package de.fojadrachi.onyx.account

import android.content.Context
import androidx.core.content.edit
import de.fojadrachi.onyx.auth.Vault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Ablage der Anmeldung (Token und Konto). */
interface AccountStorage {
    fun load(): AccountSession?
    fun save(session: AccountSession)
    fun clear()
}

/** Token verschlüsselt (Android-Keystore), Konto als JSON daneben. */
class PrefsAccountStorage(context: Context) : AccountStorage {
    private val prefs = context.getSharedPreferences("onyx_account", Context.MODE_PRIVATE)
    private val vault = Vault("onyx_playtube")

    override fun load(): AccountSession? {
        val token = prefs.getString("token", null)?.let { runCatching { vault.decrypt(it) }.getOrNull() } ?: return null
        val user = prefs.getString("user", null)?.let { runCatching { PlaytubeUser.from(JSONObject(it)) }.getOrNull() } ?: return null
        return AccountSession(token, user)
    }

    override fun save(session: AccountSession) {
        prefs.edit { putString("token", vault.encrypt(session.token)); putString("user", session.user.toJson().toString()) }
    }

    override fun clear() {
        prefs.edit { clear() }
    }
}

/**
 * Anmeldung beim Playtube-Konto. Sync gibt es nur damit; der Name im Sync ist der Kontoname.
 * [onSignedOut] meldet, wenn die Anmeldung endet (selbst abgemeldet oder vom Server beendet).
 */
class Account(
    private val api: AccountApi,
    private val storage: AccountStorage,
    private val scope: CoroutineScope,
) {
    private var session: AccountSession? = runCatching { storage.load() }.getOrNull()
    private val _user = MutableStateFlow(session?.user)
    val user: StateFlow<PlaytubeUser?> = _user.asStateFlow()
    val signedIn: Boolean get() = _user.value != null
    val token: String? get() = session?.token

    /** Wird aufgerufen, wenn die Anmeldung endet; Argument: Meldung oder null. */
    var onSignedOut: (String?) -> Unit = {}
    /** Kontoname hat sich geändert (z. B. vom Admin umbenannt). */
    var onRenamed: (String) -> Unit = {}

    suspend fun login(login: String, password: String) = use(api.login(login, password))

    suspend fun register(name: String, email: String, password: String, password2: String) {
        if (password != password2) throw AccountException("password_mismatch")
        use(api.register(name, email, password))
    }

    suspend fun resetRequest(email: String) = api.resetRequest(email)

    /** Konto mit allen Freundschaften und Anfragen löschen; danach abgemeldet. */
    suspend fun delete(password: String) {
        val t = session?.token ?: throw AccountException("unauthorized")
        api.deleteAccount(t, password)
        forget(null)
    }

    fun logout() {
        val t = session?.token
        forget(null)
        if (t != null) scope.launch { runCatching { api.logout(t) } }
    }

    /** Gespeicherte Anmeldung beim Start prüfen; ohne Server bleibt sie bestehen. */
    fun verify() {
        val t = session?.token ?: return
        scope.launch {
            when (val r = api.check(t)) {
                is TokenCheck.Valid -> if (session?.token == t) use(AccountSession(t, r.user))
                is TokenCheck.SignedOut -> if (session?.token == t) {
                    forget(AccountApi.errorText(if (r.reason == "unauthorized") "session_expired" else r.reason))
                }
                TokenCheck.Unknown -> Unit
            }
        }
    }

    private fun use(s: AccountSession) {
        val old = _user.value?.name
        session = s
        runCatching { storage.save(s) }
        _user.value = s.user
        if (old != null && old != s.user.name) onRenamed(s.user.name)
    }

    private fun forget(message: String?) {
        session = null
        runCatching { storage.clear() }
        _user.value = null
        onSignedOut(message)
    }
}
