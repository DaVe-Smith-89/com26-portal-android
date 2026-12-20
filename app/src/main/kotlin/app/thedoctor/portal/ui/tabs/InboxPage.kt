package app.thedoctor.portal.ui.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.thedoctor.portal.data.UserData
import app.thedoctor.portal.model.InboxItem
import app.thedoctor.portal.model.Kind
import app.thedoctor.portal.model.NoteKind
import app.thedoctor.portal.model.daysBetween
import app.thedoctor.portal.model.inColombo
import app.thedoctor.portal.model.timeAgo
import app.thedoctor.portal.ui.Empty
import app.thedoctor.portal.ui.Filter
import app.thedoctor.portal.ui.GroupRow
import app.thedoctor.portal.ui.IconAction
import app.thedoctor.portal.ui.Icons
import app.thedoctor.portal.ui.KindChip
import app.thedoctor.portal.ui.LocalNow
import app.thedoctor.portal.ui.OfflineLine
import app.thedoctor.portal.ui.Problem
import app.thedoctor.portal.ui.Screen
import app.thedoctor.portal.ui.SectionLabel
import app.thedoctor.portal.ui.TopLine
import app.thedoctor.portal.ui.Waiting
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.ui.theme.tabular
import app.thedoctor.portal.ui.theme.type
import kotlinx.coroutines.launch

/** The inbox, the source of truth for everything the portal notifies about: newest first, by day, unread in bold. */
@Composable
fun InboxPage(data: UserData, list: LazyListState, onLink: (String) -> Unit, account: @Composable () -> Unit) {
    val inbox by data.inbox.state.collectAsStateWithLifecycle()
    val today = LocalNow.current.value.toLocalDate()
    val scope = rememberCoroutineScope()
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    val unread = inbox.value?.unread_count ?: 0
    val sections = remember(inbox.value, unreadOnly, today) {
        inbox.value?.results?.filter { it.unread || !unreadOnly }?.groupBy {
            when (daysBetween(it.created_at.inColombo().toLocalDate(), today)) {
                in Int.MIN_VALUE..0 -> "Today"
                1 -> "Yesterday"
                in 2..6 -> "This week"
                else -> "Earlier"
            }
        }
    }

    Screen(onRefresh = { data.inbox.refresh(force = true) }, list = list) {
        item("top") {
            TopLine("Inbox") {
                if (unread > 0) IconAction(Icons.CheckCheck, "Mark all as read", { data.markRead() })
                account()
            }
        }
        item("filter") {
            Column {
                Row(Modifier.padding(horizontal = 2.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Filter("All", !unreadOnly, { unreadOnly = false })
                    Filter(if (unread > 0) "Unread ($unread)" else "Unread", unreadOnly, { unreadOnly = true })
                }
                OfflineLine(inbox)
            }
        }
        when {
            sections == null -> item("wait") {
                if (inbox.settled) Problem(inbox.problem, { scope.launch { data.inbox.refresh(force = true) } }) else Waiting()
            }

            sections.isEmpty() -> item("empty") {
                Empty(if (unreadOnly) "All caught up" else "Nothing here yet", "Reminders, timetable changes and announcements arrive here.", Modifier.animateItem(), Icons.Bell)
            }

            else -> sections.entries.forEachIndexed { position, (name, notes) ->
                item("section-$name") { SectionLabel(name, Modifier.animateItem(), first = position == 0) }
                itemsIndexed(notes, key = { _, note -> note.id }) { index, note ->
                    NoteRow(index, notes.size, note, Modifier.animateItem()) {
                        if (note.unread) data.markRead(note.id)
                        onLink(note.url)
                    }
                }
            }
        }
    }
}

private fun iconFor(kind: NoteKind): ImageVector = when (kind) {
    NoteKind.Reminder -> Icons.AlarmClock
    NoteKind.Digest -> Icons.Sunrise
    NoteKind.Change -> Icons.CalendarClock
    NoteKind.Announcement -> Icons.Megaphone
    NoteKind.Account -> Icons.UserRound
    NoteKind.System -> Icons.Info
}

@Composable
private fun NoteRow(index: Int, count: Int, note: InboxItem, modifier: Modifier, onClick: () -> Unit) {
    GroupRow(index, count, modifier, onClick, alignment = Alignment.Top) {
        Box(
            Modifier.size(40.dp).background(if (note.important) colors.tertiaryContainer else colors.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(iconFor(note.kind), null, Modifier.size(20.dp), tint = if (note.important) colors.onTertiaryContainer else colors.onPrimaryContainer) }
        Column(Modifier.weight(1f)) {
            Text(
                note.title,
                style = if (note.unread) type.titleSmall else type.titleSmall.copy(fontWeight = FontWeight.Normal),
                color = if (note.unread) colors.onSurface else colors.onSurfaceVariant,
            )
            if (note.body.isNotEmpty()) {
                Text(note.body, style = type.body, color = colors.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(note.kind.label, style = type.bodySmall, color = colors.onSurfaceVariant)
                if (note.important) KindChip(Kind.Assessment, "Important", small = true)
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(timeAgo(note.created_at, LocalNow.current.value), style = type.bodySmall.tabular(), color = colors.onSurfaceVariant)
            if (note.unread) Spacer(Modifier.size(9.dp).background(colors.primary, CircleShape).semantics { contentDescription = "Unread" })
        }
    }
}
