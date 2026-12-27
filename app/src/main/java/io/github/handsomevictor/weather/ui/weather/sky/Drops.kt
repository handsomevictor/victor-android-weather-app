package io.github.handsomevictor.weather.ui.weather.sky

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/**
 * Always the same number between 0 and 1 for the same two. Every drop, flake and star gets its place from this, so nothing about them has to
 * be remembered: where they are is a function of the time.
 */
internal fun scatter(index: Int, what: Int): Float {
    var bits = index * 374_761_393 + what * 668_265_263
    // The end of MurmurHash3. With less mixing, the height of a drop would say something about its place from left to right.
    bits = (bits xor (bits ushr 16)) * -2_048_144_789
    bits = (bits xor (bits ushr 13)) * -1_028_477_387
    bits = bits xor (bits ushr 16)
    return (bits and 0xFFFFFF) / 16_777_216f
}

/** Rain or snow at one distance. Sizes in dp, [speed] in dp in one second. */
internal class Layer(val count: Int, val speed: Float, val length: Float, val width: Float, val alpha: Float)

/** Far, in the middle and near. What is near is larger, faster and brighter. The counts are for the heaviest rain on a usual phone. */
internal val RAIN = listOf(
    Layer(count = 300, speed = 620f, length = 16f, width = 1f, alpha = 0.3f),
    Layer(count = 170, speed = 900f, length = 27f, width = 1.3f, alpha = 0.42f),
    Layer(count = 64, speed = 1_250f, length = 46f, width = 1.9f, alpha = 0.5f),
)

/** For snow, the length is how far a flake swings to the sides. */
internal val SNOW = listOf(
    Layer(count = 300, speed = 36f, length = 7f, width = 2.2f, alpha = 0.55f),
    Layer(count = 160, speed = 58f, length = 11f, width = 3.8f, alpha = 0.72f),
    Layer(count = 60, speed = 90f, length = 17f, width = 6.2f, alpha = 0.85f),
)

/**
 * So many drops there are for an area of [width] x [height] dp.
 *
 * @param drift how far one goes to the side while it falls by one dp. Then a part of them is beside the page.
 */
internal fun Layer.countOn(width: Float, height: Float, strength: Float, drift: Float = 0f): Int =
    (count * strength.coerceIn(0f, 1f) * (width + abs(drift) * height) * height / USUAL_AREA).toInt().coerceAtMost(4 * count)

/**
 * Writes one line for every drop into [lines]: x and y of its upper and of its lower end.
 *
 * @param density pixels in one dp. The width and the height are in pixels.
 * @param slant how far a drop moves to the side while it falls by one pixel.
 */
internal fun Layer.rain(lines: FloatArray, count: Int, seconds: Double, width: Float, height: Float, density: Float, slant: Float) {
    val long = length * density
    val way = height + long
    val rounds = speed * density / way
    // Also the drops that come in from the side have to begin somewhere.
    val room = slant * height
    for (drop in 0 until count) {
        val round = seconds * rounds * (0.85f + 0.3f * scatter(drop, 1)) + scatter(drop, 2)
        val number = floor(round).toInt()
        val bottom = (round - number).toFloat() * way
        val x = scatter(drop, 3 + number) * (width + abs(room)) - maxOf(room, 0f) + bottom * slant
        lines[4 * drop] = x - long * slant
        lines[4 * drop + 1] = bottom - long
        lines[4 * drop + 2] = x
        lines[4 * drop + 3] = bottom
    }
}

/** Writes x and y of every flake into [points]. */
internal fun Layer.snow(points: FloatArray, count: Int, seconds: Double, width: Float, height: Float, density: Float, wind: Float) {
    val size = this.width * density
    val way = height + 2 * size
    val rounds = speed * density / way
    val room = wind * WIND_ON_SNOW * height
    for (flake in 0 until count) {
        val round = seconds * rounds * (0.8f + 0.4f * scatter(flake, 1)) + scatter(flake, 2)
        val number = floor(round).toInt()
        val y = (round - number).toFloat() * way - size
        val swing = sin(2 * PI * (seconds * (0.12f + 0.1f * scatter(flake, 5)) + scatter(flake, 6))).toFloat() * length * density
        points[2 * flake] = scatter(flake, 7 + number) * (width + abs(room)) - maxOf(room, 0f) + y / height * room + swing
        points[2 * flake + 1] = y
    }
}

/** A drop that has hit something. [age] goes from 0 to 1. */
internal class Splash(val x: Float, val age: Float, val reach: Float)

/** The small splashes on the upper edge of a card that is [width] pixels wide. */
internal inline fun splashes(count: Int, seconds: Double, width: Float, draw: (Splash) -> Unit) {
    for (splash in 0 until count) {
        val round = seconds / SPLASH_SECONDS * (0.8f + 0.4f * scatter(splash, 11)) + scatter(splash, 12)
        val number = floor(round).toInt()
        draw(Splash(scatter(splash, 13 + number) * width, (round - number).toFloat(), 0.5f + 0.5f * scatter(splash, 14 + number)))
    }
}

/**
 * How bright a flash of lightning is at this time, from 0 to 1. A flash is followed by a weaker one, and then nothing happens for many
 * seconds: more than three flashes in one second can harm people.
 */
internal fun lightning(seconds: Double): Float {
    val since = (seconds - lastLightning(seconds)).toFloat()
    if (since < 0) return 0f
    fun flash(start: Float, fades: Float) = if (since < start) 0f else maxOf(0f, 1 - (since - start) / fades)
    return maxOf(flash(0f, 0.28f), 0.6f * flash(0.4f, 0.5f))
}

/** When the last flash began. Later than [seconds] when the one of this time is still to come. */
internal fun lastLightning(seconds: Double): Double {
    val number = floor(seconds / LIGHTNING_SECONDS).toInt()
    return number * LIGHTNING_SECONDS + scatter(number, 21) * (LIGHTNING_SECONDS - 3)
}

/** Which of the shooting stars is on its way, and how far, from 0 to 1. Null most of the time. */
internal fun shootingStar(seconds: Double): Pair<Int, Float>? {
    val number = floor(seconds / SHOOTING_STAR_SECONDS).toInt()
    val start = number * SHOOTING_STAR_SECONDS + scatter(number, 23) * (SHOOTING_STAR_SECONDS - 2)
    val way = ((seconds - start) / 0.8).toFloat()
    return if (way in 0f..1f) number to way else null
}

private const val USUAL_AREA = 411f * 900f
internal const val WIND_ON_SNOW = 0.45f
internal const val SPLASH_SECONDS = 0.45f
internal const val LIGHTNING_SECONDS = 9.0
internal const val SHOOTING_STAR_SECONDS = 17.0
