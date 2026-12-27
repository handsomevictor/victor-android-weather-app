package io.github.handsomevictor.weather.ui.globe

import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GlobeLegendTest {
    private val resources = ApplicationProvider.getApplicationContext<WeatherApp>().resources
    private val metric = Units()
    private val american = Units(TemperatureUnit.Fahrenheit, precipitation = PrecipitationUnit.Inches)

    private fun ticks(layer: GlobeLayer, units: Units) = legendTicks(layer, units, resources)

    @Test
    fun `the numbers and the unit are those of the user`() {
        assertEquals(listOf("-40°", "-20°", "0°", "20°", "40°"), ticks(GlobeLayer.Temperature, metric).map { it.text })
        assertEquals("°C", legendUnit(GlobeLayer.Temperature, metric, resources))
        assertEquals(listOf("-40°", "0°", "40°", "80°"), ticks(GlobeLayer.Temperature, american).map { it.text })
        assertEquals("°F", legendUnit(GlobeLayer.Temperature, american, resources))
        assertEquals(listOf("1", "2", "5", "10", "20", "50"), ticks(GlobeLayer.Precipitation, metric).map { it.text })
        assertEquals("mm / 3 h", legendUnit(GlobeLayer.Precipitation, metric, resources))
        assertEquals(listOf("0.05", "0.1", "0.2", "0.5", "1"), ticks(GlobeLayer.Precipitation, american).map { it.text })
        assertEquals("in / 3 h", legendUnit(GlobeLayer.Precipitation, american, resources))
    }

    @Test
    fun `a screen reader says the units in words`() {
        assertEquals("Colour scale from -40° to 40°", describeLegend(GlobeLayer.Temperature, metric, resources))
        assertEquals("Colour scale from -40° to 80°", describeLegend(GlobeLayer.Temperature, american, resources))
        val rain = GlobeLayer.Precipitation
        assertEquals("Colour scale from 1 millimeter to 50 millimeters over 3 hours", describeLegend(rain, metric, resources))
        assertEquals("Colour scale from 0.05 inches to 1 inch over 3 hours", describeLegend(rain, american, resources))
    }

    @Test
    fun `the same temperature has the same place in every unit`() {
        // -40 is the same in both. 40 degrees Fahrenheit are 4.4 degrees Celsius.
        assertEquals(0.1f, ticks(GlobeLayer.Temperature, metric).first().position, 0.001f)
        assertEquals(0.1f, ticks(GlobeLayer.Temperature, american).first().position, 0.001f)
        assertEquals(0.5f, ticks(GlobeLayer.Temperature, metric)[2].position, 0.001f)
        assertEquals(0.544f, ticks(GlobeLayer.Temperature, american)[2].position, 0.001f)
        // One inch is 25.4 mm: between 20 and 50.
        val millimeters = ticks(GlobeLayer.Precipitation, metric).map { it.position }
        assertTrue(ticks(GlobeLayer.Precipitation, american).last().position in millimeters[4]..millimeters[5])
        assertEquals(1f, millimeters.last())
    }

    @Test
    fun `numbers do not touch each other and stay below the bar`() {
        assertEquals(listOf(0f, 45f, 80f), legendPositions(listOf(5f, 55f, 98f), listOf(20f, 20f, 20f), room = 100f, gap = 5f))
        // The second one has no room.
        assertEquals(listOf(0f, null, 40f), legendPositions(listOf(5f, 25f, 50f), listOf(20f, 20f, 20f), room = 100f, gap = 5f))
        // With a very large font, one number is wider than the whole bar.
        assertEquals(listOf(0f, null), legendPositions(listOf(5f, 25f), listOf(200f, 20f), room = 100f, gap = 5f))
    }
}
