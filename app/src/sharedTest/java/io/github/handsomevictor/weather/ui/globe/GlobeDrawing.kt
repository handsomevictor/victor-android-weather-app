package io.github.handsomevictor.weather.ui.globe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeCamera
import io.github.handsomevictor.weather.domain.globe.GlobeView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws the globe and looks at the pixels. The graphics chip decides which place is drawn at a pixel, and [GlobeView] decides which
 * place is under a finger. Both must mean the same place.
 *
 * The same checks run on the computer (GlobeShaderTest) and on a phone (GlobeOnPhoneTest), because every graphics chip calculates in
 * its own way.
 */
internal class GlobeDrawing(private val compose: ComposeContentTestRule, private val context: Context) {
    private class Scene(
        val view: GlobeView, val lines: GlobeLines, val values: GlobeValues?, val colorful: Float, val density: Float,
        val painter: GlobePainter,
    )

    private val scene = mutableStateOf<Scene?>(null)
    private val openSea by lazy { GlobeLines(picture(LINES_WIDTH, LINES_HEIGHT) { _, _ -> 0 }, borders = null) }

    fun show() = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(1f)) {
            Canvas(Modifier.requiredSize(SIZE.dp).testTag("globe")) {
                val now = scene.value ?: return@Canvas
                drawRect(Color.White)
                with(now.painter) { draw(now.view, now.lines, now.values, now.colorful, opacity = 1f, now.density) }
            }
        }
    }

    private class Picture(val view: GlobeView, private val pixels: PixelMap) {
        operator fun get(x: Int, y: Int): Color = pixels[x.coerceIn(0, SIZE - 1), y.coerceIn(0, SIZE - 1)]

        /** The colour at a place. */
        fun at(latitude: Double, longitude: Double): Color {
            val position = view.positionOf(GeoPoint(latitude, longitude))
            check(position.height > 0) { "$latitude $longitude is behind the globe" }
            return get(position.x.toInt(), position.y.toInt())
        }
    }

    private fun draw(
        camera: GlobeCamera, values: GlobeValues?, lines: GlobeLines = openSea, colorful: Float = 1f, density: Float = 1f,
    ): Picture {
        val view = GlobeView(camera, SIZE / 2.0, SIZE / 2.0, RADIUS)
        scene.value = Scene(view, lines, values, colorful, density, GlobePainter(COLORS, GRAY))
        compose.waitForIdle()
        return Picture(view, compose.onNodeWithTag("globe").captureToImage().toPixelMap())
    }

    private fun picture(width: Int = VALUES_WIDTH, height: Int = VALUES_HEIGHT, pixel: (Int, Int) -> Int): GlobePicture {
        val bytes = ByteArray(width * height) { pixel(it % width, it / width).toByte() }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
        return GlobePicture(bitmap)
    }

    private fun values(pixel: (Int, Int) -> Int) = GlobeValues(picture(pixel = pixel), 1f, null, 0f)

    /** The middle of a pixel of the values. */
    private fun placeOf(column: Int, row: Int) = GeoPoint(90 - (row + 0.5) / 4, (column + 0.5) / 4 - 180)

    /** Light dots at known places, seen from everywhere. */
    fun aPlaceIsDrawnWhereAFingerFindsIt() {
        val dots = PLACES.map {
            ((it.longitude + 180) * 4 - 0.5).roundToInt().mod(VALUES_WIDTH) to ((90 - it.latitude) * 4 - 0.5).roundToInt()
        }
        val light = values { x, y ->
            if (dots.any { (column, row) -> abs((x - column + 720).mod(1440) - 720) <= columnsAt(row) && abs(y - row) <= 2 }) 255 else 0
        }
        var checked = 0
        for (camera in CAMERAS) {
            val picture = draw(camera, light)
            for ((column, row) in dots) {
                val expected = picture.view.positionOf(placeOf(column, row))
                if (expected.height < 0.4 || expected.x !in MARGIN..SIZE - MARGIN || expected.y !in MARGIN..SIZE - MARGIN) continue
                val (x, y) = picture.middleOfLight(expected.x, expected.y, reach = picture.view.radius * 0.03)
                    ?: error("$camera: nothing at $expected")
                val apart = hypot(x - expected.x, y - expected.y)
                assertTrue("$camera, ${placeOf(column, row)}: $apart pixels", apart < 0.6)
                checked++
            }
        }
        assertTrue("$checked", checked > 20)
    }

    /** The columns are close together near the poles. This many are as wide as 2 rows, so a dot has the same shape everywhere. */
    private fun columnsAt(row: Int) = 2 / cos(Math.toRadians(placeOf(0, row).latitude))

    private fun Picture.middleOfLight(x: Double, y: Double, reach: Double): Pair<Double, Double>? {
        var light = 0.0
        var sumX = 0.0
        var sumY = 0.0
        for (j in (y - reach).toInt()..(y + reach).toInt()) {
            for (i in (x - reach).toInt()..(x + reach).toInt()) {
                val color = this[i, j].red
                light += color
                sumX += color * (i + 0.5)
                sumY += color * (j + 0.5)
            }
        }
        return if (light < 5) null else sumX / light to sumY / light
    }

    /** A smooth value stays smooth over 180 degrees and at the poles. */
    fun thereIsNoSeam() {
        val smooth = values { x, y ->
            val (latitude, longitude) = placeOf(x, y)
            val (a, b) = Math.toRadians(latitude) to Math.toRadians(longitude)
            (127.5 + 120 * sin(a) * 0.5 + 120 * cos(a) * sin(b + 1) * 0.5).roundToInt()
        }
        val poles = listOf(GlobeCamera(90.0, 0.0), GlobeCamera(-90.0, 0.0))
        for (camera in poles + GlobeCamera(0.0, 180.0) + GlobeCamera(75.0, 178.0, zoom = 8.0)) {
            val picture = draw(camera, smooth)
            // Without the edge, which is darker on purpose.
            val radius = minOf(picture.view.radius * 0.6, SIZE / 2.0 - 2).toInt()
            var largest = 0f
            for (y in SIZE / 2 - radius until SIZE / 2 + radius) for (x in SIZE / 2 - radius until SIZE / 2 + radius) {
                if (hypot(x - SIZE / 2.0, y - SIZE / 2.0) > radius) continue
                largest = maxOf(largest, abs(picture[x, y].red - picture[x + 1, y].red), abs(picture[x, y].red - picture[x, y + 1].red))
            }
            assertTrue("$camera: $largest", largest < 0.02f)
        }
    }

    /** At 8x a pixel of the values is about 8 pixels wide. */
    fun thereAreNoBlocks() {
        // The sharpest edge that the values can have.
        val edge = values { x, _ -> if (x < 720) 0 else 255 }
        val picture = draw(GlobeCamera(0.0, 0.0, zoom = 8.0), edge)
        val row = List(SIZE) { picture[it, SIZE / 2].red }
        assertTrue(row.first() < 0.02f && row.last() > 0.98f)
        val steps = row.zipWithNext { a, b -> b - a }
        assertTrue("it only gets lighter", steps.all { it > -0.005f })
        assertTrue("the largest step is ${steps.max()}", steps.max() < 0.1f)
        assertTrue("no part of the edge is flat", steps.dropWhile { it < 0.01f }.takeWhile { it > 0f }.size >= 12)
    }

    /** Two pictures of the time and the ground, each with its share. */
    fun picturesAreMixed() {
        val (dark, light) = values { _, _ -> 51 }.before to values { _, _ -> 204 }.before
        fun gray(values: GlobeValues?, colorful: Float = 1f) =
            draw(GlobeCamera(0.0, 0.0), values, colorful = colorful)[SIZE / 2, SIZE / 2]
        assertEquals(0.2f, gray(GlobeValues(dark, 1f, null, 0f)).red, 0.01f)
        assertEquals(0.35f, gray(GlobeValues(dark, 0.75f, light, 0.25f)).red, 0.01f)
        assertEquals(0.8f, gray(GlobeValues(dark, 0f, light, 1f)).red, 0.01f)
        // One of them is not there yet: the ground (blue) comes through.
        val half = gray(GlobeValues(light, 0.5f, null, 0f))
        assertEquals(0.4f, half.red, 0.01f)
        assertEquals(0.9f, half.blue, 0.01f)
        // A part of one of them comes from the picture with more detail.
        val detailed = picture(DETAILED_WIDTH, DETAILED_HEIGHT) { _, _ -> 153 }
        assertEquals(0.6f, gray(GlobeValues(dark, 0f, null, 0f, detailed, 1f)).red, 0.01f)
        assertEquals(0.3f, gray(GlobeValues(dark, 0.75f, null, 0f, detailed, 0.25f)).red, 0.01f)
        assertEquals(0.55f, gray(GlobeValues(dark, 0.25f, light, 0.25f, detailed, 0.5f)).red, 0.01f)
        val faded = gray(GlobeValues(light, 1f, null, 0f), colorful = 0f)
        assertEquals(0f, faded.red, 0.01f)
        assertEquals(1f, faded.blue, 0.01f)
    }

    /** A light square of 0.6 degrees, once in the usual picture and once in the detailed one. */
    fun moreDetailIsAtTheSamePlace() {
        val usual = picture { _, _ -> 0 }
        for (place in listOf(GeoPoint(48.0, 2.0), GeoPoint(-33.0, 179.9), GeoPoint(10.0, -120.0))) for (zoom in listOf(4.0, 16.0)) {
            val (column, row) = ((place.longitude + 180) * 10).roundToInt() to ((90 - place.latitude) * 10).roundToInt()
            val detailed = picture(DETAILED_WIDTH, DETAILED_HEIGHT) { x, y ->
                if ((x - column + 1800).mod(3600) - 1800 in -3..2 && y - row in -3..2) 255 else 0
            }
            val picture = draw(GlobeCamera(place.latitude, place.longitude, zoom = zoom), GlobeValues(usual, 0f, null, 0f, detailed, 1f))
            val expected = picture.view.positionOf(place)
            val (x, y) = picture.middleOfLight(expected.x, expected.y, reach = picture.view.radius * 0.02) ?: error("nothing at $place")
            assertTrue("$place at $zoom: $x $y", hypot(x - expected.x, y - expected.y) < 0.8)
        }
    }

    fun nextToTheGlobeThereIsNothing() {
        val picture = draw(GlobeCamera(20.0, 10.0), values = null)
        for ((x, y) in listOf(1 to 1, SIZE - 2 to 1, SIZE / 2 to 3)) assertEquals(Color.White, picture[x, y])
        assertEquals(Color.Blue, picture[SIZE / 2, SIZE / 2])
        // The edge is darker than the middle, so that it looks like a ball.
        assertTrue(picture[SIZE / 2, SIZE / 2 - RADIUS.toInt() + 3].blue < 0.9f)
    }

    private fun lines(withBorders: Boolean): GlobeLines {
        fun decode(name: String) =
            GlobePicture.decode(ImageDecoder.createSource(context.assets, "globe/$name.png"), LINES_WIDTH, LINES_HEIGHT)
        return GlobeLines(decode("coast"), if (withBorders) decode("borders") else null)
    }

    /** Positions and seams with the pictures that are in the app. */
    fun coastsAndBordersAreAtTheirPlaces() {
        var checked = 0
        val views = listOf(GlobeCamera(47.0, 5.0, zoom = 3.0), GlobeCamera(-20.0, 47.0, zoom = 2.0), GlobeCamera(-17.0, 179.5, zoom = 8.0))
        for (camera in views) {
            val picture = draw(camera, values = null, lines(withBorders = false))
            for ((places, color) in listOf(LAND to COLORS.land, SEA to COLORS.sea)) {
                for ((name, place) in places) if (picture.shows(place)) {
                    assertColor(name, color, picture.at(place.latitude, place.longitude))
                    checked++
                }
            }
        }
        assertEquals(LAND.size + SEA.size, checked)
        // On the way from Paris to Stuttgart there is one border and no coast.
        fun linesOnTheWay(withBorders: Boolean): Int {
            val picture = draw(GlobeCamera(48.5, 5.5, zoom = 8.0), values = null, lines(withBorders), density = 3f)
            return List(400) { picture.at(48.85, 2.4 + it * 0.017).red }.zipWithNext().count { (a, b) -> a < 0.7f && b >= 0.7f }
        }
        assertEquals(0, linesOnTheWay(withBorders = false))
        assertEquals(1, linesOnTheWay(withBorders = true))
    }

    private fun Picture.shows(place: GeoPoint) =
        view.positionOf(place).run { height > 0.5 && x in MARGIN..SIZE - MARGIN && y in MARGIN..SIZE - MARGIN }

    private fun assertColor(name: String, expected: Color, actual: Color) {
        // The globe gets darker towards its edge.
        val brightest = maxOf(actual.red, actual.green, actual.blue)
        assertTrue("$name: $actual", brightest > 0.5f && actual.red < 0.1f)
        assertEquals("$name: $actual", expected == COLORS.land, actual.green > actual.blue)
    }

    private companion object {
        const val SIZE = 500
        const val RADIUS = 240.0
        const val MARGIN = 30.0
        const val VALUES_WIDTH = GlobePicture.VALUES_WIDTH
        const val VALUES_HEIGHT = GlobePicture.VALUES_HEIGHT
        const val DETAILED_WIDTH = GlobePicture.DETAILED_WIDTH
        const val DETAILED_HEIGHT = GlobePicture.DETAILED_HEIGHT
        const val LINES_WIDTH = GlobePicture.LINES_WIDTH
        const val LINES_HEIGHT = GlobePicture.LINES_HEIGHT

        val COLORS = GlobeColors(
            isDark = true, sea = Color.Blue, land = Color.Green, line = Color.Red, halo = Color.Red, city = Color.Red,
            temperature = emptyList(), precipitation = emptyList(),
        )

        /** Every value has its own grey. Two colours would not be enough, because in between a ramp is even for the eye, not in numbers. */
        val GRAY = GlobeRamp(List(256) { it / 255.0 }, List(256) { Color(it, it, it) })

        /** Famous places all over the Earth, and some that are difficult to draw. Not close together, so that each dot is alone. */
        val PLACES = listOf(
            GeoPoint(48.86, 2.29), GeoPoint(78.22, 15.65), GeoPoint(-22.95, -43.21), GeoPoint(64.14, -21.90), GeoPoint(-3.13, -60.02),
            GeoPoint(-78.46, 106.84), GeoPoint(35.66, 139.75), GeoPoint(-33.86, 151.21), GeoPoint(-17.0, 179.9), GeoPoint(-17.0, -170.0),
            GeoPoint(66.0, 180.0), GeoPoint(0.0, 0.0), GeoPoint(86.0, 40.0), GeoPoint(86.0, -140.0),
        )
        val CAMERAS = listOf(
            GlobeCamera(48.86, 2.29), GlobeCamera(-10.0, 179.0), GlobeCamera(-10.0, -179.0),
            GlobeCamera(90.0, 0.0), GlobeCamera(-90.0, 90.0),
            GlobeCamera(30.0, 140.0, heading = 70.0), GlobeCamera(-3.0, -60.0, heading = -130.0),
            GlobeCamera(48.86, 2.29, zoom = 8.0), GlobeCamera(-17.0, 180.0, zoom = 8.0),
            GlobeCamera(66.0, -179.0, heading = 20.0, zoom = 3.0), GlobeCamera(-33.0, 150.0, zoom = 2.0),
        )
        val LAND = mapOf(
            "Paris" to GeoPoint(48.86, 2.29), "Madrid" to GeoPoint(40.4, -3.7), "Sicily" to GeoPoint(37.5, 14.2),
            "Corsica" to GeoPoint(42.2, 9.1), "England" to GeoPoint(52.5, -1.5),
            "Madagascar" to GeoPoint(-19.0, 46.7), "Kenya" to GeoPoint(0.5, 37.9),
            "Fiji" to GeoPoint(-17.8, 178.0), "Fiji, the other island" to GeoPoint(-16.6, 179.4),
        )
        val SEA = mapOf(
            "English Channel" to GeoPoint(49.5, -4.0), "Balearic Sea" to GeoPoint(41.0, 5.0), "Adriatic Sea" to GeoPoint(42.8, 15.6),
            "Bay of Biscay" to GeoPoint(45.0, -5.0), "Mozambique Channel" to GeoPoint(-19.0, 41.0),
            "east of Fiji" to GeoPoint(-18.5, -178.0), "west of Fiji" to GeoPoint(-18.5, 175.5),
        )
    }
}
