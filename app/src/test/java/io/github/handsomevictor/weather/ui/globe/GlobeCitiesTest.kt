package io.github.handsomevictor.weather.ui.globe

import android.content.Context
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.local.Cities
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeCamera
import io.github.handsomevictor.weather.ui.theme.AppTheme
import kotlin.math.acos
import kotlin.math.hypot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The larger cities of the world on the globe, with the list that is in the app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h800dp-xhdpi")
class GlobeCitiesTest {
    @get:Rule
    val compose = createComposeRule()

    private val cities = runBlocking { globeCities(Cities { ApplicationProvider.getApplicationContext<Context>().assets.open("cities.tsv") }.all()) }
    private fun at(zoom: Double) = cities.filter { it.zoom <= zoom }
    private fun apart(a: GlobeCity, b: GlobeCity) = Math.toDegrees(acos((a.direction dot b.direction).coerceIn(-1.0, 1.0)))

    @Test
    fun `the whole globe has the largest cities, and closer there are more`() {
        val largest = at(1.0).map { it.city.english }
        assertTrue("${largest.size}: $largest", largest.size in 40..100)
        assertTrue("$largest", largest.containsAll(listOf("Tokyo", "New York", "London", "Moscow", "Cairo", "Sydney", "São Paulo")))
        val numbers = listOf(1.0, 2.0, 4.0, 8.0).map { at(it).size }
        assertTrue("$numbers", numbers.zipWithNext().all { (far, close) -> close > 2 * far })
        assertTrue(at(8.0).map { it.city.english }.containsAll(listOf("Paris", "Lyon", "Bordeaux", "Nice", "Strasbourg")))
        assertEquals("the first ones are those of the smallest zoom", cities, cities.sortedBy { it.zoom })
    }

    @Test
    fun `two cities are never too close to each other`() {
        for (zoom in listOf(1.0, 2.0, 5.0, 8.0)) {
            val seen = at(zoom)
            for ((index, city) in seen.withIndex()) for (other in seen.drop(index + 1)) {
                assertTrue("${city.city.english} and ${other.city.english} at $zoom", apart(city, other) >= 6.0 / zoom - 1e-9)
            }
        }
    }

    /** The globe stands still there, so a city that is only on its way would stay half transparent and without a name. */
    @Test
    fun `after a double tap almost every city is completely there, on phones of every width`() {
        for (width in 320..480) for (step in listOf(2.0, 4.0, 8.0)) {
            val zoom = step * ((width - 32) / 2.0) / GlobeCity.USUAL_RADIUS.value
            val there = at(zoom).size
            val onTheirWay = cities.count { it.zoom > zoom && it.zoom < zoom * 1.08 }
            assertTrue("$width dp, $step: $there and $onTheirWay", onTheirWay < 0.15 * there)
        }
        assertEquals("nobody can come closer", cities.size, at(8 * 144.0 / GlobeCity.USUAL_RADIUS.value).size)
    }

    private lateinit var motion: GlobeMotion
    private lateinit var fades: LabelFades
    private lateinit var markers: GlobeMarkers
    private var isDark by mutableStateOf(true)
    private var places by mutableStateOf(emptyList<GlobePlace>())
    private var ring by mutableStateOf<GeoPoint?>(null)

    private fun show(hasNumbers: Boolean = true) {
        compose.setContent {
            AppTheme(isDark) {
                val scope = rememberCoroutineScope()
                motion = remember { GlobeMotion(GlobeCamera(48.0, 8.0), scope, snap()).apply { window = GlobeWindow(400.0, 400.0, 380.0) } }
                val (texts, colors) = rememberGlobeCityTexts() to globeColors()
                val world = remember(texts, colors) { GlobeMarkers.Cities(cities, texts, colors, hasNumbers) }
                markers = rememberGlobeMarkers(places, time = null, Units(), world)
                fades = rememberLabelFades(motion, markers, ring = { ring })
                Canvas(Modifier.requiredSize(400.dp).testTag("globe")) {
                    drawRect(Color.Gray)
                    with(markers) { draw(motion.view!!, fades, ring = ring, numberAt = { "-88°" }) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun labels() = markers.shown(motion.view!!, fades, LabelRoom.Endless, ring)

    private fun look(camera: GlobeCamera) {
        compose.runOnUiThread { motion.moveTo(camera) }
        compose.waitForIdle()
    }

    @Test
    fun `closer there are other cities, each with one complete label`() {
        show()
        val seen = mutableSetOf<String>()
        for (zoom in listOf(1.0, 1.5, 2.0, 4.0, 8.0)) {
            look(GlobeCamera(48.0, 8.0, zoom = zoom))
            val labels = labels()
            assertTrue("$zoom: $labels", labels.size >= 5 && labels.all { it.alpha == 1f })
            assertEquals(labels.size, labels.distinctBy { it.key }.size)
            for ((index, label) in labels.withIndex()) for (other in labels.drop(index + 1)) assertTrue("$zoom: $label $other", !label.area.overlaps(other.area))
            seen += labels.map { it.text }
        }
        assertTrue("$seen", seen.containsAll(listOf("Moscow", "Zürich")))
    }

    @Test
    @Config(qualifiers = "zh-w411dp-h800dp-xhdpi")
    fun `in Chinese they have Chinese names`() {
        show(hasNumbers = false)
        assertTrue("${labels()}", labels().map { it.text }.containsAll(listOf("莫斯科", "马德里")))
    }

    /** Whatever colour the weather has, there is a line of the other brightness around the letters. */
    @Test
    fun `a name can be read on every colour`() {
        show()
        for (dark in listOf(true, false)) {
            isDark = dark
            compose.waitForIdle()
            val image = compose.onNodeWithTag("globe").captureToImage().toPixelMap()
            for (label in labels()) {
                val shades = (label.area.top.toInt()..label.area.bottom.toInt()).flatMap { y ->
                    (label.area.left.toInt()..label.area.right.toInt()).map { x -> image[x.coerceIn(0, image.width - 1), y.coerceIn(0, image.height - 1)].luminance() }
                }
                assertTrue("${label.text}: ${shades.min()} ${shades.max()}", (shades.max() + 0.05) / (shades.min() + 0.05) >= 4.5)
            }
        }
    }

    @Test
    fun `a place of the user takes the room of the city that is there`() {
        val moscow = cities.first { it.city.english == "Moscow" }
        show()
        assertTrue(labels().any { it.key == moscow })
        places = listOf(GlobePlace("Moscow", isCurrentLocation = false, moscow.point, -3.0, emptyMap()))
        compose.waitForIdle()
        assertEquals(listOf("-3°"), labels().filter { it.key !is GlobeCity }.map { it.text })
        assertTrue("${labels()}", labels().none { it.key == moscow })
        assertNull(markers.targetAt(positionOf(moscow.point), motion.view!!, LabelRoom.Endless, labels())?.city)
    }

    private fun positionOf(point: GeoPoint) = motion.view!!.positionOf(point).run { Offset(x.toFloat(), y.toFloat()) }

    @Test
    fun `a small globe has fewer cities, so that the dots are not too close`() {
        show()
        fun dots() = cities.filter { markers.targetAt(positionOf(it.point), motion.view!!, LabelRoom.Endless)?.city == it && motion.view!!.positionOf(it.point).height > 0.3 }
        val usual = dots()
        compose.runOnUiThread { motion.window = GlobeWindow(400.0, 400.0, 190.0) }
        compose.waitForIdle()
        val few = dots()
        assertTrue("${usual.size} ${few.size}", few.size in 5..usual.size / 2)
        for ((index, city) in few.withIndex()) for (other in few.drop(index + 1)) assertTrue("${city.city.english} ${other.city.english}", apart(city, other) > 10)
    }

    private fun saved(name: String) = cities.first { it.city.english == name }.let { GlobePlace(name, isCurrentLocation = name == "Paris", it.point, 11.0, emptyMap()) }

    /** On the whole globe, a finger that is on Berlin also covers Paris. */
    @Test
    fun `with places of the user in between, every dot and every part of a name still means its own city`() {
        places = listOf("Paris", "Madrid", "Rome", "Cairo").map(::saved)
        show()
        for (zoom in listOf(1.0, 1.5, 2.5)) {
            look(GlobeCamera(45.0, 12.0, zoom = zoom))
            fun at(position: Offset) = markers.targetAt(position, motion.view!!, LabelRoom.Endless, labels())
            for (place in places) assertEquals(place, at(positionOf(place.point))?.saved)
            val named = labels().filter { it.key is GlobeCity }
            assertTrue("$zoom: ${named.map { it.text }}", named.size >= 8)
            for (label in named) {
                val city = label.key as GlobeCity
                assertEquals("the dot of ${label.text} at $zoom", city, at(positionOf(city.point))?.city)
                for (part in listOf(label.area.centerLeft, label.area.center, label.area.centerRight)) assertEquals("${label.text} at $zoom", city, at(part)?.city)
            }
        }
    }

    @Test
    fun `no name lies on a place of the user or on the ring around what was tapped`() {
        places = listOf("Paris", "Madrid", "Rome", "Cairo").map(::saved)
        show()
        val moscow = cities.first { it.city.english == "Moscow" }
        val rings = listOf(null, places.first().point, moscow.point, GeoPoint(52.0, 20.0))
        for (zoom in listOf(1.0, 1.5, 2.5)) for (chosen in rings) {
            ring = chosen
            look(GlobeCamera(45.0, 12.0 + zoom, zoom = zoom))
            val names = labels().filter { it.key is GlobeCity }
            assertTrue("$zoom: ${names.map { it.text }}", names.size >= 6)
            for (name in names) {
                for (place in places) assertTrue("${name.text} on ${place.name} at $zoom", !name.area.overlaps(Rect(positionOf(place.point), 5.5f * 2)))
                if (chosen != null) assertTrue("${name.text} on the ring at $zoom", !name.area.overlaps(Rect(positionOf(chosen), 13.5f * 2)))
            }
            // The city that was tapped keeps its name, next to the ring.
            if (chosen == moscow.point) assertTrue("$zoom: ${names.map { it.text }}", names.any { it.key == moscow })
        }
    }

    @Test
    fun `a finger on a name or on a dot means this city, and next to it the place that is there`() {
        show()
        val label = labels().first { it.text == "Moscow" }
        val moscow = label.key as GlobeCity
        fun cityAt(position: Offset) = markers.targetAt(position, motion.view!!, LabelRoom.Endless, labels())?.city
        assertEquals(moscow, cityAt(label.area.center))
        assertEquals(moscow, cityAt(positionOf(moscow.point) + Offset(8f, 8f)))
        // In the middle of the Atlantic.
        val sea = positionOf(GeoPoint(45.0, -35.0))
        assertTrue(labels().none { hypot(it.area.center.x - sea.x, it.area.center.y - sea.y) < 60 })
        assertNull(cityAt(sea))
    }
}
