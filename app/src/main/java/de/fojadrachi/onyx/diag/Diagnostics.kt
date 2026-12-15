package de.fojadrachi.onyx.diag

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import de.fojadrachi.onyx.BuildConfig
import de.fojadrachi.onyx.sync.SyncLogic
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.security.SecureRandom

/**
 * Fehlerdaten (wie Playtube Android und Onyx Desktop): kleines eigenes Log (Abstürze, Fehler) in
 * `files/diag.log`, das die App kurz nach dem Start und höchstens alle 6 Stunden an den Sync-Server
 * schickt (`POST /api/diag`, App "onyx-android"). Beim ersten Start fragt die App, ob das erlaubt
 * ist; vorher wird nichts gesendet. Ist ein Playtube-Konto angemeldet, geht dessen Token als Bearer
 * mit, der Server liest daraus nur den Kontonamen.
 */
object Diag {
    private const val PREFS = "onyx_diag"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_ASKED = "asked"
    private const val KEY_INSTALL_ID = "install_id"
    private const val KEY_LAST_SENT = "last_sent"
    private const val KEY_LAST_TRY = "last_try"
    private const val MAX_LOG_BYTES = 256 * 1024
    private const val INTERVAL_MS = 6 * 3600 * 1000L

    private var appContext: Context? = null

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // Absturz sofort ins Log – gesendet wird beim nächsten Start.
            line("Absturz in ${thread.name}: ${error.stackTraceToString().take(3000)}")
            previous?.uncaughtException(thread, error)
        }
        line("Start ${BuildConfig.VERSION_NAME}")
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    /** Frage beim ersten Start schon beantwortet? */
    fun asked(context: Context): Boolean = prefs(context).getBoolean(KEY_ASKED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_ENABLED, enabled).putBoolean(KEY_ASKED, true) }
    }

    fun installId(context: Context): String {
        val prefs = prefs(context)
        prefs.getString(KEY_INSTALL_ID, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val id = ByteArray(12).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        prefs.edit { putString(KEY_INSTALL_ID, id) }
        return id
    }

    private fun logFile(context: Context) = File(context.filesDir, "diag.log")

    /** Zeile ins Log schreiben (thread-sicher; lokal auch ohne Erlaubnis, gesendet wird nur mit). */
    @Synchronized
    fun line(text: String) {
        val context = appContext ?: return
        runCatching {
            val file = logFile(context)
            if (file.length() > MAX_LOG_BYTES) {
                val keep = file.readText().takeLast(MAX_LOG_BYTES / 2)
                file.writeText(keep.substring(keep.indexOf('\n') + 1))
            }
            file.appendText("[${System.currentTimeMillis() / 1000}] ${text.replace('\n', ' ')}\n")
        }
    }

    /** Automatisch (Start): nur mit Erlaubnis, neuen Zeilen und wenn der letzte Versuch ≥ 6 h her ist. */
    fun sendIfDue(context: Context, http: OkHttpClient, accountToken: String?) {
        if (!isEnabled(context) || !asked(context)) return
        if (System.currentTimeMillis() - prefs(context).getLong(KEY_LAST_TRY, 0) < INTERVAL_MS) return
        send(context, http, accountToken, manual = false)
    }

    /**
     * Senden (blockiert, im Hintergrund aufrufen). Ergebnis: null = nichts Neues, true/false = Erfolg.
     * [manual] („Jetzt senden“) geht auch ohne neue Zeilen raus, dann mit Vermerk.
     */
    fun send(context: Context, http: OkHttpClient, accountToken: String?, manual: Boolean): Boolean? {
        val prefs = prefs(context)
        val text = runCatching { logFile(context).readText() }.getOrDefault("")
        val collected = DiagReport.collect(text, prefs.getLong(KEY_LAST_SENT, 0))
        if (collected.lines.isEmpty() && !manual) return null
        prefs.edit { putLong(KEY_LAST_TRY, System.currentTimeMillis()) }
        val body = DiagReport.build(
            installId(context),
            BuildConfig.VERSION_NAME,
            Build.VERSION.RELEASE ?: "?",
            "${Build.MANUFACTURER} ${Build.MODEL}".take(80),
            collected.lines,
            DiagReport.note(manual, collected.lines.isEmpty()),
        )
        val request = Request.Builder()
            .url("${SyncLogic.SERVER}/api/diag")
            .header("User-Agent", "Onyx-Android/${BuildConfig.VERSION_NAME}")
            .apply { if (!accountToken.isNullOrEmpty()) header("Authorization", "Bearer $accountToken") }
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val ok = runCatching { http.newCall(request).execute().use { it.isSuccessful } }.getOrDefault(false)
        if (ok) prefs.edit { putLong(KEY_LAST_SENT, collected.latest) }
        return ok
    }
}
