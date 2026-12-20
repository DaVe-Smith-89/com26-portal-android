package app.thedoctor.portal.data

import app.thedoctor.portal.model.Me
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ApiTest {
    private class MemoryTokens(var refresh: String?) : Tokens {
        override fun read() = refresh
        override fun write(refresh: String) { this.refresh = refresh }
        override fun clear() { refresh = null }
    }

    private val server = MockWebServer()
    private val tokens = MemoryTokens("refresh-1")
    private val renewals = AtomicInteger()
    private var ended = false

    /** Like the portal: each refresh token works once, and only the newest access token is accepted. */
    private var portal: (RecordedRequest) -> MockResponse = { request ->
        val body = request.body?.utf8().orEmpty()
        when {
            request.target.endsWith("/auth/token/refresh/") ->
                if ("refresh-${renewals.get() + 1}" in body) {
                    val n = renewals.incrementAndGet()
                    json("""{"access": "access-$n", "refresh": "refresh-${n + 1}"}""")
                } else {
                    json("""{"error": {"code": "token_not_valid", "message": "Token is blacklisted"}}""", 401)
                }
            request.headers["Authorization"] == "Bearer access-${renewals.get()}" -> json("""{"id": 1, "username": "nimal", "role": "member"}""")
            else -> json("""{"error": {"code": "token_not_valid", "message": "Given token not valid"}}""", 401)
        }
    }

    private lateinit var api: Api

    private fun json(body: String, code: Int = 200) = MockResponse(code = code, body = body)

    private fun me() = runBlocking { api.get("/auth/me/", Me.serializer()) }

    private fun failure(block: suspend () -> Unit): ApiError = runBlocking {
        try {
            block()
            throw AssertionError("expected an ApiError")
        } catch (e: ApiError) {
            e
        }
    }

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = portal(request)
        }
        server.start()
        api = Api(server.url("/").toString(), tokens).apply { onSessionEnded = { ended = true } }
    }

    @After
    fun stop() = server.close()

    @Test
    fun `renews the access token first and keeps the new refresh token`() {
        assertEquals("nimal", me().username)
        assertEquals("refresh-2", tokens.refresh)
        me()
        assertEquals(1, renewals.get())
    }

    @Test
    fun `renews once for requests made together, since a refresh token works only once`() = runBlocking {
        val answers = List(6) { async { api.get("/auth/me/", Me.serializer()) } }.awaitAll()
        assertEquals(6, answers.size)
        assertEquals(1, renewals.get())
        assertFalse(ended)
    }

    @Test
    fun `renews and tries again when the access token has run out`() {
        me()
        val normal = portal
        var expired = true
        portal = { if (expired && it.target.endsWith("/auth/me/")) json("{}", 401).also { expired = false } else normal(it) }
        assertEquals("nimal", me().username)
        assertEquals(2, renewals.get())
    }

    @Test
    fun `ends the session when the portal refuses the refresh token`() {
        tokens.refresh = "stolen"
        assertEquals(401, failure { me() }.status)
        assertTrue(ended)
        assertNull(tokens.refresh)
    }

    @Test
    fun `stays signed in when the portal is down or restarting`() {
        portal = { json("<html>Bad gateway</html>", 502) }
        val error = failure { me() }
        assertEquals("The portal had a problem. Try again.", error.message)
        assertFalse(error.offline)
        server.close()
        assertTrue(failure { me() }.offline)
        assertFalse(ended)
        assertEquals("refresh-1", tokens.refresh)
    }

    @Test
    fun `passes on the portal's message and field errors`() {
        portal = { json("""{"error": {"code": "invalid", "message": "Check the form.", "details": {"username": ["Enter your username."]}}}""", 400) }
        val error = failure { api.signIn("", "x") }
        assertEquals("invalid", error.code)
        assertEquals("Enter your username.", error.field("username"))
        assertNull(error.field("password"))
        assertEquals("refresh-1", tokens.refresh)
    }

    @Test
    fun `says so when an answer can't be read, instead of crashing`() {
        portal = { json("""{"id": 1}""") }
        runBlocking { api.signOut() }
        assertEquals("unreadable", failure { api.get("/auth/config/", Me.serializer(), auth = false) }.code)
        portal = { json("<html>Sign in to the campus Wi-Fi</html>") }
        assertEquals("unreadable", failure { api.get("/auth/config/", Me.serializer(), auth = false) }.code)
    }

    @Test
    fun `signs out here even when the portal can't be told`() {
        server.close()
        runBlocking { api.signOut() }
        assertNull(tokens.refresh)
        assertFalse(ended)
    }
}
