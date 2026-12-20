package app.thedoctor.portal.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class TimeTest {
    private val wednesday = LocalDate.of(2026, 12, 23)

    @Test
    fun `uses the Colombo date, not the UTC one, around midnight`() {
        // 19:00 UTC on the 18th is 00:30 on the 19th in Colombo (UTC+5:30).
        assertEquals(LocalDate.of(2026, 12, 19), Instant.parse("2026-12-18T19:00:00Z").inColombo().toLocalDate())
        assertEquals(LocalDate.of(2026, 12, 18), Instant.parse("2026-12-18T18:29:00Z").inColombo().toLocalDate())
        assertEquals("10:40", Instant.parse("2026-12-23T05:10:00Z").inColombo().toLocalTime().clock())
    }

    @Test
    fun `formats days`() {
        assertEquals("Wed 23 Dec", wednesday.shortDay())
        assertEquals("Wednesday 23 December", wednesday.longDay())
        assertEquals("December 2026", wednesday.monthYear())
    }

    @Test
    fun `finds the Monday of a week`() {
        val monday = LocalDate.of(2026, 12, 21)
        assertEquals(monday, wednesday.weekStart())
        assertEquals(monday, LocalDate.of(2026, 12, 27).weekStart())
        assertEquals(monday, monday.weekStart())
    }

    @Test
    fun `formats times and ranges`() {
        assertEquals("08:05", LocalTime.of(8, 5).clock())
        assertEquals("13:30 to 16:30", timeRange(LocalTime.of(13, 30), LocalTime.of(16, 30)))
        assertEquals("All day", timeRange(null, null))
    }

    @Test
    fun `describes days relative to today`() {
        assertEquals("Today", relativeDay(wednesday, wednesday))
        assertEquals("Tomorrow", relativeDay(wednesday.plusDays(1), wednesday))
        assertEquals("Yesterday", relativeDay(wednesday.minusDays(1), wednesday))
        assertEquals("in 3 days", relativeDay(wednesday.plusDays(3), wednesday))
        assertEquals("in 3 weeks", relativeDay(wednesday.plusDays(21), wednesday))
        assertEquals("5 days ago", relativeDay(wednesday.minusDays(5), wednesday))
    }

    @Test
    fun `humanises durations`() {
        assertEquals("35 min", humanDuration(Duration.ofMinutes(35)))
        assertEquals("2 h 50 min", humanDuration(Duration.ofMinutes(170)))
        assertEquals("2 h", humanDuration(Duration.ofMinutes(120)))
        assertEquals("0 min", humanDuration(Duration.ofMinutes(-5)))
        assertEquals("3 days", humanDuration(Duration.ofDays(3)))
    }

    @Test
    fun `says how long ago, by Colombo day`() {
        val now = Instant.parse("2026-12-23T05:10:00Z").inColombo() // 10:40 in Colombo
        assertEquals("just now", timeAgo(Instant.parse("2026-12-23T05:09:30Z"), now))
        assertEquals("55 min ago", timeAgo(Instant.parse("2026-12-23T04:15:00Z"), now))
        assertEquals("3 h ago", timeAgo(Instant.parse("2026-12-23T02:10:00Z"), now))
        assertEquals("Yesterday", timeAgo(Instant.parse("2026-12-22T15:23:00Z"), now))
        assertEquals("Mon 21 Dec", timeAgo(Instant.parse("2026-12-21T09:00:00Z"), now))
    }

    @Test
    fun `dates a saved copy once it is from another day`() {
        val saved = Instant.parse("2026-12-18T16:11:00Z") // 21:41 in Colombo
        assertEquals("21:41", savedAt(saved, LocalDateTime.of(2026, 12, 18, 23, 0)))
        assertEquals("Fri 18 Dec, 21:41", savedAt(saved, LocalDateTime.of(2026, 12, 19, 0, 10)))
    }
}
