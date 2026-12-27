package io.github.handsomevictor.weather.ui.weather.sky

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import kotlin.math.hypot

/** What the sky has to know about the page in front of it. All of it in pixels, and only asked while drawing: it changes while the page scrolls. */
internal interface InFront {
    /** So far down texts can stand on the sky, and those that begin at the left so far to the right. */
    val textEnd: Float get() = 0f
    val textRight: Float get() = 0f

    /** The upper right corner of the texts beside the buttons. No other text is as close to the sun. */
    val textCorner: Offset get() = Offset.Zero

    /** Adds the texts and buttons that stand on the sky: where they are now, or [everywhere] they stand when the page does not move. */
    fun addTexts(places: TextPlaces, everywhere: Boolean) {}

    /** Its place on a sky of this size. Rain splashes on it, and snow stays there. */
    fun firstCard(size: Size): Rect = Rect.Zero
}

/**
 * Where texts and buttons stand on the sky. Whatever falls or shines gets weak there: a white flake behind a white letter makes it hard to
 * read. Filled again in every frame, so it keeps its memory.
 */
internal class TextPlaces {
    private var sides = FloatArray(4 * 12)
    private var count = 0

    fun clear() {
        count = 0
    }

    fun add(left: Float, top: Float, right: Float, bottom: Float) {
        if (right <= left || bottom <= top) return
        if (sides.size < 4 * (count + 1)) sides = sides.copyOf(2 * sides.size)
        sides[4 * count] = left
        sides[4 * count + 1] = top
        sides[4 * count + 2] = right
        sides[4 * count + 3] = bottom
        count++
    }

    /** All that is here already, so many pixels to the right. */
    fun moveBy(x: Float) {
        for (place in 0 until count) {
            sides[4 * place] += x
            sides[4 * place + 2] += x
        }
    }

    /** 1 for a line between these two points that is closer than [margin] to a text, 0 for one that is [reach] further away. */
    fun nearness(x1: Float, y1: Float, x2: Float, y2: Float, margin: Float, reach: Float): Float {
        val (left, right) = minOf(x1, x2) to maxOf(x1, x2)
        val (top, bottom) = minOf(y1, y2) to maxOf(y1, y2)
        var closest = margin + reach
        for (place in 0 until count) {
            val aside = maxOf(sides[4 * place] - right, left - sides[4 * place + 2], 0f)
            val apart = maxOf(sides[4 * place + 1] - bottom, top - sides[4 * place + 3], 0f)
            if (aside < closest && apart < closest) closest = minOf(closest, hypot(aside, apart))
        }
        return (1 - (closest - margin) / reach).coerceAtMost(1f)
    }

    fun addTo(path: Path, margin: Float) {
        for (place in 0 until count) {
            path.addRect(Rect(sides[4 * place] - margin, sides[4 * place + 1] - margin, sides[4 * place + 2] + margin, sides[4 * place + 3] + margin))
        }
    }
}
