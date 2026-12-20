package app.thedoctor.portal.ui.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.thedoctor.portal.data.Push
import app.thedoctor.portal.data.PushState
import app.thedoctor.portal.data.UserData
import app.thedoctor.portal.data.dayFrom
import app.thedoctor.portal.model.DayPlan
import app.thedoctor.portal.model.ScheduleItem
import app.thedoctor.portal.model.Session
import app.thedoctor.portal.model.Stage
import app.thedoctor.portal.model.Today
import app.thedoctor.portal.model.assessmentLine
import app.thedoctor.portal.model.clock
import app.thedoctor.portal.model.dayName
import app.thedoctor.portal.model.daysBetween
import app.thedoctor.portal.model.offLabel
import app.thedoctor.portal.model.placeLine
import app.thedoctor.portal.model.relativeDay
import app.thedoctor.portal.model.shortDate
import app.thedoctor.portal.model.shortDay
import app.thedoctor.portal.model.shortName
import app.thedoctor.portal.model.timeRange
import app.thedoctor.portal.ui.Chip
import app.thedoctor.portal.ui.Empty
import app.thedoctor.portal.ui.GroupRow
import app.thedoctor.portal.ui.HeroCard
import app.thedoctor.portal.ui.HeroTop
import app.thedoctor.portal.ui.Icons
import app.thedoctor.portal.ui.KindChip
import app.thedoctor.portal.ui.LocalNow
import app.thedoctor.portal.ui.Notice
import app.thedoctor.portal.ui.OfflineLine
import app.thedoctor.portal.ui.OutlineChip
import app.thedoctor.portal.ui.Problem
import app.thedoctor.portal.ui.PushOffer
import app.thedoctor.portal.ui.Screen
import app.thedoctor.portal.ui.SectionLabel
import app.thedoctor.portal.ui.TimeCell
import app.thedoctor.portal.ui.TitleAndLine
import app.thedoctor.portal.ui.TopLine
import app.thedoctor.portal.ui.Waiting
import app.thedoctor.portal.ui.WavyProgress
import app.thedoctor.portal.ui.theme.Corner
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.ui.theme.type
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt

/**
 * Today: the day's headline, notices, the class on now as a big filled card, then what's next,
 * what's done and the coming deadlines as grouped lists.
 */
@Composable
fun TodayPage(data: UserData, push: Push, list: LazyListState, onOpen: (ScheduleItem) -> Unit, account: @Composable () -> Unit) {
    val answer by data.today.state.collectAsStateWithLifecycle()
    val weeks by data.nearWeeks.state.collectAsStateWithLifecycle()
    val inbox by data.inbox.state.collectAsStateWithLifecycle()
    val pushState by push.state.collectAsStateWithLifecycle()
    val offered by push.offered.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val now = LocalNow.current.value
    val date = now.toLocalDate()

    // The last answer about today, or today worked out from the saved weeks if that was another day.
    val answered = answer.value?.date == date
    val today = remember(answer.value, weeks.value, date) {
        dayFrom(answer.value, weeks.value, date) ?: answer.value
    }
    val plan = remember(today, now) { today?.let { DayPlan(it, now) } }
    val important = remember(inbox.value) { inbox.value?.results.orEmpty().filter { it.important && it.unread }.take(2) }

    suspend fun refresh() = coroutineScope {
        for (source in listOf(data.today, data.inbox, data.nearWeeks)) launch { source.refresh(force = true) }
    }

    Screen(onRefresh = ::refresh, list = list) {
        item("top") { TopLine("", end = { account() }) }
        if (today == null || plan == null) {
            item("wait") { if (answer.settled) Problem(answer.problem, { scope.launch { refresh() } }) else Waiting() }
            return@Screen
        }
        item("head") {
            Column(Modifier.padding(start = 4.dp, top = 2.dp, end = 4.dp)) {
                Text(today.date.dayName, style = type.display, modifier = Modifier.semantics { heading() })
                Text(plan.termLine, style = type.bodyLarge, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                OfflineLine(if (answered || weeks.value == null) answer else weeks)
            }
        }

        items(important, key = { "notice-${it.id}" }) { note ->
            Notice(note.title, note.body, Modifier.animateItem(), action = "Mark as read", onAction = { data.markRead(note.id) })
        }
        if (plan.changes.isNotEmpty()) {
            item("changes") {
                val many = plan.changes.size > 1
                Notice(if (many) "${plan.changes.size} timetable changes today" else "Timetable change today", plan.changesLine, Modifier.animateItem(), Icons.CalendarClock)
            }
        }

        if (pushState == PushState.Off && !offered) item("push") { PushOffer(push, Modifier.animateItem()) }

        item("hero") { Hero(plan, now, onOpen, Modifier.animateItem()) }

        val ahead = plan.dueToday.size + plan.upNext.size + if (plan.then != null) 1 else 0
        if (ahead > 0) {
            item("next") { SectionLabel("Up next", Modifier.animateItem()) }
            itemsIndexed(plan.dueToday, key = { _, item -> "due-${item.id}" }) { index, item ->
                GroupRow(index, ahead, Modifier.animateItem(), onClick = { onOpen(item) }) {
                    TimeCell("Due")
                    TitleAndLine(item.title, item.assessmentLine()) { KindChip(item.kind, "Today") }
                }
            }
            itemsIndexed(plan.upNext, key = { _, session -> "next-${session.item.id}" }) { index, session ->
                SessionRow(plan.dueToday.size + index, ahead, session, onOpen, Modifier.animateItem())
            }
            if (plan.then != null) {
                item("then") {
                    GroupRow(ahead - 1, ahead, Modifier.animateItem(), onClick = { onOpen(plan.then) }) {
                        TimeCell(plan.then.date.shortName(), plan.then.start_time?.clock())
                        TitleAndLine(plan.then.title, plan.then.placeLine()) { KindChip(plan.then.kind) }
                    }
                }
            }
        }

        if (plan.earlier.isNotEmpty()) {
            item("earlier") { SectionLabel("Earlier today", Modifier.animateItem()) }
            itemsIndexed(plan.earlier, key = { _, session -> "earlier-${session.item.id}" }) { index, session ->
                SessionRow(index, plan.earlier.size, session, onOpen, Modifier.animateItem())
            }
        }

        if (plan.deadlines.isNotEmpty()) {
            item("deadlines") { SectionLabel("Deadlines", Modifier.animateItem()) }
            itemsIndexed(plan.deadlines, key = { _, item -> "deadline-${item.id}" }) { index, item ->
                DeadlineRow(index, plan.deadlines.size, item, today.date, onOpen, Modifier.animateItem())
            }
        }
    }
}

@Composable
private fun Hero(plan: DayPlan, now: LocalDateTime, onOpen: (ScheduleItem) -> Unit, modifier: Modifier) {
    val item = plan.hero
    when {
        item == null -> Box(modifier.padding(top = 16.dp).fillMaxWidth().background(colors.surfaceContainerHigh, Corner.hero)) {
            Empty(if (plan.quietDay) "No classes today" else "That’s it for today", "Nothing else on your timetable for now.")
        }

        plan.live != null -> HeroCard(colors.primary, modifier, { onOpen(item) }) {
            val ink = colors.onPrimary
            HeroTop(item.venue, ink) { Chip("On now", ink, colors.primary) }
            Text(item.title, style = type.headlineLarge, color = ink, modifier = Modifier.padding(top = 10.dp))
            Text(
                listOfNotNull(timeRange(item.start_time, item.end_time), item.detail.lecturer?.ifEmpty { null }).joinToString(),
                style = type.bodyLarge, color = ink, modifier = Modifier.padding(top = 2.dp),
            )
            val progress = plan.live.progress(now)
            WavyProgress((progress * 100).roundToInt() / 100f, ink, Modifier.padding(top = 14.dp))
            Text(plan.live.timeLeft(now), style = type.bodySmall, color = ink, modifier = Modifier.padding(top = 8.dp))
        }

        else -> HeroCard(colors.primaryContainer, modifier, { onOpen(item) }) {
            val ink = colors.onPrimaryContainer
            val today = item.date == plan.date
            HeroTop(item.start_time?.clock() ?: "Due", ink) {
                val day = if (daysBetween(plan.date, item.date) == 1) "Tomorrow" else item.date.shortDay()
                Chip(if (today) "Next" else day, colors.primary, colors.onPrimary)
            }
            Text(item.title, style = type.headlineLarge, color = ink, modifier = Modifier.padding(top = 10.dp))
            Text(item.placeLine(), style = type.bodyLarge, color = ink, modifier = Modifier.padding(top = 2.dp))
            if (today && plan.next != null) Text("Starts ${plan.next.startsIn(now)}", style = type.bodySmall, color = ink, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/** A class today: its time, title and place, and what kind it is. */
@Composable
private fun SessionRow(index: Int, count: Int, session: Session, onOpen: (ScheduleItem) -> Unit, modifier: Modifier) {
    val item = session.item
    val done = session.stage == Stage.Done
    val off = session.stage == Stage.Off
    GroupRow(index, count, modifier, onClick = { onOpen(item) }, dim = done || off) {
        TimeCell(item.start_time?.clock().orEmpty())
        val line = if (off) item.offLabel() else if (done) listOf(item.venue, "finished").filter(String::isNotEmpty).joinToString() else item.placeLine()
        TitleAndLine(item.title, line, struck = off, chip = if (done || off) null else ({ KindChip(item.kind) }))
    }
}

/** An assessment with its date and how far away it is; the last few days stand out. */
@Composable
internal fun DeadlineRow(index: Int, count: Int, item: ScheduleItem, today: LocalDate, onOpen: (ScheduleItem) -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    GroupRow(index, count, modifier, onClick = { onOpen(item) }) {
        TimeCell(item.date.shortDate(), item.date.shortName())
        TitleAndLine(item.title, item.assessmentLine()) {
            val away = relativeDay(item.date, today)
            if (daysBetween(today, item.date) <= 3) KindChip(item.kind, away, small) else OutlineChip(away, small)
        }
    }
}
