package app.thedoctor.portal.push

import app.thedoctor.portal.PortalApp
import app.thedoctor.portal.data.Push
import app.thedoctor.portal.model.NoteKind
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/** Where messages from the portal arrive, also while the app is closed. Called on a thread of its own. */
class PushService : FirebaseMessagingService() {
    private val app get() = application as PortalApp

    override fun onCreate() {
        if (Push.available) Push.messaging(this)
        super.onCreate()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val note = message.data["sealed"]?.let(app.portal.push::open) ?: return
        app.notices.show(note)
        // Into the saved inbox too, so the app and its widget have it without asking the portal.
        runBlocking {
            withTimeoutOrNull(6.seconds) {
                app.portal.arrived(note)
                app.widgets.draw()
            }
        }
        if (note.kind == NoteKind.Change) app.widgets.refreshSoon()
    }

    override fun onNewToken(token: String) {
        runBlocking { withTimeoutOrNull(15.seconds) { app.portal.push.keepRegistered(token) } }
    }
}
