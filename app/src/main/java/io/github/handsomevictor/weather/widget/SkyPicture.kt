package io.github.handsomevictor.weather.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import io.github.handsomevictor.weather.domain.Sky
import io.github.handsomevictor.weather.ui.weather.sky.Layer
import io.github.handsomevictor.weather.ui.weather.sky.RAIN
import io.github.handsomevictor.weather.ui.weather.sky.SNOW
import io.github.handsomevictor.weather.ui.weather.sky.SkyColors
import io.github.handsomevictor.weather.ui.weather.sky.Stops
import io.github.handsomevictor.weather.ui.weather.sky.countOn
import io.github.handsomevictor.weather.ui.weather.sky.rain
import io.github.handsomevictor.weather.ui.weather.sky.scatter
import io.github.handsomevictor.weather.ui.weather.sky.smooth
import io.github.handsomevictor.weather.ui.weather.sky.snow
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The sky of the app as a still picture, for the background of a widget: the same colours, clouds, sun, stars, rain and snow, see SkyBackground.kt
 * and CloudShader.kt. A widget cannot run a shader, so the processor computes the clouds, in a very small picture. They have no edges, so nobody
 * sees that it is enlarged.
 *
 * Texts stand everywhere on a widget. So no pixel is brighter than white texts allow. And nothing thin runs through letters and digits: a drop
 * that stands still there looks like a scratch, and a star like a dot of the text.
 *
 * @param neutral the sky behind old data.
 */
internal class SkyPicture(private val colors: SkyColors, private val neutral: Stops) {
    /**
     * @param sky null for the neutral one.
     * @param width of the widget in dp.
     * @param fine pixels of the picture in one dp. Android enlarges it.
     * @param letters where texts stand, in dp.
     */
    fun draw(sky: Sky?, width: Float, height: Float, fine: Float = FINE, letters: List<Box> = emptyList()): Bitmap {
        val bitmap = createBitmap((width * fine).roundToInt().coerceAtLeast(1), (height * fine).roundToInt().coerceAtLeast(1))
        val canvas = Canvas(bitmap)
        canvas.scale(bitmap.width / width, bitmap.height / height)
        val air = air(sky, width, height)
        canvas.drawBitmap(air, null, RectF(0f, 0f, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        if (sky != null) {
            canvas.stars(sky, width, height, letters)
            canvas.falling(sky, width, height, letters)
            bitmap.dim(BRIGHTEST)
        }
        return bitmap
    }

    /** The colours of the air with the sun, clouds and fog. */
    private fun air(sky: Sky?, width: Float, height: Float): Bitmap {
        val columns = ceil(width / COARSE).toInt().coerceAtLeast(2)
        val rows = ceil(height / COARSE).toInt().coerceAtLeast(2)
        val stops = if (sky == null) neutral else colors.of(sky)
        val shader = sky?.let { CloudPixels(it, colors, stops, width) }
        // What falls has to be brighter than the sky behind it.
        val brightest = if (sky != null && (sky.rain > 0 || sky.snow > 0)) BEHIND_DROPS else SKY
        // The lowest part of the sky is too bright for texts, so it is left out. Only the evening has its colour there.
        val shown = SHOWN + (SHOWN_AT_SUNSET - SHOWN) * (sky?.twilight ?: 0f)
        val pixels = IntArray(columns * rows)
        val color = FloatArray(3)
        for (row in 0 until rows) {
            val down = shown * row / (rows - 1)
            val (from, to, part) = if (down < 0.45f) Triple(stops.top, stops.middle, down / 0.45f) else Triple(stops.middle, stops.bottom, (down - 0.45f) / 0.55f)
            for (column in 0 until columns) {
                color[0] = from.red + (to.red - from.red) * part
                color[1] = from.green + (to.green - from.green) * part
                color[2] = from.blue + (to.blue - from.blue) * part
                shader?.paint(color, (column + 0.5f) * width / columns, (row + 0.5f) * height / rows)
                darken(color, brightest)
                // A little noise instead of steps between two colours that are almost the same.
                val noise = scatter(row * columns + column, 51)
                pixels[row * columns + column] = OPAQUE or (byte(color[0], noise) shl 16) or (byte(color[1], noise) shl 8) or byte(color[2], noise)
            }
        }
        return Bitmap.createBitmap(pixels, columns, rows, Bitmap.Config.ARGB_8888)
    }

    private fun byte(value: Float, noise: Float) = (value * 255 + noise).toInt().coerceIn(0, 255)

    /** Whether something between these two points comes close to a text. */
    private fun List<Box>.touch(x1: Float, y1: Float, x2: Float, y2: Float) = any {
        max(x1, x2) > it.left - AROUND_LETTERS && min(x1, x2) < it.left + it.width + AROUND_LETTERS &&
            max(y1, y2) > it.top - AROUND_LETTERS && min(y1, y2) < it.bottom + AROUND_LETTERS
    }

    private fun Canvas.stars(sky: Sky, width: Float, height: Float, letters: List<Box>) {
        val strength = (1 - sky.daylight) * (1 - smooth(0.2f, 0.95f, sky.clouds)) * (1 - sky.fog) * (1 - 0.7f * sky.twilight)
        if (strength <= 0) return
        val pen = Paint(Paint.ANTI_ALIAS_FLAG)
        for (star in 0 until (width * height / STAR_AREA).toInt()) {
            // The lower ones are weaker, as in the haze above a city.
            val x = scatter(star, 31) * width
            val y = scatter(star, 32) * height
            if (letters.touch(x, y, x, y)) continue
            pen.color = colors.star.copy(alpha = strength * (0.25f + 0.65f * scatter(star, 34)) * (1 - 0.6f * y / height)).toArgb()
            drawCircle(x, y, 0.55f + 0.5f * scatter(star, 33) * scatter(star, 35), pen)
        }
    }

    private fun Canvas.falling(sky: Sky, width: Float, height: Float, letters: List<Box>) {
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        val slant = 0.35f * sky.wind
        /** @param size numbers for one of them: the places of one or two points. */
        fun paint(layer: Layer, color: Color, places: FloatArray, size: Int, draw: (FloatArray) -> Unit) {
            pen.strokeWidth = layer.width
            pen.color = color.copy(alpha = layer.alpha).toArgb()
            val free = places.toList().chunked(size).filterNot { letters.touch(it[0], it[1], it[size - 2], it[size - 1]) }
            draw(free.flatten().toFloatArray())
        }
        if (sky.rain > 0) for (layer in RAIN) {
            val count = layer.countOn(width, height, 0.3f + 0.5f * sky.rain, slant)
            paint(layer, colors.rain, FloatArray(4 * count).also { layer.rain(it, count, MOMENT, width, height, 1f, slant) }, size = 4) { drawLines(it, pen) }
        }
        // The nearest flakes are so large that they would look like drops of water on the widget.
        if (sky.snow > 0) for (layer in SNOW.dropLast(1)) {
            val count = layer.countOn(width, height, 0.25f + 0.5f * sky.snow, sky.wind)
            paint(layer, colors.snow, FloatArray(2 * count).also { layer.snow(it, count, MOMENT, width, height, 1f, sky.wind) }, size = 2) { drawPoints(it, pen) }
        }
    }

    /** What is brighter than [brightest] gets darker, in the same colour. */
    private fun Bitmap.dim(brightest: Float) {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        for (i in pixels.indices) {
            val color = pixels[i]
            val bright = luminance(LINEAR[color shr 16 and 255], LINEAR[color shr 8 and 255], LINEAR[color and 255])
            if (bright <= brightest) continue
            fun less(shift: Int, tint: Float) = ((color shr shift and 255) * (brightest / bright).pow(tint)).toInt().coerceAtMost(255) shl shift
            pixels[i] = OPAQUE or less(16, LESS_RED) or less(8, LESS_GREEN) or less(0, LESS_BLUE)
        }
        setPixels(pixels, 0, width, 0, 0, width, height)
    }

    /** Bright colours come closer to [brightest], but do not reach it. So a cloud keeps its shape. */
    private fun darken(color: FloatArray, brightest: Float) {
        fun linear(value: Float) = LINEAR[(value * 255).toInt().coerceIn(0, 255)]
        val bright = luminance(linear(color[0]), linear(color[1]), linear(color[2]))
        val free = 0.6f * brightest
        if (bright <= free) return
        val wanted = free + (brightest - free) * (1 - exp(-(bright - free) / (brightest - free)))
        color[0] *= (wanted / bright).pow(LESS_RED)
        color[1] *= (wanted / bright).pow(LESS_GREEN)
        color[2] *= (wanted / bright).pow(LESS_BLUE)
    }

    companion object {
        /** Pixels in one dp. Enough for a drop of rain, which is not sharp in reality either. */
        const val FINE = 1.5f

        /** So many dp are one pixel of the clouds. */
        private const val COARSE = 3f

        /** How much of the sky is seen, from its top. */
        private const val SHOWN = 0.62f
        private const val SHOWN_AT_SUNSET = 0.85f

        // The brightest places as relative luminance. White on 0.12 has a contrast of 6. That is more than necessary, because the picture of the hours lies on it too.
        const val SKY = 0.115f
        const val BEHIND_DROPS = 0.078f
        const val BRIGHTEST = 0.12f

        // A colour is a power of its brightness, usually 1 / 2.2 for all three. With less red and more blue, a white cloud in the shade looks like
        // the evening and not like dirt.
        private const val LESS_RED = 0.55f
        private const val LESS_GREEN = 0.455f
        private const val LESS_BLUE = 0.31f

        /** One star in so many square dp. */
        private const val STAR_AREA = 1_500f

        /** Between a text and the next drop, flake or star, in dp. */
        private const val AROUND_LETTERS = 2f

        /** Drops and flakes are where they are in the app after so many seconds. */
        private const val MOMENT = 100.0
        private const val OPAQUE = 0xFF shl 24

        private val LINEAR = FloatArray(256) { i -> (i / 255f).let { if (it <= 0.04045f) it / 12.92f else ((it + 0.055f) / 1.055f).pow(2.4f) } }
        private fun luminance(red: Float, green: Float, blue: Float) = 0.2126f * red + 0.7152f * green + 0.0722f * blue
    }
}

/** One pixel after the other what CLOUD_SHADER does. */
private class CloudPixels(private val sky: Sky, colors: SkyColors, stops: Stops, private val width: Float) {
    // All of this has to become so dark that white texts are readable. A white cloud would be grey then, and the light of the sun brown.
    // So they have more of the colour of the sky than in the app.
    private val bright = lerp(stops.bottom, colors.brightCloud(sky), 0.12f)
    private val dark = lerp(stops.middle, colors.darkCloud(sky), 0.5f)
    private val sunlight = lerp(stops.bottom, colors.sunlight(sky), 0.05f + 0.7f * sky.twilight)

    /** Quiet: most of the sky is behind texts. */
    private val thickness = 0.7f * (1 - 0.5f * sky.fog)
    private val sun =
        (sky.daylight * (1 - smooth(0.3f, 0.95f, sky.clouds)) + 0.7f * sky.twilight * (1 - sky.clouds)).coerceAtMost(1f) * (1 - sky.fog)

    fun paint(color: FloatArray, xDp: Float, yDp: Float) {
        if (sun > 0) sun(color, xDp, yDp)
        // Clouds have the same size on every widget.
        val x = xDp / PAGE
        val y = yDp / PAGE
        if (sky.clouds > 0) clouds(color, x, y)
        if (sky.fog > 0) {
            val bands = layers(x * 0.7f, y * 2.2f) * 0.6f + layers(x, y * 3.1f + 4) * 0.4f
            color.cover(bright, sky.fog * (0.18f + 0.42f * smooth(0.3f, 0.7f, bands)))
        }
    }

    /** Its light spreads from beyond the upper right corner. */
    private fun sun(color: FloatArray, x: Float, y: Float) {
        val across = x - SUN_X * width
        val down = y + SUN_ABOVE
        val far = hypot(across, down) / PAGE
        for ((reach, light) in SUN) {
            val way = far / reach
            val strength = when {
                way >= 1 -> continue
                way < 0.35f -> 1 - 0.58f * way / 0.35f
                else -> 0.42f * (1 - (way - 0.35f) / 0.65f)
            }
            color.lighten(sunlight, sun * light * strength)
        }
        val angle = atan2(down, across)
        val beams = noise(angle * 7, 15f) * noise(angle * 13 + 7, 11f)
        color.lighten(sunlight, sun * smooth(0.08f, 0.5f, beams) * 0.2f * exp(-far * 1.9f))
    }

    private fun clouds(color: FloatArray, x: Float, y: Float) {
        val px = x * 1.5f + PLACE
        val py = y * 2.7f + 3.1f
        val bendX = layers(px * 0.9f + 6f, py * 0.9f + 6f) * 0.9f
        val bendY = layers(px * 0.9f + 9.1f, py * 0.9f + 9.1f) * 0.9f
        val here = layers(px * 1.25f + bendX, py * 1.25f + bendY)
        val towardsLight = layers((px + 0.10f) * 1.25f + bendX, (py - 0.14f) * 1.25f + bendY)
        val density = smooth(0.74f - 0.52f * sky.clouds, 0.98f - 0.42f * sky.clouds, here)
        val lit = (0.55f + (here - towardsLight) * (3.4f - 1.3f * sky.clouds)).coerceIn(0f, 1f)
        val alpha = density * thickness * (0.72f + 0.28f * lit)
        color[0] = color[0] * (1 - alpha) + alpha * (dark.red + (bright.red - dark.red) * lit)
        color[1] = color[1] * (1 - alpha) + alpha * (dark.green + (bright.green - dark.green) * lit)
        color[2] = color[2] * (1 - alpha) + alpha * (dark.blue + (bright.blue - dark.blue) * lit)
    }

    private fun FloatArray.cover(with: Color, alpha: Float) {
        this[0] += (with.red - this[0]) * alpha
        this[1] += (with.green - this[1]) * alpha
        this[2] += (with.blue - this[2]) * alpha
    }

    /** As light does, see BlendMode.Screen. */
    private fun FloatArray.lighten(with: Color, strength: Float) {
        this[0] += (1 - this[0]) * with.red * strength
        this[1] += (1 - this[1]) * with.green * strength
        this[2] += (1 - this[2]) * with.blue * strength
    }

    private fun layers(x: Float, y: Float): Float {
        var a = x
        var b = y
        var value = 0f
        var weight = 0.5f
        repeat(4) {
            value += weight * noise(a, b)
            val turned = (0.8f * a - 0.6f * b) * 2.03f + 17.7f
            b = (0.6f * a + 0.8f * b) * 2.03f + 17.7f
            a = turned
            weight *= 0.5f
        }
        return value / 0.9375f
    }

    private fun noise(x: Float, y: Float): Float {
        val left = floor(x)
        val top = floor(y)
        fun soft(t: Float) = t * t * t * (t * (t * 6 - 15) + 10)
        val across = soft(x - left)
        val upper = hash(left, top).let { it + (hash(left + 1, top) - it) * across }
        val lower = hash(left, top + 1).let { it + (hash(left + 1, top + 1) - it) * across }
        return upper + (lower - upper) * soft(y - top)
    }

    private fun hash(x: Float, y: Float): Float = scatter(x.toInt() * 7_919 + y.toInt(), 71)

    private companion object {
        /** The usual width of a page of the app in dp. */
        const val PAGE = 411f

        /** The sun is above the upper right corner. */
        const val SUN_X = 0.86f
        const val SUN_ABOVE = 20f

        /** Which part of the clouds is seen. */
        const val PLACE = 1.6f

        /** How far its light reaches in widths of the page, and how strong it is, from the haze to the core. */
        val SUN = listOf(1.3f to 0.2f, 0.5f to 0.26f, 0.2f to 0.42f)
    }
}
