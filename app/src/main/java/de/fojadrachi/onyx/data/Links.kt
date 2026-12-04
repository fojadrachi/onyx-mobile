package de.fojadrachi.onyx.data

object Links {
    const val YT_MUSIC_PACKAGE = "com.google.android.apps.youtube.music"

    /** Link auf einen Song (im Kontext der Playlist) oder auf die ganze Playlist in YouTube Music. */
    fun musicUrl(videoId: String?, playlistId: String): String =
        if (videoId != null) "https://music.youtube.com/watch?v=$videoId&list=$playlistId"
        else "https://music.youtube.com/playlist?list=$playlistId"
}
