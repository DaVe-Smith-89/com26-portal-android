package app.thedoctor.portal

import android.app.Application
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.thedoctor.portal.data.Portal
import app.thedoctor.portal.data.Session
import app.thedoctor.portal.data.UserData
import app.thedoctor.portal.model.DaySerializer
import app.thedoctor.portal.push.Notices
import app.thedoctor.portal.ui.AccountPage
import app.thedoctor.portal.ui.EventPage
import app.thedoctor.portal.ui.KeepFresh
import app.thedoctor.portal.ui.LocalNow
import app.thedoctor.portal.ui.LocalOnline
import app.thedoctor.portal.ui.Page
import app.thedoctor.portal.ui.PageHost
import app.thedoctor.portal.ui.SignInPage
import app.thedoctor.portal.ui.rememberNow
import app.thedoctor.portal.ui.rememberPages
import app.thedoctor.portal.ui.rememberWebOpener
import app.thedoctor.portal.ui.tabs.Tab
import app.thedoctor.portal.ui.tabs.TabsScreen
import app.thedoctor.portal.ui.tabs.rememberScheduleState
import app.thedoctor.portal.ui.tabs.rememberTabsState
import app.thedoctor.portal.ui.theme.PortalTheme
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.ui.theme.isDark
import app.thedoctor.portal.widget.Widgets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull

class PortalApp : Application() {
    lateinit var portal: Portal
        private set
    lateinit var widgets: Widgets
        private set

    lateinit var notices: Notices
        private set

    override fun onCreate() {
        super.onCreate()
        portal = Portal(this)
        widgets = Widgets(this, portal).apply { follow() }
        notices = Notices(this, portal).apply { follow() }
    }
}

class MainActivity : ComponentActivity() {
    /** Where a tap on a widget or notification wants to go, until the app has gone there. */
    private val goal = MutableStateFlow<Goal?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val portal = (application as PortalApp).portal
        // Not when the same activity comes back, or is opened again from the recent apps.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) goal.value = Goal.of(intent.dataString)
        val widgets = (application as PortalApp).widgets
        setContent { App(portal, widgets, goal, onDark = ::styleBars) }
        keepLaunchScreenUntil { portal.session.value != Session.Starting }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Goal.of(intent.dataString)?.let { goal.value = it }
    }

    /** Dark icons on a light page and the other way round, also when the app's own setting differs from the phone's. */
    private fun styleBars(dark: Boolean, background: Int) {
        val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
        enableEdgeToEdge(style, style)
        window.setBackgroundDrawable(background.toDrawable())
    }

    /** No flash of an empty page between the launch screen and the first real one. */
    private fun keepLaunchScreenUntil(ready: () -> Boolean) {
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (ready()) content.viewTreeObserver.removeOnPreDrawListener(this)
                return ready()
            }
        })
        if (Build.VERSION.SDK_INT >= 31) {
            splashScreen.setOnExitAnimationListener { screen ->
                screen.animate().alpha(0f).setDuration(160).withEndAction(screen::remove)
            }
        }
    }
}

@Composable
private fun App(portal: Portal, widgets: Widgets, goal: MutableStateFlow<Goal?>, onDark: (Boolean, Int) -> Unit) {
    val look by portal.look.collectAsStateWithLifecycle()
    val session by portal.session.collectAsStateWithLifecycle()
    val online by portal.online.collectAsStateWithLifecycle()
    val dark = look.isDark()
    PortalTheme(look, dark) {
        val background = colors.surface.toArgb()
        LaunchedEffect(dark, background) { onDark(dark, background) }
        CompositionLocalProvider(LocalNow provides rememberNow(), LocalOnline provides online) {
            Surface(color = colors.surface) {
                Crossfade(session, animationSpec = tween(220), label = "session") {
                    when (it) {
                        Session.Starting -> Box(Modifier.fillMaxSize().background(colors.surface))
                        Session.SignedOut -> SignInPage(portal)
                        is Session.SignedIn -> Home(portal, widgets, it.data, goal)
                    }
                }
            }
        }
    }
}

/** The app for someone who is signed in: the tabs, and the pages that open over them. */
@Composable
private fun Home(portal: Portal, widgets: Widgets, data: UserData, goal: MutableStateFlow<Goal?>) {
    val scope = rememberCoroutineScope()
    val pages = rememberPages()
    val tabs = rememberTabsState()
    val schedule = rememberScheduleState()
    val openWeb by rememberUpdatedState(rememberWebOpener())
    val organization by data.organization.state.collectAsStateWithLifecycle()

    KeepFresh(data.everything, portal.online)
    LaunchedEffect(organization.value?.accent) { organization.value?.let { portal.setAccent(it.accent) } }

    /** Follows a link from a notice: to the app's own page if it has one, else to the website. */
    fun follow(link: String) {
        if (link.isEmpty()) return
        val path = link.substringBefore('?').trimEnd('/').ifEmpty { "/" }
        val tab = Tab.entries.find { it.path == path } ?: return if (link.startsWith("/")) openWeb(link) else Unit
        if (tab == Tab.Schedule) Regex("[?&]date=(\\d{4}-\\d{2}-\\d{2})").find(link)?.let { DaySerializer.parse(it.groupValues[1]) }?.let(schedule::choose)
        tabs.goTo(tab.ordinal)
    }

    /** Goes where a tap on a widget or notification pointed. The phone's copy is read first, as the app may have only just started. */
    suspend fun go(to: Goal) {
        when (to) {
            is Goal.Page -> {
                pages.closeAll(scope)
                follow(to.path)
            }
            is Goal.Event -> {
                for (source in listOf(data.today, data.nearWeeks, data.assessments)) source.open()
                pages.open(Page.Event(to.id))
            }
            is Goal.Note -> {
                data.inbox.open()
                fun find() = data.inbox.state.value.value?.results?.find { it.id == to.id }
                val note = find() ?: data.inbox.refresh(force = true).let { find() }
                if (note?.unread == true) data.markRead(note.id)
                pages.closeAll(scope)
                follow(note?.url.orEmpty().ifEmpty { Tab.Inbox.path })
            }
        }
    }
    LaunchedEffect(goal) {
        goal.filterNotNull().collect {
            goal.value = null
            go(it)
        }
    }

    PageHost(
        pages,
        under = { TabsScreen(tabs, schedule, data, portal.push, onOpen = { pages.open(Page.Event(it.id)) }, onLink = ::follow, onAccount = { pages.open(Page.Account) }) },
    ) { page, close ->
        when (page) {
            is Page.Event -> EventPage(page.id, data, close)
            Page.Account -> AccountPage(portal, widgets, data, close)
        }
    }
}
