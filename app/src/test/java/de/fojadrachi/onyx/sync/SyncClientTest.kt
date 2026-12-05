package de.fojadrachi.onyx.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Sync-Verbindung gegen einen lokalen Server: das Konto muss im hello mitkommen. */
class SyncClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: SyncClient
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before fun start() {
        server = MockWebServer().also { it.start() }
        client = SyncClient(OkHttpClient(), server.url("/").toString().trimEnd('/'))
    }

    @After fun stop() {
        scope.cancel()
        server.shutdown()
    }

    /** Server, der das hello aufzeichnet und dann [reply] schickt. */
    private fun socket(hellos: LinkedBlockingQueue<JSONObject>, reply: String) = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            val msg = JSONObject(text)
            if (msg.optString("t") == "hello") {
                hellos.add(msg)
                webSocket.send(reply)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onOpen(webSocket: WebSocket, response: Response) {}
    })

    @Test fun helloCarriesAccountToken() {
        val hellos = LinkedBlockingQueue<JSONObject>()
        server.enqueue(socket(hellos, """{"t":"welcome","memberId":"m1","token":"member-1","code":"ABC234"}"""))
        val events = LinkedBlockingQueue<SyncEvent>()
        val conn = client.Connection(scope, "ABC234", "Chris", null, { "konto-token-123" }) { events.add(it) }
        val hello = hellos.poll(5, TimeUnit.SECONDS) ?: fail("kein hello").let { return }
        assertEquals("konto-token-123", hello.getString("account"))
        assertEquals("android", hello.getString("client"))
        var welcome: SyncEvent? = null
        repeat(5) { if (welcome !is SyncEvent.Welcome) welcome = events.poll(5, TimeUnit.SECONDS) }
        assertTrue(welcome is SyncEvent.Welcome)
        conn.close()
    }

    @Test fun accountRequiredEndsTheSync() {
        val hellos = LinkedBlockingQueue<JSONObject>()
        server.enqueue(socket(hellos, """{"t":"error","error":"account_required"}"""))
        val events = LinkedBlockingQueue<SyncEvent>()
        val conn = client.Connection(scope, "ABC234", "Chris", null, { null }) { events.add(it) }
        val hello = hellos.poll(5, TimeUnit.SECONDS) ?: fail("kein hello").let { return }
        assertTrue(hello.isNull("account"))
        var ended: SyncEvent? = null
        repeat(5) { if (ended !is SyncEvent.Ended) ended = events.poll(5, TimeUnit.SECONDS) }
        assertEquals(SyncEvent.Ended(SyncClient.ACCOUNT_REQUIRED), ended)
        assertTrue(SyncManager.endedText(SyncClient.ACCOUNT_REQUIRED).contains("neu an"))
        conn.close()
    }

    @Test fun createWithoutAccountIsRefused() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"account_required"}"""))
        val error = runCatching { client.create("Chris", null) }.exceptionOrNull()
        assertEquals(SyncClient.ACCOUNT_REQUIRED, error?.message)
    }
}
