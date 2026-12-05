package de.fojadrachi.onyx.innertube

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prüft die Auswertung an echten (gekürzten) Antworten von YouTube Music, siehe test/resources/innertube. */
class MusicParserTest {

    private fun fixture(name: String) =
        JSONObject(javaClass.getResource("/innertube/$name.json")!!.readText())

    @Test
    fun searchKeepsOnlyMusic() {
        val r = MusicParser.search(fixture("search"), null)
        val titles = r.sections.map { it.title }
        assertEquals("Top-Ergebnis", titles.first())
        val top = r.sections.first().items.single()
        assertTrue(top is Artist)
        assertEquals("Daft Punk", top.title)
        assertEquals("UCRr1xG_2WIDs18a6cIiCxeA", (top as Artist).browseId)
        val all = r.sections.flatMap { it.items }
        // Keine Podcasts, Folgen, Profile und keine Uploads (UGC/Ausschnitte)
        assertTrue(all.none { it is Song && it.videoType == MusicParser.PODCAST_EPISODE })
        assertTrue(all.none { it is Song && it.videoType == "MUSIC_VIDEO_TYPE_UGC" })
        assertTrue(all.none { it.title == "G 5t4r" || it.title == "OPUS POP" })
        val songs = r.sections.first { it.title == "Songs" }.items.filterIsInstance<Song>()
        val veridis = songs.single { it.id == "TCd6PfxOy0Y" }
        assertEquals("Veridis Quo", veridis.title)
        assertEquals("Daft Punk", veridis.artist)
        assertTrue(r.sections.any { it.title == "Künstler" && it.items.any { a -> a.title == "Kavinsky" } })
        val playlists = r.sections.first { it.title == "Playlists" }.items.filterIsInstance<PlaylistRef>()
        assertTrue(playlists.all { it.browseId.startsWith("VL") })
    }

    @Test
    fun homeDropsPodcasts() {
        val (sections, _) = MusicParser.home(fixture("home"))
        // Diese (abgemeldete) Startseite enthielt nur Podcasts: alles muss wegfallen
        assertTrue(sections.flatMap { it.items }.isEmpty())
    }

    @Test
    fun playlistPage() {
        val page = MusicParser.collection(fixture("playlist"))
        assertEquals("Videos", page.title)
        assertTrue(page.subtitle, page.subtitle.replace('\u00a0', ' ').contains("150 Songs"))
        assertEquals(48, page.songs.size)
        val first = page.songs.first()
        assertEquals("hX9S94XsySk", first.id)
        assertEquals("Hong Kong (feat. 王菲季候風)", first.title)
        assertEquals("The Weeknd", first.artist)
        assertEquals("UClYV6hHlupm_S_ObS1W-DYw", first.artistId)
        assertEquals(223, first.duration)
        assertNotNull(first.thumbnail)
        assertTrue(page.songs.all { it.id.length == 11 && it.title.isNotEmpty() })
    }

    @Test
    fun artistPage() {
        val page = MusicParser.artist(fixture("artist"))
        assertEquals("The Weeknd", page.name)
        assertNotNull(page.thumbnail)
        val titles = page.sections.map { it.title }
        assertTrue(titles.toString(), titles.contains("Playlists von „The Weeknd“"))
        val videos = page.sections.first { it.title == "Videos" }.items
        assertTrue(videos.isNotEmpty() && videos.all { it is Song })
    }

    @Test
    fun radio() {
        val next = MusicParser.next(fixture("next"))
        assertEquals(50, next.songs.size)
        val first = next.songs.first()
        assertEquals("hX9S94XsySk", first.id)
        assertEquals("The Weeknd", first.artist)
        assertEquals(223, first.duration)
        assertNotNull(next.continuation)
    }

    @Test
    fun streamPick() {
        val ok = StreamPicker.pick(fixture("player_ok"), "UA") as StreamPicker.Result.Ok
        assertTrue(ok.stream.mimeType.startsWith("audio/"))
        assertTrue(ok.stream.bitrate > 100_000)
        assertEquals(1765000000L, ok.stream.expiresAt)
        assertEquals(213, ok.stream.durationSec)
        assertEquals("UA", ok.stream.userAgent)
        val bad = StreamPicker.pick(fixture("player_login_required"), "UA") as StreamPicker.Result.Unplayable
        assertTrue(bad.reason, bad.reason.contains("Bot"))
    }

    @Test
    fun helpers() {
        assertEquals(223, MusicParser.parseDuration("3:43"))
        assertEquals(3723, MusicParser.parseDuration("1:02:03"))
        assertEquals(0, MusicParser.parseDuration("35 Mio. Aufrufe"))
        assertEquals("VLPL123", InnerTube.browseIdFor("PL123"))
        assertEquals("MPREb_x", InnerTube.browseIdFor("MPREb_x"))
        assertEquals("VLLM", InnerTube.browseIdFor("LM"))
        val thumbs = JSONObject("""{"thumbnails":[{"url":"https://lh3.googleusercontent.com/abc=w60-h60-l90-rj"},{"url":"https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"}]}""")
        assertEquals("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj", MusicParser.thumbnail(thumbs))
    }

    @Test
    fun sapisidHash() {
        val cookie = "LOGIN_INFO=x; SAPISID=abc123; HSID=y"
        // Referenzwert: echo -n "1700000000 abc123 https://music.youtube.com" | sha1sum
        assertEquals("SAPISIDHASH 1700000000_597a8411c1c01f9c14cea84b6ec377b76d93be6e", InnerTube.sapisidHash(cookie, 1700000000))
        assertEquals("abc123", InnerTube.sapisid("__Secure-3PAPISID=abc123; X=1"))
        assertNull(InnerTube.sapisidHash("HSID=y", 1))
        assertFalse(InnerTube.sapisidHash(cookie, 1)!!.contains(" abc123"))
    }
}
