package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeCamera
import io.github.handsomevictor.weather.domain.globe.GlobeView
import io.github.handsomevictor.weather.ui.globe.LabelSide.Above
import io.github.handsomevictor.weather.ui.globe.LabelSide.Below
import io.github.handsomevictor.weather.ui.globe.LabelSide.Right
import io.github.handsomevictor.weather.ui.theme.AlertColors
import io.github.handsomevictor.weather.ui.theme.AppColors
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GlobeMarkersTest {
    @Test
    fun `a label comes and goes in a moment and is then complete or gone`() {
        val frames = Frames()
        val fades = LabelFades(frames.scope, tween(100))
        val all = setOf<Any>("Paris", "Rome")
        fades.show(mapOf("Paris" to Above), all)
        assertEquals(listOf(1f, 0f), all.map(fades::alphaOf), "the first picture needs no transition")
        fades.show(mapOf("Rome" to Below), all)
        repeat(4) { frames.draw() }
        assertTrue(fades.alphaOf("Paris")!! in 0.01f..0.99f)
        repeat(6) { frames.draw() }
        assertEquals(listOf(0f, 1f), all.map(fades::alphaOf))
        fades.show(emptyMap(), setOf("Paris"))
        assertNull(fades.alphaOf("Rome"))
        frames.scope.cancel()
    }

    /** It never jumps and is never at two sides: nobody can follow that while the globe turns. */
    @Test
    fun `a label that changes its side goes first, and comes again on the other one`() {
        val frames = Frames()
        val fades = LabelFades(frames.scope, tween(100))
        val all = setOf<Any>("Paris")
        fades.show(mapOf("Paris" to Above), all)
        fades.show(mapOf("Paris" to Below), all)
        assertEquals(false, fades.stays("Paris"))
        val seen = List(20) { frames.draw().let { fades.sideOf("Paris") to fades.alphaOf("Paris")!! } }
        assertEquals(listOf(Above, Below), seen.map { it.first }.distinct())
        val (above, below) = seen.partition { it.first == Above }.toList().map { part -> part.map { it.second } }
        assertEquals(above.sortedDescending(), above)
        assertEquals(below.sorted(), below)
        assertTrue(above.last() < 0.2f && below.first() < 0.2f, "$seen")
        assertEquals(1f, below.last())
        // Back before it has gone: it just stays.
        fades.show(mapOf("Paris" to Right), all)
        repeat(2) { frames.draw() }
        fades.show(mapOf("Paris" to Below), all)
        repeat(20) { frames.draw().also { assertEquals(Below, fades.sideOf("Paris")) } }
        assertEquals(1f, fades.alphaOf("Paris"))
        frames.scope.cancel()
    }

    /** Seen from above 0 degrees, with a radius of 500 pixels. */
    private val view = GlobeView(GlobeCamera(0.0, 0.0), centerX = 540.0, centerY = 900.0, wholeRadius = 500.0)

    private val colors = Color.Black.let { black ->
        val alert = AlertColors(black, black)
        AppColors(
            isDark = true, background = black, surface = black, navBar = black,
            textPrimary = black, textSecondary = black, textTertiary = black,
            rain = black, temperature = black, temperatureTrend = black, temperatureText = black, divider = black,
            alertRed = alert, alertOrange = alert, alertYellow = alert,
        )
    }

    private fun place(longitude: Double) = GlobePlace("$longitude", false, GeoPoint(0.0, longitude), null, emptyMap())

    private fun touched(finger: GlobePlace, vararg places: GlobePlace): String? {
        val position = view.positionOf(finger.point)
        val markers = GlobeMarkers(places.map { GlobeMarkers.Marker(it, it.name, number = null) }, colors, Density(1f))
        return markers.targetAt(Offset(position.x.toFloat(), position.y.toFloat()), view, LabelRoom.Endless)?.saved?.name
    }

    @Test
    fun `a finger finds the place under it, and the nearer one of two`() {
        assertEquals("0.0", touched(place(0.0), place(0.0)))
        assertEquals("2.0", touched(place(1.5), place(0.0), place(2.0)))
        assertNull(touched(place(10.0), place(0.0)))
    }

    @Test
    fun `a place at the edge of the globe or behind it cannot be touched`() {
        assertEquals("80.0", touched(place(80.0), place(80.0)))
        for (longitude in listOf(88.0, 100.0, 180.0, -88.0)) assertNull(touched(place(longitude), place(longitude)), "$longitude")
    }
}
