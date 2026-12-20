package app.thedoctor.portal.widget

import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle
import android.util.SizeF
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import app.thedoctor.portal.BuildConfig
import app.thedoctor.portal.model.Assessment
import app.thedoctor.portal.model.AssessmentKind
import app.thedoctor.portal.model.CurrentTerm
import app.thedoctor.portal.model.Inbox
import app.thedoctor.portal.model.InboxItem
import app.thedoctor.portal.model.Kind
import app.thedoctor.portal.model.ModuleRef
import app.thedoctor.portal.model.NoteKind
import app.thedoctor.portal.model.ScheduleDetail
import app.thedoctor.portal.model.ScheduleItem
import app.thedoctor.portal.model.Status
import app.thedoctor.portal.model.Today
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * Every widget at the sizes launchers give them, with made-up data: for judging a change without
 * putting widgets on the home screen. `-e page 0..4` picks the page, `-e light 1` the light colours.
 */
class WidgetGallery : Activity() {
    private val day = LocalDate.of(2026, 12, 22)
    private val saved = day.atTime(7, 0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val night = if (intent.hasExtra("light")) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES
        val phone = applicationContext.createConfigurationContext(Configuration(resources.configuration).apply { uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night })
        val painter = Painter(phone, intent.getStringExtra("accent") ?: BuildConfig.ACCENT)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(40f), 0, px(48f)) }
        val live = todayContent(today(), emptyList(), saved, day.atTime(8, 40))
        val next = todayContent(today(), emptyList(), saved, day.atTime(10, 5))
        val evening = todayContent(today(), tomorrow(), saved, day.atTime(19, 0))
        val deadlines = deadlinesContent(exams(), saved, day.atTime(9, 0))
        val inbox = inboxContent(inbox(), saved, day.atTime(16, 0))
        val pages: List<List<Pair<Content, SizeF>>> = listOf(
            listOf(live to WIDE, next to SMALL, live to SMALL, live to LOW, next to LOW_SMALL, live to LOW_SMALL, evening to WIDE),
            listOf(next to LARGE, evening to LARGE, live to TOWER),
            listOf(deadlines to WIDE, deadlines to SMALL, inbox to SMALL, inbox to WIDE),
            listOf(deadlines to LARGE, inbox to LARGE),
            listOf(
                deadlinesContent(emptyList(), saved, day.atTime(9, 0)) to WIDE, inboxContent(Inbox(), saved, day.atTime(9, 0)) to SMALL,
                todayContent(Today(day), emptyList(), saved, day.atTime(9, 0)) to WIDE, inboxContent(inbox(), saved.minusDays(4), day.atTime(9, 0)) to WIDE,
            ),
        )
        var line: LinearLayout? = null
        for ((content, size) in pages[intent.getStringExtra("page")?.toInt() ?: 0]) {
            val small = size.width < 200
            if (line == null || !small || line.childCount == 2) line = LinearLayout(this).also { column.addView(it) }
            val frame = FrameLayout(this)
            frame.addView(painter.draw(content, size).apply(phone, frame))
            line.addView(frame, ViewGroup.MarginLayoutParams(px(size.width), px(size.height)).let { LinearLayout.LayoutParams(it).apply { setMargins(px(12f), px(12f), 0, 0) } })
            if (!small) line = null
        }
        if (intent.getStringExtra("page") == "4") {
            val box = LinearLayout(this).also { column.addView(it) }
            box.addView(FrameLayout(this).also { it.addView(painter.message(Message("Sign in to see your day", "Your next class shows here.")).apply(phone, it)) }, LinearLayout.LayoutParams(px(178f), px(200f)))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(0xFF6F7F72.toInt()); addView(column) })
    }

    private fun px(dp: Float) = (dp * resources.displayMetrics.density).toInt()

    private fun today() = Today(
        date = day,
        term = CurrentTerm("Semester 5", week = 6, weeks = 15),
        next_up = item("lecture:9", Kind.Lecture, "Computer architecture", "EE5207", "09:00", "11:00", "LT1", day.plusDays(1)),
        items = listOf(
            item("lecture:1", Kind.Lecture, "Control systems", "EE5250", "08:00", "10:00", "LT2"),
            item("lab:2", Kind.Lab, "Embedded systems design lab", "EE5203", "10:15", "12:15", "Computer lab 1"),
            item("lecture:3", Kind.Lecture, "Digital signal processing", "EE5201", "13:30", "15:30", "LT1", status = Status.Cancelled),
            item("lecture:4", Kind.Lecture, "Database systems", "EC5080", "15:45", "16:45", "Seminar room"),
        ),
    )

    private fun tomorrow() = listOf(
        item("lecture:9", Kind.Lecture, "Computer architecture", "EE5207", "09:00", "11:00", "LT1", day.plusDays(1)),
        item("lab:10", Kind.Lab, "Networks lab", "EC5060", "13:30", "16:30", "Networks lab", day.plusDays(1)),
        item("lecture:11", Kind.Lecture, "Professional practice", "IS5301", "16:45", "17:45", "LT2", day.plusDays(1)),
    )

    private fun item(id: String, kind: Kind, title: String, code: String, from: String, to: String, room: String, on: LocalDate = day, status: Status = Status.Scheduled) =
        ScheduleItem(id, kind, title, code, on, LocalTime.parse(from), LocalTime.parse(to), room, status, ScheduleDetail())

    private fun exams() = listOf(
        Assessment(1, ModuleRef(1, "EE5250", ""), "Control systems quiz 2", AssessmentKind.Quiz, day, LocalTime.of(14, 0), LocalTime.of(15, 0), weight = "10.00"),
        Assessment(2, ModuleRef(1, "EE5203", ""), "Embedded systems practical test", AssessmentKind.Practical, day.plusDays(3), LocalTime.of(9, 0), weight = "20.00"),
        Assessment(3, ModuleRef(1, "EC5060", ""), "Networks report", AssessmentKind.Assignment, day.plusDays(8), weight = "15.00"),
        Assessment(4, ModuleRef(1, "EE5201", ""), "DSP mid-term", AssessmentKind.Midterm, day.plusDays(16), LocalTime.of(9, 0), weight = "30.00"),
        Assessment(5, ModuleRef(1, "EC5080", ""), "Database project", AssessmentKind.Project, day.plusDays(30), weight = "40.00"),
    )

    private fun inbox() = Inbox(
        unread_count = 2,
        results = listOf(
            note(1, NoteKind.Change, "Digital signal processing cancelled", "The lecture on Tue 22 December, 13:30 to 15:30 in LT1 is cancelled.", "2026-12-22T09:30:00Z"),
            note(2, NoteKind.Announcement, "Exam timetable published", "Check your dates and tell your group leader about any clash by Friday.", "2026-12-21T05:30:00Z", important = true),
            note(3, NoteKind.Reminder, "Lab in 30 minutes", "Embedded systems design lab, 10:15 in Computer lab 1.", "2026-12-18T04:15:00Z", read = true),
            note(4, NoteKind.Digest, "Monday: 3 classes", "First one at 08:00 in LT2.", "2026-12-10T01:00:00Z", read = true),
        ),
    )

    private fun note(id: Int, kind: NoteKind, title: String, body: String, at: String, read: Boolean = false, important: Boolean = false) =
        InboxItem(id, kind, title, body, data = JsonObject(mapOf("important" to JsonPrimitive(important))), read_at = if (read) Instant.parse(at) else null, created_at = Instant.parse(at))

    private companion object {
        // A Pixel 7's 4 by 5 home screen, about.
        val WIDE = SizeF(380f, 200f)
        val SMALL = SizeF(184f, 200f)
        val LOW = SizeF(380f, 92f)
        val LOW_SMALL = SizeF(184f, 92f)
        val LARGE = SizeF(380f, 320f)
        val TOWER = SizeF(184f, 420f)
    }
}
