package de.fojadrachi.onyx.data

data class Channel(
    val id: String,
    val title: String,
    val thumbnail: String?,
    /** ID der Playlist „Videos, die ich mag“ (meist „LL“), leer wenn nicht vorhanden. */
    val likesPlaylistId: String?,
)

data class Playlist(
    val id: String,
    val title: String,
    val description: String,
    val thumbnail: String?,
    val itemCount: Int,
    val privacy: String,
)

data class Track(
    val videoId: String,
    val title: String,
    val artist: String,
    val thumbnail: String?,
    /** False bei gelöschten oder privaten Videos. */
    val available: Boolean,
)

data class Page<T>(val items: List<T>, val nextPageToken: String?, val total: Int)

/** Fehler der YouTube-API, mit dem „reason“ aus der Fehlerantwort von Google. */
class ApiException(val code: Int, val reason: String?, message: String) : Exception(message)
