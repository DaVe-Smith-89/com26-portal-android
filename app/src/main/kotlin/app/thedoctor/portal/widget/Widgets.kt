package app.thedoctor.portal.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import androidx.annotation.StringRes
import app.thedoctor.portal.PortalApp
import app.thedoctor.portal.R
import app.thedoctor.portal.data.Portal
import app.thedoctor.portal.data.Session
import app.thedoctor.portal.data.Source
import app.thedoctor.portal.data.UserData
import app.thedoctor.portal.data.dayFrom
import app.thedoctor.portal.model.colomboNow
import app.thedoctor.portal.model.inColombo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

enum class WidgetKind(val receiver: Class<out WidgetReceiver>, @StringRes val title: Int, @StringRes val about: Int) {
    Today(TodayWidget::class.java, R.string.widget_today, R.string.widget_today_about),
    Deadlines(DeadlinesWidget::class.java, R.string.widget_deadlines, R.string.widget_deadlines_about),
    Inbox(InboxWidget::class.java, R.string.widget_inbox, R.string.widget_inbox_about),
    ;

    /** What it's made from, and what keeps it up to date. */
    fun sources(data: UserData): List<Source<*>> = when (this) {
        Today -> listOf(data.today, data.nearWeeks)
        Deadlines -> listOf(data.assessments)
        Inbox -> listOf(data.inbox)
    }

    /** Null while there's nothing on the phone to show. */
    fun content(data: UserData, now: LocalDateTime): Content? = when (this) {
        Today -> {
            val answer = data.today.state.value
            val weeks = data.nearWeeks.state.value
            val fromAnswer = answer.value?.date == now.toLocalDate()
            dayFrom(answer.value, weeks.value, now.toLocalDate())?.let {
                todayContent(it, weeks.value?.items.orEmpty(), (if (fromAnswer) answer else weeks).savedAt.inColombo(), now)
            }
        }
        Deadlines -> data.assessments.state.value.run { value?.let { deadlinesContent(it, savedAt.inColombo(), now) } }
        Inbox -> data.inbox.state.value.run { value?.let { inboxContent(it, savedAt.inColombo(), now) } }
    }
}

/**
 * Keeps the home-screen widgets right: redrawn when the app's data changes, when a class starts or
 * ends, at midnight, and after an hourly look at the portal. Without widgets on the home screen it
 * does nothing, and a widget whose words are the same isn't drawn again.
 */
class Widgets(private val context: Context, private val portal: Portal) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val manager = AppWidgetManager.getInstance(context)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val jobs = context.getSystemService(JobScheduler::class.java)
    private val drawing = Mutex()

    /** What each widget shows, to leave it alone when that hasn't changed. */
    private val shown = mutableMapOf<Int, Any>()
    private var refreshing: Boolean? = null

    /** Follows the app's data. Waits for it to settle, so opening the app comes first. */
    fun follow() {
        scope.launch {
            portal.session.collectLatest { session ->
                if (session !is Session.SignedIn) return@collectLatest if (session == Session.SignedOut) draw() else Unit
                val data = session.data
                combine(portal.look, data.today.state, data.nearWeeks.state, data.assessments.state, data.inbox.state) { }.collectLatest {
                    delay(800.milliseconds)
                    draw()
                }
            }
        }
    }

    /** Called by Android: a widget was added, resized or removed, the phone started, a class begins. */
    fun wake(again: Boolean, done: () -> Unit) {
        scope.launch {
            try {
                // Android gives a wake-up ten seconds.
                withTimeoutOrNull(8.seconds) {
                    draw(again)
                    if (again) refresh(force = false)
                }
            } finally {
                done()
            }
        }
    }

    /** Whether the launcher takes widgets from inside an app. */
    val canOffer: Boolean get() = manager.isRequestPinAppWidgetSupported

    /** Asks the launcher to put one on the home screen; it asks the user. */
    fun offer(kind: WidgetKind) {
        manager.requestPinAppWidget(ComponentName(context, kind.receiver), null, null)
    }

    /** The hourly look at the portal, for what the widgets on the home screen show. */
    fun refreshInBackground(done: () -> Unit): Job = scope.launch {
        refresh(force = true)
        done()
    }

    private suspend fun refresh(force: Boolean) {
        val data = (portal.session.first { it != Session.Starting } as? Session.SignedIn)?.data ?: return
        val kinds = withContext(Dispatchers.Default) { placed() }.keys
        coroutineScope { kinds.flatMap { it.sources(data) }.forEach { launch { it.refresh(force) } } }
        draw()
    }

    suspend fun draw(again: Boolean = false) = drawing.withLock {
        val placed = withContext(Dispatchers.Default) { placed() }
        val session = portal.session.first { it != Session.Starting }
        val data = (session as? Session.SignedIn)?.data
        keepFresh(placed.isNotEmpty() && data != null)
        if (placed.isEmpty()) return@withLock

        if (data != null) placed.keys.flatMap { it.sources(data) }.forEach { it.open() }
        if (again) shown.clear()
        val now = colomboNow()
        val accent = portal.look.value.accent
        val contents = withContext(Dispatchers.Default) {
            val contents = placed.keys.associateWith { kind -> data?.let { kind.content(it, now) } }
            val painter by lazy { Painter(context, accent) }
            val look = listOf(accent, context.resources.configuration.run { uiMode to fontScale })
            for ((kind, ids) in placed) for (id in ids) {
                val content = contents[kind]
                val sizes = sizesOf(manager.getAppWidgetOptions(id))
                // Not `until`: that moves on without anything on the widget changing.
                val drawn = listOf(content?.copy(until = LocalDateTime.MIN), data == null, sizes, look)
                if (shown[id] == drawn) continue
                manager.updateAppWidget(id, if (content != null) painter.draw(content, sizes) else painter.message(nothing(kind, signedIn = data != null)))
                shown[id] = drawn
            }
            contents
        }
        contents.values.mapNotNull { it?.until }.minOrNull()?.let(::wakeAt)
    }

    private fun nothing(kind: WidgetKind, signedIn: Boolean) = when {
        signedIn -> Message("Nothing loaded yet", "Open the app while online.")
        kind == WidgetKind.Today -> Message("Sign in to see your day", "Your next class shows here.")
        kind == WidgetKind.Deadlines -> Message("Sign in to see your deadlines", "Coming assessments show here.")
        else -> Message("Sign in to see your inbox", "Reminders and changes show here.")
    }

    private fun placed(): Map<WidgetKind, IntArray> = WidgetKind.entries
        .associateWith { manager.getAppWidgetIds(ComponentName(context, it.receiver)) ?: IntArray(0) }
        .filterValues { it.isNotEmpty() }

    /** To the moment, so "On now" is true, but without waking the phone: if it sleeps, when it's next picked up. */
    private fun wakeAt(moment: LocalDateTime) {
        val intent = PendingIntent.getBroadcast(context, 0, Intent(context, TodayWidget::class.java).setAction(TICK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val millis = moment.toInstant(ZoneOffset.ofHoursMinutes(5, 30)).toEpochMilli()
        if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) alarms.setExact(AlarmManager.RTC, millis, intent) else alarms.set(AlarmManager.RTC, millis, intent)
    }

    /**
     * After news of a timetable change, for the widgets that show it. Within a minute and a half and
     * not at once: every phone gets the news together, and shouldn't ask the portal together.
     */
    fun refreshSoon() {
        if (refreshing != true) return
        jobs.schedule(
            JobInfo.Builder(RefreshJob.ID_SOON, ComponentName(context, RefreshJob::class.java))
                .setMinimumLatency(Random.nextLong(3_000, 90_000))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build(),
        )
    }

    private fun keepFresh(on: Boolean) {
        if (on == refreshing) return
        refreshing = on
        if (!on) return jobs.cancel(RefreshJob.ID)
        if (jobs.getPendingJob(RefreshJob.ID) != null) return
        jobs.schedule(
            JobInfo.Builder(RefreshJob.ID, ComponentName(context, RefreshJob::class.java))
                .setPeriodic(1.hours.inWholeMilliseconds)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true)
                .build(),
        )
    }

    companion object {
        const val TICK = "app.thedoctor.portal.TICK"

        /** In dp: each size the launcher says it may use, or before Android 12 the upright one. */
        fun sizesOf(options: Bundle): List<SizeF> {
            @Suppress("DEPRECATION")
            val given = if (Build.VERSION.SDK_INT >= 31) options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty() else emptyList()
            if (given.isNotEmpty()) return given.distinct()
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 320
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 180
            return listOf(SizeF(width.toFloat(), height.toFloat()))
        }
    }
}

/** Android's line to the widgets: it starts the app's process, if need be, for a moment. */
abstract class WidgetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val going = goAsync()
        (context.applicationContext as PortalApp).widgets.wake(again = intent.action != Widgets.TICK, done = going::finish)
    }
}

class TodayWidget : WidgetReceiver()

class DeadlinesWidget : WidgetReceiver()

class InboxWidget : WidgetReceiver()

class RefreshJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = (application as PortalApp).widgets.refreshInBackground { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return false // the next one is within the hour
    }

    companion object {
        const val ID = 1
        const val ID_SOON = 2
    }
}
