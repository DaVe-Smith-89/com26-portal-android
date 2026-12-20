package app.thedoctor.portal.push

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.thedoctor.portal.BuildConfig
import app.thedoctor.portal.Goal
import app.thedoctor.portal.R
import app.thedoctor.portal.data.Portal
import app.thedoctor.portal.data.Session
import app.thedoctor.portal.model.InboxItem
import app.thedoctor.portal.model.NoteKind
import app.thedoctor.portal.ui.theme.paletteOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.hours

/** The phone's notifications: one per unread notice, gone once it's read, here or on the website. */
class Notices(private val context: Context, private val portal: Portal) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val manager = NotificationManagerCompat.from(context)

    /** Each kind can be silenced by itself in Android's settings. */
    private enum class Channel(val id: String, val title: String, val about: String, val loud: Boolean) {
        Reminders("reminders", "Reminders", "Shortly before a class, lab or exam", true),
        Changes("changes", "Timetable changes", "When something is moved, cancelled or new", true),
        Announcements("announcements", "Announcements", "Notices to your batch or group", true),
        Digest("digest", "Morning digest", "What’s on your timetable today", false),
        Other("other", "Other", "About your account and the portal", false),
    }

    private fun channelOf(kind: NoteKind) = when (kind) {
        NoteKind.Reminder -> Channel.Reminders
        NoteKind.Change -> Channel.Changes
        NoteKind.Announcement -> Channel.Announcements
        NoteKind.Digest -> Channel.Digest
        NoteKind.Account, NoteKind.System -> Channel.Other
    }

    @SuppressLint("MissingPermission") // without it Android shows nothing, which is what the user chose
    fun show(note: InboxItem) {
        manager.createNotificationChannelsCompat(
            Channel.entries.map {
                NotificationChannelCompat.Builder(it.id, if (it.loud) NotificationManagerCompat.IMPORTANCE_HIGH else NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(it.title).setDescription(it.about).build()
            },
        )
        val palette = paletteOf(portal.look.value.accent) ?: paletteOf(BuildConfig.ACCENT)
        val shown = NotificationCompat.Builder(context, channelOf(note.kind).id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(note.title)
            .setContentText(note.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(note.body))
            .setWhen(note.created_at.toEpochMilli())
            .setShowWhen(true)
            .setContentIntent(Goal.Note(note.id).intent(context))
            .setAutoCancel(true)
            .setCategory(if (note.kind == NoteKind.Reminder) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_EVENT)
            .apply {
                palette?.let { color = it.brand.toArgb() }
                // "In 30 min" is no use an hour later; the inbox still has it.
                if (note.kind == NoteKind.Reminder) setTimeoutAfter(1.hours.inWholeMilliseconds)
            }
            .build()
        manager.notify(TAG, note.id, shown)
    }

    /** Takes away what has been read, and everything at sign-out. */
    fun follow() {
        scope.launch {
            portal.session.collectLatest { session ->
                when (session) {
                    Session.Starting -> Unit
                    Session.SignedOut -> manager.cancelAll()
                    is Session.SignedIn -> session.data.inbox.state.collectLatest { inbox ->
                        val read = inbox.value?.results?.filter { !it.unread }?.map { it.id }?.toSet() ?: return@collectLatest
                        val system = context.getSystemService(NotificationManager::class.java)
                        system.activeNotifications.filter { it.tag == TAG && it.id in read }.forEach { manager.cancel(TAG, it.id) }
                    }
                }
            }
        }
    }

    private companion object {
        const val TAG = "note"
    }
}
