package de.fojadrachi.onyx.innertube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Zugriff auf YouTube Music über InnerTube, wie Onyx Desktop (rustypipe):
 * Daten mit dem Web-Client von YouTube Music (WEB_REMIX), angemeldet über die Cookies aus dem
 * Login-Fenster (Authorization: SAPISIDHASH). Audio-Adressen kommen über Player-Clients, die direkte
 * Adressen ohne Signatur-Entschlüsselung und ohne PO-Token liefern (Stand wie yt-dlp 2026.11: VISIONOS).
 * Jede Adresse wird vor der Nutzung kurz angetestet; antwortet googlevideo mit 403, kommt der nächste Client.
 */
class InnerTube(
    private val http: OkHttpClient,
    /** Cookie-Kopfzeile von music.youtube.com oder null (nicht angemeldet). */
    private val cookie: () -> String?,
    private val musicBase: String = "https://music.youtube.com/youtubei/v1/",
    private val playerBase: String = "https://youtubei.googleapis.com/youtubei/v1/",
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
    /** Prüft, ob googlevideo die Adresse wirklich ausliefert (false bei 403/410). null = Standardprüfung. */
    private val probe: (suspend (AudioStream) -> Boolean)? = null,
) {
    @Volatile
    var visitorData: String? = null

    private fun remixClient(): JSONObject = JSONObject()
        .put("clientName", "WEB_REMIX")
        .put("clientVersion", REMIX_VERSION)
        .put("hl", "de")
        .put("gl", "DE")
        .apply { visitorData?.let { put("visitorData", it) } }

    private suspend fun post(base: String, endpoint: String, body: JSONObject, headers: Map<String, String>, query: Map<String, String> = emptyMap()): JSONObject =
        withContext(Dispatchers.IO) {
            val url = (base + endpoint).toHttpUrl().newBuilder().addQueryParameter("prettyPrint", "false").apply {
                query.forEach { (k, v) -> addQueryParameter(k, v) }
            }.build()
            val req = Request.Builder().url(url)
                .post(body.toString().toRequestBody(JSON))
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .build()
            http.newCall(req).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val msg = runCatching { JSONObject(text).optJSONObject("error")?.optString("message") }.getOrNull()
                    throw InnerTubeException("YouTube Music antwortet mit HTTP ${res.code}${msg?.let { ": $it" }.orEmpty()}", "http_${res.code}")
                }
                JSONObject(text).also { json ->
                    MusicParser.str(json, "responseContext", "visitorData")?.let { if (visitorData == null) visitorData = it }
                }
            }
        }

    private suspend fun music(endpoint: String, body: JSONObject, query: Map<String, String> = emptyMap()): JSONObject {
        body.put("context", JSONObject().put("client", remixClient()))
        val headers = mutableMapOf(
            "User-Agent" to WEB_UA,
            "Origin" to ORIGIN,
            "X-Origin" to ORIGIN,
            "Referer" to "$ORIGIN/",
            "X-Youtube-Client-Name" to "67",
            "X-Youtube-Client-Version" to REMIX_VERSION,
        )
        visitorData?.let { headers["X-Goog-Visitor-Id"] = it }
        cookie()?.let { c ->
            headers["Cookie"] = c
            sapisidHash(c, clock())?.let {
                headers["Authorization"] = it
                headers["X-Goog-AuthUser"] = "0"
            }
        }
        return post(musicBase, endpoint, body, headers, query)
    }

    val loggedIn: Boolean get() = cookie()?.let { sapisid(it) } != null

    // ------------------------------------------------------------------ Seiten

    suspend fun home(): Pair<List<Section>, String?> = MusicParser.home(music("browse", JSONObject().put("browseId", "FEmusic_home")))

    suspend fun homeMore(token: String): Pair<List<Section>, String?> =
        MusicParser.home(music("browse", JSONObject().put("continuation", token), continuationQuery(token)))

    suspend fun search(query: String): SearchResult = coroutineScope {
        val all = async { music("search", JSONObject().put("query", query)) }
        val songs = async { runCatching { music("search", JSONObject().put("query", query).put("params", SONGS_FILTER)) }.getOrNull() }
        MusicParser.search(all.await(), songs.await())
    }

    suspend fun collection(id: String): CollectionPage = MusicParser.collection(music("browse", JSONObject().put("browseId", browseIdFor(id))))

    suspend fun collectionMore(token: String, thumb: String?): Pair<List<Song>, String?> =
        MusicParser.collectionContinuation(music("browse", JSONObject().put("continuation", token), continuationQuery(token)), thumb)

    /** Alle Songs einer Playlist samt Fortsetzungen (höchstens [limit]). */
    suspend fun collectionAll(id: String, limit: Int = 1000): CollectionPage {
        val first = collection(id)
        val songs = first.songs.toMutableList()
        var token = first.continuation
        while (token != null && songs.size < limit) {
            val (more, next) = collectionMore(token, first.thumbnail)
            if (more.isEmpty()) break
            songs += more
            token = next
        }
        return first.copy(songs = songs.distinctBy { it.id }, continuation = token)
    }

    suspend fun artist(id: String): ArtistPage = MusicParser.artist(music("browse", JSONObject().put("browseId", id)))

    suspend fun next(videoId: String, playlistId: String? = null): NextPage {
        val body = JSONObject().put("videoId", videoId).put("isAudioOnly", true)
            .put("playlistId", playlistId ?: "RDAMVM$videoId")
        return MusicParser.next(music("next", body))
    }

    suspend fun nextMore(token: String): NextPage =
        MusicParser.next(music("next", JSONObject().put("continuation", token).put("isAudioOnly", true)))

    // ------------------------------------------------------------------ Bibliothek (nur angemeldet)

    suspend fun library(browseId: String): List<Section> = MusicParser.sections(music("browse", JSONObject().put("browseId", browseId)))

    /** Song zu „Lieblingssongs“ hinzufügen bzw. entfernen (Daumen hoch in YouTube Music). */
    suspend fun like(videoId: String, liked: Boolean) {
        music(if (liked) "like/like" else "like/removelike", JSONObject().put("target", JSONObject().put("videoId", videoId)))
    }

    /** IDs aller Lieblingssongs (Playlist LM). */
    suspend fun likedIds(): Set<String> = collectionAll("LM", limit = 5000).songs.map { it.id }.toSet()

    suspend fun libraryPlaylists() = library("FEmusic_liked_playlists").flatMap { it.items }.filterIsInstance<PlaylistRef>()
    suspend fun libraryAlbums() = library("FEmusic_liked_albums").flatMap { it.items }.filterIsInstance<Album>()
    suspend fun libraryArtists() = library("FEmusic_library_corpus_track_artists").flatMap { it.items }.filterIsInstance<Artist>()

    // ------------------------------------------------------------------ Audio

    /** Audio-Adresse holen; probiert mehrere Clients, bis einer eine spielbare Adresse liefert. */
    /**
     * Audio-Adresse eines Songs. Probiert die Player-Clients der Reihe nach; [skip] sind Clients, deren
     * Adressen für diesen Song schon mit 403 abgelehnt wurden.
     */
    suspend fun stream(videoId: String, skip: Set<String> = emptySet()): AudioStream {
        var lastReason: String? = null
        for (client in PLAYER_CLIENTS) {
            if (client.name in skip) continue
            val ctx = JSONObject(client.context.toString()).put("hl", "de").put("gl", "DE")
            visitorData?.let { ctx.put("visitorData", it) }
            val body = JSONObject()
                .put("context", JSONObject().put("client", ctx))
                .put("videoId", videoId)
                .put("playbackContext", JSONObject().put("contentPlaybackContext", JSONObject().put("html5Preference", "HTML5_PREF_WANTS")))
                .put("contentCheckOk", true)
                .put("racyCheckOk", true)
            val headers = mutableMapOf(
                "User-Agent" to client.userAgent,
                "X-Youtube-Client-Name" to client.id,
                "X-Youtube-Client-Version" to ctx.optString("clientVersion"),
            )
            headers.putAll(client.headers)
            visitorData?.let { headers["X-Goog-Visitor-Id"] = it }
            val json = runCatching { post(playerBase, "player", body, headers) }.getOrElse {
                lastReason = it.message
                null
            } ?: continue
            when (val r = StreamPicker.pick(json, client.userAgent, client.name)) {
                is StreamPicker.Result.Ok -> {
                    if ((probe ?: ::defaultProbe)(r.stream)) return r.stream
                    lastReason = "Audio-Server lehnt ab (${client.name})"
                }
                is StreamPicker.Result.Unplayable -> lastReason = r.reason
            }
        }
        throw InnerTubeException(lastReason ?: "Song nicht abspielbar", "unplayable")
    }

    /**
     * Kurzer Test bei googlevideo: ein kleines Stück aus der Mitte der Datei (manche Adressen liefern
     * ohne PO-Token nur den Anfang). Bei Netzfehlern gilt die Adresse als gut; der Player meldet das selbst.
     */
    private suspend fun defaultProbe(s: AudioStream): Boolean = withContext(Dispatchers.IO) {
        val from = if (s.contentLength > 2_000_000) s.contentLength / 2 else 0L
        val req = Request.Builder().url(s.url)
            .header("User-Agent", s.userAgent)
            .header("Range", "bytes=$from-${from + 1023}")
            .build()
        try {
            http.newCall(req).execute().use { it.code != 403 && it.code != 410 }
        } catch (e: java.io.IOException) {
            true
        }
    }

    private fun continuationQuery(token: String) = mapOf("ctoken" to token, "continuation" to token, "type" to "next")

    data class PlayerClient(
        val name: String,
        val id: String,
        val context: JSONObject,
        val userAgent: String,
        val headers: Map<String, String> = emptyMap(),
    )

    companion object {
        private val JSON = "application/json".toMediaType()
        const val ORIGIN = "https://music.youtube.com"
        const val REMIX_VERSION = "1.20251201.01.00"
        const val WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        /** Suchfilter „Songs“ von YouTube Music. */
        const val SONGS_FILTER = "EgWKAQIIAWoMEA4QChADEAQQCRAF"

        /** Safari-Kennung des VISIONOS-Clients (wie yt-dlp). */
        const val VISIONOS_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"

        /**
         * Reihenfolge wie yt-dlp 2026.11 ohne JavaScript: VISIONOS braucht kein PO-Token. Die anderen verlangen
         * es inzwischen meist (googlevideo antwortet dann mit 403) und bleiben nur als Rückfall, falls sich das ändert.
         */
        val PLAYER_CLIENTS = listOf(
            PlayerClient(
                "VISIONOS", "101",
                JSONObject().put("clientName", "VISIONOS").put("clientVersion", "1.02").put("deviceMake", "Apple")
                    .put("deviceModel", "RealityDevice17,1").put("userAgent", VISIONOS_UA)
                    .put("osName", "visionOS").put("osVersion", "26.5.23O471"),
                VISIONOS_UA,
                mapOf("Origin" to "https://www.youtube.com"),
            ),
            PlayerClient(
                "ANDROID_VR", "28",
                JSONObject().put("clientName", "ANDROID_VR").put("clientVersion", "1.65.10").put("deviceMake", "Oculus")
                    .put("deviceModel", "Quest 3").put("androidSdkVersion", 32).put("osName", "Android").put("osVersion", "12L"),
                "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            ),
            PlayerClient(
                "IOS", "5",
                JSONObject().put("clientName", "IOS").put("clientVersion", "21.26.4").put("deviceMake", "Apple")
                    .put("deviceModel", "iPhone16,2").put("osName", "iPhone").put("osVersion", "18.3.2.22D82"),
                "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            ),
            PlayerClient(
                "ANDROID", "3",
                JSONObject().put("clientName", "ANDROID").put("clientVersion", "21.26.364").put("androidSdkVersion", 30)
                    .put("osName", "Android").put("osVersion", "11"),
                "com.google.android.youtube/21.26.364 (Linux; U; Android 11) gzip",
            ),
        )

        /** Playlist-/Album-IDs in Browse-IDs umwandeln. */
        fun browseIdFor(id: String): String = when {
            id.startsWith("VL") || id.startsWith("MPREb") || id.startsWith("FE") || id.startsWith("UC") -> id
            else -> "VL$id"
        }

        fun sapisid(cookie: String): String? = cookie.split(";").map { it.trim() }.let { parts ->
            fun value(name: String) = parts.firstOrNull { it.startsWith("$name=") }?.substringAfter("=")?.ifEmpty { null }
            value("SAPISID") ?: value("__Secure-3PAPISID")
        }

        /** Login-Signatur von Google: SHA-1 über „Zeit SAPISID Origin“. */
        fun sapisidHash(cookie: String, now: Long, origin: String = ORIGIN): String? {
            val sapisid = sapisid(cookie) ?: return null
            val digest = MessageDigest.getInstance("SHA-1").digest("$now $sapisid $origin".toByteArray())
            val hex = digest.joinToString("") { "%02x".format(it) }
            return "SAPISIDHASH ${now}_$hex"
        }
    }
}

/** Wählt aus einer Player-Antwort den besten Audio-Stream. */
object StreamPicker {
    sealed interface Result {
        data class Ok(val stream: AudioStream) : Result
        data class Unplayable(val reason: String) : Result
    }

    fun pick(json: JSONObject, userAgent: String, client: String = ""): Result {
        val status = json.optJSONObject("playabilityStatus")
        val state = status?.optString("status").orEmpty()
        if (state != "OK") {
            val reason = status?.optString("reason").orEmpty().ifEmpty { state.ifEmpty { "Nicht abspielbar" } }
            return Result.Unplayable(reason)
        }
        val formats = json.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
        val candidates = (0 until (formats?.length() ?: 0)).mapNotNull { formats?.optJSONObject(it) }
            .filter { it.optString("mimeType").startsWith("audio/") && it.optString("url").isNotEmpty() }
            // Keine Formate mit Laufzeit-Kennzeichnung (z. B. „drc“ = Dynamikkompression) bevorzugen
            .sortedWith(compareBy<JSONObject> { it.optBoolean("isDrc") }.thenByDescending { it.optInt("bitrate") })
        val best = candidates.firstOrNull() ?: return Result.Unplayable("Kein Audio-Stream gefunden")
        val url = best.optString("url")
        val expire = Regex("""[?&]expire=(\d+)""").find(url)?.groupValues?.get(1)?.toLongOrNull() ?: 0
        val duration = json.optJSONObject("videoDetails")?.optString("lengthSeconds")?.toIntOrNull()
            ?: (best.optString("approxDurationMs").toLongOrNull()?.div(1000))?.toInt() ?: 0
        return Result.Ok(
            AudioStream(
                url = url,
                itag = best.optInt("itag"),
                mimeType = best.optString("mimeType"),
                bitrate = best.optInt("bitrate"),
                contentLength = best.optString("contentLength").toLongOrNull() ?: -1,
                expiresAt = expire,
                userAgent = userAgent,
                durationSec = duration,
                client = client,
            )
        )
    }
}
