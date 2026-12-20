package app.thedoctor.portal

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

/**
 * Where a tap outside the app leads. It only names things by id and the app looks them up itself,
 * so an intent from elsewhere can't bring in an address or text of its own.
 */
sealed interface Goal {
    /** One of the five tabs, by its path. */
    data class Page(val path: String) : Goal

    /** One item of the timetable, by id ("lab:5"). */
    data class Event(val id: String) : Goal

    /** One notice from the inbox. */
    data class Note(val id: Int) : Goal

    /** "portal:note/12": also what keeps one pending intent apart from another. */
    fun address(): String = when (this) {
        is Page -> "portal:page$path"
        is Event -> "portal:event/$id"
        is Note -> "portal:note/$id"
    }

    fun intent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).setData(address().toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        fun of(address: String?): Goal? {
            val (what, which) = address?.removePrefix("portal:")?.split('/', limit = 2)?.takeIf { it.size == 2 } ?: return null
            return when (what) {
                "page" -> Page("/$which")
                "event" -> Event(which)
                "note" -> which.toIntOrNull()?.let(::Note)
                else -> null
            }
        }
    }
}
