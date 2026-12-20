package app.thedoctor.portal.ui.tabs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarLayoutTest {
    private val extras = floatArrayOf(60f, 85f, 50f, 110f, 60f)
    private val bar = BarLayout(extras, item = 48f, edge = 8f, gap = 4f, maxWidth = 387f)

    private fun weights(position: Float) = FloatArray(5).also { weightsAt(position, it) }
    private fun tabs(weights: FloatArray) = FloatArray(5).also { bar.place(weights, it) }
    private fun middle(weights: FloatArray) = bar.pillStart(weights, tabs(weights)) + bar.pillWidth(weights) / 2

    @Test
    fun `keeps every tab inside the bar, whichever is current`() {
        for (current in 0..4) {
            val weights = weights(current.toFloat())
            val x = tabs(weights)
            assertEquals(x[current], bar.pillStart(weights, x), 0.01f)
            assertEquals(48 + extras[current], bar.pillWidth(weights), 0.01f)
            assertEquals(8f, x[0], 0.01f)
            assertEquals(bar.width - 8, x[4] + if (current == 4) bar.widthOf(4) else 48f, 0.01f)
            for (i in 1..4) assertTrue(x[i] - x[i - 1] >= 48f)
        }
    }

    @Test
    fun `fits a small screen`() {
        assertEquals(336f, BarLayout(extras, item = 44f, edge = 8f, gap = 4f, maxWidth = 336f).width, 0f)
    }

    @Test
    fun `shares the weight between the two nearest tabs`() {
        assertArrayEquals(floatArrayOf(0f, 0.75f, 0.25f, 0f, 0f), weights(1.25f), 0.001f)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f, 0f, 1f), weights(4f), 0f)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, 0f, 0f), weights(-0.1f), 0f) // pulled past the first tab
    }

    @Test
    fun `turns a finger on the pill into a position, and back`() {
        for (tab in 0..4) {
            val rest = middle(weights(tab.toFloat()))
            assertEquals(rest, bar.pointAt(tab.toFloat()), 0.01f)
            assertEquals(tab.toFloat(), bar.positionAt(rest), 0.01f)
        }
        assertEquals(2.5f, bar.positionAt((bar.pointAt(2f) + bar.pointAt(3f)) / 2), 0.01f)
        assertEquals(bar.pointAt(3f) - bar.pointAt(2f), bar.stepAt(2.5f), 0.01f)
        assertEquals(0f, bar.positionAt(-50f), 0f)
        assertEquals(4f, bar.positionAt(bar.width + 50), 0f)
    }

    @Test
    fun `settles on the nearest tab, or the next one after a flick`() {
        assertEquals(2, settleNear(5, 2.4f, 0f))
        assertEquals(3, settleNear(5, 2.6f, 0f))
        assertEquals(3, settleNear(5, 2.2f, 4f))
        assertEquals(2, settleNear(5, 2.8f, -4f))
        assertEquals(3, settleNear(5, 2.2f, 40f)) // never flies past a tab
        assertEquals(3, settleNear(5, 2f, 6f)) // let go before the pill moved
        assertEquals(1, settleNear(5, 2f, -6f))
        assertEquals(4, settleNear(5, 4f, 9f))
        assertEquals(0, settleNear(5, 0f, -9f))
    }
}
