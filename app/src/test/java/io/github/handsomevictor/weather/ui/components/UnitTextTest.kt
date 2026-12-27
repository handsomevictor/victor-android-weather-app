package io.github.handsomevictor.weather.ui.components

import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UnitTextTest {
    private fun resources(language: String): Resources = ApplicationProvider.getApplicationContext<WeatherApp>()
        .createConfigurationContext(Configuration().apply { setLocales(LocaleList.forLanguageTags(language)) }).resources

    private val english = resources("en-US")
    private val chinese = resources("zh-CN")

    private fun wind(resources: Resources) = WindUnit.entries.map { resources.formatWind(25.0, it) to resources.describeWind(25.0, it) }
    private fun rain(resources: Resources, millimeters: Double) =
        PrecipitationUnit.entries.map { resources.formatPrecipitation(millimeters, it) to resources.describePrecipitation(millimeters, it) }

    @Test
    fun `wind has its unit, and a screen reader gets it in words`() {
        assertEquals(
            listOf("25 km/h" to "25 kilometers per hour", "7 m/s" to "7 meters per second", "16 mph" to "16 miles per hour"), wind(english),
        )
        assertEquals(listOf("25 km/h" to "每小时25公里", "7 m/s" to "每秒7米", "16 mph" to "每小时16英里"), wind(chinese))
        assertEquals("1 mile per hour", english.describeWind(1.6, WindUnit.MilesPerHour))
    }

    @Test
    fun `rain has its unit, and a screen reader gets it in words`() {
        assertEquals(listOf("2.4 mm" to "2.4 millimeters", "0.09 in" to "0.09 inches"), rain(english, 2.4))
        assertEquals(listOf("2.4 mm" to "2.4毫米", "0.09 in" to "0.09英寸"), rain(chinese, 2.4))
        assertEquals(listOf("0 mm" to "0 millimeters", "0 in" to "0 inches"), rain(english, 0.0))
        assertEquals(listOf("1,234 mm" to "1,234 millimeters", "48.6 in" to "48.6 inches"), rain(english, 1234.4))
    }

    @Test
    fun `a little rain does not look like none`() {
        assertEquals(listOf("<0.1 mm" to "less than 0.1 millimeters", "<0.01 in" to "less than 0.01 inches"), rain(english, 0.04))
        assertEquals(listOf("<0.1 mm" to "不到0.1毫米", "<0.01 in" to "不到0.01英寸"), rain(chinese, 0.04))
    }

    @Test
    fun `snow has centimetres or inches`() {
        assertEquals(listOf("25 cm", "9.8 in"), PrecipitationUnit.entries.map { english.formatSnowDepth(25.0, it) })
        assertEquals(listOf("25厘米", "9.8英寸"), PrecipitationUnit.entries.map { chinese.describeSnowDepth(25.0, it) })
    }

    /** The app then shows its English texts, so the words of the units must be English too. */
    @Test
    fun `on a phone in another language everything is English`() {
        val french = resources("fr-FR")
        assertEquals("2.4 mm" to "2.4 millimeters", rain(french, 2.4).first())
        assertEquals("25 kilometers per hour", french.describeWind(25.0, WindUnit.KilometersPerHour))
    }
}
