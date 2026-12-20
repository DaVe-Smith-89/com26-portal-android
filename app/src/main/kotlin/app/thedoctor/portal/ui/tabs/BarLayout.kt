package app.thedoctor.portal.ui.tabs

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where things go in the floating navigation bar, in pixels. The bar keeps one width: the current
 * tab shows its label, and the others spread into the room that leaves. While moving, every tab has
 * a weight (1 for the current tab, 0 for the rest, in between on the way), and the pages and the bar
 * both follow the weights, so they always move together.
 *
 * @param extras how much wider each tab is when it's current, to fit its label
 * @param item the width of a tab that shows only its icon
 */
class BarLayout(private val extras: FloatArray, val item: Float, private val edge: Float, gap: Float, maxWidth: Float) {
    val count = extras.size

    /** Wide enough for the longest label, but always inside the screen. */
    val width = min(2 * edge + count * item + (count - 1) * gap + extras.max(), maxWidth)

    /** The middle of the resting pill for each tab. Dragging moves the pill between these in straight lines. */
    private val stops: FloatArray

    init {
        val weights = FloatArray(count)
        val x = FloatArray(count)
        stops = FloatArray(count) { tab ->
            weightsAt(tab.toFloat(), weights)
            place(weights, x)
            x[tab] + widthOf(tab) / 2
        }
    }

    /** The width of a tab when it's current, which is also the pill's. */
    fun widthOf(tab: Int): Float = item + extras[tab]

    /** Puts the left edge of every tab in `x`. */
    fun place(weights: FloatArray, x: FloatArray) {
        val gap = (width - 2 * edge - count * item - taken(weights)) / (count - 1)
        var at = edge
        for (i in 0 until count) {
            x[i] = at
            at += item + extras[i] * weights[i] + gap
        }
    }

    fun pillWidth(weights: FloatArray): Float = item + taken(weights)

    fun pillStart(weights: FloatArray, x: FloatArray): Float {
        var sum = 0f
        for (i in 0 until count) sum += weights[i] * x[i]
        return sum
    }

    private fun taken(weights: FloatArray): Float {
        var sum = 0f
        for (i in 0 until count) sum += weights[i] * extras[i]
        return sum
    }

    /** The position in tabs (1.5 = half-way from the second to the third) with the pill's middle at `x`. */
    fun positionAt(x: Float): Float {
        if (x <= stops.first()) return 0f
        for (i in 0 until count - 1) if (x < stops[i + 1]) return i + (x - stops[i]) / (stops[i + 1] - stops[i])
        return count - 1f
    }

    /** The other way round: the middle of the pill at a position. */
    fun pointAt(position: Float): Float {
        val left = leftOf(position)
        return stops[left] + (position - left) * (stops[left + 1] - stops[left])
    }

    /** How far the pill travels from the tab left of `position` to the next one. */
    fun stepAt(position: Float): Float = leftOf(position).let { stops[it + 1] - stops[it] }

    private fun leftOf(position: Float) = position.toInt().coerceIn(0, count - 2)
}

/** The weights with the pages at `position`: shared between the two tabs on either side of it. */
fun weightsAt(position: Float, into: FloatArray) {
    val at = position.coerceIn(0f, into.size - 1f)
    val left = floor(at).toInt()
    for (i in into.indices) into[i] = if (i == left) 1 - (at - left) else if (i == left + 1) at - left else 0f
}

/**
 * The tab a released pill goes to: the nearest, or the next one along after a flick, even one so
 * short that the pill hasn't left its tab yet. `velocity` is in tabs per second.
 */
fun settleNear(count: Int, position: Float, velocity: Float): Int {
    val low = max(0, ceil(position).toInt() - 1)
    val high = min(count - 1, floor(position).toInt() + 1)
    return (position + velocity * 0.15f).roundToInt().coerceIn(low, high)
}
