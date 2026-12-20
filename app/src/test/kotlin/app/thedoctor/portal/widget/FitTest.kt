package app.thedoctor.portal.widget

import app.thedoctor.portal.Goal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class FitTest {
    private val goal = Goal.Page("/")
    private val rows = List(6) { Row("Row $it", "Line", goal) }
    private val list = Content("List", rows = rows, goal = goal, until = LocalDateTime.MAX)
    private val day = list.copy(card = Card("Next", "08:00", "Title", "Line", live = false, goal))

    private fun fit(width: Int, height: Int, content: Content, text: Float = 1f) = Fit(width.toFloat(), height.toFloat(), content) { it * text }

    @Test
    fun `picks a layout for the space`() {
        assertEquals(Shape.Strip, fit(380, 92, day).shape)
        assertEquals(Shape.Tile, fit(184, 200, day).shape)
        assertEquals(Shape.Wide, fit(380, 200, day).shape)
        assertEquals(Shape.Tall, fit(380, 320, day).shape)
        assertEquals(Shape.Tall, fit(380, 92, list).shape)
    }

    @Test
    fun `shows as many rows as fit whole`() {
        assertEquals(3, fit(380, 200, day).rows)
        assertEquals(2, fit(380, 200, list).rows)
        assertEquals(6, fit(380, 900, list).rows)
    }

    @Test
    fun `larger text gets more room and fewer rows`() {
        assertTrue(fit(380, 320, list, text = 2f).rows < fit(380, 320, list).rows)
        assertEquals("a list always shows one row", 1, fit(184, 110, list, text = 2f).rows)
        assertFalse("and gives up its heading for it", fit(184, 110, list, text = 2f).hasHeading)
    }
}
