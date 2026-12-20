package app.thedoctor.portal.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.thedoctor.portal.data.ApiError
import app.thedoctor.portal.data.Push
import app.thedoctor.portal.data.PushState
import app.thedoctor.portal.data.UserData
import app.thedoctor.portal.model.Me
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.ui.theme.type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Turning notifications on or off from a page: Android's question first, if it has to be asked. */
@Stable
class PushSwitch internal constructor(private val push: Push, private val scope: CoroutineScope, private val activity: Activity?) {
    internal var ask: () -> Unit = {}

    /** On the way: the switch already shows where it's going. */
    var going by mutableStateOf<Boolean?>(null)
        private set
    var problem by mutableStateOf<String?>(null)

    fun flip() {
        when (push.state.value) {
            PushState.On -> go(false) { push.turnOff() }
            PushState.Off -> if (push.needsPermission) ask() else turnOn()
            PushState.Blocked -> activity?.openNotificationSettings()
            PushState.Unavailable -> Unit
        }
    }

    internal fun answered(yes: Boolean) {
        if (yes) return turnOn()
        // Android explains itself once more after a first no; after that it doesn't ask again.
        val final = Build.VERSION.SDK_INT >= 33 && activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == false
        scope.launch { push.refused(final) }
    }

    private fun turnOn() = go(true) { push.turnOn() }

    fun go(to: Boolean?, work: suspend () -> Unit) {
        if (going != null) return
        going = to
        problem = null
        scope.launch {
            try {
                work()
            } catch (e: ApiError) {
                problem = e.message
            } finally {
                going = null
            }
        }
    }
}

@Composable
fun rememberPushSwitch(push: Push): PushSwitch {
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    val switch = remember(push) { PushSwitch(push, scope, activity) }
    val asking = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), switch::answered)
    switch.ask = { if (Build.VERSION.SDK_INT >= 33) asking.launch(Manifest.permission.POST_NOTIFICATIONS) }
    // Back from Android's settings, where they may have been blocked or allowed.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(push, owner) { owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { push.look() } }
    return switch
}

private fun Context.openNotificationSettings() {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    runCatching { startActivity(intent) }.onFailure {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    }
}

private class Choice(val title: String, val line: String, val field: String, val read: (Me) -> Boolean, val write: (Me, Boolean) -> Me)

/** The account's choices, the same as on the website. They decide what is pushed; the inbox gets everything. */
private val Choices = listOf(
    Choice("Reminders", "30 minutes before lectures, labs and exams.", "notify_reminders", Me::notify_reminders) { me, on -> me.copy(notify_reminders = on) },
    Choice("Morning digest", "At 06:30, what’s on your timetable today.", "notify_digest", Me::notify_digest) { me, on -> me.copy(notify_digest = on) },
    Choice("Timetable changes", "When something is moved, cancelled or changes room.", "notify_changes", Me::notify_changes) { me, on -> me.copy(notify_changes = on) },
)

@Composable
fun PushChoices(push: Push, data: UserData, me: Me) {
    val switch = rememberPushSwitch(push)
    val state by push.state.collectAsStateWithLifecycle()
    var tested by remember { mutableStateOf(false) }
    val rows = 1 + Choices.size + if (state == PushState.On) 1 else 0
    Column {
        val available = state != PushState.Unavailable
        val on = switch.going ?: (state == PushState.On)
        GroupRow(0, rows, onClick = if (available) switch::flip else null, checked = on.takeIf { available }) {
            TitleAndLine(
                "On this phone",
                when (state) {
                    PushState.On -> "Notices show on your phone."
                    PushState.Off -> "Notices only show in your inbox."
                    PushState.Blocked -> "Blocked in Android’s settings. Tap to open them."
                    PushState.Unavailable -> "Not possible with this version of the app."
                },
                wrap = true,
            )
            if (available) Switch(on, null)
        }
        Choices.forEachIndexed { index, choice ->
            val chosen = choice.read(me)
            GroupRow(1 + index, rows, onClick = { data.prefer(choice.field, !chosen) { choice.write(it, !chosen) } }, checked = chosen) {
                TitleAndLine(choice.title, choice.line, wrap = true)
                Switch(chosen, null)
            }
        }
        if (state == PushState.On) {
            GroupRow(rows - 1, rows, onClick = { switch.go(null) { data.sendTest(); tested = true } }) {
                TitleAndLine("Send a test", if (tested) "Sent. It should show in a moment." else "See what a notice looks like.", wrap = true)
            }
        }
        switch.problem?.let {
            Text(it, style = type.body, color = colors.error, modifier = Modifier.padding(start = 4.dp, top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

/** Suggested once on Today; Settings has the switch for later. */
@Composable
fun PushOffer(push: Push, modifier: Modifier = Modifier) {
    val switch = rememberPushSwitch(push)
    Notice(
        "Know before class",
        switch.problem ?: "Get a notice on this phone 30 minutes before each class, and when something is moved or cancelled.",
        modifier,
        Icons.Bell,
        action = if (switch.going != null) "Turning on…" else "Turn on",
        onAction = switch::flip,
        other = "Not now",
        onOther = push::dismissOffer,
    )
}
