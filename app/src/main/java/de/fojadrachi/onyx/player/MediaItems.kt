package de.fojadrachi.onyx.player

import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import de.fojadrachi.onyx.innertube.Song

/** Umwandlung Song ⇄ MediaItem. Die Adresse „onyx://song/<id>“ löst der Player erst beim Abspielen auf. */
object MediaItems {
    const val SCHEME = "onyx"

    fun uri(id: String): Uri = "$SCHEME://song/$id".toUri()

    fun from(song: Song, cover: Uri? = null): MediaItem {
        val extras = Bundle().apply {
            putInt("dur", song.duration)
            putString("album", song.album)
            putString("albumId", song.albumId)
            putString("artistId", song.artistId)
            putString("thumb", song.thumbnail)
        }
        val meta = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artist)
            .setAlbumTitle(song.album)
            .setArtworkUri(cover ?: song.thumbnail?.toUri())
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(song.id)
            .setUri(uri(song.id))
            .setMediaMetadata(meta)
            .build()
    }

    fun song(item: MediaItem): Song {
        val m = item.mediaMetadata
        val e = m.extras
        return Song(
            id = item.mediaId,
            title = m.title?.toString().orEmpty(),
            artist = m.artist?.toString().orEmpty(),
            thumbnail = e?.getString("thumb") ?: m.artworkUri?.toString(),
            duration = e?.getInt("dur") ?: 0,
            album = e?.getString("album"),
            albumId = e?.getString("albumId"),
            artistId = e?.getString("artistId"),
        )
    }
}
