package app.thedoctor.portal.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.thedoctor.portal.data.UserData
import app.thedoctor.portal.model.Kind
import app.thedoctor.portal.model.ScheduleItem
import app.thedoctor.portal.model.Status
import app.thedoctor.portal.model.clock
import app.thedoctor.portal.model.isOn
import app.thedoctor.portal.model.longDay
import app.thedoctor.portal.model.offLabel
import app.thedoctor.portal.model.percent
import app.thedoctor.portal.model.timeRange
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.ui.theme.column
import app.thedoctor.portal.ui.theme.struckIf
import app.thedoctor.portal.ui.theme.type

/** Everything about one class, lab or assessment, from what's already on the phone. */
@Composable
fun EventPage(id: String, data: UserData, close: () -> Unit) {
    val item = remember(id) { data.find(id) }
    Screen(onRefresh = null, bottom = 24.dp) {
        item("top") { TopLine("", start = { IconAction(Icons.X, "Close", close) }) }
        if (item == null) {
            item("missing") { Empty("Not on your phone yet", "Open the schedule while online, then try again.") }
            return@Screen
        }
        item("head") { Head(item) }
        val facts = facts(item)
        itemsIndexed(facts) { index, (label, value) ->
            GroupRow(index, facts.size, if (index == 0) Modifier.padding(top = 20.dp) else Modifier, alignment = Alignment.Top) {
                Text(label, style = type.label, color = colors.onSurfaceVariant, modifier = Modifier.width(type.label.column(84.dp, usualSize = 14f)).padding(top = 2.dp))
                Text(value, style = type.bodyLarge, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Head(item: ScheduleItem) {
    val off = !item.isOn
    Column(Modifier.padding(horizontal = 4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KindChip(item.kind)
            if (off) ErrorChip(if (item.status == Status.Cancelled) "Cancelled" else "Moved")
        }
        Text(item.title, style = type.headlineLarge.struckIf(off), modifier = Modifier.padding(top = 12.dp).semantics { heading() })
        if (off) {
            val venue = item.detail.rescheduled_to?.venue.orEmpty()
            Text(item.offLabel() + if (venue.isEmpty()) "" else " in $venue", style = type.bodyLarge, color = colors.error, modifier = Modifier.padding(top = 6.dp))
        }
        item.detail.rescheduled_from?.let {
            val from = listOfNotNull(it.date.longDay(), it.start_time?.clock()).joinToString()
            Text("Moved here from $from", style = type.body, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/** The labelled facts, leaving out what the timetable doesn't say. */
private fun facts(item: ScheduleItem): List<Pair<String, String>> = item.detail.run {
    listOf(
        "When" to "${item.date.longDay()}\n${if (item.start_time != null) timeRange(item.start_time, item.end_time) else "Due by the end of the day"}",
        "Where" to item.venue,
        "Lecturer" to lecturer.orEmpty(),
        "Type" to if (item.kind == Kind.Assessment) assessment_kind_label.orEmpty() else "",
        "Topic" to topic.orEmpty(),
        "Module" to listOfNotNull(item.module_code, module_title).joinToString(),
        "Groups" to groups.joinToString(),
        "Weight" to weight?.let { "${percent(it)} of the module" }.orEmpty(),
        "Details" to description.orEmpty(),
    ).filter { it.second.isNotEmpty() }
}
