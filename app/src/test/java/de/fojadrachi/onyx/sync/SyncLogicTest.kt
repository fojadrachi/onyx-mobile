package de.fojadrachi.onyx.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncLogicTest {
    private fun item(videoId: String, dur: Double?) = Item("i1", videoId, "Titel", "Künstler", "", dur)

    @Test
    fun codes() {
        assertEquals("ABC234", SyncLogic.normalizeCode("abc-234"))
        assertEquals("ABC234", SyncLogic.normalizeCode("https://jam.fojadrachi.de/abc234/"))
        assertEquals("ABC234", SyncLogic.normalizeCode("ABC 234"))
        assertNull(SyncLogic.normalizeCode("ABC10O"))
        assertEquals("ABC234", SyncLogic.inviteLinkCode("https://jam.fojadrachi.de/ABC234"))
        assertEquals("ABC234", SyncLogic.inviteLinkCode("https://sync.fojadrachi.de/ABC234"))
        assertEquals("ABC234", SyncLogic.inviteLinkCode("playtube://jam/ABC234"))
        assertNull(SyncLogic.inviteLinkCode("ABC234"))
        assertEquals("ABC 234", SyncLogic.prettyCode("ABC234"))
    }

    @Test
    fun decideRules() {
        val want = Target(item("aaaaaaaaaaa", 200.0), 50.0, false)
        val other = Local("bbbbbbbbbbb", 10.0, paused = false, loading = false, finished = false)
        assertEquals(listOf(Step.Load(50.0, true)), SyncLogic.decide(want, other))
        val same = Local("aaaaaaaaaaa", 50.4, paused = false, loading = false, finished = false)
        assertTrue(SyncLogic.decide(want, same).isEmpty())
        assertEquals(listOf(Step.Seek(50.0 + SyncLogic.SEEK_LEAD_S)), SyncLogic.decide(want, same.copy(pos = 45.0)))
        assertEquals(listOf(Step.Play), SyncLogic.decide(want, same.copy(paused = true)))
        val done = same.copy(finished = true, pos = 0.0, paused = true)
        assertTrue(SyncLogic.decide(want.copy(pos = 199.0), done).isEmpty())
        // Kein Sync-Song: anhalten
        assertEquals(listOf(Step.Pause), SyncLogic.decide(null, same))
        // Song startet gleich: am Anfang warten
        assertEquals(listOf(Step.Pause, Step.Seek(0.0)), SyncLogic.decide(want.copy(pos = -1.5), same))
        // Kurz vor Schluss nicht neu laden
        assertEquals(listOf(Step.Pause), SyncLogic.decide(want.copy(pos = 198.0), other))
        // Während des Ladens nichts tun
        assertTrue(SyncLogic.decide(want, same.copy(loading = true, pos = 0.0)).isEmpty())
    }

    @Test
    fun stateJson() {
        val json = JSONObject(
            """{"t":"state","code":"ABC234","seq":7,"you":"m1","hostId":"m1","allControl":false,"canControl":true,
            "members":[{"id":"m1","name":"Pixel","client":"android","online":true,"host":true}],
            "current":{"id":"x","videoId":"dQw4w9WgXcQ","title":"Song","artist":"A","thumb":"","dur":213,"by":"m1","byName":"Pixel"},
            "queue":[{"id":"y","videoId":"aaaaaaaaaaa","title":"B","artist":"C","thumb":"","dur":null}],
            "history":[],"playback":{"paused":false,"position":10,"ref":1000},"serverNow":3000}"""
        )
        val st = SyncLogic.state(json)
        assertTrue(st.isHost)
        assertEquals(1, st.members.size)
        assertEquals(213.0, st.current!!.dur!!, 0.0)
        assertNull(st.queue[0].dur)
        assertFalse(st.playback.paused)
        val t = SyncLogic.target(st, 3000.0)!!
        assertEquals(12.0, t.pos, 1e-9)
        val body = SyncLogic.itemJson("dQw4w9WgXcQ", "S", "A", null, 0)
        assertFalse(body.has("dur"))
    }

    @Test
    fun clockPicksFastestSample() {
        var t = 0.0
        val c = Clock { t }
        c.add(0.0, 1_000.0, 100.0) // rtt 100 → offset 950
        c.add(200.0, 1_300.0, 220.0) // rtt 20 → offset 1090
        assertEquals(1090.0, c.offset, 1e-9)
        t = 500.0
        assertEquals(1590.0, c.serverNow(), 1e-9)
    }
}
