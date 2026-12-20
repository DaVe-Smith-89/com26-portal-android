package app.thedoctor.portal.model

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

// The timetable's rules and wording, as on the website (frontend/src/lib).

/** Cancelled and moved items stay on the timetable, struck through, but never count as "next". */
val ScheduleItem.isOn: Boolean get() = status != Status.Cancelled && status != Status.Rescheduled

/** When it starts, or the start of its day for something due "by the end of the day". */
val ScheduleItem.startsAt: LocalDateTime get() = start_time?.let(date::atTime) ?: date.atStartOfDay()

/** When it ends: an hour after the start when the timetable doesn't say. */
val ScheduleItem.endsAt: LocalDateTime get() = end_time?.let(date::atTime) ?: startsAt.plusHours(1)

enum class Stage { Done, Live, Next, Later, Off }

/** A timed item and where it stands right now. */
data class Session(val item: ScheduleItem, val stage: Stage) {
    /** Share of the session that has passed, 0 to 1. */
    fun progress(now: LocalDateTime): Float {
        val total = Duration.between(item.startsAt, item.endsAt).seconds
        return if (total <= 0) 0f else (Duration.between(item.startsAt, now).seconds / total.toFloat()).coerceIn(0f, 1f)
    }

    /** "35 min left" */
    fun timeLeft(now: LocalDateTime): String = "${humanDuration(Duration.between(now, item.endsAt))} left"

    /** "in 1 h 20 min" */
    fun startsIn(now: LocalDateTime): String = "in ${humanDuration(Duration.between(now, item.startsAt))}"
}

/** A day's timed items in order, each with where it stands at `now`. Only one is "next". */
fun sessionsOf(items: List<ScheduleItem>, now: LocalDateTime): List<Session> {
    var nextTaken = false
    return items.filter { it.start_time != null }.sortedBy { it.start_time }.map { item ->
        val stage = when {
            !item.isOn -> Stage.Off
            now >= item.endsAt -> Stage.Done
            now >= item.startsAt -> Stage.Live
            nextTaken -> Stage.Later
            else -> Stage.Next.also { nextTaken = true }
        }
        Session(item, stage)
    }
}

/** "Cancelled" or "Moved to Thu 24 Dec, 14:00" */
fun ScheduleItem.offLabel(): String {
    if (status == Status.Cancelled) return "Cancelled"
    val slot = detail.rescheduled_to ?: return "Moved"
    return "Moved to ${listOfNotNull(slot.date.shortDay(), slot.start_time?.clock()).joinToString()}"
}

/** "LT2, EE5250 lecture" */
fun ScheduleItem.placeLine(): String {
    val what = if (kind == Kind.Assessment) detail.assessment_kind_label ?: kind.label else kind.label
    return listOf(venue, listOfNotNull(module_code, what.lowercase()).joinToString(" ")).filter(String::isNotEmpty).joinToString()
}

/** "EE5201, worth 60%": the kind is added only when the title doesn't already say it. */
fun ScheduleItem.assessmentLine(): String {
    val kind = detail.assessment_kind_label?.lowercase()?.takeIf { it !in title.lowercase() }
    return listOf(listOfNotNull(module_code, kind).joinToString(" "), detail.weight?.let { "worth ${percent(it)}" }.orEmpty())
        .filter(String::isNotEmpty).joinToString()
}

/** "20%" or "12.5%" */
fun percent(value: Double): String = if (value % 1.0 == 0.0) "${value.toLong()}%" else "$value%"

/** Items by date, in date order, each day's by start time (all-day first). */
fun byDay(items: List<ScheduleItem>): Map<LocalDate, List<ScheduleItem>> =
    items.sortedWith(compareBy({ it.date }, { it.startsAt })).groupBy { it.date }

/**
 * A day's page worked out from the saved weeks, by the server's own rules (selectors.today_for): for
 * opening the app in the morning, or offline, when the last answer about "today" is from another day.
 */
fun todayFrom(weeks: List<ScheduleItem>, date: LocalDate, term: CurrentTerm?): Today {
    val ahead = weeks.filter { it.date > date && it.isOn }
    val inTerm = term?.start_date != null && term.end_date != null && date >= term.start_date && date <= term.end_date
    return Today(
        date = date,
        term = term?.copy(week = if (inTerm) daysBetween(term.start_date, date) / 7 + 1 else null),
        next_up = ahead.filter { it.date <= date.plusDays(7) }.minWithOrNull(compareBy({ it.date }, { it.startsAt })),
        items = weeks.filter { it.date == date },
        upcoming_assessments = weeks.filter { it.kind == Kind.Assessment && it.isOn && it.date >= date && it.date <= date.plusDays(21) }
            .sortedBy { it.startsAt }.take(6),
    )
}

/** A lab in the shape of a schedule item, so lists and the event page share code. */
fun LabSession.toItem() = ScheduleItem(
    id = "lab:$id",
    kind = Kind.Lab,
    title = title,
    module_code = module_detail?.code,
    date = date,
    start_time = start_time,
    end_time = end_time,
    venue = venue,
    status = status,
    detail = ScheduleDetail(module_title = module_detail?.title, topic = topic, groups = group_names),
)

/** An assessment in the shape of a schedule item. */
fun Assessment.toItem() = ScheduleItem(
    id = "assessment:$id",
    kind = Kind.Assessment,
    title = title,
    module_code = module_detail.code,
    date = date,
    start_time = start_time,
    end_time = end_time,
    venue = venue,
    status = status,
    detail = ScheduleDetail(
        module_title = module_detail.title,
        assessment_kind_label = kind.label,
        weight = weight?.toDoubleOrNull(),
        description = description,
    ),
)
