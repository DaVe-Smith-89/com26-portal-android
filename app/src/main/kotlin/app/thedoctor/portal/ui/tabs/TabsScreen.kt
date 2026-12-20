package app.thedoctor.portal.ui.tabs

import android.os.Looper
import android.os.MessageQueue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.thedoctor.portal.data.Push
import app.thedoctor.portal.data.UserData
import app.thedoctor.portal.model.ScheduleItem
import app.thedoctor.portal.ui.Initials
import app.thedoctor.portal.ui.theme.colors
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** How far a page slides while it fades in after a tap. */
private val Slide = 36.dp

/** The five tabs, side by side, under the floating bar. */
@Composable
fun TabsScreen(tabs: TabsState, schedule: ScheduleState, data: UserData, push: Push, onOpen: (ScheduleItem) -> Unit, onLink: (String) -> Unit, onAccount: () -> Unit) {
    val scope = rememberCoroutineScope()
    val lists = Tab.entries.map { rememberLazyListState() }
    val inbox by data.inbox.state.collectAsStateWithLifecycle()
    val surface = colors.surface

    // Builds the other pages one at a time while the phone is idle, so a first swipe has a finished
    // page to show.
    var built by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (built < Tab.entries.lastIndex) {
            awaitIdle()
            built++
        }
    }

    BackHandler(enabled = tabs.current != 0) { tabs.goTo(0) }

    val account = @Composable { AccountButton(data, onAccount) }
    Box(Modifier.fillMaxSize().background(surface)) {
        HorizontalPager(
            state = tabs.pager,
            beyondViewportPageCount = built,
            key = { Tab.entries[it] },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = tabs.aside * Slide.toPx() }
                // Fading to the background colour is drawing that colour on top: no extra buffer needed.
                .drawWithContent {
                    drawContent()
                    if (tabs.faded > 0f) drawRect(surface, alpha = tabs.faded.coerceIn(0f, 1f))
                },
        ) { index ->
            val list = lists[index]
            when (Tab.entries[index]) {
                Tab.Today -> TodayPage(data, push, list, onOpen, account)
                Tab.Schedule -> SchedulePage(data, schedule, list, onOpen, account)
                Tab.Labs -> LabsPage(data, list, onOpen, account)
                Tab.Assessments -> AssessmentsPage(data, list, onOpen, account)
                Tab.Inbox -> InboxPage(data, list, onLink, account)
            }
        }

        // Keeps the last row of a page from colliding with the bar.
        val under = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
        Spacer(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(under + 104.dp)
                .background(remember(surface) { Brush.verticalGradient(0f to surface.copy(alpha = 0f), 0.6f to surface.copy(alpha = 0.94f)) }),
        )
        FloatingBar(
            tabs,
            unread = inbox.value?.unread_count ?: 0,
            onAgain = { scope.launch { lists[tabs.current].animateScrollToItem(0) } },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = under),
        )
    }
}

@Composable
private fun AccountButton(data: UserData, onClick: () -> Unit) {
    val me by data.me.state.collectAsStateWithLifecycle()
    val name = me.value?.run { full_name.ifEmpty { username } }.orEmpty()
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "Your account and settings" },
        contentAlignment = Alignment.Center,
    ) { Initials(name, 36.dp) }
}

/** Waits until the main thread has nothing else to do. */
private suspend fun awaitIdle() = suspendCancellableCoroutine { waiting ->
    val handler = MessageQueue.IdleHandler {
        waiting.resume(Unit)
        false
    }
    val queue = Looper.myQueue()
    queue.addIdleHandler(handler)
    waiting.invokeOnCancellation { queue.removeIdleHandler(handler) }
}
