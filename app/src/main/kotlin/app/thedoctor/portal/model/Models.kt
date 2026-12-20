// Response shapes from /api/v1. Field names match the API exactly (snake_case), as on the website
// (frontend/src/api/types.ts), so a search for a field finds it on the server and in both clients.
@file:Suppress("PropertyName", "ConstructorParameterNaming")

package app.thedoctor.portal.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime

/** "2026-12-23" */
typealias Day = @Serializable(DaySerializer::class) LocalDate

/** "13:30" or "13:30:00" */
typealias Clock = @Serializable(ClockSerializer::class) LocalTime

/** "2026-12-20T14:30:00+05:30" */
typealias Moment = @Serializable(MomentSerializer::class) Instant

enum class Role {
    @SerialName("member") Member,
    @SerialName("leader") Leader,
    @SerialName("admin") Admin,
}

enum class Kind(val label: String) {
    @SerialName("lecture") Lecture("Lecture"),
    @SerialName("lab") Lab("Lab"),
    @SerialName("assessment") Assessment("Assessment"),
}

enum class Status {
    @SerialName("scheduled") Scheduled,
    @SerialName("held") Held,
    @SerialName("cancelled") Cancelled,
    @SerialName("rescheduled") Rescheduled,
}

@Serializable
data class GroupRef(val id: Int, val name: String)

@Serializable
data class Organization(
    val portal_name: String = "",
    val institution: String = "",
    val department: String = "",
    val accent: String = "",
)

@Serializable
data class DemoAccount(val username: String, val full_name: String, val role: Role = Role.Member, val group_name: String? = null)

@Serializable
data class Demo(val password: String, val accounts: List<DemoAccount> = emptyList())

/** Public sign-in settings. `demo` is only there on demo and development servers. */
@Serializable
data class AuthConfig(val organization: Organization = Organization(), val demo: Demo? = null)

@Serializable
data class Me(
    val id: Int,
    val username: String,
    val full_name: String = "",
    val reg_no: String = "",
    val role: Role = Role.Member,
    val group: GroupRef? = null,
    val notify_reminders: Boolean = true,
    val notify_digest: Boolean = true,
    val notify_changes: Boolean = true,
)

@Serializable
data class SignedInPair(val access: String, val refresh: String, val user: Me)

/** `refresh` is missing when the server doesn't rotate refresh tokens. */
@Serializable
data class RenewedPair(val access: String, val refresh: String? = null)

@Serializable
data class Slot(val id: Int, val date: Day, val start_time: Clock? = null, val end_time: Clock? = null, val venue: String = "")

@Serializable
data class ScheduleDetail(
    val lecturer: String? = null,
    val module_title: String? = null,
    val topic: String? = null,
    val rescheduled_to: Slot? = null,
    val rescheduled_from: Slot? = null,
    val groups: List<String> = emptyList(),
    val assessment_kind_label: String? = null,
    val weight: Double? = null,
    val description: String? = null,
)

/** A lecture, lab or assessment on the timetable. `id` is like "lab:5". */
@Serializable
data class ScheduleItem(
    val id: String,
    val kind: Kind,
    val title: String,
    val module_code: String? = null,
    val date: Day,
    val start_time: Clock? = null,
    val end_time: Clock? = null,
    val venue: String = "",
    val status: Status = Status.Scheduled,
    val detail: ScheduleDetail = ScheduleDetail(),
)

@Serializable
data class CurrentTerm(val name: String, val week: Int? = null, val weeks: Int = 0, val start_date: Day? = null, val end_date: Day? = null)

@Serializable
data class Today(
    val date: Day,
    val term: CurrentTerm? = null,
    val next_up: ScheduleItem? = null,
    val items: List<ScheduleItem> = emptyList(),
    val upcoming_assessments: List<ScheduleItem> = emptyList(),
)

@Serializable
data class ModuleRef(val id: Int, val code: String, val title: String)

@Serializable
data class LabSession(
    val id: Int,
    val title: String,
    val topic: String = "",
    val module_detail: ModuleRef? = null,
    val date: Day,
    val start_time: Clock,
    val end_time: Clock,
    val venue: String = "",
    val status: Status = Status.Scheduled,
    val group_names: List<String> = emptyList(),
)

enum class AssessmentKind(val label: String) {
    @SerialName("quiz") Quiz("Quiz"),
    @SerialName("assignment") Assignment("Assignment"),
    @SerialName("midterm") Midterm("Mid-term"),
    @SerialName("final") Final("Final exam"),
    @SerialName("practical") Practical("Practical"),
    @SerialName("project") Project("Project"),
    @SerialName("other") Other("Assessment"),
}

@Serializable
data class Assessment(
    val id: Int,
    val module_detail: ModuleRef,
    val title: String,
    val kind: AssessmentKind = AssessmentKind.Other,
    val date: Day,
    val start_time: Clock? = null,
    val end_time: Clock? = null,
    val venue: String = "",
    /** A decimal as text: "20.00". */
    val weight: String? = null,
    val description: String = "",
    val status: Status = Status.Scheduled,
)

enum class NoteKind(val label: String) {
    @SerialName("reminder") Reminder("Reminder"),
    @SerialName("digest") Digest("Morning digest"),
    @SerialName("schedule_change") Change("Timetable change"),
    @SerialName("announcement") Announcement("Announcement"),
    @SerialName("account") Account("Account"),
    @SerialName("system") System("Portal"),
}

@Serializable
data class InboxItem(
    val id: Int,
    val kind: NoteKind = NoteKind.System,
    val title: String,
    val body: String = "",
    val url: String = "",
    val data: JsonObject = JsonObject(emptyMap()),
    val read_at: Moment? = null,
    val created_at: Moment,
) {
    val unread: Boolean get() = read_at == null

    /** An announcement that stays on Today until it's read. */
    val important: Boolean get() = kind == NoteKind.Announcement && (data["important"] as? JsonPrimitive)?.booleanOrNull == true
}

@Serializable
data class Inbox(val unread_count: Int = 0, val results: List<InboxItem> = emptyList()) {
    /** The inbox with a notice that has just been pushed. */
    fun with(note: InboxItem): Inbox =
        if (results.any { it.id == note.id }) this else copy(unread_count = unread_count + 1, results = (results + note).sortedByDescending { it.created_at })

    /** The inbox with one notice marked as read, or all of them. */
    fun read(id: Int?, at: Instant): Inbox {
        val notes = results.map { if (it.unread && (id == null || it.id == id)) it.copy(read_at = at) else it }
        return copy(unread_count = notes.count { it.unread }, results = notes)
    }
}

// Dates and times are cut out of the text by hand: quicker than java.time's parsers, which load
// their format tables the first time they're used.

object DaySerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("Day", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = parse(decoder.decodeString()) ?: throw SerializationException("Not a date")

    /** Null for anything that isn't a real day. */
    fun parse(day: String): LocalDate? = runCatching {
        LocalDate.of(day.substring(0, 4).toInt(), day.substring(5, 7).toInt(), day.substring(8, 10).toInt())
    }.getOrNull()
}

object ClockSerializer : KSerializer<LocalTime> {
    override val descriptor = PrimitiveSerialDescriptor("Clock", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalTime) = encoder.encodeString(value.clock())
    override fun deserialize(decoder: Decoder): LocalTime = decoder.decodeString().let {
        runCatching { LocalTime.of(it.substring(0, 2).toInt(), it.substring(3, 5).toInt()) }.getOrElse { _ -> throw SerializationException("Not a time: $it") }
    }
}

object MomentSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Moment", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): Instant = decoder.decodeString().let {
        try {
            OffsetDateTime.parse(it).toInstant()
        } catch (e: DateTimeException) {
            throw SerializationException("Not a date and time: $it", e)
        }
    }
}
