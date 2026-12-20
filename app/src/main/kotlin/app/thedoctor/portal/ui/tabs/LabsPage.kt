package app.thedoctor.portal.ui.tabs

import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.thedoctor.portal.data.UserData
import app.thedoctor.portal.model.LabSession
import app.thedoctor.portal.model.ScheduleItem
import app.thedoctor.portal.model.Status
import app.thedoctor.portal.model.clock
import app.thedoctor.portal.model.endsAt
import app.thedoctor.portal.model.isOn
import app.thedoctor.portal.model.relativeDay
import app.thedoctor.portal.model.shortDate
import app.thedoctor.portal.model.shortDay
import app.thedoctor.portal.model.shortName
import app.thedoctor.portal.model.startsAt
import app.thedoctor.portal.model.timeRange
import app.thedoctor.portal.model.toItem
import app.thedoctor.portal.ui.Chip
import app.thedoctor.portal.ui.Empty
import app.thedoctor.portal.ui.ErrorChip
import app.thedoctor.portal.ui.GroupRow
import app.thedoctor.portal.ui.HeroCard
import app.thedoctor.portal.ui.HeroTop
import app.thedoctor.portal.ui.Icons
import app.thedoctor.portal.ui.LocalNow
import app.thedoctor.portal.ui.OfflineLine
import app.thedoctor.portal.ui.OutlineChip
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
import java.time.LocalDateTime

private const val FirstFew = 5

/** Your group's labs: the next one as a big card, then the rest of the term, then the ones done. */
@Composable
fun LabsPage(data: UserData, list: LazyListState, onOpen: (ScheduleItem) -> Unit, account: @Composable () -> Unit) {
    val labs by data.labs.state.collectAsStateWithLifecycle()
    val me by data.me.state.collectAsStateWithLifecycle()
    val now = LocalNow.current.value
    val today = now.toLocalDate()
    val scope = rememberCoroutineScope()
    var showAll by rememberSaveable { mutableStateOf(false) }
    val term = remember(labs.value, now) { labs.value?.let { LabTerm(it, now) } }
    val group = me.value?.group

    Screen(onRefresh = { data.labs.refresh(force = true) }, list = list) {
        item("top") { TopLine("Labs") { account() } }
        item("group") {
            if (me.value != null) {
                Text(
                    if (group != null) "Group ${group.name}" else "Not in a lab group yet",
                    style = type.bodyLarge, color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            OfflineLine(labs)
        }
        if (term == null) {
            item("wait") { if (labs.settled) Problem(labs.problem, { scope.launch { data.labs.refresh(force = true) } }) else Waiting() }
            return@Screen
        }
        if (term.isEmpty && group == null) {
            item("none") { Empty("No lab group yet", "Your labs show here once an admin adds you to a lab group.", icon = Icons.FlaskConical) }
            return@Screen
        }

        item("next") {
            val next = term.next
            if (next == null) {
                Empty("No labs coming up", "Nothing else is scheduled for your group this term.", icon = Icons.FlaskConical)
            } else {
                HeroCard(colors.primaryContainer, onClick = { onOpen(next) }) {
                    val ink = colors.onPrimaryContainer
                    HeroTop(next.venue, ink) { Chip(relativeDay(next.date, today), colors.primary, colors.onPrimary) }
                    Text(next.title, style = type.headlineLarge, color = ink, modifier = Modifier.padding(top = 10.dp))
                    Text("${next.date.shortDay()}, ${timeRange(next.start_time, next.end_time)}", style = type.bodyLarge, color = ink, modifier = Modifier.padding(top = 2.dp))
                    val topic = next.detail.topic.orEmpty()
                    if (topic.isNotEmpty()) Text(topic, style = type.body, color = ink.copy(alpha = 0.85f), modifier = Modifier.padding(top = 6.dp))
                }
            }
        }

        if (term.coming.isNotEmpty()) {
            item("coming") { SectionLabel("Coming up") }
            itemsIndexed(term.coming, key = { _, lab -> lab.id }) { index, lab -> LabRow(index, term.coming.size, lab, false, onOpen, Modifier.animateItem()) }
        }

        if (term.done.isNotEmpty()) {
            item("done") { SectionLabel("Done this term") }
            val shown = if (showAll) term.done else term.done.take(FirstFew)
            itemsIndexed(shown, key = { _, lab -> lab.id }) { index, lab -> LabRow(index, shown.size, lab, true, onOpen, Modifier.animateItem()) }
            if (term.done.size > FirstFew) {
                item("more") {
                    Box(Modifier.animateItem().fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                        PlainButton(if (showAll) "Show fewer" else "Show all ${term.done.size}", { showAll = !showAll })
                    }
                }
            }
        }
    }
}

/** The term's labs as they stand at a moment. */
@Immutable
private class LabTerm(labs: List<LabSession>, now: LocalDateTime) {
    private val items = labs.map { it.toItem() }.sortedBy { it.startsAt }
    private val ahead = items.filter { it.endsAt > now }

    val isEmpty = items.isEmpty()
    val next = ahead.firstOrNull { it.isOn }
    val coming = ahead.filter { it != next }
    val done = items.filter { it.endsAt <= now }.reversed()
}

@Composable
private fun LabRow(index: Int, count: Int, lab: ScheduleItem, past: Boolean, onOpen: (ScheduleItem) -> Unit, modifier: Modifier) {
    val cancelled = !lab.isOn
    GroupRow(index, count, modifier, onClick = { onOpen(lab) }, dim = past || cancelled) {
        TimeCell(lab.date.shortDate(), lab.date.shortName())
        val chip: (@Composable () -> Unit)? = when {
            cancelled -> ({ ErrorChip("Cancelled", small = true) })
            past && lab.status == Status.Held -> ({ OutlineChip("Held", small = true) })
            else -> null
        }
        TitleAndLine(lab.title, listOfNotNull(lab.start_time?.clock(), lab.venue.ifEmpty { null }, lab.module_code).joinToString(), struck = cancelled, chip = chip)
    }
}
