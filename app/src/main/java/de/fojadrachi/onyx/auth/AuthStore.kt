package de.fojadrachi.onyx.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Login von YouTube Music: die Cookies aus dem Login-Fenster, verschlüsselt mit einem Schlüssel
 * aus dem Android-Keystore (wie Onyx Desktop mit DPAPI). Der Schlüssel verlässt das Gerät nie.
 */
class AuthStore(context: Context) {
    private val prefs = context.getSharedPreferences("onyx_auth", Context.MODE_PRIVATE)
    private val _cookie = MutableStateFlow(load())
    val cookie: StateFlow<String?> = _cookie.asStateFlow()

    val loggedIn: Boolean get() = _cookie.value != null

    fun save(cookie: String) {
        prefs.edit { putString(KEY, encrypt(cookie)) }
        _cookie.value = cookie
    }

    fun clear() {
        prefs.edit { remove(KEY) }
        _cookie.value = null
    }

    private fun load(): String? = prefs.getString(KEY, null)?.let { runCatching { decrypt(it) }.getOrNull() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val all = Base64.decode(stored, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
        return String(c.doFinal(all, 12, all.size - 12))
    }

    companion object {
        private const val KEY = "cookie"
        private const val ALIAS = "onyx_login"
    }
}
