package de.fojadrachi.onyx.innertube

import de.fojadrachi.onyx.player.StreamCache
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Anfragen an InnerTube gegen einen lokalen Server. */
class InnerTubeTest {
    private lateinit var server: MockWebServer
    private var cookie: String? = null

    private fun fixture(name: String) = javaClass.getResource("/innertube/$name.json")!!.readText()
    private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun tube(clock: Long = 1_700_000_000L) = InnerTube(
        OkHttpClient(), { cookie },
        musicBase = server.url("/music/").toString(),
        playerBase = server.url("/player/").toString(),
        clock = { clock },
    )

    @Before fun start() { server = MockWebServer().also { it.start() } }
    @After fun stop() { server.shutdown() }

    @Test
    fun streamFallsBackToNextClient() = runTest {
        server.enqueue(json(fixture("player_login_required")))
        server.enqueue(json(fixture("player_ok")))
        val s = tube().stream("dQw4w9WgXcQ")
        assertTrue(s.url.startsWith("https://rr1---sn-test.googlevideo.com/"))
        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals("/player/player?prettyPrint=false", first.path)
        assertEquals(InnerTube.PLAYER_CLIENTS[0].id, first.getHeader("X-Youtube-Client-Name"))
        assertEquals(InnerTube.PLAYER_CLIENTS[1].id, second.getHeader("X-Youtube-Client-Name"))
        assertEquals(InnerTube.PLAYER_CLIENTS[1].userAgent, s.userAgent)
        assertEquals("dQw4w9WgXcQ", JSONObject(second.body.readUtf8()).getString("videoId"))
    }

    @Test
    fun streamFailsWhenAllClientsRefuse() = runTest {
        repeat(InnerTube.PLAYER_CLIENTS.size) { server.enqueue(json(fixture("player_login_required"))) }
        try {
            tube().stream("x")
            fail("Fehler erwartet")
        } catch (e: InnerTubeException) {
            assertEquals("unplayable", e.reason)
        }
    }

    @Test
    fun loggedInRequestsCarrySapisidHash() = runTest {
        cookie = "SAPISID=abc; LOGIN_INFO=x"
        server.enqueue(json(fixture("home")))
        // Fixture von dieser IP enthält nur Podcasts: die App filtert sie alle heraus
        val (sections, _) = tube().home()
        assertTrue(sections.flatMap { it.items }.none { it is Song && it.videoType == MusicParser.PODCAST_EPISODE })
        val r = server.takeRequest()
        assertTrue(r.path!!.startsWith("/music/browse"))
        assertEquals("SAPISID=abc; LOGIN_INFO=x", r.getHeader("Cookie"))
        assertEquals(InnerTube.sapisidHash("SAPISID=abc; LOGIN_INFO=x", 1_700_000_000L), r.getHeader("Authorization"))
        assertEquals("https://music.youtube.com", r.getHeader("Origin"))
    }

    @Test
    fun loggedOutRequestsHaveNoAuth() = runTest {
        server.enqueue(json(fixture("home")))
        tube().home()
        val r = server.takeRequest()
        assertNull(r.getHeader("Authorization"))
        assertNull(r.getHeader("Cookie"))
    }

    @Test
    fun httpErrorBecomesException() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("{}"))
        try {
            tube().home()
            fail("Fehler erwartet")
        } catch (e: Exception) {
            assertTrue(e.message.orEmpty().isNotEmpty())
        }
    }

    @Test
    fun streamCacheReusesUntilExpiry() = runTest {
        server.enqueue(json(fixture("player_ok")))
        server.enqueue(json(fixture("player_ok")))
        var now = 1_764_000_000L
        val cache = StreamCache(tube(), now = { now })
        val a = cache.get("dQw4w9WgXcQ")
        cache.get("dQw4w9WgXcQ")
        assertEquals(1, server.requestCount)
        now = a.expiresAt - 60 // kurz vor Ablauf: neu holen
        cache.get("dQw4w9WgXcQ")
        assertEquals(2, server.requestCount)
    }
}
