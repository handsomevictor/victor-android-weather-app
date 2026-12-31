package io.github.handsomevictor.weather.widget

import android.graphics.Typeface
import io.github.handsomevictor.weather.domain.HoursGeometry

/**
 * Where letters and digits stand on a widget, in dp. The picture of the sky keeps its drops and stars away from there.
 *
 * @param hours what is drawn into the box of the hours.
 */
internal fun WidgetPlan.textBoxes(texts: WidgetTexts, hours: Pair<HoursGeometry, HourTexts>?): List<Box> = buildList {
    val whole = this@textBoxes.size.width
    val isPanel = shape == WidgetPlan.Shape.Panel
    fun line(left: Float, baseline: Float, width: Float, size: Float) = add(Box(left, baseline - ABOVE * size, width, (ABOVE + BELOW) * size))
    fun text(text: String?, place: TextPlace?, face: Typeface = Type.REGULAR, atEnd: Boolean = false) {
        if (text == null || place == null) return
        val width = Type.width(text, place.size, face)
        line(if (atEnd) whole - place.edge - width else place.edge, place.baseline, width, place.size)
    }
    text("00:00", time, Type.LIGHT)
    text(texts.date, date)
    text(texts.temperature, temperature, Type.LIGHT, atEnd = isPanel)
    text(texts.condition, condition, Type.MEDIUM, atEnd = isPanel)
    text(texts.range, range, atEnd = isPanel)
    place?.let { text(it.text, it.at, atEnd = true) }

    facts?.run {
        for ((n, row) in rows.withIndex()) {
            val widths = row.map { it.width(size) }
            // All spaces between them are equally wide.
            val space = if (row.size > 1) (box.width - widths.sum()) / (row.size - 1) else 0f
            for ((i, width) in widths.withIndex()) add(Box(box.left + widths.take(i).sum() + i * space, box.top + n * lineHeight, width, lineHeight))
        }
    }

    val picture = this@textBoxes.hours
    if (picture != null && hours != null) {
        val (geometry, words) = hours
        fun hour(text: String?, left: Float, baseline: Float?, size: Float, before: Float = 0f) {
            if (text == null || baseline == null) return
            line(picture.left + left, picture.top + baseline, before + Type.width(text, size, Type.MEDIUM), size)
        }
        fun inTheMiddle(text: String?, middle: Float, baseline: Float?, size: Float) = hour(text, middle - Type.width(text.orEmpty(), size, Type.MEDIUM) / 2, baseline, size)
        for ((i, x) in geometry.columns.withIndex()) {
            inTheMiddle(words.numbers[i], x, geometry.numbers[i], geometry.numberSize)
            geometry.chances[i]?.run { hour(words.chances[i], start, baseline, geometry.chanceSize, before = if (drop == null) 0f else HoursPicture.DROP * geometry.textScale) }
            inTheMiddle(words.labels[i], x, geometry.labels, geometry.labelSize)
        }
    }

    days?.run {
        val height = 1.4f * size
        val numbers = 2 * column + if (range == null) DAY_SPACE else range + 2 * DAY_SPACE
        for (row in 0 until count) {
            val top = box.top + (row + 0.5f) * rowHeight - height / 2
            val right = box.left + box.width
            add(Box(box.left, top, nameWidth, height))
            if (hasChance) texts.days[row].chance?.let { add(Box(box.left + nameWidth + DAY_ICON_PLACE, top, DAY_DROP_PLACE + Type.width(it, size, Type.REGULAR), height)) }
            // The bar between the two temperatures too.
            add(Box(right - numbers, top, numbers, height))
        }
    }
}

/** From the line on which letters stand to their upper and lower ends, as parts of their size. Chinese ones are the highest. */
private const val ABOVE = 0.88f
private const val BELOW = 0.22f
