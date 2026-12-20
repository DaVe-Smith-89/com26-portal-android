package app.thedoctor.portal.ui.tabs

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.DragScope
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import app.thedoctor.portal.ui.Icons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The five daily destinations. Paths match the website's, so links in notifications work in both. */
enum class Tab(val title: String, val path: String, val icon: ImageVector) {
    Today("Today", "/", Icons.House),
    Schedule("Schedule", "/schedule", Icons.CalendarDays),
    Labs("Labs", "/labs", Icons.FlaskConical),
    Assessments("Assessments", "/assessments", Icons.ClipboardCheck),
    Inbox("Inbox", "/inbox", Icons.Bell),
}

/**
 * Which tab is on show, and the movement between them. A swipe, or dragging the bar's pill, moves
 * the pages themselves. A tap, which may go several tabs away, fades through to the new page while
 * the pill glides straight there. What moves is read while drawing only, so no page is composed or
 * measured again on the way: that is what keeps it smooth.
 */
@Stable
class TabsState(val pager: PagerState, private val scope: CoroutineScope) {
    private class Glide(val from: FloatArray, val to: Int)

    /** A tap on its way. */
    private var glide by mutableStateOf<Glide?>(null)
    private var glided by mutableFloatStateOf(1f)
    private var moving: Job? = null

    /** 0 = the page shows, 1 = it has faded into the background. */
    var faded by mutableFloatStateOf(0f)
        private set

    /** How far a page still has to slide into place after a tap: 1 from the right, -1 from the left. */
    var aside by mutableFloatStateOf(0f)
        private set

    /** The tab on show, or the one a tap is taking us to. Stays put during a swipe. */
    val current: Int by derivedStateOf { glide?.to ?: pager.settledPage }

    private val position: Float get() = pager.currentPage + pager.currentPageOffsetFraction

    /** How current each tab is right now, from 0 to 1. */
    fun weights(into: FloatArray) {
        val glide = glide ?: return weightsAt(position, into)
        for (i in into.indices) into[i] = glide.from[i] + ((if (i == glide.to) 1f else 0f) - glide.from[i]) * glided
    }

    fun goTo(tab: Int) {
        if (tab == current) return
        val side = if (tab > current) 1f else -1f
        val next = Glide(FloatArray(pager.pageCount).also(::weights), tab)
        moving?.cancel()
        glide = next
        glided = 0f
        moving = scope.launch {
            try {
                coroutineScope {
                    launch { animate(0f, 1f, animationSpec = spring(0.85f, 420f, 0.001f)) { value, _ -> glided = value } }
                    animate(faded, 1f, animationSpec = tween(70, easing = FastOutLinearInEasing)) { value, _ -> faded = value }
                    pager.scrollToPage(tab)
                    launch { animate(side, 0f, animationSpec = spring(Spring.DampingRatioNoBouncy, 420f, 0.005f)) { value, _ -> aside = value } }
                    animate(1f, 0f, animationSpec = tween(170, easing = LinearOutSlowInEasing)) { value, _ -> faded = value }
                }
            } finally {
                if (glide === next) stopGlide()
            }
        }
    }

    /** A finger takes over from a tap's animation. */
    internal fun stopGlide() {
        moving?.cancel()
        glide = null
        faded = 0f
        aside = 0f
    }

    /**
     * Dragging the pill. It holds the pages' own scrolling for as long as the finger is down, so the
     * pages run along under it and nothing else can move them. `onPass` is called at each tab on the way.
     */
    internal inner class PillDrag(private val bar: BarLayout, private val onPass: () -> Unit) : DraggableState {
        /** Where the finger has taken the middle of the pill; it may go past the last tab and back. */
        private var finger = 0f
        private var nearest = 0

        fun grab() {
            stopGlide()
            finger = bar.pointAt(position)
            nearest = position.roundToInt()
        }

        override suspend fun drag(dragPriority: MutatePriority, block: suspend DragScope.() -> Unit) = pager.scroll(dragPriority) {
            val pages = this
            block(object : DragScope {
                override fun dragBy(pixels: Float) {
                    finger += pixels
                    pages.scrollBy((bar.positionAt(finger) - position) * pageWidth)
                    pass(position.roundToInt())
                }
            })
        }

        override fun dispatchRawDelta(delta: Float) {
            pager.dispatchRawDelta(delta)
        }

        /** Lets go: on to the nearest tab, or the next one after a flick. `velocity` is in pixels per second. */
        fun release(velocity: Float) {
            val speed = velocity / bar.stepAt(position)
            val tab = settleNear(bar.count, position, speed)
            pass(tab)
            moving = scope.launch {
                pager.scroll {
                    animate(position, tab.toFloat(), speed, spring(Spring.DampingRatioNoBouncy, 420f, 0.0005f)) { value, _ ->
                        scrollBy((value - position) * pageWidth)
                    }
                }
            }
        }

        private fun pass(tab: Int) {
            if (tab == nearest) return
            nearest = tab
            onPass()
        }
    }

    private val pageWidth: Int get() = pager.layoutInfo.run { pageSize + pageSpacing }
}

@Composable
fun rememberTabsState(): TabsState {
    val pager = rememberPagerState { Tab.entries.size }
    val scope = rememberCoroutineScope()
    val tabs = remember(pager, scope) { TabsState(pager, scope) }
    LaunchedEffect(tabs) {
        pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) tabs.stopGlide() }
    }
    return tabs
}
