package app.thedoctor.portal.ui.tabs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.thedoctor.portal.data.UserData
import app.thedoctor.portal.model.Assessment
import app.thedoctor.portal.model.ScheduleItem
import app.thedoctor.portal.model.assessmentLine
import app.thedoctor.portal.model.isOn
import app.thedoctor.portal.model.monthYear
import app.thedoctor.portal.model.relativeDay
import app.thedoctor.portal.model.shortDate
import app.thedoctor.portal.model.shortDay
import app.thedoctor.portal.model.shortName
import app.thedoctor.portal.model.startsAt
import app.thedoctor.portal.model.timeRange
import app.thedoctor.portal.model.toItem
import app.thedoctor.portal.ui.Empty
import app.thedoctor.portal.ui.ErrorChip
import app.thedoctor.portal.ui.GroupRow
import app.thedoctor.portal.ui.HeroCard
import app.thedoctor.portal.ui.Icons
import app.thedoctor.portal.ui.LocalNow
import app.thedoctor.portal.ui.OfflineLine
import app.thedoctor.portal.ui.PlainButton
import app.thedoctor.portal.ui.Problem
import app.thedoctor.portal.ui.Screen
import app.thedoctor.portal.ui.SectionLabel
import app.thedoctor.portal.ui.TimeCell
import app.thedoctor.portal.ui.TitleAndLine
import app.thedoctor.portal.ui.TopLine
import app.thedoctor.portal.ui.Waiting
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.ui.theme.type
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Assessments as an exam timetable: the next one as a card, the rest by month, past ones folded away. */
@Composable
fun AssessmentsPage(data: UserData, list: LazyListState, onOpen: (ScheduleItem) -> Unit, account: @Composable () -> Unit) {
    val answer by data.assessments.state.collectAsStateWithLifecycle()
    val today = LocalNow.current.value.toLocalDate()
    val scope = rememberCoroutineScope()
    var showPast by rememberSaveable { mutableStateOf(false) }
    val exams = remember(answer.value, today) { answer.value?.let { Exams(it, today) } }

    Screen(onRefresh = { data.assessments.refresh(force = true) }, list = list) {
        item("top") { TopLine("Assessments") { account() } }
        item("offline") { OfflineLine(answer) }
        if (exams == null) {
            item("wait") { if (answer.settled) Problem(answer.problem, { scope.launch { data.assessments.refresh(force = true) } }) else Waiting() }
            return@Screen
        }
        if (exams.isEmpty) {
            item("none") { Empty("No assessments yet", "Quizzes, assignments and exams show here once they’re on the timetable.", icon = Icons.ClipboardCheck) }
            return@Screen
        }

        item("next") {
            val next = exams.next
            if (next == null) {
                Empty("Nothing coming up", "No more assessments on the timetable.", icon = Icons.ClipboardCheck)
            } else {
                HeroCard(colors.tertiaryContainer, onClick = { onOpen(next) }) {
                    val ink = colors.onTertiaryContainer
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Next deadline", style = type.label, color = ink)
                        Text(relativeDay(next.date, today), style = type.headline, color = ink, textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    }
                    Text(next.title, style = type.headlineLarge, color = ink, modifier = Modifier.padding(top = 8.dp))
                    Text(next.assessmentLine(), style = type.bodyLarge, color = ink, modifier = Modifier.padding(top = 2.dp))
                    Text(
                        listOf(next.date.shortDay(), if (next.start_time != null) timeRange(next.start_time, next.end_time) else "Due by end of day", next.venue)
                            .filter(String::isNotEmpty).joinToString(),
                        style = type.body, color = ink, modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }

        for ((month, items) in exams.months) {
            item("month-$month") { SectionLabel(month) }
            itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                if (item.isOn) DeadlineRow(index, items.size, item, today, onOpen, Modifier.animateItem(), small = true) else QuietRow(index, items.size, item, onOpen, Modifier.animateItem())
            }
        }

        if (exams.past.isNotEmpty()) {
            item("past") {
                Box(Modifier.animateItem().fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                    PlainButton(if (showPast) "Hide past assessments" else "Show past assessments (${exams.past.size})", { showPast = !showPast })
                }
            }
            if (showPast) {
                itemsIndexed(exams.past, key = { _, item -> item.id }) { index, item -> QuietRow(index, exams.past.size, item, onOpen, Modifier.animateItem()) }
            }
        }
    }
}

@Immutable
private class Exams(assessments: List<Assessment>, today: LocalDate) {
    private val items = assessments.map { it.toItem() }.sortedBy { it.startsAt }
    private val ahead = items.filter { it.date >= today }

    val isEmpty = items.isEmpty()
    val next = ahead.firstOrNull { it.isOn }
    val months: Map<String, List<ScheduleItem>> = ahead.filter { it != next }.groupBy { it.date.monthYear() }
    val past = items.filter { it.date < today }.reversed()
}

/** One that's past or cancelled. */
@Composable
private fun QuietRow(index: Int, count: Int, item: ScheduleItem, onOpen: (ScheduleItem) -> Unit, modifier: Modifier) {
    GroupRow(index, count, modifier, onClick = { onOpen(item) }, dim = true) {
        TimeCell(item.date.shortDate(), item.date.shortName())
        TitleAndLine(item.title, item.assessmentLine(), struck = !item.isOn, chip = if (item.isOn) null else ({ ErrorChip("Cancelled", small = true) }))
    }
}
