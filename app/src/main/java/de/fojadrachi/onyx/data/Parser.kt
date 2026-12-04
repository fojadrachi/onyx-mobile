package de.fojadrachi.onyx.data

import org.json.JSONObject

/** Wandelt Antworten der YouTube Data API v3 in die App-Modelle um. Ohne Android-Abhängigkeiten, damit testbar. */
object Parser {

    /** Bestes Vorschaubild: groß genug für die Liste, aber nicht unnötig riesig. */
    fun thumbnail(snippet: JSONObject?): String? {
        val thumbs = snippet?.optJSONObject("thumbnails") ?: return null
        for (key in listOf("high", "medium", "standard", "maxres", "default")) {
            val url = thumbs.optJSONObject(key)?.optString("url").orEmpty()
            if (url.isNotEmpty()) return url
        }
        return null
    }

    fun channel(json: JSONObject): Channel? {
        val item = json.optJSONArray("items")?.optJSONObject(0) ?: return null
        val snippet = item.optJSONObject("snippet")
        val likes = item.optJSONObject("contentDetails")
            ?.optJSONObject("relatedPlaylists")
            ?.optString("likes")
            .orEmpty()
        return Channel(
            id = item.optString("id"),
            title = snippet?.optString("title").orEmpty(),
            thumbnail = thumbnail(snippet),
            likesPlaylistId = likes.ifEmpty { null },
        )
    }

    fun playlists(json: JSONObject): Page<Playlist> {
        val arr = json.optJSONArray("items")
        val list = buildList {
            if (arr != null) for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val id = item.optString("id")
                if (id.isEmpty()) continue
                val snippet = item.optJSONObject("snippet")
                add(
                    Playlist(
                        id = id,
                        title = snippet?.optString("title").orEmpty().ifEmpty { "(ohne Titel)" },
                        description = snippet?.optString("description").orEmpty(),
                        thumbnail = thumbnail(snippet),
                        itemCount = item.optJSONObject("contentDetails")?.optInt("itemCount", 0) ?: 0,
                        privacy = item.optJSONObject("status")?.optString("privacyStatus").orEmpty(),
                    )
                )
            }
        }
        return Page(list, nextToken(json), total(json, list.size))
    }

    fun tracks(json: JSONObject): Page<Track> {
        val arr = json.optJSONArray("items")
        val list = buildList {
            if (arr != null) for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val snippet = item.optJSONObject("snippet")
                val videoId = item.optJSONObject("contentDetails")?.optString("videoId").orEmpty()
                    .ifEmpty { snippet?.optJSONObject("resourceId")?.optString("videoId").orEmpty() }
                if (videoId.isEmpty()) continue
                val title = snippet?.optString("title").orEmpty()
                val owner = snippet?.optString("videoOwnerChannelTitle").orEmpty()
                val thumb = thumbnail(snippet)
                // Gelöschte/private Videos haben keinen Besitzer und keine Vorschaubilder.
                val available = owner.isNotEmpty() && thumb != null
                add(
                    Track(
                        videoId = videoId,
                        title = title.ifEmpty { "(ohne Titel)" },
                        artist = cleanArtist(owner),
                        thumbnail = thumb,
                        available = available,
                    )
                )
            }
        }
        return Page(list, nextToken(json), total(json, list.size))
    }

    /** Auto-generierte Musik-Kanäle heißen „Künstler - Topic“; YouTube Music zeigt nur den Künstler. */
    fun cleanArtist(name: String): String = name.removeSuffix(" - Topic").trim()

    /** Fehlermeldung aus einer Google-Fehlerantwort lesen. */
    fun error(code: Int, body: String): ApiException {
        val err = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
        val reason = err?.optJSONArray("errors")?.optJSONObject(0)?.optString("reason")?.ifEmpty { null }
            ?: err?.optJSONArray("details")?.optJSONObject(0)?.optString("reason")?.ifEmpty { null }
        val message = err?.optString("message").orEmpty().ifEmpty { "HTTP $code" }
        return ApiException(code, reason, message)
    }

    private fun nextToken(json: JSONObject): String? = json.optString("nextPageToken").ifEmpty { null }

    private fun total(json: JSONObject, fallback: Int): Int =
        json.optJSONObject("pageInfo")?.optInt("totalResults", fallback) ?: fallback
}
