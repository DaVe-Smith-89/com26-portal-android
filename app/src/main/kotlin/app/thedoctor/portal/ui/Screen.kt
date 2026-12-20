package app.thedoctor.portal.ui

import android.content.Intent
import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.thedoctor.portal.BuildConfig
import app.thedoctor.portal.data.Source
import app.thedoctor.portal.model.colomboNow
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.ui.theme.type
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/** Room the floating navigation bar takes at the bottom of the tabs. */
val BarSpace = 110.dp

/** Text and rows stay this close to the screen's edge, and no wider than is comfortable on a tablet. */
private val Margin = 14.dp
private val MaxWidth = 640.dp

/** The time in Colombo. Read `.value` only where it's shown: it changes every minute. */
val LocalNow = staticCompositionLocalOf<State<LocalDateTime>> { error("no clock") }

/** Whether the phone has a network. */
val LocalOnline = compositionLocalOf { true }

/**
 * A scrolling page with pull to refresh, running edge to edge under the phone's bars.
 * `bottom` is the room left at the end for whatever floats over the page.
 */
@Composable
fun Screen(
    onRefresh: (suspend () -> Unit)?,
    modifier: Modifier = Modifier,
    list: LazyListState = rememberLazyListState(),
    bottom: Dp = BarSpace,
    content: LazyListScope.() -> Unit,
) {
    val bars = WindowInsets.systemBars.asPaddingValues()
    val side = with(LocalDensity.current) { maxOf(Margin, (LocalWindowInfo.current.containerSize.width.toDp() - MaxWidth) / 2) }
    val padding = PaddingValues(start = side, end = side, top = bars.calculateTopPadding(), bottom = bars.calculateBottomPadding() + bottom)
    val page = @Composable { LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = padding, content = content) }
    Box(modifier.fillMaxSize().background(colors.surface)) {
        if (onRefresh == null) {
            page()
        } else {
            val scope = rememberCoroutineScope()
            val pull = rememberPullToRefreshState()
            var refreshing by remember { mutableStateOf(false) }
            PullToRefreshBox(
                isRefreshing = refreshing,
                state = pull,
                onRefresh = {
                    scope.launch {
                        refreshing = true
                        val atLeast = async { delay(500) } // a flash of the indicator looks like a glitch
                        try {
                            onRefresh()
                            atLeast.await()
                        } finally {
                            refreshing = false
                        }
                    }
                },
                indicator = {
                    PullToRefreshDefaults.LoadingIndicator(
                        state = pull,
                        isRefreshing = refreshing,
                        containerColor = colors.primaryContainer,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = bars.calculateTopPadding()),
                    )
                },
            ) { page() }
        }
        // Keeps the clock and icons readable while the page scrolls under them.
        Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(colors.surface.copy(alpha = 0.94f)))
    }
}

/** The top of a page: its title, any buttons, and the account button on the tabs. */
@Composable
fun TopLine(title: String, modifier: Modifier = Modifier, start: @Composable () -> Unit = {}, end: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        start()
        Text(title, style = type.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() })
        end()
    }
}

@Composable
fun IconAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick, modifier) { Icon(icon, label, Modifier.size(22.dp), tint = colors.onSurfaceVariant) }
}

/** The user's initials on a brand-coloured disc. */
@Composable
fun Initials(name: String, size: Dp, modifier: Modifier = Modifier) {
    val letters = remember(name) { name.split(' ').filter(String::isNotEmpty).take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" } }
    Box(modifier.size(size).background(colors.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Text(letters, style = if (size > 48.dp) type.headline else type.labelMedium, color = colors.onPrimaryContainer)
    }
}

/** One of several things to pick from, for TalkBack as well. */
fun Modifier.choice(on: Boolean, onClick: () -> Unit) = selectable(on, role = Role.RadioButton, onClick = onClick)

/** The clock for [LocalNow]: ticks on the minute, and only while the app is on screen. */
@Composable
fun rememberNow(): State<LocalDateTime> {
    val owner = LocalLifecycleOwner.current
    return produceState(remember { colomboNow() }, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = colomboNow()
                delay(60_000 - System.currentTimeMillis() % 60_000)
            }
        }
    }
}

/**
 * Keeps data up to date while the app is on screen: when it opens or comes back, when the network
 * returns, and every minute for whatever has become too old. Each source knows its own limit.
 */
@Composable
fun KeepFresh(sources: List<Source<*>>, online: StateFlow<Boolean>) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(sources, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            online.collectLatest { connected ->
                while (true) {
                    // Offline, a source that has never loaded still tries once, to say so on its page.
                    for (source in sources) if (connected || !source.state.value.settled) launch { source.refresh() }
                    delay(60_000)
                }
            }
        }
    }
}

/** Opens a page of the website, or a full https:// address, over the app, in the browser's lightweight tab. */
@Composable
fun rememberWebOpener(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { path ->
            val extras = Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) } // asks for a custom tab
            val intent = Intent(Intent.ACTION_VIEW, (if (path.startsWith("https://")) path else BuildConfig.API_URL.trimEnd('/') + path).toUri()).putExtras(extras)
            runCatching { context.startActivity(intent) } // no browser on the phone: nothing to open it with
        }
    }
}
