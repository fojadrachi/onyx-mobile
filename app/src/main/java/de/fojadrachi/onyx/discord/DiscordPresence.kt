package de.fojadrachi.onyx.discord

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.discord.socialsdk.DiscordSocialSdkInit
import de.fojadrachi.onyx.BuildConfig

/**
 * Discord Rich Presence ("Hört Playtube Onyx") ueber das offizielle Discord Social SDK.
 *
 * Die SDK-Aufrufe (C++, siehe cpp/discord_presence.cpp) laufen alle auf einem eigenen Thread, der
 * auch die SDK-Callbacks abarbeitet. Fehlt die native Bibliothek oder die Discord-App, bleibt die
 * Presence einfach aus; die Musikwiedergabe ist davon nie betroffen.
 *
 * Standard ohne Anmeldung: die Presence geht direkt an die installierte, angemeldete Discord-App
 * (SDK 1.10+, Android 7+). Fallback: "Discord-Konto verknuepfen" (OAuth2 mit PKCE, nur Scopes
 * openid + sdk.social_layer_presence); der Refresh-Token liegt nur in den App-Einstellungen.
 */
object DiscordPresence {
    private const val TAG = "DiscordPresence"
    private const val CALLBACK_INTERVAL_MS = 1_000L
    private const val PREFS = "discord"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_REFRESH = "refresh_token"

    private var handler: Handler? = null
    private var lastPlan: PresencePlan? = null
    private var appContext: Context? = null
    private var libraryLoaded = false
    /** Liefert die aktuelle Presence (gesetzt von OnyxApplication), für das Wiedereinschalten. */
    var current: (() -> PresencePlan?)? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun isLinked(context: Context): Boolean = !prefs(context).getString(KEY_REFRESH, null).isNullOrEmpty()

    @Synchronized
    fun init(activity: Activity) {
        appContext = activity.applicationContext
        if (handler != null || !isEnabled(activity)) return
        try {
            DiscordSocialSdkInit.setEngineActivity(activity)
            if (!libraryLoaded) System.loadLibrary("onyx_discord")
            libraryLoaded = true
        } catch (e: LinkageError) { // fehlende .so, Klasse nicht ladbar (z. B. Robolectric)
            Log.w(TAG, "Native Bibliothek fehlt - keine Discord-Presence", e)
            return
        }
        val refresh = prefs(activity).getString(KEY_REFRESH, null)
        val thread = HandlerThread("discord-presence").also { it.start() }
        val worker = Handler(thread.looper)
        handler = worker
        worker.post {
            nativeInit(BuildConfig.DISCORD_APPLICATION_ID, refresh)
            worker.post(object : Runnable {
                override fun run() {
                    nativeRunCallbacks()
                    worker.postDelayed(this, CALLBACK_INTERVAL_MS)
                }
            })
        }
    }

    /** Schalter in den Einstellungen. Aus = Presence sofort weg und SDK beendet. */
    fun setEnabled(activity: Activity, enabled: Boolean) {
        prefs(activity).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) {
            init(activity)
            current?.let { update(it()) }
        } else {
            shutdown()
        }
    }

    /** Fallback: Discord-Konto per OAuth verknuepfen (oeffnet die Discord-App bzw. den Browser). */
    fun link(activity: Activity) {
        if (!isEnabled(activity)) setEnabled(activity, true)
        handler?.post { nativeLink() }
    }

    fun unlink(context: Context) {
        val token = prefs(context).getString(KEY_REFRESH, null)
        prefs(context).edit().remove(KEY_REFRESH).apply()
        handler?.post {
            nativeUnlink(token)
            // Wieder auf Weg 1 (Discord-App) zurueck: letzte Presence erneut setzen.
            lastPlan?.let { nativeUpdate(it.details, it.state, it.artworkUrl, it.startMs, it.endMs) }
        }
    }

    /** null blendet die Presence aus (Pause, nichts laeuft). Gleiche Inhalte werden nicht neu gesendet. */
    @Synchronized
    fun update(plan: PresencePlan?) {
        val worker = handler ?: return
        if (plan == null && lastPlan == null) return
        if (plan != null && plan.sameAs(lastPlan)) return
        lastPlan = plan
        worker.post {
            if (plan == null) nativeClear()
            else nativeUpdate(plan.details, plan.state, plan.artworkUrl, plan.startMs, plan.endMs)
        }
    }

    @Synchronized
    fun shutdown() {
        val worker = handler ?: return
        handler = null
        lastPlan = null
        worker.post {
            nativeShutdown()
            worker.looper.quitSafely()
        }
    }

    // ------------------------------------------------------------------ Rueckrufe aus C++ (SDK-Thread)

    /** Neuer Refresh-Token nach Verknuepfen/Auffrischen; leer = Verknuepfung vergessen. */
    @JvmStatic
    fun onRefreshToken(token: String) {
        val context = appContext ?: return
        prefs(context).edit().apply { if (token.isEmpty()) remove(KEY_REFRESH) else putString(KEY_REFRESH, token) }.apply()
        if (token.isNotEmpty()) toast("Discord-Konto verknüpft – der Status läuft jetzt über dein Konto.")
    }

    @JvmStatic
    fun onLinkFailed(error: String) {
        val context = appContext ?: return
        toast("Discord-Verknüpfung fehlgeschlagen: $error")
    }

    private fun toast(text: String) {
        val context = appContext ?: return
        Handler(Looper.getMainLooper()).post { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    }

    private external fun nativeInit(applicationId: Long, refreshToken: String?)
    private external fun nativeLink()
    private external fun nativeUnlink(refreshToken: String?)
    private external fun nativeUpdate(details: String, state: String, artworkUrl: String?, startMs: Long, endMs: Long)
    private external fun nativeClear()
    private external fun nativeRunCallbacks()
    private external fun nativeShutdown()
}
