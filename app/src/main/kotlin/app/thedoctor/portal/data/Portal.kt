package app.thedoctor.portal.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import app.thedoctor.portal.BuildConfig
import app.thedoctor.portal.model.Assessment
import app.thedoctor.portal.model.AuthConfig
import app.thedoctor.portal.model.Day
import app.thedoctor.portal.model.Inbox
import app.thedoctor.portal.model.InboxItem
import app.thedoctor.portal.model.LabSession
import app.thedoctor.portal.model.Me
import app.thedoctor.portal.model.NoteKind
import app.thedoctor.portal.model.Organization
import app.thedoctor.portal.model.ScheduleItem
import app.thedoctor.portal.model.Today
import app.thedoctor.portal.model.colomboNow
import app.thedoctor.portal.model.toItem
import app.thedoctor.portal.model.todayFrom
import app.thedoctor.portal.model.weekStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

enum class ThemeChoice { Phone, Light, Dark }

/** How the app looks: the user's light or dark choice, and the organisation's colour from last time. */
@Immutable
data class Look(val theme: ThemeChoice = ThemeChoice.Phone, val accent: String = BuildConfig.ACCENT)

sealed interface Session {
    /** Still finding out, for a moment at launch. */
    data object Starting : Session
    data object SignedOut : Session
    class SignedIn(val data: UserData) : Session
}

/** The app's one link to the portal: who is signed in, their data, and how the app looks. */
class Portal(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("portal", Context.MODE_PRIVATE)
    private val tokens = PhoneTokens(prefs)
    private val api = Api(BuildConfig.API_URL, tokens)
    val push = Push(context, prefs, api)
    private val savedDir = File(context.filesDir, "saved-1") // a new number drops copies in an old shape

    private val _look = MutableStateFlow(Look())
    val look: StateFlow<Look> = _look.asStateFlow()

    private val _session = MutableStateFlow<Session>(Session.Starting)
    val session: StateFlow<Session> = _session.asStateFlow()

    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    init {
        api.onSessionEnded = { scope.launch { forget() } }
        scope.launch {
            // Off the main thread, so the first frame doesn't wait for the disk.
            val signedIn = withContext(Dispatchers.IO) {
                _look.value = Look(
                    theme = ThemeChoice.entries.find { it.name == prefs.getString("theme", null) } ?: ThemeChoice.Phone,
                    accent = prefs.getString("accent", null) ?: BuildConfig.ACCENT,
                )
                tokens.exist()
            }
            if (signedIn) {
                // Today is the first thing on screen: have the phone's copy ready, or the weeks it can
                // be worked out from.
                val data = UserData(api, savedDir, scope)
                data.today.open()
                if (data.today.state.value.value?.date != colomboNow().toLocalDate()) data.nearWeeks.open()
                _session.value = Session.SignedIn(data)
            } else {
                _session.value = Session.SignedOut
            }
            watchNetwork()
            push.look()
            if (signedIn) push.keepRegistered()
        }
    }

    suspend fun authConfig(): AuthConfig = api.authConfig()

    /** Throws [ApiError] when the portal says no or can't be reached. */
    suspend fun signIn(username: String, password: String) {
        val pair = api.signIn(username.trim(), password)
        withContext(Dispatchers.IO) { savedDir.deleteRecursively() }
        _session.value = Session.SignedIn(UserData(api, savedDir, scope).apply { me.keep(pair.user) })
    }

    /** At once on this phone; the portal is told in the background. */
    fun signOut() {
        val pushToken = push.forget()
        scope.launch { api.signOut(pushToken) }
        scope.launch { forget() }
    }

    /** A notice that was pushed to this phone: kept with the rest, and what it's about is asked for again. */
    suspend fun arrived(note: InboxItem) = withContext(Dispatchers.Main) {
        val data = (session.first { it != Session.Starting } as? Session.SignedIn)?.data ?: return@withContext
        data.inbox.open()
        data.inbox.change { it.with(note) }
        if (note.kind == NoteKind.Change) for (source in listOf(data.today, data.nearWeeks, data.labs, data.assessments)) source.expire()
    }

    /** Removes everything of the user's from this phone. */
    private suspend fun forget() {
        val before = _session.value
        _session.value = Session.SignedOut
        // Also when the portal ended the session: the phone stops receiving, whoever signs in next.
        val pushed = push.forget() != null || push.state.value == PushState.On
        push.look()
        if (pushed) scope.launch { push.dropToken() }
        if (before is Session.SignedIn) before.data.close()
        withContext(Dispatchers.IO) { savedDir.deleteRecursively() }
    }

    fun setTheme(theme: ThemeChoice) {
        _look.value = _look.value.copy(theme = theme)
        prefs.edit { putString("theme", theme.name) }
    }

    /** The organisation's colour can change in Admin; remembering it lets the next launch start right. */
    fun setAccent(accent: String) {
        if (accent.isEmpty() || accent == _look.value.accent) return
        _look.value = _look.value.copy(accent = accent)
        prefs.edit { putString("accent", accent) }
    }

    private fun watchNetwork() {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        _online.value = connectivity.activeNetwork != null
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                _online.value = true
            }

            override fun onLost(network: Network) {
                _online.value = false
            }
        })
    }
}

/** The weeks around today, in one piece: swiping between them needs no network. */
@Serializable
data class NearWeeks(val from: Day, val to: Day, val items: List<ScheduleItem>) {
    operator fun contains(weekStart: LocalDate): Boolean = weekStart >= from && weekStart.plusDays(6) <= to
}

/** The day as the portal last gave it, or worked out from the saved weeks when that answer was about another day. */
fun dayFrom(answer: Today?, weeks: NearWeeks?, date: LocalDate): Today? =
    answer?.takeIf { it.date == date } ?: weeks?.let { todayFrom(it.items, date, answer?.term) }

/** Everything of the signed-in user's that the app shows. Closed, and removed from the phone, at sign-out. */
class UserData(private val api: Api, private val savedDir: File, parent: CoroutineScope) {
    private val scope = parent + SupervisorJob(parent.coroutineContext.job)

    val me = source("me", Me.serializer(), 5.minutes) { api.get("/auth/me/", Me.serializer()) }
    val organization = source("organization", Organization.serializer(), 1.hours) { api.get("/organization/", Organization.serializer()) }
    val today = source("today", Today.serializer(), 5.minutes, { it.date == colomboNow().toLocalDate() }) {
        api.get("/schedule/today/", Today.serializer())
    }
    val inbox = source("inbox", Inbox.serializer(), 1.minutes) { api.get("/notifications/", Inbox.serializer()) }
    val labs = source("labs", ListSerializer(LabSession.serializer()), 5.minutes) {
        api.get("/labs/?ordering=date,start_time", ListSerializer(LabSession.serializer()))
    }
    val assessments = source("assessments", ListSerializer(Assessment.serializer()), 5.minutes) {
        api.get("/assessments/?ordering=date,start_time", ListSerializer(Assessment.serializer()))
    }

    /** Two weeks back to ten weeks ahead; the server allows 93 days at a time. */
    val nearWeeks = source("weeks", NearWeeks.serializer(), 5.minutes, { it.from == nearFrom() }) {
        val from = nearFrom()
        val to = from.plusWeeks(13).minusDays(1)
        NearWeeks(from, to, schedule(from, to))
    }

    private fun nearFrom() = colomboNow().toLocalDate().weekStart().minusWeeks(2)

    private val farWeeks = mutableMapOf<LocalDate, Source<List<ScheduleItem>>>()

    /** What a launch or a return to the app brings up to date, in this order. */
    val everything: List<Source<*>> = listOf(today, inbox, nearWeeks, labs, assessments, me, organization)

    /** A week outside [nearWeeks], fetched when it's visited and not saved. */
    fun farWeek(start: LocalDate): Source<List<ScheduleItem>> = farWeeks.getOrPut(start) {
        Source(scope, null, 5.minutes) { schedule(start, start.plusDays(6)) }
    }

    private suspend fun schedule(from: LocalDate, to: LocalDate) = api.get("/schedule/?from=$from&to=$to", ListSerializer(ScheduleItem.serializer()))

    /** Marks one notice read, or all of them, at once on screen; put back if the portal can't be told. */
    fun markRead(id: Int? = null) {
        val before = inbox.state.value
        inbox.change { it.read(id, Instant.now()) }
        scope.launch {
            try {
                api.post(if (id == null) "/notifications/read-all/" else "/notifications/$id/read/")
                inbox.refresh(force = true)
            } catch (_: ApiError) {
                before.value?.let { inbox.keep(it, before.at) }
            }
        }
    }

    /** A choice about notifications, at once on screen; put back if the portal can't be told. */
    fun prefer(field: String, on: Boolean, edit: (Me) -> Me) {
        val before = me.state.value
        me.change(edit)
        scope.launch {
            try {
                api.patch("/auth/me/", buildJsonObject { put(field, on) })
                me.refresh(force = true)
            } catch (_: ApiError) {
                before.value?.let { me.keep(it, before.at) }
            }
        }
    }

    /** Throws [ApiError] when it can't be asked for. */
    suspend fun sendTest() {
        api.post("/notifications/test/")
    }

    /** A timetable item by id ("lab:5"), from whatever is already on the phone. */
    fun find(id: String): ScheduleItem? {
        val day = today.state.value.value
        return sequence {
            day?.let { yieldAll(it.items + it.upcoming_assessments + listOfNotNull(it.next_up)) }
            nearWeeks.state.value.value?.let { yieldAll(it.items) }
            farWeeks.values.forEach { week -> week.state.value.value?.let { yieldAll(it) } }
            labs.state.value.value?.let { labs -> yieldAll(labs.asSequence().map { it.toItem() }) }
            assessments.state.value.value?.let { list -> yieldAll(list.asSequence().map { it.toItem() }) }
        }.firstOrNull { it.id == id }
    }

    /** Stops all work for this user, so nothing is written after their files are removed. */
    suspend fun close() = scope.coroutineContext[Job]!!.cancelAndJoin()

    private fun <T : Any> source(name: String, serializer: KSerializer<T>, maxAge: Duration, current: (T) -> Boolean = { true }, fetch: suspend () -> T) =
        Source(scope, SavedFile(File(savedDir, "$name.json"), serializer), maxAge, current = current, fetch = fetch)
}
