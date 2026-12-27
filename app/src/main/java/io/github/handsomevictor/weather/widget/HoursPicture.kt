package io.github.handsomevictor.weather.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.Shader
import android.graphics.Typeface
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import io.github.handsomevictor.weather.domain.ChancePlace
import io.github.handsomevictor.weather.domain.ChartHour
import io.github.handsomevictor.weather.domain.HoursGeometry
import kotlin.math.roundToInt

/** The texts of the hours, one for every column. */
internal class HourTexts(val numbers: List<String?>, val chances: List<String?>, val labels: List<String>)

/** Paints the next hours in the exact number of pixels that the widget has for them. */
internal class HoursPicture(
    private val geometry: HoursGeometry,
    private val hours: List<WidgetHour>,
    private val texts: HourTexts,
    private val palette: WidgetPalette,
) {
    // The canvas is scaled. Otherwise the width of a text would be rounded to whole dp.
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)

    fun draw(density: Float): Bitmap = picture(density) {
        line()
        bars()
        val icons = WeatherIcons(palette.icons)
        for ((x, hour) in geometry.columns.zip(hours)) {
            val condition = hour.condition ?: continue
            icons.draw(this, condition, hour.isDay, x - geometry.iconSize / 2, geometry.iconTop, geometry.iconSize)
        }
        for ((i, x) in geometry.columns.withIndex()) {
            text(texts.numbers[i], x, geometry.numbers[i], geometry.numberSize, Type.MEDIUM, palette.text)
            chance(i)
            text(texts.labels[i], x, geometry.labels, geometry.labelSize, if (i == 0) Type.MEDIUM else Type.REGULAR, if (i == 0) palette.text else palette.softText)
        }
    }

    /** What is there before the first weather has come: the same places, but empty. */
    fun drawSkeleton(density: Float): Bitmap = picture(density) {
        pen.color = palette.skeleton
        fun block(x: Float, baseline: Float, width: Float, size: Float) {
            val height = size * HoursGeometry.DIGITS
            drawRoundRect(x - width / 2, baseline - height, x + width / 2, baseline, height / 2, height / 2, pen)
        }
        for ((i, x) in geometry.columns.withIndex()) {
            geometry.numbers[i]?.let { block(x, it, 18f, geometry.numberSize) }
            drawCircle(x, geometry.iconTop + geometry.iconSize / 2, geometry.iconSize * 0.42f, pen)
            block(x, geometry.labels, 22f, geometry.labelSize)
        }
    }

    private fun picture(density: Float, draw: Canvas.() -> Unit): Bitmap {
        val bitmap = createBitmap((geometry.width * density).roundToInt().coerceAtLeast(1), (geometry.height * density).roundToInt().coerceAtLeast(1))
        bitmap.density = (density * 160).roundToInt()
        Canvas(bitmap).run {
            scale(density, density)
            draw()
        }
        return bitmap
    }

    private fun Canvas.line() {
        val parts = geometry.curve
        if (parts.isEmpty()) return
        val line = Path()
        val below = Path()
        for ((i, part) in parts.withIndex()) {
            if (i == 0 || parts[i - 1].x2 != part.x1) {
                line.moveTo(part.x1, part.y1)
                below.moveTo(part.x1, geometry.barsBottom)
                below.lineTo(part.x1, part.y1)
            }
            line.cubicTo(part.c1x, part.c1y, part.c2x, part.c2y, part.x2, part.y2)
            below.cubicTo(part.c1x, part.c1y, part.c2x, part.c2y, part.x2, part.y2)
            if (parts.getOrNull(i + 1)?.x1 != part.x2) {
                below.lineTo(part.x2, geometry.barsBottom)
                below.close()
            }
        }
        // It fades out below the line and also at both ends, where the area would have an edge.
        val top = parts.minOf { minOf(it.y1, it.y2) }
        val (first, last) = parts.first().x1 to parts.last().x2
        val fade = (FADE / (last - first)).coerceAtMost(0.4f)
        val down = LinearGradient(0f, top, 0f, geometry.barsBottom, palette.area.withAlpha(1f), palette.area.withAlpha(0f), Shader.TileMode.CLAMP)
        val across = LinearGradient(
            first, 0f, last, 0f, intArrayOf(CLEAR, OPAQUE, OPAQUE, CLEAR), floatArrayOf(0f, fade, 1 - fade, 1f), Shader.TileMode.CLAMP,
        )
        pen.color = OPAQUE
        pen.shader = ComposeShader(down, across, PorterDuff.Mode.DST_IN)
        drawPath(below, pen)
        pen.shader = null

        pen.style = Paint.Style.STROKE
        pen.strokeWidth = LINE
        pen.strokeCap = Paint.Cap.ROUND
        pen.strokeJoin = Paint.Join.ROUND
        pen.color = palette.temperature
        drawPath(line, pen)
        pen.style = Paint.Style.FILL
        // Only this moment has a dot.
        val now = geometry.points.first() ?: return
        drawCircle(geometry.columns.first(), now, DOT, pen)
        pen.color = palette.text
        drawCircle(geometry.columns.first(), now, DOT - 1.6f, pen)
    }

    private fun Canvas.bars() {
        val half = geometry.barWidth / 2
        for ((x, top) in geometry.columns.zip(geometry.bars)) {
            if (top == null) continue
            pen.shader = LinearGradient(0f, geometry.bars.filterNotNull().min(), 0f, geometry.barsBottom, palette.rain, palette.rain.withAlpha(0.45f), Shader.TileMode.CLAMP)
            val round = minOf(3f, (geometry.barsBottom - top) / 2)
            drawRoundRect(x - half, top, x + half, geometry.barsBottom, round, round, pen)
        }
        pen.shader = null
    }

    private fun Canvas.chance(index: Int) {
        val text = texts.chances[index] ?: return
        val place = geometry.chances[index] ?: return
        val hour = hours[index].hour
        pen.textSize = geometry.chanceSize
        pen.typeface = faceOfChance(hour)
        pen.fontFeatureSettings = "tnum"
        pen.color = if (hour.staysDry) palette.softText else palette.chance
        drawText(text, place.start + if (place.drop == null) 0f else DROP * geometry.textScale, place.baseline, pen)
        if (place.drop == null) return
        val isEmpty = place.drop == ChancePlace.Drop.Empty
        pen.color = if (isEmpty) palette.softText else palette.rain
        withTranslation(place.start, place.baseline - geometry.chanceSize * HoursGeometry.DIGITS) {
            // As high as the digits.
            val size = geometry.chanceSize * HoursGeometry.DIGITS / DROP_HEIGHT
            scale(size, size)
            if (isEmpty) {
                pen.style = Paint.Style.STROKE
                pen.strokeWidth = OUTLINE
                pen.strokeJoin = Paint.Join.ROUND
                drawPath(EMPTY_DROP_SHAPE, pen)
                pen.style = Paint.Style.FILL
            } else {
                drawPath(DROP_SHAPE, pen)
            }
        }
    }

    private fun Canvas.text(text: String?, x: Float, baseline: Float?, size: Float, face: Typeface, @ColorInt color: Int) {
        if (text == null || baseline == null) return
        pen.color = color
        pen.textSize = size
        pen.typeface = face
        pen.fontFeatureSettings = "tnum"
        // The degree sign hangs beside the number, which stands in the middle.
        val width = pen.measureText(text)
        val start = (x - (if (text.endsWith('°')) pen.measureText(text.dropLast(1)) + 0.3f * (width - pen.measureText(text.dropLast(1))) else width) / 2)
        drawText(text, start.coerceIn(0f, (geometry.width - width).coerceAtLeast(0f)), baseline, pen)
    }

    companion object {
        /** The drop before a percentage with the space after it, in dp. It says what the percentages are about. */
        const val DROP = 7.5f

        private val ChartHour.staysDry get() = probability == 0

        /** "0%" has thinner letters, so that the hours in which it can rain stand out. */
        fun faceOfChance(hour: ChartHour): Typeface = if (hour.staysDry) Type.REGULAR else Type.MEDIUM

        /** The same as ic_drop_small, from its left and upper end. */
        private val DROP_SHAPE: Path = PathParser.createPathFromPathData("M7.5 0s7.5 7.6 7.5 13.2a7.5 7.5 0 0 1-15 0C0 7.6 7.5 0 7.5 0z")
        private const val DROP_HEIGHT = 20.7f

        /** The same as ic_drop_empty_small. */
        private val EMPTY_DROP_SHAPE: Path = PathParser.createPathFromPathData("M7.5 1.7s6.4 6.8 6.4 11.6a6.4 6.4 0 0 1-12.8 0C1.1 8.5 7.5 1.7 7.5 1.7z")
        private const val OUTLINE = 2.4f

        private const val LINE = 2.25f
        private const val DOT = 4f

        /** So wide the area below the line fades out at both ends. */
        private const val FADE = 40f
        private const val OPAQUE = 0xFF shl 24
        private const val CLEAR = 0
        private fun Int.withAlpha(alpha: Float): Int = ColorUtils.setAlphaComponent(this, (ushr(24) * alpha).roundToInt())
    }
}
