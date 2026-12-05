package de.fojadrachi.onyx.auth

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Login von YouTube Music: die Cookies aus dem Login-Fenster, verschlüsselt gespeichert. */
class AuthStore(context: Context) {
    private val prefs = context.getSharedPreferences("onyx_auth", Context.MODE_PRIVATE)
    private val vault = Vault("onyx_login")
    private val _cookie = MutableStateFlow(load())
    val cookie: StateFlow<String?> = _cookie.asStateFlow()

    val loggedIn: Boolean get() = _cookie.value != null

    fun save(cookie: String) {
        prefs.edit { putString(KEY, vault.encrypt(cookie)) }
        _cookie.value = cookie
    }

    fun clear() {
        prefs.edit { remove(KEY) }
        _cookie.value = null
    }

    private fun load(): String? = prefs.getString(KEY, null)?.let { runCatching { vault.decrypt(it) }.getOrNull() }

    companion object {
        private const val KEY = "cookie"
    }
}
