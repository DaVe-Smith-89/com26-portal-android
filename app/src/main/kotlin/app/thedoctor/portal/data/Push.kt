package app.thedoctor.portal.data

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import app.thedoctor.portal.BuildConfig
import app.thedoctor.portal.model.InboxItem
import app.thedoctor.portal.model.Moment
import app.thedoctor.portal.model.NoteKind
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.days

enum class PushState {
    /** This build has no Firebase project to receive through. */
    Unavailable,
    Off,

    /** Turned off for the app in Android's settings, which only the user can undo there. */
    Blocked,
    On,
}

/**
 * Notifications on this phone, through Firebase Cloud Messaging. Nothing of Google's runs until the
 * student turns them on. The phone then makes a secret that only the portal gets, and the portal
 * encrypts every message with it, so what Google carries says nothing.
 */
class Push(private val context: Context, private val prefs: SharedPreferences, private val api: Api) {
    private val turn = Mutex()
    private val _state = MutableStateFlow(if (available) PushState.Off else PushState.Unavailable)
    val state: StateFlow<PushState> = _state.asStateFlow()

    private val _offered = MutableStateFlow(true)

    /** Whether Today has already suggested turning them on. */
    val offered: StateFlow<Boolean> = _offered.asStateFlow()

    private val wanted: Boolean get() = prefs.contains(SECRET)

    /** Works out the state again: Android's settings can change while the app is in the background. */
    suspend fun look() = withContext(Dispatchers.IO) {
        _offered.value = prefs.getBoolean(OFFERED, false)
        _state.value = when {
            !available -> PushState.Unavailable
            !NotificationManagerCompat.from(context).areNotificationsEnabled() && (wanted || !mayAsk()) -> PushState.Blocked
            wanted -> PushState.On
            else -> PushState.Off
        }
    }

    /** Android asks for permission itself, from version 13, until the user has said no twice. */
    private fun mayAsk() = Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean(REFUSED, false)

    val needsPermission: Boolean
        get() = Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    /** The user said no to Android's question; `final` when it won't be asked again. */
    suspend fun refused(final: Boolean) {
        prefs.edit { putBoolean(REFUSED, final) }
        look()
    }

    fun dismissOffer() {
        _offered.value = true
        prefs.edit { putBoolean(OFFERED, true) }
    }

    /** Throws [ApiError], with words for the user, when it can't be done now. */
    suspend fun turnOn() {
        turn.withLock {
            val token = try {
                withContext(Dispatchers.IO) { messaging(context).token }.await()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { // no internet, or a phone without Google Play services
                throw ApiError(0, "push", "Google’s notification service didn’t answer. Check your connection and try again.")
            }
            val secret = prefs.getString(SECRET, null) ?: Base64.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes), Base64.NO_WRAP)
            register(token, secret)
        }
        dismissOffer()
        look()
    }

    private suspend fun register(token: String, secret: String) {
        api.post(
            DEVICES,
            buildJsonObject {
                put("kind", "fcm")
                put("token", token)
                putJsonObject("keys") { put("secret", secret) }
            },
        )
        prefs.edit {
            putString(TOKEN, token)
            putString(SECRET, secret)
            putLong(SENT, System.currentTimeMillis())
        }
    }

    suspend fun turnOff() {
        val token = forget()
        dismissOffer() // a choice made: Today doesn't suggest it again
        look()
        if (token != null) {
            try {
                api.delete(DEVICES, buildJsonObject { put("token", token) })
            } catch (_: ApiError) {
                // Offline: the portal drops the phone when Google says the token is gone.
            }
        }
        dropToken()
    }

    /** At once: without the secret nothing that still arrives can be read or shown. Gives back the token, to tell the portal. */
    fun forget(): String? = prefs.getString(TOKEN, null).also {
        prefs.edit(commit = true) {
            remove(TOKEN)
            remove(SECRET)
            remove(SENT)
            remove(OFFERED)
        }
    }

    /** Makes the old token worthless, so no one's messages can come here any more. */
    suspend fun dropToken() {
        if (!available) return
        try {
            withContext(Dispatchers.IO) { messaging(context).deleteToken() }.await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline. The next student to turn them on gets a new secret, so old messages stay closed.
        }
    }

    /** Tells the portal about a new token, and once a week that this phone is still here. */
    suspend fun keepRegistered(newToken: String? = null) {
        if (!available) return
        turn.withLock {
            val secret = prefs.getString(SECRET, null) ?: return
            val token = newToken ?: prefs.getString(TOKEN, null) ?: return
            if (token == prefs.getString(TOKEN, null) && System.currentTimeMillis() - prefs.getLong(SENT, 0) < 7.days.inWholeMilliseconds) return
            try {
                register(token, secret)
            } catch (_: ApiError) {
                // Kept for the next launch.
                prefs.edit {
                    putString(TOKEN, token)
                    putLong(SENT, 0)
                }
            }
        }
    }

    /** What a message says, or null if it wasn't meant for whoever is signed in now. */
    fun open(sealed: String): InboxItem? = prefs.getString(SECRET, null)?.let { unseal(sealed, it) }

    companion object {
        val available: Boolean get() = BuildConfig.FIREBASE_APP.isNotEmpty()

        private const val DEVICES = "/notifications/devices/"
        private const val TOKEN = "push-token"
        private const val SECRET = "push-secret"
        private const val SENT = "push-sent"
        private const val OFFERED = "push-offered"
        private const val REFUSED = "push-refused"

        /** Firebase starts here, when it's first needed, and not with every launch of the app. */
        fun messaging(context: Context): FirebaseMessaging {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(
                    context,
                    FirebaseOptions.Builder()
                        .setProjectId(BuildConfig.FIREBASE_PROJECT)
                        .setGcmSenderId(BuildConfig.FIREBASE_SENDER)
                        .setApplicationId(BuildConfig.FIREBASE_APP)
                        .setApiKey(BuildConfig.FIREBASE_KEY)
                        .build(),
                )
            }
            return FirebaseMessaging.getInstance()
        }
    }
}

/** A notice as the server pushes it (deliver_push in the backend). */
@Suppress("PropertyName", "ConstructorParameterNaming")
@Serializable
private data class Pushed(
    val id: Int,
    val kind: NoteKind = NoteKind.System,
    val title: String,
    val body: String = "",
    val url: String = "",
    val important: Boolean = false,
    val created_at: Moment,
)

/** Undoes the server's `seal`: AES-256-GCM, a 12-byte nonce first. Null when it was sealed with another secret. */
internal fun unseal(sealed: String, secret: String, decode: (String) -> ByteArray = { Base64.decode(it, Base64.DEFAULT) }): InboxItem? = try {
    val bytes = decode(sealed)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(decode(secret), "AES"), GCMParameterSpec(128, bytes, 0, 12))
    val text = cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    portalJson.decodeFromString(Pushed.serializer(), text).run {
        InboxItem(id, kind, title, body, url, buildJsonObject { put("important", JsonPrimitive(important)) }, created_at = created_at)
    }
} catch (_: GeneralSecurityException) {
    null
} catch (_: IllegalArgumentException) { // not base64, too short, or not the JSON it should be
    null
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { waiting ->
    addOnCompleteListener { done ->
        val problem = done.exception
        when {
            problem != null -> waiting.resumeWithException(problem)
            done.isCanceled -> waiting.cancel()
            else -> waiting.resume(done.result)
        }
    }
}
