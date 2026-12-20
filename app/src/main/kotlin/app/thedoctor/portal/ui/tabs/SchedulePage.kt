package app.thedoctor.portal.ui.tabs

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.thedoctor.portal.data.Loaded
import app.thedoctor.portal.data.UserData
import app.thedoctor.portal.model.Kind
import app.thedoctor.portal.model.ScheduleItem
import app.thedoctor.portal.model.byDay
import app.thedoctor.portal.model.clock
import app.thedoctor.portal.model.endsAt
import app.thedoctor.portal.model.isOn
import app.thedoctor.portal.model.longDay
import app.thedoctor.portal.model.monthYear
import app.thedoctor.portal.model.offLabel
import app.thedoctor.portal.model.percent
import app.thedoctor.portal.model.placeLine
import app.thedoctor.portal.model.startsAt
import app.thedoctor.portal.model.weekStart
import app.thedoctor.portal.ui.Chip
import app.thedoctor.portal.ui.Empty
import app.thedoctor.portal.ui.IconAction
import app.thedoctor.portal.ui.Icons
import app.thedoctor.portal.ui.LocalNow
import app.thedoctor.portal.ui.OfflineLine
import app.thedoctor.portal.ui.Problem
import app.thedoctor.portal.ui.Screen
import app.thedoctor.portal.ui.TopLine
import app.thedoctor.portal.ui.Waiting
import app.thedoctor.portal.ui.dimmed
import app.thedoctor.portal.ui.theme.Corner
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.ui.theme.column
import app.thedoctor.portal.ui.theme.inks
import app.thedoctor.portal.ui.theme.struckIf
import app.thedoctor.portal.ui.theme.tabular
import app.thedoctor.portal.ui.theme.type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Ten years of weeks to swipe through, with the week the app was opened in the middle. */
private const val MiddleWeek = 520
private val DayLetters = listOf("M", "T", "W", "T", "F", "S", "S")

/** The chosen day, and the strip of weeks that follows it. Swiping the strip keeps the weekday. */
@Stable
class ScheduleState(chosen: LocalDate, private val firstWeek: LocalDate, val strip: PagerState, private val scope: CoroutineScope) {
    var chosen by mutableStateOf(chosen)
        private set

    /** The strip is being moved for us, so the weeks it passes don't count as chosen. */
    private var moving by mutableStateOf<Job?>(null)

    fun weekOf(page: Int): LocalDate = firstWeek.plusWeeks(page.toLong())

    fun choose(day: LocalDate) {
        chosen = day
        val page = ((day.weekStart().toEpochDay() - firstWeek.toEpochDay()) / 7).toInt().coerceIn(0, strip.pageCount - 1)
        if (page == strip.currentPage) return
        moving?.cancel()
        val move = scope.launch { strip.animateScrollToPage(page) }
        moving = move
        move.invokeOnCompletion { if (moving === move) moving = null }
    }

    /** Takes the week the strip was swiped to, as soon as it's more than half-way in. */
    internal suspend fun followStrip() = snapshotFlow { if (moving == null) weekOf(strip.currentPage) else null }.filterNotNull().collect { week ->
        if (chosen.weekStart() != week) chosen = week.plusDays(chosen.dayOfWeek.ordinal.toLong())
    }
}

@Composable
fun rememberScheduleState(): ScheduleState {
    val scope = rememberCoroutineScope()
    val today = LocalNow.current.value.toLocalDate()
    val firstWeek = rememberSaveable(saver = DaySaver) { today.weekStart().minusWeeks(MiddleWeek.toLong()) }
    val strip = rememberPagerState(MiddleWeek) { 2 * MiddleWeek + 1 }
    val saver = Saver<ScheduleState, Long>(save = { it.chosen.toEpochDay() }, restore = { ScheduleState(LocalDate.ofEpochDay(it), firstWeek, strip, scope) })
    return rememberSaveable(saver = saver) { ScheduleState(today, firstWeek, strip, scope) }
}

private val DaySaver = Saver<LocalDate, Long>(save = { it.toEpochDay() }, restore = { LocalDate.ofEpochDay(it) })

/** The week: a strip of days, then the agenda from the chosen day to the end of its week. */
@Composable
fun SchedulePage(data: UserData, state: ScheduleState, list: LazyListState, onOpen: (ScheduleItem) -> Unit, account: @Composable () -> Unit) {
    val now = LocalNow.current
    val today = now.value.toLocalDate()
    val scope = rememberCoroutineScope()
    val chosen = state.chosen
    val start = chosen.weekStart()
    LaunchedEffect(state) { state.followStrip() }

    // Most weeks come from the piece saved on the phone; others are fetched when visited.
    val near by data.nearWeeks.state.collectAsStateWithLifecycle()
    val isNear = near.value?.contains(start) ?: true
    val farWeek = remember(start, isNear) { if (isNear) null else data.farWeek(start) }
    LaunchedEffect(farWeek) { farWeek?.refresh() }
    val far = farWeek?.state?.collectAsStateWithLifecycle()?.value
    val shown: Loaded<List<ScheduleItem>> = remember(near, far) { far ?: Loaded(near.value?.items, near.at, near.problem, near.settled) }

    val days = remember(shown.value) { byDay(shown.value.orEmpty()) }
    val agenda = remember(days, chosen) { (0L..6L).map(start::plusDays).filter { it >= chosen && it in days } }
    val busy = remember(days) { days.filterValues { day -> day.any { it.isOn } }.keys }

    Screen(onRefresh = { (farWeek ?: data.nearWeeks).refresh(force = true) }, list = list) {
        item("top") {
            TopLine("Schedule") {
                IconAction(Icons.CalendarCheck, "Go to today", { state.choose(today) })
                account()
            }
        }
        item("month") {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(chosen.monthYear(), style = type.title, modifier = Modifier.weight(1f).semantics { heading() })
                IconAction(Icons.ChevronLeft, "Previous week", { state.choose(state.chosen.minusWeeks(1)) })
                IconAction(Icons.ChevronRight, "Next week", { state.choose(state.chosen.plusWeeks(1)) })
            }
        }
        item("strip") {
            HorizontalPager(state.strip, beyondViewportPageCount = 1, modifier = Modifier.padding(top = 4.dp)) { page ->
                val monday = state.weekOf(page)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (i in 0..6) {
                        val day = monday.plusDays(i.toLong())
                        DayCell(DayLetters[i], day, day == state.chosen, day == today, day in busy, { state.choose(day) }, Modifier.weight(1f))
                    }
                }
            }
        }
        item("offline") { OfflineLine(shown) }

        when {
            shown.value == null -> item("wait") {
                if (shown.settled) Problem(shown.problem, { scope.launch { (farWeek ?: data.nearWeeks).refresh(force = true) } }) else Waiting()
            }

            agenda.isEmpty() -> item("empty") {
                Empty("Nothing on", if (chosen == start.plusDays(6)) "Nothing on this day." else "Nothing from this day to the end of the week.", Modifier.animateItem())
            }

            else -> for (day in agenda) {
                item("day-$day") {
                    Text(
                        if (day == today) "Today, ${day.longDay()}" else day.longDay(),
                        style = type.label,
                        modifier = Modifier.animateItem().padding(start = 4.dp, top = 22.dp, bottom = 2.dp).semantics { heading() },
                    )
                }
                items(days.getValue(day), key = { it.id }) { item ->
                    val live = day == today && item.isOn && item.start_time != null && now.value >= item.startsAt && now.value < item.endsAt
                    EventCard(item, live, { onOpen(item) }, Modifier.animateItem())
                }
            }
        }
    }
}

@Composable
private fun DayCell(letter: String, day: LocalDate, chosen: Boolean, isToday: Boolean, busy: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val fill by animateColorAsState(if (chosen) colors.primary else colors.primary.copy(alpha = 0f), tween(160))
    val ink = if (chosen) colors.onPrimary else colors.onSurface
    val quiet = if (chosen) colors.onPrimary else colors.onSurfaceVariant
    Column(
        modifier
            .clip(Corner.pill)
            .background(fill)
            .then(if (isToday && !chosen) Modifier.border(1.5.dp, colors.primary, Corner.pill) else Modifier)
            .selectable(chosen, role = Role.Tab, onClick = onClick)
            // Read out as the full date instead of "W 23"; the parts below are silenced.
            .semantics { contentDescription = "${day.longDay()}${if (isToday) ", today" else ""}${if (busy) "" else ", nothing on"}" }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(letter, style = type.labelSmall, color = quiet, modifier = Modifier.clearAndSetSemantics { })
        Text("${day.dayOfMonth}", style = type.title.tabular(), color = ink, modifier = Modifier.clearAndSetSemantics { })
        Spacer(Modifier.size(5.dp).background(if (busy) quiet else Color.Transparent, CircleShape))
    }
}

@Composable
private fun EventCard(item: ScheduleItem, live: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val off = !item.isOn
    val ink = if (live) colors.onPrimaryContainer else colors.onSurface
    val quiet = if (live) colors.onPrimaryContainer else colors.onSurfaceVariant
    val who = when (item.kind) {
        Kind.Lecture -> item.detail.lecturer.orEmpty()
        Kind.Lab -> item.detail.groups.joinToString()
        Kind.Assessment -> item.detail.weight?.let { "Worth ${percent(it)}" }.orEmpty()
    }
    Row(
        modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .dimmed(off)
            .clip(Corner.card)
            .background(if (live) colors.primaryContainer else colors.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onClick)
            .height(IntrinsicSize.Min),
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().background(inks.of(item.kind)))
        Row(Modifier.weight(1f).padding(start = 13.dp, top = 14.dp, end = 14.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.width(type.titleSmall.column(52.dp, usualSize = 15.5f))) {
                Text(item.start_time?.clock() ?: "Due", style = type.titleSmall.tabular(), color = ink)
                item.end_time?.let { Text(it.clock(), style = type.bodySmall.tabular(), color = quiet) }
            }
            Column(Modifier.weight(1f)) {
                Text(item.title, style = type.titleSmall.struckIf(off), color = ink)
                Text(if (off) item.offLabel() else item.placeLine(), style = type.body, color = quiet)
                if (who.isNotEmpty() && !off) Text(who, style = type.bodySmall, color = quiet)
            }
            if (live) Chip("Now", colors.primary, colors.onPrimary, small = true)
        }
    }
}
