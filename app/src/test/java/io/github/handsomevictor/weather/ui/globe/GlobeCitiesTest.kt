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
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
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

/** The famous cities of the world on the globe, with the list that is in the app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h800dp-xhdpi")
class GlobeCitiesTest {
    @get:Rule
    val compose = createComposeRule()

    private val all = runBlocking { Cities { ApplicationProvider.getApplicationContext<Context>().assets.open("cities.tsv") }.all() }
    private val cities = globeCities(all)

    @Test
    fun `there are only a few famous cities, and one in each country`() {
        val names = cities.map { it.city.english }
        assertTrue("${names.size}: $names", names.size in 8..12)
        assertTrue("$names", names.containsAll(listOf("New York", "London", "Tokyo", "Shanghai", "Cairo", "Sydney", "São Paulo")))
        assertTrue("France has none, because the user is there", cities.none { it.city.countryCode == "FR" })
        assertTrue("$names", cities.groupBy { it.city.countryCode }.all { (country, all) -> all.size == 1 || country == "US" && all.size == 2 })
    }

    private lateinit var motion: GlobeMotion
    private lateinit var fades: LabelFades
    private lateinit var markers: GlobeMarkers
    private var isDark by mutableStateOf(true)
    private var places by mutableStateOf(emptyList<GlobePlace>())
    private var ring by mutableStateOf<GeoPoint?>(null)

    private var layer by mutableStateOf(GlobeLayer.Temperature)

    private fun show() {
        compose.setContent {
            AppTheme(isDark) {
                val scope = rememberCoroutineScope()
                motion = remember { GlobeMotion(GlobeCamera(48.0, 8.0), scope, snap()).apply { window = GlobeWindow(400.0, 400.0, 380.0) } }
                markers = rememberGlobeMarkers(places, layer, time = null, Units(), cities)
                fades = rememberLabelFades(motion, markers, ring = { ring })
                Canvas(Modifier.requiredSize(400.dp).testTag("globe")) {
                    drawRect(Color.Gray)
                    with(markers) { draw(motion.view!!, fades, ring = ring, numberAt = { if (layer == GlobeLayer.Temperature) "-48°" else "0 mm" }) }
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
    fun `closer there are not more cities, and each has one complete label`() {
        show()
        var last = Int.MAX_VALUE
        for (zoom in listOf(1.0, 1.5, 2.0, 4.0, 8.0)) {
            look(GlobeCamera(48.0, 8.0, zoom = zoom))
            val labels = labels()
            assertTrue("$zoom: $labels", labels.all { it.alpha == 1f })
            // The canvas has no edge here, so these are all that are on this side of the Earth.
            assertTrue("$zoom: $labels", labels.size in 2..minOf(6, last))
            assertEquals(labels.size, labels.distinctBy { it.key }.size)
            for ((index, label) in labels.withIndex()) for (other in labels.drop(index + 1)) assertTrue("$zoom: $label $other", !label.area.overlaps(other.area))
            last = labels.size
        }
    }

    @Test
    @Config(qualifiers = "zh-w411dp-h800dp-xhdpi")
    fun `in Chinese they have Chinese names`() {
        show()
        assertTrue("${labels()}", labels().map { it.text }.containsAll(listOf("莫斯科", "伦敦", "开罗")))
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
        assertEquals(listOf("Moscow -3°"), labels().filter { it.key !is GlobeCity }.map { it.text })
        assertTrue("${labels()}", labels().none { it.key == moscow })
        assertNull(markers.targetAt(positionOf(moscow.point), motion.view!!, LabelRoom.Endless, labels())?.city)
    }

    private fun positionOf(point: GeoPoint) = motion.view!!.positionOf(point).run { Offset(x.toFloat(), y.toFloat()) }

    /** Also when the picture is not there yet. And the weather page has no sum of three hours, so that number comes from the picture. */
    @Test
    fun `a place of the user has its name in both layers`() {
        places = listOf(
            GlobePlace("Paris", isCurrentLocation = true, GeoPoint(48.86, 2.29), 7.2, emptyMap()),
            GlobePlace("Rome", isCurrentLocation = false, GeoPoint(41.89, 12.48), null, emptyMap()),
        )
        show()
        fun own() = labels().filter { it.key !is GlobeCity }
        assertEquals(listOf("Paris 7°", "Rome"), own().map { it.text })
        layer = GlobeLayer.Precipitation
        compose.waitForIdle()
        assertEquals(listOf("Paris", "Rome"), own().map { it.text })
    }

    @Test
    fun `a current location without a name is called like on the weather page, and a very long name ends early`() {
        places = listOf(GlobePlace("", isCurrentLocation = true, GeoPoint(48.86, 2.29), 7.2, emptyMap()))
        show()
        fun own() = labels().single { it.key !is GlobeCity }
        assertEquals("My location 7°", own().text)
        places = listOf(GlobePlace("Saint-Germain-en-Laye-sur-Mer-les-Bains", isCurrentLocation = true, GeoPoint(48.86, 2.29), 7.2, emptyMap()))
        compose.waitForIdle()
        // 100 dp for the name, and the rest for the number and the frame. One dp is two pixels here.
        assertTrue("${own()}", own().area.width in 230f..320f)
    }

    /** The frame has the colour of the dot. A city of the world has none. */
    @Test
    fun `the places of the user look different from the cities of the world`() {
        places = listOf(true, false).map { GlobePlace(if (it) "Paris" else "Rome", it, if (it) GeoPoint(48.86, 2.29) else GeoPoint(41.89, 12.48), 7.2, emptyMap()) }
        show()
        for (dark in listOf(true, false)) {
            isDark = dark
            compose.waitForIdle()
            val image = compose.onNodeWithTag("globe").captureToImage().toPixelMap()
            fun colours(label: ShownLabel) = (label.area.top.toInt()..label.area.bottom.toInt()).flatMap { y ->
                (label.area.left.toInt()..label.area.right.toInt()).map { x -> image[x.coerceIn(0, image.width - 1), y.coerceIn(0, image.height - 1)] }
            }
            /** How much of the label is blue or orange. All other colours here are grey, or nearly. */
            fun colourful(label: ShownLabel) = colours(label).run { count { maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) > 0.35f } / size.toDouble() }
            val (world, own) = labels().partition { it.key is GlobeCity }
            assertEquals(2, own.size)
            assertTrue("$world", world.size >= 2)
            for (label in own) assertTrue("${label.text}, dark $dark: ${colourful(label)}", colourful(label) > 0.05)
            for (label in world) assertTrue("${label.text}, dark $dark: ${colourful(label)}", colourful(label) < 0.01)
            fun blue(label: ShownLabel) = colours(label).count { it.blue - it.red > 0.35f }
            assertTrue("blue is where the phone is", blue(own.first { it.text.startsWith("Paris") }) > 20 && blue(own.first { it.text.startsWith("Rome") }) == 0)
        }
    }

    private fun saved(name: String) = all.first { it.english == name }.let { GlobePlace(name, isCurrentLocation = name == "Paris", it.exact, 11.0, emptyMap()) }

    /** On the whole globe, a finger that is on London also covers Paris. */
    @Test
    fun `with places of the user in between, every dot and every part of a name still means its own city`() {
        places = listOf("Paris", "Madrid", "Rome", "Warsaw").map(::saved)
        show()
        for (zoom in listOf(1.0, 1.5, 2.5)) {
            look(GlobeCamera(45.0, 12.0, zoom = zoom))
            fun at(position: Offset) = markers.targetAt(position, motion.view!!, LabelRoom.Endless, labels())
            for (place in places) assertEquals(place, at(positionOf(place.point))?.saved)
            val named = labels().filter { it.key is GlobeCity }
            assertTrue("$zoom: ${named.map { it.text }}", named.size >= 2)
            for (label in named) {
                val city = label.key as GlobeCity
                assertEquals("the dot of ${label.text} at $zoom", city, at(positionOf(city.point))?.city)
                for (part in listOf(label.area.centerLeft, label.area.center, label.area.centerRight)) assertEquals("${label.text} at $zoom", city, at(part)?.city)
            }
        }
    }

    @Test
    fun `no name lies on a place of the user or on the ring around what was tapped`() {
        places = listOf("Paris", "Madrid", "Rome", "Warsaw").map(::saved)
        show()
        val moscow = cities.first { it.city.english == "Moscow" }
        val rings = listOf(null, places.first().point, moscow.point, GeoPoint(52.0, 20.0))
        for (zoom in listOf(1.0, 1.5, 2.5)) for (chosen in rings) {
            ring = chosen
            look(GlobeCamera(45.0, 12.0 + zoom, zoom = zoom))
            val names = labels().filter { it.key is GlobeCity }
            assertTrue("$zoom: ${names.map { it.text }}", names.size >= 2)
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
