package app.thedoctor.portal.model

import app.thedoctor.portal.data.portalJson
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class ScheduleTest {
    private val wednesday = LocalDate.of(2026, 12, 23)
    private val at1040 = wednesday.atTime(10, 40)

    private fun item(id: String, start: String?, end: String?, kind: Kind = Kind.Lecture, status: Status = Status.Scheduled, detail: ScheduleDetail = ScheduleDetail()) =
        ScheduleItem(id, kind, id, "EE5250", wednesday, start?.let(LocalTime::parse), end?.let(LocalTime::parse), "LT2", status, detail)

    @Test
    fun `orders timed sessions and marks where each stands`() {
        val day = listOf(
            item("lab", "13:30", "16:30", Kind.Lab),
            item("control", "08:00", "10:00"),
            item("embedded", "10:15", "11:15"),
            item("dsp", "17:00", "18:00"),
            item("moved", "12:00", "13:00", status = Status.Rescheduled),
            item("due", null, null, Kind.Assessment),
        )
        val sessions = sessionsOf(day, at1040)
        assertEquals(
            listOf("control" to Stage.Done, "embedded" to Stage.Live, "moved" to Stage.Off, "lab" to Stage.Next, "dsp" to Stage.Later),
            sessions.map { it.item.id to it.stage },
        )
        val live = sessions.first { it.stage == Stage.Live }
        assertEquals(25 / 60f, live.progress(at1040), 0.001f)
        assertEquals("35 min left", live.timeLeft(at1040))
        assertEquals("in 2 h 50 min", sessions.first { it.stage == Stage.Next }.startsIn(at1040))
    }

    @Test
    fun `names cancellations and moves`() {
        assertEquals("Cancelled", item("a", "08:00", "09:00", status = Status.Cancelled).offLabel())
        val slot = Slot(2, LocalDate.of(2026, 12, 24), LocalTime.of(14, 0), LocalTime.of(15, 0), "LT1")
        assertEquals("Moved to Thu 24 Dec, 14:00", item("b", "08:00", "09:00", status = Status.Rescheduled, detail = ScheduleDetail(rescheduled_to = slot)).offLabel())
    }

    @Test
    fun `groups by day, all-day items first`() {
        val days = byDay(listOf(item("late", "15:00", "16:00"), item("due", null, null, Kind.Assessment), item("early", "08:00", "09:00")))
        assertEquals(listOf("due", "early", "late"), days.getValue(wednesday).map { it.id })
    }

    @Test
    fun `works out a day from the saved weeks like the server does`() {
        val thursday = wednesday.plusDays(1)
        val weeks = listOf(
            item("today", "08:00", "10:00"),
            item("off", "07:00", "08:00", status = Status.Cancelled).copy(date = thursday),
            item("later", "10:00", "11:00").copy(date = thursday),
            item("first", "08:00", "09:00").copy(date = thursday),
            item("quiz", null, null, Kind.Assessment).copy(date = wednesday.plusDays(9)),
            item("exam", null, null, Kind.Assessment).copy(date = wednesday.plusDays(30)),
        )
        val term = CurrentTerm("Semester 5", week = 3, weeks = 16, start_date = LocalDate.of(2026, 10, 5), end_date = LocalDate.of(2027, 1, 24))
        val day = todayFrom(weeks, wednesday, term)
        assertEquals(listOf("today"), day.items.map { it.id })
        assertEquals("first", day.next_up?.id)
        assertEquals(listOf("quiz"), day.upcoming_assessments.map { it.id })
        assertEquals(12, day.term?.week)
        assertEquals(null, todayFrom(weeks, LocalDate.of(2027, 2, 1), term).term?.week)
    }

    @Test
    fun `reads a lab as the API sends it`() {
        val lab = portalJson.decodeFromString<LabSession>(
            """{"id": 5, "lab_number": 7, "title": "Lab 07: Branch prediction", "topic": "Two-bit predictors", "module": 3,
                "module_detail": {"id": 3, "code": "EE5302", "title": "Computer Architecture"}, "date": "2026-12-23",
                "start_time": "13:30:00", "end_time": "16:30", "venue": "DSP Lab", "status": "held", "groups": [4], "group_names": ["CE14"], "notes": ""}""",
        ).toItem()
        assertEquals("lab:5", lab.id)
        assertEquals(LocalTime.of(13, 30), lab.start_time)
        assertEquals(Status.Held, lab.status)
        assertEquals("DSP Lab, EE5302 lab", lab.placeLine())
        assertEquals(listOf("CE14"), lab.detail.groups)
    }

    @Test
    fun `reads an assessment and words its weight`() {
        val practical = portalJson.decodeFromString<Assessment>(
            """{"id": 7, "module": 4, "module_detail": {"id": 4, "code": "EE5401", "title": "Control Systems"}, "title": "Practical test",
                "kind": "practical", "date": "2026-12-25", "start_time": null, "end_time": null, "venue": "", "weight": "20.00", "description": "", "status": "scheduled"}""",
        ).toItem()
        assertEquals("EE5401, worth 20%", practical.assessmentLine())
        assertEquals("EE5401 practical, worth 20%", practical.copy(title = "Motor control").assessmentLine())
        assertEquals("12.5%", percent(12.5))
    }

    @Test
    fun `refuses dates and times that aren't real`() {
        assertEquals(null, DaySerializer.parse("2026-02-30"))
        assertEquals(null, DaySerializer.parse("tomorrow"))
        assertThrows(SerializationException::class.java) { portalJson.decodeFromString<Slot>("""{"id": 1, "date": "2026-13-01"}""") }
        assertThrows(SerializationException::class.java) { portalJson.decodeFromString<Slot>("""{"id": 1, "date": "2026-12-01", "start_time": "8am"}""") }
    }

    @Test
    fun `marks notices read and counts the rest`() {
        val inbox = portalJson.decodeFromString<Inbox>(
            """{"count": 2, "next": null, "previous": null, "unread_count": 2, "results": [
                {"id": 1, "kind": "announcement", "title": "A", "body": "", "url": "/inbox", "data": {"important": true}, "read_at": null, "created_at": "2026-12-20T09:00:00.123456+05:30"},
                {"id": 2, "kind": "something_new", "title": "B", "body": "", "url": "", "data": {}, "read_at": null, "created_at": "2026-12-20T03:30:00Z"}]}""",
        )
        assertTrue(inbox.results[0].important)
        assertFalse(inbox.results[1].important)
        assertEquals(NoteKind.System, inbox.results[1].kind) // a kind this version doesn't know
        assertEquals(inbox.results[0].created_at.epochSecond, inbox.results[1].created_at.epochSecond)
        val now = Instant.parse("2026-12-20T05:00:00Z")
        assertEquals(1, inbox.read(1, now).unread_count)
        assertEquals(0, inbox.read(null, now).unread_count)
    }
}
