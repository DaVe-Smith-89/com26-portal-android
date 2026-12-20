package app.thedoctor.portal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.thedoctor.portal.data.ApiError
import app.thedoctor.portal.data.Loaded
import app.thedoctor.portal.model.Kind
import app.thedoctor.portal.model.savedAt
import app.thedoctor.portal.ui.theme.Corner
import app.thedoctor.portal.ui.theme.colors
import app.thedoctor.portal.ui.theme.column
import app.thedoctor.portal.ui.theme.inks
import app.thedoctor.portal.ui.theme.struckIf
import app.thedoctor.portal.ui.theme.tabular
import app.thedoctor.portal.ui.theme.type
import kotlinx.coroutines.delay
import kotlin.math.sin

// The app's shared parts, in the Material 3 Expressive look.

// ---- Chips -------------------------------------------------------------------------------------

/** A small pill label: a status ("On now"), a kind of event ("Lab") or a countdown. */
@Composable
fun Chip(label: String, fill: Color, ink: Color, modifier: Modifier = Modifier, outline: Color = Color.Transparent, small: Boolean = false) {
    Text(
        label,
        style = if (small) type.labelSmall else type.labelMedium,
        color = ink,
        maxLines = 1,
        modifier = modifier
            .background(fill, Corner.pill)
            .border(1.dp, outline, Corner.pill)
            .padding(horizontal = if (small) 9.dp else 12.dp, vertical = if (small) 4.dp else 6.dp),
    )
}

@Composable
fun OutlineChip(label: String, small: Boolean = false) = Chip(label, Color.Transparent, colors.onSurfaceVariant, outline = colors.outlineVariant, small = small)

@Composable
fun KindChip(kind: Kind, label: String = kind.label, small: Boolean = false) = Chip(label, inks.of(kind).copy(alpha = 0.22f), colors.onSurface, small = small)

@Composable
fun ErrorChip(label: String, small: Boolean = false) = Chip(label, colors.errorContainer, colors.onErrorContainer, small = small)

// ---- Grouped lists -----------------------------------------------------------------------------

private val Round = 24.dp
private val Tight = 6.dp
private val OnlyRow = RoundedCornerShape(Round)
private val FirstRow = RoundedCornerShape(Round, Round, Tight, Tight)
private val MiddleRow = RoundedCornerShape(Tight)
private val LastRow = RoundedCornerShape(Tight, Tight, Round, Round)

/**
 * A row of an Expressive grouped list: rows sit 3 dp apart, round on the group's outside and tight
 * between them, so they read as one block. `index` and `count` say where in its group the row is.
 * With `checked` the row is a switch, and `onClick` flips it.
 */
@Composable
fun GroupRow(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    checked: Boolean? = null,
    dim: Boolean = false,
    alignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = when {
        count == 1 -> OnlyRow
        index == 0 -> FirstRow
        index == count - 1 -> LastRow
        else -> MiddleRow
    }
    Row(
        verticalAlignment = alignment,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (index == 0) 0.dp else 3.dp)
            .dimmed(dim)
            .clip(shape)
            .background(colors.surfaceContainerHigh)
            .then(
                when {
                    onClick == null -> Modifier
                    checked != null -> Modifier.toggleable(checked, role = Role.Switch) { onClick() }
                    else -> Modifier.clickable(role = Role.Button, onClick = onClick)
                },
            )
            .padding(horizontal = 16.dp, vertical = 15.dp),
    )
}

/** Faded, for what's over or off. */
fun Modifier.dimmed(on: Boolean) = if (on) graphicsLayer { alpha = 0.62f; compositingStrategy = CompositingStrategy.ModulateAlpha } else this

/** A section label in the brand colour, as in Material 3 Expressive lists. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, first: Boolean = false) = Text(
    text,
    style = type.label.copy(fontSize = type.label.fontSize * 1.07f),
    color = colors.primary,
    modifier = modifier.padding(start = 4.dp, top = if (first) 16.dp else 26.dp, bottom = 10.dp).semantics { heading() },
)

/** "13:30", or "25 Dec" over "Fri". */
@Composable
fun TimeCell(top: String, bottom: String? = null) {
    Column(Modifier.width(type.time.column(58.dp, usualSize = 17f))) {
        Text(top, style = type.time, maxLines = 1, softWrap = false)
        if (bottom != null) Text(bottom, style = type.bodySmall.tabular(), color = colors.onSurfaceVariant)
    }
}

/**
 * A row's title over one line about it, or a few with `wrap`, and a chip at the end: under the text
 * when that is large, so words keep their room.
 */
@Composable
fun RowScope.TitleAndLine(title: String, line: String, struck: Boolean = false, wrap: Boolean = false, chip: (@Composable () -> Unit)? = null) {
    val large = LocalDensity.current.fontScale > 1.3f // large text gets the lines it needs instead of dots
    Column(Modifier.weight(1f)) {
        Text(title, style = type.titleSmall.struckIf(struck), maxLines = if (large) 5 else 2, overflow = TextOverflow.Ellipsis)
        if (line.isNotEmpty()) Text(line, style = type.body, color = colors.onSurfaceVariant, maxLines = if (wrap) 5 else if (large) 3 else 1, overflow = TextOverflow.Ellipsis)
        if (large && chip != null) Box(Modifier.padding(top = 8.dp)) { chip() }
    }
    if (!large) chip?.invoke()
}

// ---- Cards -------------------------------------------------------------------------------------

/** The big card at the top of a page. */
@Composable
fun HeroCard(fill: Color, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .padding(top = 16.dp)
            .fillMaxWidth()
            .clip(Corner.hero)
            .background(fill)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 20.dp),
        content = content,
    )
}

/** The first line of a hero card: a chip on the left, the one thing to know on the right. */
@Composable
fun HeroTop(fact: String, ink: Color, chip: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        chip()
        Text(fact, style = type.headlineLarge.tabular(), color = ink, textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp))
    }
}

/**
 * Material 3 Expressive's wavy progress line: a wave up to `value` (0 to 1), a gap, then a flat
 * track ending in a dot. It stands still, so it costs nothing while the page is open.
 */
@Composable
fun WavyProgress(value: Float, color: Color, modifier: Modifier = Modifier) {
    Canvas(
        modifier.fillMaxWidth().height(16.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f) },
    ) {
        val unit = 1.dp.toPx()
        val middle = size.height / 2
        val done = value * size.width / unit
        val end = size.width / unit - 2
        if (done > 4) {
            val wave = Path().apply {
                moveTo(2 * unit, middle)
                var x = 2f
                while (x <= done) {
                    lineTo(x * unit, middle + 3.2f * unit * sin(x / 5))
                    x += 1.5f
                }
            }
            drawPath(wave, color, style = Stroke(4 * unit, cap = StrokeCap.Round))
        }
        if (done + 10 < end) drawLine(color, Offset((done + 10) * unit, middle), Offset(end * unit, middle), 4 * unit, StrokeCap.Round, alpha = 0.25f)
        drawCircle(color, 2 * unit, Offset(end * unit, middle))
    }
}

/** A card for important notices and timetable changes, with one or two actions. */
@Composable
fun Notice(title: String, body: String, modifier: Modifier = Modifier, icon: ImageVector = Icons.Megaphone, action: String? = null, onAction: () -> Unit = {}, other: String? = null, onOther: () -> Unit = {}) {
    val ink = colors.onTertiaryContainer
    Row(
        modifier.padding(top = 16.dp).fillMaxWidth().background(colors.tertiaryContainer, Corner.notice).padding(horizontal = 20.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, Modifier.padding(top = 1.dp).size(20.dp), tint = ink)
        Column(Modifier.weight(1f)) {
            Text(title, style = type.titleSmall, color = ink)
            if (body.isNotEmpty()) Text(body, style = type.body, color = ink.copy(alpha = 0.9f), modifier = Modifier.padding(top = 2.dp))
            if (action != null) {
                // The text sits on the card's edge line; the touch area around it is a full 48 dp.
                Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    for ((label, onClick) in listOfNotNull(action to onAction, other?.let { it to onOther })) {
                        Box(Modifier.heightIn(min = 40.dp).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.CenterStart) {
                            Text(label, style = type.label, color = ink)
                        }
                    }
                }
            }
        }
    }
}

// ---- Buttons -----------------------------------------------------------------------------------

@Composable
fun MainButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false) {
    Button(onClick, ButtonDefaults.shapes(), modifier.heightIn(min = 52.dp), enabled = enabled && !busy) { ButtonContent(label, busy) }
}

@Composable
fun TonalButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, busy: Boolean = false) {
    Button(onClick, ButtonDefaults.shapes(), modifier.heightIn(min = 52.dp), enabled = !busy, colors = ButtonDefaults.filledTonalButtonColors()) {
        ButtonContent(label, busy)
    }
}

@Composable
private fun ButtonContent(label: String, busy: Boolean) {
    if (busy) LoadingIndicator(Modifier.padding(end = 8.dp).size(28.dp), color = colors.onSurfaceVariant)
    Text(label, style = type.label.copy(fontSize = type.bodyLarge.fontSize))
}

@Composable
fun PlainButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick, ButtonDefaults.shapes(), modifier) { Text(label, style = type.label) }
}

// ---- Waiting, nothing there, offline ------------------------------------------------------------

/** Shown only when there's nothing saved to show, and not for a wait too short to notice. */
@Composable
fun Waiting(modifier: Modifier = Modifier) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(300)
        slow = true
    }
    Box(modifier.fillMaxWidth().height(220.dp), contentAlignment = Alignment.Center) {
        if (slow) LoadingIndicator(Modifier.size(56.dp).semantics { contentDescription = "Loading" })
    }
}

@Composable
fun Empty(title: String, body: String, modifier: Modifier = Modifier, icon: ImageVector? = null, action: @Composable () -> Unit = {}) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(32.dp), tint = colors.onSurfaceVariant)
        Text(title, style = type.title, textAlign = TextAlign.Center)
        Text(body, style = type.body, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        action()
    }
}

/** For a page with nothing saved yet. */
@Composable
fun Problem(error: ApiError?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val offline = error?.offline == true
    Empty(
        title = if (offline) "You’re offline" else "Couldn’t load this",
        body = if (offline) "Connect to the internet once and the timetable stays on your phone." else error?.message ?: "Try again in a moment.",
        modifier = modifier,
        icon = if (offline) Icons.WifiOff else null,
    ) { TonalButton("Try again", onRetry) }
}

/** A quiet line when the phone is offline, or the portal can't be reached, and the page shows a saved copy. */
@Composable
fun OfflineLine(shown: Loaded<*>, modifier: Modifier = Modifier) {
    val online = LocalOnline.current
    // It slides in and out, so the page doesn't jump when the signal comes and goes.
    AnimatedVisibility(
        visible = shown.value != null && (!online || shown.problem != null),
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier,
    ) {
        Row(
            Modifier.padding(top = 8.dp).background(colors.surfaceContainerHighest, Corner.pill).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.WifiOff, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            Text(
                "${if (online) "Can’t reach the portal" else "Offline"}, saved copy from ${savedAt(shown.savedAt, LocalNow.current.value)}",
                style = type.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** One choice out of two to four: Material 3 Expressive's connected buttons. */
@Composable
fun <T> Choices(options: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        options.forEachIndexed { index, (value, label) ->
            val on = value == chosen
            val start = if (index == 0 || on) 24.dp else Tight
            val end = if (index == options.lastIndex || on) 24.dp else Tight
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end))
                    .background(if (on) colors.primary else colors.surfaceContainerHigh)
                    .choice(on) { onChoose(value) }
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, style = type.label, color = if (on) colors.onPrimary else colors.onSurface, textAlign = TextAlign.Center) }
        }
    }
}

/** A filter above a list: "All", "Unread (3)". */
@Composable
fun Filter(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(Corner.pill)
            .background(if (on) colors.secondaryContainer else Color.Transparent)
            .then(if (on) Modifier else Modifier.border(BorderStroke(1.dp, colors.outlineVariant), Corner.pill))
            .choice(on, onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = type.labelMedium, color = if (on) colors.onSecondaryContainer else colors.onSurfaceVariant) }
}
