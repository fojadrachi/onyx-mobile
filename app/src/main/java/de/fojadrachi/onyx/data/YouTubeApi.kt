package de.fojadrachi.onyx.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Schlanker Client für die YouTube Data API v3.
 *
 * [token] liefert das aktuelle Zugriffstoken. [refresh] wird bei HTTP 401 einmal aufgerufen,
 * verwirft das alte Token und holt ein neues.
 */
class YouTubeApi(
    private val token: suspend () -> String,
    private val refresh: suspend (old: String) -> String,
) {

    suspend fun myChannel(): Channel? =
        Parser.channel(get("channels", mapOf("part" to "snippet,contentDetails", "mine" to "true")))

    /** Alle eigenen Playlists (auch die in YouTube Music angelegten), über alle Seiten. */
    suspend fun myPlaylists(): List<Playlist> = allPages { pageToken ->
        Parser.playlists(
            get(
                "playlists",
                mapOf(
                    "part" to "snippet,contentDetails,status",
                    "mine" to "true",
                    "maxResults" to "50",
                    "pageToken" to pageToken,
                )
            )
        )
    }

    /** Songs einer Playlist. Bei sehr großen Listen werden höchstens [limit] Einträge geladen. */
    suspend fun playlistTracks(playlistId: String, limit: Int = 2000): List<Track> = allPages(limit) { pageToken ->
        Parser.tracks(
            get(
                "playlistItems",
                mapOf(
                    "part" to "snippet,contentDetails",
                    "playlistId" to playlistId,
                    "maxResults" to "50",
                    "pageToken" to pageToken,
                )
            )
        )
    }

    private suspend fun <T> allPages(limit: Int = Int.MAX_VALUE, load: suspend (String?) -> Page<T>): List<T> {
        val out = ArrayList<T>()
        var pageToken: String? = null
        do {
            val page = load(pageToken)
            out += page.items
            pageToken = page.nextPageToken
        } while (pageToken != null && out.size < limit)
        return if (out.size > limit) out.subList(0, limit) else out
    }

    private suspend fun get(path: String, params: Map<String, String?>): JSONObject {
        val url = buildUrl(path, params)
        val first = token()
        val (code, body) = request(url, first)
        if (code == HttpURLConnection.HTTP_UNAUTHORIZED) {
            val (code2, body2) = request(url, refresh(first))
            return parse(code2, body2)
        }
        return parse(code, body)
    }

    private fun parse(code: Int, body: String): JSONObject {
        if (code !in 200..299) throw Parser.error(code, body)
        return JSONObject(body)
    }

    private suspend fun request(url: String, accessToken: String): Pair<Int, String> = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            code to body
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val BASE = "https://www.googleapis.com/youtube/v3/"

        fun buildUrl(path: String, params: Map<String, String?>): String =
            BASE + path + "?" + params.entries
                .filter { it.value != null }
                .joinToString("&") { (k, v) -> "${enc(k)}=${enc(v!!)}" }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    }
}
