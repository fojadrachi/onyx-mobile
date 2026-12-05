package de.fojadrachi.onyx.account

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Playtube-Konto gegen einen lokalen Server (Protokoll wie src/social.rs). */
class AccountTest {
    private lateinit var server: MockWebServer
    private lateinit var api: AccountApi

    private class MemoryStorage(var session: AccountSession? = null) : AccountStorage {
        override fun load() = session
        override fun save(session: AccountSession) { this.session = session }
        override fun clear() { session = null }
    }

    private val userJson = """{"id":"u1","name":"Chris","email":"c@example.org","share":true,"admin":false}"""
    private fun json(code: Int, body: String) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Before fun start() {
        server = MockWebServer().also { it.start() }
        api = AccountApi(OkHttpClient(), server.url("/").toString().trimEnd('/'))
    }

    @After fun stop() { server.shutdown() }

    @Test
    fun loginStoresSession() = runTest {
        server.enqueue(json(200, """{"ok":true,"token":"tok1","user":$userJson}"""))
        val storage = MemoryStorage()
        val account = Account(api, storage, this)
        assertFalse(account.signedIn)
        account.login(" chris ", "geheim123")
        assertTrue(account.signedIn)
        assertEquals("Chris", account.user.value!!.name)
        assertEquals("tok1", storage.session!!.token)
        val r = server.takeRequest()
        assertEquals("/api/account/login", r.path)
        val body = JSONObject(r.body.readUtf8())
        assertEquals("chris", body.getString("login"))
        assertEquals("android", body.getString("client"))
        assertNull(r.getHeader("Authorization"))
    }

    @Test
    fun serverErrorsBecomeGermanMessages() = runTest {
        server.enqueue(json(401, """{"ok":false,"error":"wrong_login"}"""))
        server.enqueue(json(401, ""))
        server.enqueue(json(429, "zu viel"))
        server.enqueue(json(200, """{"ok":false,"error":"name_taken"}"""))
        for (expected in listOf("wrong_login", "unauthorized", "rate_limited", "name_taken")) {
            try {
                api.login("x", "y")
                fail("Fehler erwartet")
            } catch (e: AccountException) {
                assertEquals(expected, e.key)
                assertEquals(AccountApi.errorText(expected), e.message)
            }
        }
    }

    @Test
    fun noServerMeansNetworkError() = runTest {
        server.shutdown()
        try {
            api.login("x", "y")
            fail("Fehler erwartet")
        } catch (e: AccountException) {
            assertEquals("network", e.key)
        }
    }

    @Test
    fun registerChecksPasswordsFirst() = runTest {
        val account = Account(api, MemoryStorage(), this)
        try {
            account.register("Chris", "c@example.org", "geheim123", "geheim124")
            fail("Fehler erwartet")
        } catch (e: AccountException) {
            assertEquals("password_mismatch", e.key)
        }
        assertEquals(0, server.requestCount)
        server.enqueue(json(200, """{"ok":true,"token":"tok2","user":$userJson}"""))
        account.register("Chris", "c@example.org", "geheim123", "geheim123")
        assertTrue(account.signedIn)
        assertEquals("/api/account/register", server.takeRequest().path)
    }

    @Test
    fun logoutForgetsAndTellsServer() = runTest {
        server.enqueue(json(200, """{"ok":true}"""))
        val storage = MemoryStorage(AccountSession("tok1", PlaytubeUser("u1", "Chris")))
        val account = Account(api, storage, this)
        var signedOut = false
        account.onSignedOut = { signedOut = true }
        assertTrue(account.signedIn)
        account.logout()
        advanceUntilIdle()
        assertFalse(account.signedIn)
        assertNull(storage.session)
        assertTrue(signedOut)
        val r = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("/api/account/logout", r.path)
        assertEquals("Bearer tok1", r.getHeader("Authorization"))
    }

    @Test
    fun deleteAccountNeedsPassword() = runTest {
        server.enqueue(json(403, """{"ok":false,"error":"wrong_password"}"""))
        server.enqueue(json(200, """{"ok":true}"""))
        val storage = MemoryStorage(AccountSession("tok1", PlaytubeUser("u1", "Chris")))
        val account = Account(api, storage, this)
        var signedOut = false
        account.onSignedOut = { signedOut = true }
        // Falsches Passwort: bleibt angemeldet
        try {
            account.delete("falsch")
            fail("Fehler erwartet")
        } catch (e: AccountException) {
            assertEquals("wrong_password", e.key)
        }
        assertTrue(account.signedIn)
        assertFalse(signedOut)
        account.delete("geheim123")
        assertFalse(account.signedIn)
        assertNull(storage.session)
        assertTrue(signedOut)
        server.takeRequest()
        val r = server.takeRequest()
        assertEquals("DELETE", r.method)
        assertEquals("/api/account", r.path)
        assertEquals("Bearer tok1", r.getHeader("Authorization"))
        assertEquals("geheim123", JSONObject(r.body.readUtf8()).getString("password"))
    }

    private fun socialServer(reply: (JSONObject) -> String?) {
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                reply(JSONObject(text))?.let { webSocket.send(it) }
            }
            override fun onOpen(webSocket: WebSocket, response: Response) {}
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }
        }))
    }

    @Test
    fun checkReadsReadyAndSignedOut() = runTest {
        var auth: JSONObject? = null
        socialServer { auth = it; """{"t":"ready","user":$userJson}""" }
        val ok = api.check("tok1")
        assertEquals(TokenCheck.Valid(PlaytubeUser("u1", "Chris", "c@example.org")), ok)
        assertEquals("auth", auth!!.getString("t"))
        assertEquals("tok1", auth!!.getString("token"))
        assertEquals("android", auth!!.getString("client"))
        assertEquals("/api/social/ws", server.takeRequest().path)

        socialServer { """{"t":"signedOut","reason":"password_reset"}""" }
        assertEquals(TokenCheck.SignedOut("password_reset"), api.check("tok1"))
    }

    @Test
    fun checkWithoutServerKeepsLogin() = runTest {
        server.shutdown()
        assertEquals(TokenCheck.Unknown, api.check("tok1", timeoutMs = 3000))
    }

    @Test
    fun verifyEndsExpiredSessionAndRenames() {
        val scope = TestScope(StandardTestDispatcher())
        socialServer { """{"t":"signedOut","reason":"unauthorized"}""" }
        val storage = MemoryStorage(AccountSession("tok1", PlaytubeUser("u1", "Chris")))
        val account = Account(api, storage, scope)
        var message: String? = null
        account.onSignedOut = { message = it }
        account.verify()
        waitFor(scope) { !account.signedIn }
        assertEquals(AccountApi.errorText("session_expired"), message)
        assertNull(storage.session)

        socialServer { """{"t":"ready","user":{"id":"u1","name":"Christian"}}""" }
        val account2 = Account(api, MemoryStorage(AccountSession("tok1", PlaytubeUser("u1", "Chris"))), scope)
        var renamed: String? = null
        account2.onRenamed = { renamed = it }
        account2.verify()
        waitFor(scope) { renamed != null }
        assertEquals("Christian", renamed)
        assertEquals("Christian", account2.user.value!!.name)
    }

    /** Der WebSocket antwortet auf einem eigenen Thread: warten, bis die Prüfung durch ist. */
    private fun waitFor(scope: TestScope, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!done() && System.currentTimeMillis() < until) {
            scope.testScheduler.advanceUntilIdle()
            Thread.sleep(20)
        }
        assertTrue("Zeitüberschreitung", done())
    }
}
