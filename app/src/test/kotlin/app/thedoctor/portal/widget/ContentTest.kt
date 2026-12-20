package app.thedoctor.portal.widget

import app.thedoctor.portal.Goal
import app.thedoctor.portal.model.Assessment
import app.thedoctor.portal.model.Inbox
import app.thedoctor.portal.model.InboxItem
import app.thedoctor.portal.model.Kind
import app.thedoctor.portal.model.ModuleRef
import app.thedoctor.portal.model.NoteKind
import app.thedoctor.portal.model.ScheduleItem
import app.thedoctor.portal.model.Status
import app.thedoctor.portal.model.Today
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class ContentTest {
    private val wednesday = LocalDate.of(2026, 12, 23)
    private val thursday = wednesday.plusDays(1)
    private val saved = wednesday.atTime(7, 0)

    private fun item(id: String, start: String?, end: String?, date: LocalDate = wednesday, status: Status = Status.Scheduled, kind: Kind = Kind.Lecture) =
        ScheduleItem(id, kind, id, "EE5250", date, start?.let(LocalTime::parse), end?.let(LocalTime::parse), "LT2", status)

    private val day = Today(
        date = wednesday,
        next_up = item("arch", "09:00", "11:00", thursday),
        items = listOf(
            item("control", "08:00", "10:00"),
            item("moved", "11:00", "12:00", status = Status.Cancelled),
            item("lab", "13:30", "16:30", kind = Kind.Lab),
        ),
    )

    @Test
    fun `shows the class on now and what's left of the day`() {
        val content = todayContent(day, emptyList(), saved, wednesday.atTime(8, 0))
        assertEquals(Card("On now", "LT2", "control", "Until 10:00", live = true, Goal.Event("control"), place = "LT2"), content.card)
        assertEquals(listOf("11:00" to "Cancelled", "13:30" to "LT2, EE5250 lab", "Thu" to "LT2, EE5250 lecture"), content.rows.map { it.lead to it.line })
        assertEquals("a cancelled class is marked", listOf(true, false, false), content.rows.map { it.off })
        assertEquals("when the class ends", wednesday.atTime(10, 0), content.until)
    }

    @Test
    fun `drops a cancelled class once its time has passed`() {
        val content = todayContent(day, emptyList(), saved, wednesday.atTime(12, 0))
        assertEquals("13:30", content.card?.fact)
        assertEquals(listOf("Thu"), content.rows.map { it.lead })
        assertEquals(wednesday.atTime(13, 30), content.until)
    }

    @Test
    fun `moves on to the next day with classes when today is over`() {
        val weeks = listOf(item("arch", "09:00", "11:00", thursday), item("nets", "13:30", "15:30", thursday), item("later", "08:00", "09:00", thursday.plusDays(1)))
        val content = todayContent(day, weeks, saved, wednesday.atTime(16, 30))
        assertEquals("Tomorrow" to "09:00", content.card?.run { chip to fact })
        assertEquals(listOf("nets"), content.rows.map { it.title })
        assertEquals(thursday.atStartOfDay(), content.until)
    }

    @Test
    fun `says so when there is nothing`() {
        val content = todayContent(Today(wednesday), emptyList(), saved, wednesday.atTime(9, 0))
        assertEquals("No classes today", content.empty?.title)
        assertNull(content.card)
    }

    @Test
    fun `says how old its copy is after a day`() {
        assertEquals("", inboxContent(Inbox(), saved, saved.plusHours(23)).aside)
        assertEquals("Saved 23 December", inboxContent(Inbox(), saved, saved.plusHours(24)).aside)
    }

    @Test
    fun `lists deadlines from the nearest, without past and cancelled ones`() {
        fun exam(id: Int, date: LocalDate, start: String? = null, status: Status = Status.Scheduled) =
            Assessment(id, ModuleRef(1, "EE5250", ""), "Quiz $id", date = date, start_time = start?.let(LocalTime::parse), weight = "20.00", status = status)
        val exams = listOf(
            exam(1, wednesday.plusDays(8), "09:00"), exam(2, wednesday), exam(3, wednesday, "08:00"),
            exam(4, thursday, status = Status.Cancelled), exam(5, wednesday.minusDays(1)), exam(6, thursday, "10:00"),
        )
        val content = deadlinesContent(exams, saved, wednesday.atTime(9, 0))
        assertEquals(listOf("Quiz 2", "Quiz 6", "Quiz 1"), content.rows.map { it.title })
        assertEquals(listOf("Today", "Tomorrow", "in 8 days"), content.rows.map { it.chip })
        assertEquals(listOf("Today", "Tomorrow, 10:00", "31 Dec, in 8 days"), content.rows.map { it.short })
        assertEquals(Goal.Event("assessment:2"), content.rows.first().goal)
    }

    @Test
    fun `lists notices with the day they came`() {
        fun note(id: Int, at: String, read: Boolean = false) =
            InboxItem(id, NoteKind.Reminder, "Note $id", "Two\n lines", created_at = Instant.parse(at), read_at = if (read) Instant.EPOCH else null)
        val inbox = Inbox(1, listOf(note(1, "2026-12-23T03:00:00Z"), note(2, "2026-12-22T03:00:00Z", read = true), note(3, "2026-12-19T03:00:00Z"), note(4, "2026-12-01T03:00:00Z")))
        val content = inboxContent(inbox, saved, wednesday.atTime(9, 0))
        assertEquals(listOf("08:30", "Yesterday", "Sat", "1 Dec"), content.rows.map { it.chip })
        assertEquals("Two lines", content.rows.first().line)
        assertEquals("1 new", content.badge)
        assertTrue(content.rows[1].quiet)
    }

    @Test
    fun `a goal survives the trip through an intent`() {
        for (goal in listOf(Goal.Page("/"), Goal.Page("/inbox"), Goal.Event("lab:5"), Goal.Note(12))) assertEquals(goal, Goal.of(goal.address()))
        for (bad in listOf(null, "", "https://example.com/x", "portal:note/x", "portal:else/1")) assertNull(Goal.of(bad))
    }
}
