package de.fojadrachi.onyx.diag

import org.json.JSONArray
import org.json.JSONObject

/**
 * Reine Logik fuer Diagnoseberichte (ohne Android, mit Unit-Tests): Logzeilen filtern und
 * den Bericht fuer `POST /api/diag` (playtube-jam) bauen. Versand und Log-Datei: [Diagnostics].
 *
 * Nicht gesendet werden Cookies, Tokens, Anmeldedaten, Suchanfragen, Songtitel, Video-IDs,
 * E-Mail-Adressen und URL-Parameter.
 */
object DiagReport {
    const val MAX_LINES = 300
    const val MAX_LINE_CHARS = 480

    private val COOKIE = Regex("(?i)\\b(cookie|set-cookie|authorization)\\b.*")
    private val BEARER = Regex("(?i)\\bbearer\\s+\\S+")
    private val SECRET = Regex("(?i)\\b(\\w*token|\\w*key|secret|password|passwort|sapisid)(\\s*[\"']?\\s*[:=]\\s*[\"']?)[^\\s\"'&,;]+")
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val URL_QUERY = Regex("(?i)(https?://[^\\s?#\"']+)[?#][^\\s\"']*")
    private val WORD = Regex("[A-Za-z0-9_-]+")
    private val JSON_PRIVATE = Regex("(?i)(\"(?:title|artist|author|album|name|query|q|search)\"\\s*:\\s*)\"(?:[^\"\\\\]|\\\\.)*\"")
    private val CAMEL = Regex("^([A-Z][a-z]+)+$")
    private val CONTROL = Regex("[\\u0000-\\u0008\\u000b-\\u001f\\u007f\\u202a-\\u202e\\u2066-\\u2069]")

    /**
     * YouTube-Video-ID: 11 Zeichen aus `[A-Za-z0-9_-]`, entweder Buchstaben plus Ziffer/`_`/`-` oder
     * mindestens zwei Grossbuchstaben ohne normale Schreibweise (nicht "Verbindunge", "ServerError").
     */
    fun looksLikeVideoId(word: String): Boolean {
        if (word.length != 11 || !word.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '-' }) return false
        val letters = word.any { it.isLetter() }
        if (word.any { it.isDigit() || it == '_' || it == '-' }) return letters
        return word.count { it in 'A'..'Z' } >= 2 && word.any { it in 'a'..'z' } && !CAMEL.matches(word)
    }

    private fun looksLikeSecret(word: String): Boolean =
        word.length >= 20 && word.any { it.isDigit() } && word.any { it.isLetter() }

    fun sanitize(line: String): String {
        var text = CONTROL.replace(line, " ")
        text = COOKIE.replace(text) { "${it.groupValues[1].lowercase()} [entfernt]" }
        text = BEARER.replace(text, "Bearer [entfernt]")
        text = SECRET.replace(text) { "${it.groupValues[1]}${it.groupValues[2]}[entfernt]" }
        text = EMAIL.replace(text, "[e-mail]")
        text = URL_QUERY.replace(text) { "${it.groupValues[1]}?[…]" }
        text = JSON_PRIVATE.replace(text) { "${it.groupValues[1]}\"[entfernt]\"" }
        text = WORD.replace(text) {
            when {
                looksLikeVideoId(it.value) -> "[video]"
                looksLikeSecret(it.value) -> "[id]"
                else -> it.value
            }
        }
        return text.trim().take(MAX_LINE_CHARS)
    }

    data class Collected(val lines: List<String>, val latest: Long)

    /** Zeilen `[secs] text` nach `since` (Unix-Sekunden), gefiltert, hoechstens [MAX_LINES] neueste. */
    fun collect(logText: String, since: Long): Collected {
        var latest = since
        val lines = ArrayList<String>()
        for (raw in logText.lineSequence()) {
            if (!raw.startsWith("[")) continue
            val end = raw.indexOf("] ")
            if (end < 0) continue
            val secs = raw.substring(1, end).toLongOrNull() ?: continue
            if (secs <= since) continue
            latest = maxOf(latest, secs)
            lines += "[$secs] ${sanitize(raw.substring(end + 2))}"
        }
        return Collected(lines.takeLast(MAX_LINES), latest)
    }

    fun isError(line: String): Boolean {
        val lower = line.lowercase()
        return listOf("absturz", "exception", "error", "fehler", "fehlgeschlagen", "failed").any { it in lower }
    }

    /** Vermerk zum Bericht: manuell gesendet (ggf. ohne neue Einträge) oder leer. */
    fun note(manual: Boolean, noNewLines: Boolean): String = when {
        manual && noNewLines -> "manuell gesendet (keine neuen Einträge)"
        manual -> "manuell gesendet"
        else -> ""
    }

    fun build(installId: String, version: String, androidVersion: String, device: String, lines: List<String>, note: String = ""): JSONObject =
        JSONObject()
            .put("app", "onyx-android")
            .put("version", version)
            .put("platform", "android-$androidVersion")
            .put("os", device)
            .put("installId", installId)
            .put("lines", JSONArray(lines))
            .put("errors", JSONArray(lines.filter(::isError)))
            .put("note", note)
            .put("includesTitles", false)
}
