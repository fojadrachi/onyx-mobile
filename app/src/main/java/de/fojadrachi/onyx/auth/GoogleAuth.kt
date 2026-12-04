package de.fojadrachi.onyx.auth

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

/**
 * Google-OAuth über die Authorization API von Google Play Services.
 *
 * Es gibt keine Client-ID im Code: Google erkennt die App am Paketnamen und am SHA-1 des
 * Signaturschlüssels. Beides muss in der Google Cloud Console als OAuth-Client vom Typ „Android“
 * eingetragen sein (siehe README.md der App).
 */
class GoogleAuth(context: Context) {

    sealed interface Outcome {
        /** Zugriffstoken liegt vor, die App darf die YouTube-API aufrufen. */
        data class Token(val accessToken: String, val email: String?) : Outcome

        /** Google braucht eine Bestätigung vom Nutzer (Kontoauswahl oder Zustimmung). */
        data class NeedsConsent(val intent: PendingIntent) : Outcome
    }

    private val client = Identity.getAuthorizationClient(context)
    private val prefs = context.getSharedPreferences("onyx_auth", Context.MODE_PRIVATE)

    /** E-Mail des zuletzt angemeldeten Kontos; damit klappt die stille Anmeldung auch bei mehreren Konten. */
    var email: String?
        get() = prefs.getString(KEY_EMAIL, null)
        private set(value) {
            prefs.edit { putString(KEY_EMAIL, value) }
        }

    /** True, solange der Nutzer sich nicht abgemeldet hat. */
    var signedIn: Boolean
        get() = prefs.getBoolean(KEY_SIGNED_IN, false)
        private set(value) {
            prefs.edit { putBoolean(KEY_SIGNED_IN, value) }
        }

    private fun request(): AuthorizationRequest {
        val builder = AuthorizationRequest.builder().setRequestedScopes(SCOPES)
        email?.let { builder.setAccount(Account(it, ACCOUNT_TYPE)) }
        return builder.build()
    }

    /** Holt ein Token. Hat der Nutzer schon zugestimmt, passiert das ohne Oberfläche. */
    suspend fun authorize(): Outcome = handle(client.authorize(request()).await())

    /** Ergebnis aus dem Zustimmungs-Dialog auswerten. */
    fun fromIntent(data: Intent?): Outcome = handle(client.getAuthorizationResultFromIntent(data))

    private fun handle(result: AuthorizationResult): Outcome {
        if (result.hasResolution()) {
            val pi = result.pendingIntent ?: error("Google lieferte keinen Anmelde-Dialog")
            return Outcome.NeedsConsent(pi)
        }
        val token = result.accessToken ?: error("Google lieferte kein Zugriffstoken")
        val mail = result.toGoogleSignInAccount()?.email
        if (mail != null) email = mail
        signedIn = true
        return Outcome.Token(token, mail ?: email)
    }

    /** Abgelaufenes oder ungültiges Token aus dem Cache von Play Services entfernen. */
    suspend fun clearToken(token: String) {
        runCatching { client.clearToken(ClearTokenRequest.builder().setToken(token).build()).await() }
    }

    /** Abmelden: Token verwerfen und die Freigabe bei Google zurückziehen. */
    suspend fun signOut(token: String?) {
        if (token != null) clearToken(token)
        email?.let { mail ->
            runCatching {
                client.revokeAccess(
                    RevokeAccessRequest.builder()
                        .setAccount(Account(mail, ACCOUNT_TYPE))
                        .setScopes(SCOPES)
                        .build()
                ).await()
            }
        }
        prefs.edit { clear() }
    }

    companion object {
        const val YOUTUBE_READONLY = "https://www.googleapis.com/auth/youtube.readonly"
        private val SCOPES = listOf(Scope(YOUTUBE_READONLY), Scope("email"))
        private const val ACCOUNT_TYPE = "com.google"
        private const val KEY_EMAIL = "email"
        private const val KEY_SIGNED_IN = "signed_in"
    }
}
