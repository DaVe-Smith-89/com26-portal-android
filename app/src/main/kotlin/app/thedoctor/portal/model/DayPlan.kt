package app.thedoctor.portal.model

import java.time.LocalDate
import java.time.LocalDateTime

/** What goes where on the Today page and widget at a moment of the day. */
class DayPlan(today: Today, now: LocalDateTime) {
    val sessions = sessionsOf(today.items, now)
    private val coming = sessions.filter { it.stage == Stage.Next || it.stage == Stage.Later }
    private val onLaterDay = today.next_up?.takeIf { it.date != today.date }

    val date: LocalDate = today.date
    val termLine = listOfNotNull(date.dayMonth(), today.term?.week?.let { "week $it of ${today.term.weeks}" }).joinToString()
    val quietDay = today.items.isEmpty()

    /** The hero card shows the class on now, else the next one today, else the next one at all. */
    val live = sessions.firstOrNull { it.stage == Stage.Live }
    val next = coming.firstOrNull()
    val hero = live?.item ?: next?.item ?: onLaterDay

    /** The list under it carries on from there. */
    val dueToday = today.items.filter { it.start_time == null && it.isOn }
    val upNext = if (live != null) coming else coming.drop(1)
    val then = onLaterDay?.takeIf { it != hero }
    val earlier = sessions.filter { it.stage == Stage.Done || it.stage == Stage.Off }
    val deadlines = today.upcoming_assessments.filter { it.date != date }.take(4)

    val changes = today.items.filter { !it.isOn }
    val changesLine = changes.joinToString(" ") { "${it.module_code ?: it.title} ${if (it.status == Status.Cancelled) "is cancelled." else "has moved."}" }
}
