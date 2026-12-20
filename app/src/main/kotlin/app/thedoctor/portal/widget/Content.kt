package app.thedoctor.portal.widget

import app.thedoctor.portal.Goal
import app.thedoctor.portal.model.Assessment
import app.thedoctor.portal.model.DayPlan
import app.thedoctor.portal.model.Inbox
import app.thedoctor.portal.model.InboxItem
import app.thedoctor.portal.model.Kind
import app.thedoctor.portal.model.NoteKind
import app.thedoctor.portal.model.ScheduleItem
import app.thedoctor.portal.model.Stage
import app.thedoctor.portal.model.Today
import app.thedoctor.portal.model.assessmentLine
import app.thedoctor.portal.model.clock
import app.thedoctor.portal.model.dayMonth
import app.thedoctor.portal.model.daysBetween
import app.thedoctor.portal.model.endsAt
import app.thedoctor.portal.model.inColombo
import app.thedoctor.portal.model.isOn
import app.thedoctor.portal.model.longDay
import app.thedoctor.portal.model.offLabel
import app.thedoctor.portal.model.placeLine
import app.thedoctor.portal.model.relativeDay
import app.thedoctor.portal.model.shortDate
import app.thedoctor.portal.model.shortDay
import app.thedoctor.portal.model.shortName
import app.thedoctor.portal.model.startsAt
import app.thedoctor.portal.model.toItem
import java.time.LocalDate
import java.time.LocalDateTime

/*
 * What the home-screen widgets say at a moment, worked out from the data on the phone. Nothing here
 * counts minutes ("in 35 min"): a widget can only be redrawn now and then, so it gives times, and
 * `until` says when its words stop being true.
 */

data class Content(
    val heading: String,
    /** Small, at the end of the heading. */
    val aside: String = "",
    /** In a filled chip at the end of the heading. */
    val badge: String = "",
    val card: Card? = null,
    val rows: List<Row> = emptyList(),
    /** Instead of rows when there are none. */
    val empty: Message? = null,
    val goal: Goal,
    val until: LocalDateTime,
)

/** The one thing that matters most. */
data class Card(val chip: String, val fact: String, val title: String, val line: String, val live: Boolean, val goal: Goal, val place: String = "")

data class Message(val title: String, val line: String)

data class Row(
    val title: String,
    val line: String,
    val goal: Goal,
    /** Down the left: "13:30", or "25 Dec" over "Fri". */
    val lead: String = "",
    val under: String = "",
    /** Where the column on the left has no room: the line with the time in it. */
    val short: String = line,
    val kind: Kind? = null,
    val chip: String = "",
    val soon: Boolean = false,
    val off: Boolean = false,
    val note: NoteKind? = null,
    val important: Boolean = false,
    val quiet: Boolean = false,
)

/**
 * The class on now or next as a card, and the rest of the day. Once the day is over it shows the
 * next day with classes, from `weeks`. Cancelled and moved classes stay until their time has passed.
 */
fun todayContent(today: Today, weeks: List<ScheduleItem>, savedAt: LocalDateTime, now: LocalDateTime): Content {
    val plan = DayPlan(today, now)
    val hero = plan.hero
    val later = hero?.date?.takeIf { it != plan.date }
    val ahead = plan.sessions.filter { it.item != hero && (it.stage == Stage.Next || it.stage == Stage.Later || (it.stage == Stage.Off && it.item.endsAt > now)) }
    val rows = buildList {
        plan.dueToday.forEach { add(it.row(lead = "Due", line = it.assessmentLine())) }
        ahead.forEach { add(it.item.row()) }
        if (later != null) {
            weeks.filter { it.date == later && it.id != hero.id }.sortedBy { it.startsAt }.forEach {
                add(if (it.start_time == null) it.row(lead = "Due", line = it.assessmentLine()) else it.row())
            }
        } else {
            plan.then?.let { add(it.row(lead = it.date.shortName(), under = it.start_time?.clock().orEmpty())) }
        }
    }
    return Content(
        heading = plan.date.longDay(),
        aside = oldCopy(savedAt, now) ?: today.term?.week?.let { "Week $it" }.orEmpty(),
        card = hero?.let { item ->
            val live = plan.live != null
            Card(
                chip = if (live) "On now" else if (later == null) "Next" else dayLabel(later, plan.date),
                fact = if (live) item.venue else item.start_time?.clock() ?: "Due",
                title = item.title,
                line = if (live && item.end_time != null) "Until ${item.end_time.clock()}" else item.placeLine(),
                live = live,
                goal = Goal.Event(item.id),
                place = item.venue,
            )
        },
        rows = rows,
        empty = Message(if (plan.quietDay) "No classes today" else "That’s it for today", "Nothing else on your timetable for now.").takeIf { hero == null && rows.isEmpty() },
        goal = Goal.Page("/"),
        until = nextChange(now, savedAt.plusDays(1), today.items.flatMap { listOf(it.startsAt, it.endsAt) }),
    )
}

/** Every assessment still to come, the nearest first. */
fun deadlinesContent(assessments: List<Assessment>, savedAt: LocalDateTime, now: LocalDateTime): Content {
    val today = now.toLocalDate()
    val ahead = assessments.map { it.toItem() }
        .filter { it.isOn && if (it.start_time == null) it.date >= today else it.endsAt > now }
        .sortedBy { it.startsAt }
    return Content(
        heading = "Deadlines",
        aside = oldCopy(savedAt, now).orEmpty(),
        rows = ahead.take(MOST).map {
            val away = relativeDay(it.date, today)
            val clock = it.start_time?.clock()
            it.row(
                lead = it.date.shortDate(),
                under = it.date.shortName(),
                line = listOfNotNull(clock, it.assessmentLine().ifEmpty { null }).joinToString(),
                short = if (daysBetween(today, it.date) <= 1) listOfNotNull(away, clock).joinToString() else "${it.date.shortDate()}, $away",
            ).copy(chip = away, soon = daysBetween(today, it.date) <= 3)
        },
        empty = Message("Nothing coming up", "No more assessments on the timetable.").takeIf { ahead.isEmpty() },
        goal = Goal.Page("/assessments"),
        until = nextChange(now, savedAt.plusDays(1), ahead.map { it.endsAt }),
    )
}

/** The latest notices, unread ones in bold. */
fun inboxContent(inbox: Inbox, savedAt: LocalDateTime, now: LocalDateTime): Content = Content(
    heading = "Inbox",
    aside = oldCopy(savedAt, now).orEmpty(),
    badge = if (inbox.unread_count > 0) "${inbox.unread_count} new" else "",
    rows = inbox.results.take(MOST).map { it.row(now.toLocalDate()) },
    empty = Message("Nothing here yet", "Reminders, timetable changes and announcements arrive here.").takeIf { inbox.results.isEmpty() },
    goal = Goal.Page("/inbox"),
    until = nextChange(now, savedAt.plusDays(1), emptyList()),
)

private fun InboxItem.row(today: LocalDate): Row {
    val at = created_at.inColombo()
    val line = body.split(Regex("\\s+")).joinToString(" ").trim()
    val time = when (daysBetween(at.toLocalDate(), today)) {
        in Int.MIN_VALUE..0 -> at.toLocalTime().clock()
        1 -> "Yesterday"
        in 2..6 -> at.toLocalDate().shortName()
        else -> at.toLocalDate().shortDate()
    }
    return Row(title, line.ifEmpty { kind.label }, Goal.Note(id), chip = time, note = kind, important = important, quiet = !unread)
}

private fun ScheduleItem.row(
    lead: String = start_time?.clock() ?: "Due",
    under: String = "",
    line: String = if (isOn) placeLine() else offLabel(),
    short: String = listOf(listOf(lead, under).filter(String::isNotEmpty).joinToString(" "), if (isOn) venue else offLabel()).filter(String::isNotEmpty).joinToString(),
) = Row(title, line, Goal.Event(id), lead, under, short, kind, off = !isOn)

private fun dayLabel(day: LocalDate, today: LocalDate) = if (daysBetween(today, day) == 1) "Tomorrow" else day.shortDay()

/** After a day without reaching the portal, the widget says how old its copy is. */
private fun oldCopy(savedAt: LocalDateTime, now: LocalDateTime): String? = if (savedAt.plusDays(1) <= now) "Saved ${savedAt.toLocalDate().dayMonth()}" else null

/** The first moment after now at which something reads differently; midnight at the latest. */
private fun nextChange(now: LocalDateTime, old: LocalDateTime, moments: List<LocalDateTime>): LocalDateTime =
    (moments + old).filter { it > now }.plus(now.toLocalDate().plusDays(1).atStartOfDay()).min()

/** More than fit on any phone. */
private const val MOST = 12
