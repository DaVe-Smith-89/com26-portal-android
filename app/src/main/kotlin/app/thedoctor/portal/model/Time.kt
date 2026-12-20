package app.thedoctor.portal.model

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToLong

/*
 * Dates and times. The portal runs on Asia/Colombo wall-clock time, whatever the phone's time zone
 * is. Sri Lanka has no daylight saving, so a fixed offset is enough (and skips loading the phone's
 * time zone database). Wording matches the website's frontend/src/lib/time.ts.
 */

private val COLOMBO: ZoneOffset = ZoneOffset.ofHoursMinutes(5, 30)
private val DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
private val MONTHS = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)

/** The clock on the wall in Colombo at this instant. */
fun Instant.inColombo(): LocalDateTime = LocalDateTime.ofInstant(this, COLOMBO)

fun colomboNow(): LocalDateTime = Instant.now().inColombo()

/** "Tuesday" */
val LocalDate.dayName: String get() = DAYS[dayOfWeek.ordinal]

private val LocalDate.monthName: String get() = MONTHS[monthValue - 1]

/** "9 December" */
fun LocalDate.dayMonth(): String = "$dayOfMonth $monthName"

/** "Tuesday 9 December" */
fun LocalDate.longDay(): String = "$dayName ${dayMonth()}"

/** "Tue" */
fun LocalDate.shortName(): String = dayName.take(3)

/** "9 Dec" */
fun LocalDate.shortDate(): String = "$dayOfMonth ${monthName.take(3)}"

/** "Tue 9 Dec" */
fun LocalDate.shortDay(): String = "${shortName()} ${shortDate()}"

/** "December 2026" */
fun LocalDate.monthYear(): String = "$monthName $year"

/** Monday of this day's week. */
fun LocalDate.weekStart(): LocalDate = minusDays(dayOfWeek.ordinal.toLong())

fun daysBetween(from: LocalDate, to: LocalDate): Int = ChronoUnit.DAYS.between(from, to).toInt()

/** "08:00" */
fun LocalTime.clock(): String = buildString(5) {
    append('0' + hour / 10).append('0' + hour % 10).append(':').append('0' + minute / 10).append('0' + minute % 10)
}

/** "13:30 to 16:30", or "All day" */
fun timeRange(start: LocalTime?, end: LocalTime?): String = when {
    start == null -> "All day"
    end == null -> start.clock()
    else -> "${start.clock()} to ${end.clock()}"
}

/** "18 min", "1 h 30 min", "3 days" */
fun humanDuration(duration: Duration): String {
    val minutes = max(0, (duration.seconds / 60.0).roundToLong())
    return when {
        minutes < 60 -> "$minutes min"
        minutes < 24 * 60 -> if (minutes % 60 == 0L) "${minutes / 60} h" else "${minutes / 60} h ${minutes % 60} min"
        else -> (minutes / (24 * 60.0)).roundToLong().let { if (it == 1L) "1 day" else "$it days" }
    }
}

/** "Today", "Tomorrow", "in 3 days", "Yesterday", "5 days ago" */
fun relativeDay(day: LocalDate, today: LocalDate): String {
    val days = daysBetween(today, day)
    return when {
        days == 0 -> "Today"
        days == 1 -> "Tomorrow"
        days == -1 -> "Yesterday"
        days >= 14 -> "in ${(days / 7.0).roundToLong()} weeks"
        days > 1 -> "in $days days"
        else -> "${-days} days ago"
    }
}

/** "just now", "5 min ago", "3 h ago", "Yesterday", "Mon 7 Dec" */
fun timeAgo(then: Instant, now: LocalDateTime): String {
    val at = then.inColombo()
    val seconds = Duration.between(at, now).seconds
    val days = daysBetween(at.toLocalDate(), now.toLocalDate())
    return when {
        seconds < 60 -> "just now"
        seconds < 3600 -> "${(seconds / 60.0).roundToLong()} min ago"
        days == 0 -> "${(seconds / 3600.0).roundToLong()} h ago"
        days == 1 -> "Yesterday"
        else -> at.toLocalDate().shortDay()
    }
}

/** When a saved copy was fetched: "21:41" today, "Fri 18 Dec, 21:41" before that. */
fun savedAt(then: Instant, now: LocalDateTime): String {
    val at = then.inColombo()
    val clock = at.toLocalTime().clock()
    return if (at.toLocalDate() == now.toLocalDate()) clock else "${at.toLocalDate().shortDay()}, $clock"
}
