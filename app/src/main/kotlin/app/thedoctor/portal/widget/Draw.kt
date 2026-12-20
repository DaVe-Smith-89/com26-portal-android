package app.thedoctor.portal.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Build
import android.text.SpannableString
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.annotation.LayoutRes
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import app.thedoctor.portal.BuildConfig
import app.thedoctor.portal.Goal
import app.thedoctor.portal.R
import app.thedoctor.portal.model.NoteKind
import app.thedoctor.portal.ui.theme.DarkInks
import app.thedoctor.portal.ui.theme.Inks
import app.thedoctor.portal.ui.theme.LightInks
import app.thedoctor.portal.ui.theme.paletteOf

/*
 * Turns a widget's content into layouts for the launcher to show (res/layout/widget_*.xml). The
 * launcher does the drawing, in the phone's own typeface; here is only what goes where.
 */

private class Side(val colors: ColorScheme, val inks: Inks)

/**
 * Draws widgets in one organisation colour. From Android 12 the launcher switches between light and
 * dark by itself; before that a widget has the colours the phone was using when it was drawn.
 */
class Painter(private val context: Context, accent: String) {
    private val palette = paletteOf(accent) ?: paletteOf(BuildConfig.ACCENT) ?: paletteOf("navy")!!
    private val light = Side(palette.scheme(false), LightInks)
    private val dark = Side(palette.scheme(true), DarkInks)
    private val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** The widget at each size it may be shown in: upright, on its side, unfolded. */
    fun draw(content: Content, sizes: List<SizeF>): RemoteViews {
        if (Build.VERSION.SDK_INT < 31 || sizes.size == 1) return draw(content, sizes.first())
        return RemoteViews(sizes.associateWith { draw(content, it) })
    }

    fun draw(content: Content, size: SizeF): RemoteViews {
        val metrics = context.resources.displayMetrics
        val fit = Fit(size.width, size.height, content) { TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, it, metrics) / metrics.density }
        return when (fit.shape) {
            Shape.Strip -> full(content.card!!) { strip(it) }
            Shape.Tile -> full(content.card!!) { card(it, R.layout.widget_card, fit) }
            Shape.Wide -> layout(R.layout.widget_wide) {
                back(content.goal)
                addView(R.id.card, card(content.card!!, R.layout.widget_card, fit))
                setViewVisibility(R.id.rows, if (fit.rows > 0) View.VISIBLE else View.GONE)
                content.rows.take(fit.rows).forEach { addView(R.id.rows, row(it, fit)) }
            }
            Shape.Tall -> tall(content, fit)
        }
    }

    /** Before anything is known: signed out, or never loaded. */
    fun message(message: Message): RemoteViews = layout(R.layout.widget_full) {
        back(Goal.Page("/"))
        paint(R.id.back, FILL) { colors.primaryContainer }
        addView(R.id.card, message(message) { colors.onPrimaryContainer })
    }

    private fun tall(content: Content, fit: Fit) = layout(R.layout.widget_tall) {
        back(content.goal)
        if (fit.hasHeading) {
            val more = content.rows.size - fit.rows
            text(R.id.heading, content.heading) { colors.onSurface }
            text(R.id.aside, content.aside.ifEmpty { if (more > 0 && content.badge.isEmpty()) "$more more" else "" }) { colors.onSurfaceVariant }
            if (content.badge.isNotEmpty()) addView(R.id.badge, chip(content.badge, { colors.primary }, { colors.onPrimary }))
        } else {
            setViewVisibility(R.id.head, View.GONE)
        }
        if (content.card != null) {
            addView(R.id.card, card(content.card, if (fit.broadCard) R.layout.widget_card_broad else R.layout.widget_card, fit))
        } else {
            setViewVisibility(R.id.card, View.GONE)
        }
        if (content.empty != null) {
            setViewVisibility(R.id.empty, View.VISIBLE)
            addView(R.id.empty, message(content.empty) { colors.onSurface })
        }
        val list = if (content.card == null && content.rows.size > fit.rows) R.id.rows_full else R.id.rows
        setViewVisibility(list, View.VISIBLE)
        content.rows.take(fit.rows).forEach { addView(list, row(it, fit)) }
    }

    /** One card filling the widget, in the card's colour to the edges. */
    private fun full(card: Card, draw: (Card) -> RemoteViews) = layout(R.layout.widget_full) {
        back(card.goal)
        paint(R.id.back, FILL) { if (card.live) colors.primary else colors.primaryContainer }
        addView(R.id.card, draw(card))
    }

    private fun card(card: Card, @LayoutRes id: Int, fit: Fit) = layout(id) {
        tap(card.goal)
        val ink: Side.() -> Color = { if (card.live) colors.onPrimary else colors.onPrimaryContainer }
        paint(R.id.fill, FILL) { if (card.live) colors.primary else colors.primaryContainer }
        addView(
            R.id.chip,
            if (card.live) chip(card.chip, ink) { colors.primary } else chip(card.chip, { colors.primary }, { colors.onPrimary }),
        )
        text(R.id.fact, card.fact, ink)
        text(R.id.title, card.title, ink)
        setInt(R.id.title, "setMaxLines", fit.titleLines)
        text(R.id.line, card.line, ink)
    }

    private fun strip(card: Card) = layout(R.layout.widget_strip) {
        tap(card.goal)
        val ink: Side.() -> Color = { if (card.live) colors.onPrimary else colors.onPrimaryContainer }
        setViewVisibility(R.id.fill, View.GONE)
        val line = if (card.live) listOf(if (card.line.startsWith("Until")) "${card.chip} u${card.line.drop(1)}" else card.chip, card.fact) else listOf("${card.chip} ${card.fact}", card.place)
        text(R.id.fact, line.filter(String::isNotEmpty).joinToString(), ink)
        text(R.id.title, card.title, ink)
    }

    private fun message(message: Message, ink: Side.() -> Color) = layout(R.layout.widget_message) {
        text(R.id.title, message.title, ink)
        text(R.id.line, message.line, ink)
    }

    private fun row(row: Row, fit: Fit) = layout(R.layout.widget_row) {
        tap(row.goal)
        paint(R.id.fill, FILL) { colors.surfaceContainerHigh }
        val title = SpannableString(row.title)
        if (!row.quiet) title.setSpan(StyleSpan(Typeface.BOLD), 0, title.length, 0)
        if (row.off) title.setSpan(StrikethroughSpan(), 0, title.length, 0)
        text(R.id.title, title) { if (row.quiet || row.off) colors.onSurfaceVariant else colors.onSurface }
        text(R.id.line, if (fit.shortRows) row.short else row.line) { if (row.off) colors.error else colors.onSurfaceVariant }
        setInt(R.id.line, "setMaxLines", fit.linesOfText)

        if (row.note != null && !fit.shortRows) {
            setViewVisibility(R.id.icon, View.VISIBLE)
            setImageViewResource(R.id.icon_mark, iconFor(row.note))
            paint(R.id.icon_fill, FILL) { if (row.important) colors.tertiaryContainer else colors.primaryContainer }
            paint(R.id.icon_mark, FILL) { if (row.important) colors.onTertiaryContainer else colors.onPrimaryContainer }
        }
        if (row.lead.isNotEmpty() && !fit.shortRows) {
            setViewVisibility(R.id.lead_column, View.VISIBLE)
            text(R.id.lead, row.lead) { if (row.off) colors.onSurfaceVariant else colors.onSurface }
            text(R.id.under, row.under) { colors.onSurfaceVariant }
        }
        if (row.kind != null) {
            setViewVisibility(R.id.kind, View.VISIBLE)
            paint(R.id.kind, FILL) { inks.of(row.kind) }
        }
        if (row.chip.isNotEmpty() && !fit.shortRows) {
            if (row.soon && row.kind != null) {
                setViewVisibility(R.id.chip, View.VISIBLE)
                addView(R.id.chip, chip(row.chip, { inks.of(row.kind).copy(alpha = 0.22f).compositeOver(colors.surfaceContainerHigh) }, { colors.onSurface }))
            } else {
                text(R.id.`when`, row.chip) { colors.onSurfaceVariant }
            }
        }
        if (row.note != null && !row.quiet) {
            setViewVisibility(R.id.unread, View.VISIBLE)
            paint(R.id.unread, FILL) { colors.primary }
        }
    }

    private fun chip(label: String, fill: Side.() -> Color, ink: Side.() -> Color) = layout(R.layout.widget_chip) {
        paint(R.id.chip_fill, FILL, fill)
        text(R.id.chip_text, label, ink)
    }

    @DrawableRes
    private fun iconFor(kind: NoteKind) = when (kind) {
        NoteKind.Reminder -> R.drawable.ic_alarm_clock
        NoteKind.Digest -> R.drawable.ic_sunrise
        NoteKind.Change -> R.drawable.ic_calendar_clock
        NoteKind.Announcement -> R.drawable.ic_megaphone
        NoteKind.Account -> R.drawable.ic_user_round
        NoteKind.System -> R.drawable.ic_info
    }

    // ---- The few things a widget's layout can be told to do ----

    private fun layout(@LayoutRes id: Int, fill: RemoteViews.() -> Unit) = RemoteViews(context.packageName, id).apply(fill)

    private fun RemoteViews.back(goal: Goal) {
        setOnClickPendingIntent(android.R.id.background, goal.intent(context))
        paint(R.id.back, FILL) { colors.surface }
        if (Build.VERSION.SDK_INT >= 31) setBoolean(android.R.id.background, "setClipToOutline", true)
    }

    private fun RemoteViews.tap(goal: Goal) {
        setOnClickPendingIntent(R.id.tap, goal.intent(context))
        if (Build.VERSION.SDK_INT >= 31) setBoolean(R.id.tap, "setClipToOutline", true)
    }

    /** Text in a colour; without text the view gives up its room. */
    private fun RemoteViews.text(id: Int, text: CharSequence, ink: Side.() -> Color) {
        setViewVisibility(id, if (text.isEmpty()) View.GONE else View.VISIBLE)
        setTextViewText(id, text)
        paint(id, "setTextColor", ink)
    }

    private fun RemoteViews.paint(id: Int, method: String, color: Side.() -> Color) {
        if (Build.VERSION.SDK_INT >= 31) {
            setColorInt(id, method, light.color().toArgb(), dark.color().toArgb())
        } else {
            setInt(id, method, (if (night) dark else light).color().toArgb())
        }
    }

    private companion object {
        /** On a white shape or a black icon this gives it the colour. */
        const val FILL = "setColorFilter"
    }
}
