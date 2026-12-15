package de.fojadrachi.onyx.discord

import de.fojadrachi.onyx.innertube.Song
import kotlin.math.abs

/** Was in Discord als „Hört gerade“ angezeigt werden soll (wie in Playtube Android). */
data class PresencePlan(
    val details: String,
    val state: String,
    val artworkUrl: String?,
    /** Beginn/Ende in ms seit 1970; ergibt in Discord den Fortschrittsbalken. 0 = unbekannt. */
    val startMs: Long,
    val endMs: Long,
) {
    /** Gleicher Inhalt wie [other]? Ein verschobener Startzeitpunkt (Spulen) zählt als Änderung. */
    fun sameAs(other: PresencePlan?): Boolean =
        other != null &&
            details == other.details && state == other.state && artworkUrl == other.artworkUrl &&
            abs(startMs - other.startMs) <= SEEK_TOLERANCE_MS

    companion object {
        const val SEEK_TOLERANCE_MS = 4_000L

        /** Discord akzeptiert Bildadressen nur bis 300 Zeichen. */
        const val MAX_IMAGE_URL_LENGTH = 300

        /** null = nichts anzeigen (nichts läuft oder Pause). */
        fun from(song: Song?, playing: Boolean, positionMs: Long, durationMs: Long, nowMs: Long): PresencePlan? {
            if (song == null || !playing) return null
            val start = nowMs - positionMs.coerceAtLeast(0)
            val length = if (durationMs > 0) durationMs else song.duration * 1000L
            return PresencePlan(
                details = song.title,
                state = song.artist,
                artworkUrl = song.thumbnail?.takeIf { it.length <= MAX_IMAGE_URL_LENGTH },
                startMs = start,
                endMs = if (length > 0) start + length else 0L,
            )
        }
    }
}
