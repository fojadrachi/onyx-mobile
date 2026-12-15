package de.fojadrachi.onyx.pc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcProtocolTest {
    @Test
    fun discoveryOnlyAcceptsOnyx() {
        val d = PcProtocol.parseDiscoveryReply("""{"service":"onyx","protocol":1,"name":"MEIN-PC","port":47821}""", "192.168.1.5")!!
        assertEquals(PcDevice("MEIN-PC", "192.168.1.5", 47821), d)
        assertNull(PcProtocol.parseDiscoveryReply("""{"service":"playtube","port":47811}""", "192.168.1.5"))
        assertNull(PcProtocol.parseDiscoveryReply("kaputt", "192.168.1.5"))
        assertEquals("192.168.1.6", PcProtocol.parseDiscoveryReply("""{"service":"onyx","name":""}""", "192.168.1.6")!!.name)
    }

    @Test
    fun parsesOnyxStatus() {
        val reply = JSONObject(
            """{"id":1,"ok":true,"state":{"app":"onyx","tabs":{"youtube":null,"music":{"title":"Song","subtitle":"Band",
            "thumbnail":"https://lh3.googleusercontent.com/x=w544-h544","playing":true,"currentTime":12.5,"duration":200,
            "volume":35,"likeStatus":"like","repeatMode":"ONE","shuffleMode":2}}}}""",
        )
        val s = PcProtocol.parseState(reply)!!
        assertEquals("Song", s.title)
        assertEquals("Band", s.artist)
        assertTrue(s.playing && s.liked && s.hasTrack)
        assertEquals(35, s.volume)
        assertEquals("ONE", s.repeatMode)
        assertEquals(2, s.shuffleMode)
        assertEquals(12.5, s.position, 0.0)
    }

    @Test
    fun emptyStatusHasNoTrack() {
        val s = PcProtocol.parseState(JSONObject("""{"state":{"tabs":{"music":{"title":null,"playing":false}}}}"""))!!
        assertEquals("", s.title)
        assertTrue(!s.hasTrack)
        assertNull(PcProtocol.parseState(JSONObject("{}")))
    }
}
