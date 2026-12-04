package de.fojadrachi.onyx.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserTest {

    @Test
    fun playlistsPage() {
        val json = JSONObject(
            """
            {"nextPageToken":"CDIQAA","pageInfo":{"totalResults":3,"resultsPerPage":2},
             "items":[
              {"id":"PL1","snippet":{"title":"Chill","description":"abends",
                "thumbnails":{"default":{"url":"d.jpg"},"medium":{"url":"m.jpg"},"high":{"url":"h.jpg"}}},
               "contentDetails":{"itemCount":42},"status":{"privacyStatus":"private"}},
              {"id":"PL2","snippet":{"title":""},"contentDetails":{"itemCount":0}}
             ]}
            """
        )
        val page = Parser.playlists(json)
        assertEquals(2, page.items.size)
        assertEquals("CDIQAA", page.nextPageToken)
        assertEquals(3, page.total)
        val first = page.items[0]
        assertEquals("PL1", first.id)
        assertEquals("Chill", first.title)
        assertEquals("h.jpg", first.thumbnail)
        assertEquals(42, first.itemCount)
        assertEquals("private", first.privacy)
        assertEquals("(ohne Titel)", page.items[1].title)
        assertNull(page.items[1].thumbnail)
    }

    @Test
    fun lastPageHasNoToken() {
        val page = Parser.playlists(JSONObject("""{"items":[]}"""))
        assertNull(page.nextPageToken)
        assertTrue(page.items.isEmpty())
    }

    @Test
    fun tracksIncludingDeletedVideo() {
        val json = JSONObject(
            """
            {"items":[
              {"snippet":{"title":"Song A","videoOwnerChannelTitle":"Künstler - Topic",
                 "thumbnails":{"medium":{"url":"a.jpg"}},"resourceId":{"videoId":"vidA"}},
               "contentDetails":{"videoId":"vidA"}},
              {"snippet":{"title":"Deleted video","thumbnails":{},"resourceId":{"videoId":"vidB"}},
               "contentDetails":{"videoId":"vidB"}},
              {"snippet":{"title":"Nur resourceId","videoOwnerChannelTitle":"Band",
                 "thumbnails":{"default":{"url":"c.jpg"}},"resourceId":{"videoId":"vidC"}}},
              {"snippet":{"title":"ohne ID"}}
            ]}
            """
        )
        val tracks = Parser.tracks(json).items
        assertEquals(3, tracks.size)
        assertEquals("Künstler", tracks[0].artist)
        assertTrue(tracks[0].available)
        assertEquals("vidB", tracks[1].videoId)
        assertFalse(tracks[1].available)
        assertEquals("vidC", tracks[2].videoId)
        assertEquals("c.jpg", tracks[2].thumbnail)
    }

    @Test
    fun channelWithLikes() {
        val json = JSONObject(
            """
            {"items":[{"id":"UC1","snippet":{"title":"Christian","thumbnails":{"default":{"url":"av.jpg"}}},
              "contentDetails":{"relatedPlaylists":{"likes":"LL","uploads":"UU1"}}}]}
            """
        )
        val c = Parser.channel(json)!!
        assertEquals("UC1", c.id)
        assertEquals("LL", c.likesPlaylistId)
        assertEquals("av.jpg", c.thumbnail)
        assertNull(Parser.channel(JSONObject("""{"items":[]}""")))
    }

    @Test
    fun errorReason() {
        val body = """{"error":{"code":403,"message":"YouTube Data API v3 has not been used",
            "errors":[{"message":"x","domain":"usageLimits","reason":"accessNotConfigured"}]}}"""
        val e = Parser.error(403, body)
        assertEquals(403, e.code)
        assertEquals("accessNotConfigured", e.reason)
        assertEquals("YouTube Data API v3 has not been used", e.message)

        val details = """{"error":{"code":403,"message":"m","details":[{"reason":"SERVICE_DISABLED"}]}}"""
        assertEquals("SERVICE_DISABLED", Parser.error(403, details).reason)

        val garbage = Parser.error(502, "<html>Bad Gateway</html>")
        assertNull(garbage.reason)
        assertEquals("HTTP 502", garbage.message)
    }

    @Test
    fun urlEncoding() {
        val url = YouTubeApi.buildUrl("playlistItems", mapOf("playlistId" to "PL a&b", "pageToken" to null, "part" to "snippet,contentDetails"))
        assertEquals(
            "https://www.googleapis.com/youtube/v3/playlistItems?playlistId=PL+a%26b&part=snippet%2CcontentDetails",
            url,
        )
    }

    @Test
    fun musicLinks() {
        assertEquals("https://music.youtube.com/watch?v=abc&list=PL1", Links.musicUrl("abc", "PL1"))
        assertEquals("https://music.youtube.com/playlist?list=PL1", Links.musicUrl(null, "PL1"))
    }
}
