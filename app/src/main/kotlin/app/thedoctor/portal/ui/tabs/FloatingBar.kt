package app.thedoctor.portal.ui.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEachIndexed
import androidx.compose.ui.util.fastMap
import androidx.compose.ui.util.lerp
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.ui.theme.type
import kotlin.math.roundToInt

private val BarHeight = 64.dp
private val PillHeight = 48.dp
private val IconSize = 22.dp

/** Padding at both ends of the pill, and between its icon and label. */
private val PillPad = 18.dp
private val LabelGap = 8.dp

/**
 * Material 3 Expressive's floating toolbar as the navigation bar: the current tab is a filled pill
 * with its name, the others are icons. The pill follows the pages (see [TabsState]), and can itself
 * be dragged to another tab, from anywhere on the bar.
 */
@Composable
fun FloatingBar(tabs: TabsState, unread: Int, onAgain: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val screen = LocalWindowInfo.current.containerSize.width
    val style = type.tab
    val measurer = rememberTextMeasurer()
    val bar = remember(density, style, screen, measurer) {
        with(density) {
            val item = (if (screen < 390.dp.toPx()) 44.dp else 48.dp).toPx()
            val around = (PillPad * 2 + IconSize + LabelGap).toPx()
            BarLayout(
                extras = FloatArray(Tab.entries.size) { measurer.measure(Tab.entries[it].title, style, maxLines = 1).size.width + around - item },
                item = item,
                edge = 8.dp.toPx(),
                gap = 4.dp.toPx(),
                maxWidth = screen - 24.dp.toPx(),
            )
        }
    }
    val drag = remember(tabs, bar, haptics) { tabs.PillDrag(bar) { haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) } }
    // Filled again each time they're read, always on the main thread.
    val weights = remember(bar) { FloatArray(bar.count) }
    val starts = remember(bar) { FloatArray(bar.count) }
    val pill = colors.primary

    Layout(
        content = {
            Tab.entries.fastForEachIndexed { index, tab ->
                val selected = tabs.current == index
                TabItem(
                    tab = tab,
                    bar = bar,
                    selected = selected,
                    unread = if (tab == Tab.Inbox) unread else 0,
                    weight = {
                        tabs.weights(weights)
                        weights[index]
                    },
                    onClick = {
                        if (tabs.current == index) {
                            onAgain()
                        } else {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            tabs.goTo(index)
                        }
                    },
                )
            }
        },
        modifier = modifier
            .background(colors.surfaceContainerHighest, CircleShape)
            .draggable(drag, Orientation.Horizontal, onDragStarted = { drag.grab() }, onDragStopped = { drag.release(it) })
            .selectableGroup()
            .drawBehind {
                tabs.weights(weights)
                bar.place(weights, starts)
                val height = PillHeight.toPx()
                drawRoundRect(
                    color = pill,
                    topLeft = Offset(bar.pillStart(weights, starts), (size.height - height) / 2),
                    size = Size(bar.pillWidth(weights), height),
                    cornerRadius = CornerRadius(height / 2),
                )
            },
    ) { measurables, _ ->
        val items = measurables.fastMap { it.measure(Constraints()) }
        layout(bar.width.roundToInt(), BarHeight.roundToPx()) {
            val top = ((BarHeight - PillHeight) / 2).roundToPx()
            items.fastForEachIndexed { index, item ->
                item.placeWithLayer(0, top) {
                    tabs.weights(weights)
                    bar.place(weights, starts)
                    translationX = starts[index]
                }
            }
        }
    }
}

@Composable
private fun TabItem(tab: Tab, bar: BarLayout, selected: Boolean, unread: Int, weight: () -> Float, onClick: () -> Unit) {
    val rest = colors.onSurfaceVariant
    val lit = colors.onPrimary
    val icon = rememberVectorPainter(tab.icon)
    val width = with(LocalDensity.current) { (if (selected) bar.widthOf(tab.ordinal) else bar.item).toDp() }

    /** Where the icon starts: in the middle of its tab, or at the pill's padding. */
    fun iconStart(iconPx: Float, padPx: Float) = lerp((bar.item - iconPx) / 2, padPx, weight())

    Box(
        Modifier
            .size(width, PillHeight)
            .selectable(
                selected = selected,
                interactionSource = null,
                indication = if (selected) null else ripple(bounded = false, radius = 24.dp),
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics { contentDescription = if (unread > 0) "${tab.title}, $unread unread" else tab.title },
        contentAlignment = Alignment.CenterStart,
    ) {
        Spacer(
            Modifier
                .graphicsLayer { translationX = iconStart(IconSize.toPx(), PillPad.toPx()) }
                .size(IconSize)
                .drawBehind { with(icon) { draw(size, colorFilter = ColorFilter.tint(lerp(rest, lit, weight().coerceIn(0f, 1f)))) } },
        )
        Text(
            tab.title,
            style = type.tab,
            color = lit,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .graphicsLayer {
                    val shown = weight()
                    alpha = ((shown - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    translationX = (PillPad + IconSize + LabelGap - 10.dp * (1 - shown)).toPx()
                }
                .clearAndSetSemantics { },
        )
        if (unread > 0) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .graphicsLayer {
                        translationX = iconStart(IconSize.toPx(), PillPad.toPx()) + 12.dp.toPx()
                        translationY = 5.dp.toPx()
                        alpha = (1 - weight()).coerceIn(0f, 1f)
                    }
                    .background(colors.surfaceContainerHighest, CircleShape)
                    .padding(2.dp)
                    .background(colors.error, CircleShape)
                    .defaultMinSize(minWidth = 14.dp, minHeight = 14.dp)
                    .padding(horizontal = 3.dp)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) { Text(if (unread > 99) "99+" else "$unread", style = type.badge, color = colors.onError) }
        }
    }
}
