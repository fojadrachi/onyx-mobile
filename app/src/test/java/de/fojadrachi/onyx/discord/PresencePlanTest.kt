package de.fojadrachi.onyx.discord

import de.fojadrachi.onyx.innertube.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresencePlanTest {
    private val song = Song("dQw4w9WgXcQ", "Titel", "Künstler", "https://i.ytimg.com/x.jpg", duration = 200)

    @Test
    fun pausedOrEmptyShowsNothing() {
        assertNull(PresencePlan.from(null, true, 0, 0, 1000))
        assertNull(PresencePlan.from(song, false, 0, 0, 1000))
    }

    @Test
    fun timestampsFollowPosition() {
        val p = PresencePlan.from(song, true, 30_000, 0, 100_000)!!
        assertEquals(70_000, p.startMs)
        assertEquals(270_000, p.endMs)
        assertEquals("Titel", p.details)
        assertEquals("Künstler", p.state)
    }

    @Test
    fun smallDriftIsSameButSeekIsNot() {
        val a = PresencePlan.from(song, true, 0, 200_000, 10_000)!!
        assertTrue(a.sameAs(PresencePlan.from(song, true, 0, 200_000, 12_000)))
        assertFalse(a.sameAs(PresencePlan.from(song, true, 0, 200_000, 60_000)))
    }

    @Test
    fun longArtworkUrlIsDropped() {
        val p = PresencePlan.from(song.copy(thumbnail = "https://x/" + "a".repeat(400)), true, 0, 0, 0)!!
        assertNull(p.artworkUrl)
    }
}
