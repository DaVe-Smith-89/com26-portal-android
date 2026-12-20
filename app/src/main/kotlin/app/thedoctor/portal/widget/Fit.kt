package app.thedoctor.portal.widget

/** How a widget is laid out, from the space it has been given. */
enum class Shape {
    /** One home-screen row high: the card as two lines. */
    Strip,

    /** Small and square: only the card. */
    Tile,

    /** The card beside the rows. */
    Wide,

    /** The card, if there is one, above the rows. */
    Tall,
}

/**
 * What goes into `width` by `height` dp. Rows are never cut off: only those that fit whole are shown.
 *
 * @param sp how many dp a text size in sp comes to, at the phone's text size
 */
class Fit(private val width: Float, private val height: Float, content: Content, private val sp: (Float) -> Float) {
    val narrow = width < NARROW

    val shape = when {
        content.card == null -> Shape.Tall
        height < LOW -> Shape.Strip
        height >= HIGH -> Shape.Tall
        narrow -> Shape.Tile
        else -> Shape.Wide
    }

    /** Rows with the time in their second line, so the title has the whole width. */
    val shortRows = narrow || shape == Shape.Wide

    /** Notices have two lines of text under the title where there's width for it to pay off. */
    val linesOfText = if (content.rows.firstOrNull()?.note != null && !narrow) 2 else 1

    private val row = 19f + line(14.5f) + line(12.5f) * linesOfText
    private val heading = 14f + line(17f)

    /** A list that is too low for its heading and one row goes without the heading. */
    val hasHeading = shape == Shape.Tall && !(narrow && content.card != null) && height - EDGES - heading >= row

    val rows: Int = run {
        val room = height - EDGES - (if (hasHeading) heading else 0f) - when {
            shape == Shape.Tall && content.card != null -> CARD_GAP + cardHeight(titleLines = 1)
            else -> 0f
        }
        when (shape) {
            Shape.Strip, Shape.Tile -> 0
            else -> ((room + GAP) / (row + GAP)).toInt().coerceIn(if (content.card == null) 1 else 0, MOST_ROWS).coerceAtMost(content.rows.size)
        }
    }

    /** How many lines the card's title may take. */
    val titleLines: Int = run {
        val room = when (shape) {
            Shape.Strip -> 0f
            Shape.Tall -> height - EDGES - (if (hasHeading) heading else 0f) - if (rows > 0) CARD_GAP + rows * (row + GAP) - GAP else 0f
            Shape.Tile -> height
            Shape.Wide -> height - EDGES
        }
        if (room >= cardHeight(titleLines = 2)) 2 else 1
    }

    /** The card reads better across when it has the width and stands above rows. */
    val broadCard = shape == Shape.Tall && !narrow

    private fun cardHeight(titleLines: Int): Float {
        val top = if (broadCard) line(28f) else 8f + line(12f) + line(28f)
        return 36f + top + line(16f) * titleLines + line(13f)
    }

    /** The height of a line of text. */
    private fun line(size: Float) = sp(size) * 1.28f

    private companion object {
        const val NARROW = 230f
        const val LOW = 110f
        const val HIGH = 250f

        /** The widget's padding, the space between rows, and between the card and the rows. */
        const val EDGES = 20f
        const val GAP = 3f
        const val CARD_GAP = 8f
        const val MOST_ROWS = 8
    }
}
