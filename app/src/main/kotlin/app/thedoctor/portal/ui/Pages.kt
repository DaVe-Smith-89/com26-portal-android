package app.thedoctor.portal.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A page on top of the tabs. It comes in from one side and is swiped, or taken back, off the same way. */
sealed interface Page {
    val from: Side

    /** One item of the timetable, by id ("lab:5"). */
    data class Event(val id: String) : Page {
        override val from get() = Side.Bottom
    }

    data object Account : Page {
        override val from get() = Side.Right
    }
}

enum class Side { Right, Bottom }

/** The pages open on top of the tabs, the last one in front. */
@Stable
class Pages(initial: List<Page> = emptyList()) {
    internal val open = mutableStateListOf<OpenPage>().apply { initial.forEach { add(OpenPage(it, shown = 1f)) } }
    internal val front: OpenPage? get() = open.lastOrNull { !it.leaving }
    val isEmpty: Boolean get() = front == null

    fun open(page: Page) {
        if (front?.page != page) open += OpenPage(page, shown = 0f)
    }

    /** Back to the tabs, for a link that leads to one of them. */
    fun closeAll(scope: CoroutineScope) {
        open.filter { !it.leaving }.forEach { it.settle(scope, stay = false) }
    }

    internal companion object {
        val Saver = listSaver<Pages, String>(
            save = { pages -> pages.open.filter { !it.leaving }.map { (it.page as? Page.Event)?.id ?: "" } },
            restore = { saved -> Pages(saved.map { if (it.isEmpty()) Page.Account else Page.Event(it) }) },
        )
    }
}

/** A page on its way in, in place, under a finger or on its way out. */
@Stable
internal class OpenPage(val page: Page, shown: Float) {
    val key = nextKey++

    /** 0 = out of sight, 1 = in place. Read it while drawing only, so moving a page costs next to nothing. */
    var shown by mutableFloatStateOf(shown)
        private set
    var leaving by mutableStateOf(false)
        private set
    private var moving: Job? = null

    /** A finger takes over from an animation. */
    fun grab() {
        moving?.cancel()
    }

    fun move(to: Float) {
        shown = to.coerceIn(0f, 1f)
    }

    /** Springs into place or out of sight, starting at the finger's speed (in pages per second, + is into place). */
    fun settle(scope: CoroutineScope, stay: Boolean, speed: Float = 0f) {
        leaving = !stay
        moving?.cancel()
        moving = scope.launch {
            animate(shown, if (stay) 1f else 0f, speed, spring(Spring.DampingRatioNoBouncy, 420f, 0.0005f)) { value, _ -> move(value) }
        }
    }

    /** Lets go of a page that was being swiped: away with a flick, or once it's been moved far enough; else back. */
    fun release(scope: CoroutineScope, speed: Float) {
        val enough = if (page.from == Side.Right) 0.33f else 0.17f // the same distance for a finger, as screens are taller than wide
        settle(scope, stay = speed > -FLICK && (1f - shown < enough || speed > FLICK), speed)
    }

    private companion object {
        /** In pages per second. */
        const val FLICK = 1.2f
        var nextKey = 0
    }
}

@Composable
fun rememberPages(): Pages = rememberSaveable(saver = Pages.Saver) { Pages() }

/**
 * The tabs with the open pages over them. The tabs stay as they are underneath, so closing a page
 * has nothing to build, and while a page covers them they aren't drawn at all. Pages follow the
 * finger and Android's back gesture.
 */
@Composable
fun PageHost(pages: Pages, under: @Composable () -> Unit, content: @Composable (Page, close: () -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    val saved = rememberSaveableStateHolder()
    val front = pages.front

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { makeRoom(pages.open) }.then(if (front != null) Hidden else Modifier)) { under() }
        pages.open.forEachIndexed { index, open ->
            key(open.key) {
                saved.SaveableStateProvider(open.key) {
                    LaunchedEffect(open) {
                        if (open.shown == 1f) return@LaunchedEffect
                        // The first frame builds the page out of sight; only then does it start moving.
                        withFrameNanos { }
                        open.settle(scope, stay = true)
                    }
                    if (open.leaving) {
                        LaunchedEffect(open) {
                            snapshotFlow { open.shown }.first { it == 0f }
                            saved.removeState(open.key)
                            pages.open.remove(open)
                        }
                    }
                    val above = pages.open.drop(index + 1)
                    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = 0.5f * open.shown) }.graphicsLayer { makeRoom(above) }.then(if (open == front) Modifier else Hidden)) {
                        Swipeable(open, scope) { content(open.page) { open.settle(scope, stay = false) } }
                    }
                }
            }
        }
        // After the tabs, so it's asked before their own back handling.
        PredictiveBackHandler(enabled = front != null) { progress ->
            val open = front ?: return@PredictiveBackHandler
            try {
                open.grab()
                progress.collect { open.move(1f - it.progress * 0.22f) }
                open.settle(scope, stay = false)
            } catch (e: CancellationException) {
                open.settle(scope, stay = true)
                throw e
            }
        }
    }
}

private val Hidden = Modifier.semantics { hideFromAccessibility() }

/** Slides a little aside for the page coming over it, and stops being drawn once that page covers it. */
private fun GraphicsLayerScope.makeRoom(above: List<OpenPage>) {
    val over = above.maxByOrNull { it.shown } ?: return
    alpha = if (over.shown == 1f) 0f else 1f
    if (over.page.from == Side.Right) translationX = -0.18f * size.width * over.shown
}

/** The page itself, following the finger with its corners rounded, as a card being moved. */
@Composable
private fun Swipeable(open: OpenPage, scope: CoroutineScope, content: @Composable () -> Unit) {
    val window = LocalWindowInfo.current.containerSize
    val sideways = open.page.from == Side.Right
    val length = (if (sideways) window.width else window.height).coerceAtLeast(1).toFloat()
    val swipe = if (sideways) {
        Modifier.draggable(
            rememberDraggableState { open.move(open.shown - it / length) },
            Orientation.Horizontal,
            onDragStarted = { open.grab() },
            onDragStopped = { open.release(scope, -it / length) },
        )
    } else {
        Modifier.nestedScroll(remember(open, length) { PullDown(open, scope, length) })
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val away = 1f - open.shown
                if (sideways) translationX = away * length else translationY = away * length
                if (away > 0f) {
                    clip = true
                    shape = RoundedCornerShape(28.dp * (away * 12f).coerceAtMost(1f))
                }
            }
            .then(swipe),
    ) { content() }
}

/** Moves a page down when its content is at the top and the finger keeps pulling, like a bottom sheet. */
private class PullDown(private val open: OpenPage, private val scope: CoroutineScope, private val length: Float) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        // Pushed back up while it's partly down: the page goes first, then its content scrolls.
        if (source != NestedScrollSource.UserInput || available.y >= 0 || open.shown == 1f || open.leaving) return Offset.Zero
        val room = (1f - open.shown) * length
        val taken = maxOf(available.y, -room)
        open.grab()
        open.move(open.shown - taken / length)
        return Offset(0f, taken)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0 || open.leaving) return Offset.Zero
        open.grab()
        open.move(open.shown - available.y / length)
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (open.shown == 1f || open.leaving) return Velocity.Zero
        open.release(scope, -available.y / length)
        return available
    }
}
