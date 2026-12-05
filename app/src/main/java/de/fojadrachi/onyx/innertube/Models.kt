package de.fojadrachi.onyx.innertube

/** Alles, was in Listen und Karussells von YouTube Music vorkommt. */
sealed interface MusicItem {
    val title: String
    val thumbnail: String?
}

data class Song(
    val id: String,
    override val title: String,
    val artist: String,
    override val thumbnail: String?,
    /** Länge in Sekunden, 0 = unbekannt. */
    val duration: Int = 0,
    val album: String? = null,
    val albumId: String? = null,
    val artistId: String? = null,
    /** MUSIC_VIDEO_TYPE_ATV (Song), _OMV (offizielles Video), _UGC (Upload) … */
    val videoType: String? = null,
) : MusicItem

data class Album(
    val browseId: String,
    override val title: String,
    val subtitle: String,
    override val thumbnail: String?,
) : MusicItem

data class Artist(
    val browseId: String,
    override val title: String,
    val subtitle: String,
    override val thumbnail: String?,
) : MusicItem

data class PlaylistRef(
    /** Browse-ID, beginnt meist mit „VL“. */
    val browseId: String,
    override val title: String,
    val subtitle: String,
    override val thumbnail: String?,
) : MusicItem

data class Section(val title: String, val items: List<MusicItem>)

/** Album- oder Playlist-Seite. */
data class CollectionPage(
    val title: String,
    val subtitle: String,
    val thumbnail: String?,
    val songs: List<Song>,
    val continuation: String?,
)

data class ArtistPage(
    val name: String,
    val thumbnail: String?,
    val subtitle: String,
    val sections: List<Section>,
)

data class SearchResult(val sections: List<Section>)

/** Nächste Songs (Radio/„Als Nächstes“). */
data class NextPage(val songs: List<Song>, val continuation: String?)

/** Abspielbare Audio-Adresse. */
data class AudioStream(
    val url: String,
    val itag: Int,
    val mimeType: String,
    val bitrate: Int,
    val contentLength: Long,
    /** Ablaufzeit der Adresse (Unix-Sekunden), 0 = unbekannt. */
    val expiresAt: Long,
    /** User-Agent des Clients, mit dem die Adresse geholt wurde; googlevideo prüft ihn teils. */
    val userAgent: String,
    val durationSec: Int,
    /** Player-Client, der die Adresse geliefert hat (z. B. „VISIONOS“). */
    val client: String = "",
) {
    val extension: String get() = if (mimeType.contains("webm")) "webm" else "m4a"
}

class InnerTubeException(message: String, val reason: String? = null) : Exception(message)
