package app.thedoctor.portal.data

import app.thedoctor.portal.model.AuthConfig
import app.thedoctor.portal.model.RenewedPair
import app.thedoctor.portal.model.SignedInPair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Lenient where the server may move ahead of the app: unknown fields are skipped, unknown choices fall back. */
val portalJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
}

/** A request that failed, in the portal's own words when it answered. */
class ApiError(val status: Int, val code: String, override val message: String, private val details: JsonElement? = null) : Exception(message) {
    /** No answer at all: no internet, or the portal is down. */
    val offline: Boolean get() = code == OFFLINE

    /** The first message about a field, from a validation error. */
    fun field(name: String): String? = (((details as? JsonObject)?.get(name) as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.content

    internal companion object {
        const val OFFLINE = "network_error"
    }
}

/** Where the refresh token is kept between launches. */
interface Tokens {
    fun read(): String?
    fun write(refresh: String)
    fun clear()
}

/**
 * The portal's /api/v1 with JWT sign-in. The access token (15 minutes) lives in memory only; the
 * refresh token (30 days) is replaced on every use, and the old one stops working once the new one
 * has been used. So renewing is done one at a time and never abandoned half-way, and if an answer gets
 * lost, or the app is closed before saving it, the old token still gets another.
 */
class Api(baseUrl: String, private val tokens: Tokens, private val http: Lazy<OkHttpClient> = lazy(::defaultClient)) {
    private val root = "${baseUrl.trimEnd('/')}/api/v1"
    private val renewing = Mutex()

    @Volatile private var access: String? = null

    /** The portal ended the session: password changed elsewhere, account deactivated, or a month unused. */
    var onSessionEnded: () -> Unit = {}

    suspend fun <T> get(path: String, result: DeserializationStrategy<T>, auth: Boolean = true): T = decode(result, call("GET", path, null, auth))

    suspend fun post(path: String, body: JsonObject? = null, auth: Boolean = true): String = call("POST", path, body, auth)

    suspend fun patch(path: String, body: JsonObject): String = call("PATCH", path, body, auth = true)

    suspend fun delete(path: String, body: JsonObject): String = call("DELETE", path, body, auth = true)

    suspend fun authConfig(): AuthConfig = get("/auth/config/", AuthConfig.serializer(), auth = false)

    /** Signs in and keeps the tokens. Throws [ApiError] with the portal's message when it's refused. */
    suspend fun signIn(username: String, password: String): SignedInPair {
        val answer = post(
            "/auth/token/",
            buildJsonObject {
                put("username", username)
                put("password", password)
            },
            auth = false,
        )
        return decode(SignedInPair.serializer(), answer).also {
            withContext(Dispatchers.IO) { tokens.write(it.refresh) }
            access = it.access
        }
    }

    /** Forgets the tokens here, then asks the portal to stop pushing to this phone and accepting the refresh token. */
    suspend fun signOut(pushToken: String? = null) {
        val refresh = withContext(Dispatchers.IO) { tokens.read().also { tokens.clear() } }
        val token = access
        access = null
        if (refresh != null) {
            try {
                if (pushToken != null && token != null) send("DELETE", "/notifications/devices/", buildJsonObject { put("token", pushToken) }, token)
                post("/auth/token/revoke/", buildJsonObject { put("refresh", refresh) }, auth = false)
            } catch (_: ApiError) {
                // Offline: the token is gone from this phone and expires on its own.
            }
        }
    }

    private suspend fun <T> decode(result: DeserializationStrategy<T>, text: String): T = withContext(Dispatchers.Default) {
        try {
            portalJson.decodeFromString(result, text)
        } catch (e: IllegalArgumentException) { // not the JSON or dates it should be
            throw ApiError(0, "unreadable", "The portal sent something this version of the app can’t read. Check for an update.").apply { initCause(e) }
        }
    }

    private suspend fun call(method: String, path: String, body: JsonObject?, auth: Boolean): String {
        if (!auth) return send(method, path, body, null).text()
        val token = access ?: renew(null)
        val answer = send(method, path, body, token)
        return (if (answer.status == 401) send(method, path, body, renew(token)) else answer).text()
    }

    /** A new access token, unless another request already replaced the [stale] one. */
    private suspend fun renew(stale: String?): String = withContext(NonCancellable) {
        renewing.withLock {
            access?.takeIf { it != stale }?.let { return@withLock it }
            val refresh = withContext(Dispatchers.IO) { tokens.read() } ?: throw signInAgain()
            val answer = send("POST", "/auth/token/refresh/", buildJsonObject { put("refresh", refresh) }, null)
            if (answer.status == 401) {
                access = null
                withContext(Dispatchers.IO) { tokens.clear() }
                onSessionEnded()
                throw signInAgain()
            }
            val pair = decode(RenewedPair.serializer(), answer.text())
            pair.refresh?.let { withContext(Dispatchers.IO) { tokens.write(it) } }
            access = pair.access
            pair.access
        }
    }

    private suspend fun send(method: String, path: String, body: JsonObject?, token: String?): Answer {
        val request = Request.Builder().url(root + path).header("Accept", "application/json").apply {
            if (token != null) header("Authorization", "Bearer $token")
            method(method, if (method == "GET") null else (body?.toString() ?: "").toRequestBody(JSON_TYPE))
        }.build()
        return try {
            withContext(Dispatchers.IO) { http.value.newCall(request).await().use { Answer(it.code, it.body.string()) } }
        } catch (_: IOException) {
            throw ApiError(0, ApiError.OFFLINE, "Can’t reach the portal. Check your connection.")
        }
    }

    private class Answer(val status: Int, private val body: String) {
        fun text(): String {
            if (status in 200..299) return body
            // Every error from the portal looks like {"error": {"code", "message", "details"}}.
            val error = runCatching { (portalJson.parseToJsonElement(body) as JsonObject)["error"] as JsonObject }.getOrNull()
            fun word(key: String) = (error?.get(key) as? JsonPrimitive)?.content
            val fallback = if (status >= 500) "The portal had a problem. Try again." else "Something went wrong."
            throw ApiError(status, word("code") ?: "http_error", word("message") ?: fallback, error?.get("details"))
        }
    }

    private companion object {
        val JSON_TYPE = "application/json".toMediaType()

        fun signInAgain() = ApiError(401, "not_authenticated", "Please sign in again.")

        fun defaultClient() = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build()
    }
}

/** Runs the call without holding a thread; cancelling the coroutine cancels the request. */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { waiting ->
    waiting.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) = waiting.resume(response) { _, unused, _ -> unused.close() }
    })
}
