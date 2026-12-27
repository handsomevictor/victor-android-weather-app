package io.github.handsomevictor.weather.widget

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.annotation.ColorInt
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import io.github.handsomevictor.weather.domain.WeatherCondition
import io.github.handsomevictor.weather.domain.WeatherCondition.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the icons on a widget are painted with. */
data class IconColors(
    @param:ColorInt val sunTop: Int,
    @param:ColorInt val sun: Int,
    @param:ColorInt val moon: Int,
    @param:ColorInt val cloudTop: Int,
    @param:ColorInt val cloud: Int,
    @param:ColorInt val cloudBehind: Int,
    @param:ColorInt val drop: Int,
    @param:ColorInt val flake: Int,
    @param:ColorInt val bolt: Int,
) {
    companion object {
        /** Everything in one colour, for old data. */
        fun plain(@ColorInt color: Int, @ColorInt behind: Int) = IconColors(color, color, color, color, color, behind, color, color, color)
    }
}

/**
 * The icons of the app (`ic_weather_*`) with the same shapes, but filled and in colour. On a picture of a sky, thin lines in one colour are
 * hard to see. Where one thing is in front of another one, there is a small gap between them, so they work on every background.
 */
class WeatherIcons(private val colors: IconColors) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun bitmap(condition: WeatherCondition, isDay: Boolean, size: Float, density: Float): Bitmap {
        val pixels = (size * density).roundToInt().coerceAtLeast(1)
        return createBitmap(pixels, pixels).also {
            it.density = (density * 160).roundToInt()
            draw(Canvas(it), condition, isDay, 0f, 0f, pixels.toFloat())
        }
    }

    fun draw(canvas: Canvas, condition: WeatherCondition, isDay: Boolean, left: Float, top: Float, size: Float) = canvas.run {
        val layer = saveLayer(left, top, left + size, top + size, null)
        translate(left, top)
        scale(size / 24, size / 24)
        when (condition) {
            Clear -> if (isDay) sun(12f, 12f, 5.1f) else moon(1f, 12f, 12f)
            MostlyClear, PartlyCloudy -> partlyCloudy(isDay)
            Overcast -> {
                cloud(5.6f, 0.4f, scale = 0.74f, behind = true)
                frontCloud(-0.4f, 4f)
            }
            Fog -> fog()
            Drizzle, LightRain -> {
                cloud(0f, -0.6f)
                for (x in listOf(8.2f, 12.2f, 16.2f)) fall(x, 18.2f, 0.6f, 2.1f)
            }
            Rain, HeavyRain -> {
                cloud(0f, -1.4f)
                for (x in listOf(8f, 12.2f, 16.4f)) fall(x, 16.9f, 1.5f, 4.3f)
            }
            FreezingRain -> {
                cloud(0f, -1.4f)
                fall(8f, 17f, 1.3f, 3.8f)
                fall(16.4f, 17f, 1.3f, 3.8f)
                flakes(listOf(12f to 19f))
            }
            LightSnow, Snow, HeavySnow -> {
                cloud(0f, -1.4f)
                flakes(listOf(7.8f to 17.6f, 12f to 17.6f, 16.2f to 17.6f, 9.9f to 21f, 14.1f to 21f))
            }
            Thunderstorm, ThunderstormWithHail -> {
                cloud(0f, -1.4f)
                clear(BOLT)
                fill(colors.bolt)
                drawPath(BOLT, pen)
                fall(7.2f, 17f, 1.1f, 3f)
                if (condition == Thunderstorm) fall(17.6f, 17f, 1.1f, 3f) else flakes(listOf(17f to 19f))
            }
        }
        restoreToCount(layer)
    }

    private fun Canvas.partlyCloudy(isDay: Boolean) {
        // The cloud would leave only small pieces of the other rays.
        if (isDay) sun(8.9f, 8.4f, 3.9f, rays = 4..7) else moon(0.72f, 8.4f, 7.8f)
        frontCloud(1.6f, 5.4f, scale = 0.92f)
    }

    /** With a gap around it. */
    private fun Canvas.frontCloud(x: Float, y: Float, scale: Float = 1f) = withSave {
        place(x, y, scale)
        clear(CLOUD)
        cloudHere(behind = false)
    }

    private fun Canvas.cloud(x: Float, y: Float, scale: Float = 1f, behind: Boolean = false) = withSave {
        place(x, y, scale)
        cloudHere(behind)
    }

    private fun Canvas.place(x: Float, y: Float, scale: Float) {
        translate(x, y)
        scale(scale, scale)
    }

    private fun Canvas.cloudHere(behind: Boolean) {
        if (behind) fill(colors.cloudBehind) else fill(colors.cloudTop, colors.cloud, 4f, 15.4f)
        drawPath(CLOUD, pen)
    }

    /** @param rays 0 is the one to the right, and then clockwise. */
    private fun Canvas.sun(x: Float, y: Float, radius: Float, rays: IntRange = 0..7) {
        fill(colors.sunTop, colors.sun, y - radius, y + radius)
        drawCircle(x, y, radius, pen)
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = 1.7f
        val near = radius + 2.5f
        for (ray in rays) {
            val (dx, dy) = (ray * PI / 4).let { cos(it).toFloat() to sin(it).toFloat() }
            drawLine(x + dx * near, y + dy * near, x + dx * (near + 1.4f), y + dy * (near + 1.4f), pen)
        }
    }

    private fun Canvas.moon(scale: Float, x: Float, y: Float) = withSave {
        translate(x - 12 * scale, y - 12 * scale)
        scale(scale, scale)
        fill(colors.moon)
        drawPath(MOON, pen)
    }

    private fun Canvas.fog() {
        withClip(0f, 0f, 24f, 12.6f) { cloud(0f, -1f) }
        pen.shader = null
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = 1.9f
        for ((y, from, to) in listOf(Triple(15.2f, 3.6f, 20f), Triple(18.4f, 6f, 18f), Triple(21.6f, 9f, 15f))) {
            pen.color = colors.cloud
            drawLine(from, y, to, y, pen)
        }
    }

    /** A drop that falls to the left. */
    private fun Canvas.fall(x: Float, y: Float, aside: Float, down: Float) {
        pen.shader = null
        pen.color = colors.drop
        pen.style = Paint.Style.STROKE
        pen.strokeWidth = 2f
        drawLine(x, y, x - aside, y + down, pen)
    }

    private fun Canvas.flakes(places: List<Pair<Float, Float>>) {
        fill(colors.flake)
        for ((x, y) in places) drawCircle(x, y, 1.25f, pen)
    }

    private fun Canvas.clear(path: Path) {
        pen.shader = null
        pen.style = Paint.Style.FILL_AND_STROKE
        pen.strokeWidth = 3f
        pen.blendMode = BlendMode.CLEAR
        drawPath(path, pen)
        pen.blendMode = null
    }

    private fun fill(@ColorInt color: Int) {
        pen.style = Paint.Style.FILL
        pen.shader = null
        pen.color = color
    }

    private fun fill(@ColorInt top: Int, @ColorInt bottom: Int, from: Float, to: Float) {
        fill(top)
        pen.shader = LinearGradient(0f, from, 0f, to, top, bottom, Shader.TileMode.CLAMP)
    }

    companion object {
        /** The part at the left of an icon that is empty. Without it, icons and texts below each other do not seem to begin at the same line. */
        fun emptyLeft(condition: WeatherCondition?, isDay: Boolean): Float =
            if (isDay && (condition == MostlyClear || condition == PartlyCloudy)) 0.01f else 0.1f

        private val CLOUD: Path = PathParser.createPathFromPathData("M7 15.4a4.4 4.4 0 0 1 .3-8.8 5.4 5.4 0 0 1 10.2 1.3A3.9 3.9 0 0 1 17 15.4H7z")
        private val MOON: Path = PathParser.createPathFromPathData("M20.6 14.6A9 9 0 1 1 9.4 3.4a7.3 7.3 0 0 0 11.2 11.2z")
        private val BOLT: Path = PathParser.createPathFromPathData("M13.4 10.6L8.8 17.2h3.1L10.6 22.4l5.2-7.2h-3.2z")
    }
}
