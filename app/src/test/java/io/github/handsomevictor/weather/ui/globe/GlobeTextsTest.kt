package io.github.handsomevictor.weather.ui.globe

import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeForecast
import io.github.handsomevictor.weather.domain.globe.GlobeFrame
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobePictures
import io.github.handsomevictor.weather.domain.globe.GlobeScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class GlobeTextsTest {
    private val run = Instant.parse("2026-12-23T12:00:00Z")
    private val now = Instant.parse("2026-12-23T22:20:00Z")
    private val pictures = GlobePictures(GlobeScale(0.0, 50.0, true), List(19) { GlobeFrame(run + Duration.ofHours(3L * it), "$it") })
    private val forecast = GlobeForecast(run, Instant.parse("2026-12-23T19:30:00Z"), "ECMWF", GlobeLayer.entries.associateWith { pictures })

    private fun resources(vararg languages: String): Resources {
        val context = ApplicationProvider.getApplicationContext<WeatherApp>()
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocales(LocaleList.forLanguageTags(languages.joinToString(",")))
        return context.createConfigurationContext(configuration).resources
    }

    private fun texts(vararg languages: String, zone: String = "Europe/Paris") = GlobeTexts(resources(*languages), ZoneId.of(zone))
    private fun state(problem: FailureReason? = null, now: Instant = this.now, forecast: GlobeForecast? = this.forecast) =
        GlobeState(forecast, problem, places = emptyList(), now)

    @Test
    fun `the time is that of the phone, and rain has a start and an end`() {
        val english = texts("en-GB")
        assertEquals("Today 13:00", english.time(pictures, 0, GlobeLayer.Temperature, now))
        assertEquals("Tomorrow 01:00", english.time(pictures, 4, GlobeLayer.Temperature, now))
        assertEquals("25 Dec 01:00", english.time(pictures, 12, GlobeLayer.Temperature, now))
        assertEquals("Today 22:00–01:00", english.time(pictures, 3, GlobeLayer.Precipitation, now))
        val chinese = texts("zh-CN", zone = "Asia/Shanghai")
        assertEquals("昨天 20:00", chinese.time(pictures, 0, GlobeLayer.Temperature, now))
        assertEquals("今天 02:00–05:00", chinese.time(pictures, 2, GlobeLayer.Precipitation, now))
        assertEquals("明天 02:00–05:00", chinese.time(pictures, 10, GlobeLayer.Precipitation, now))
        assertEquals("12月26日 02:00", chinese.time(pictures, 18, GlobeLayer.Temperature, now))
    }

    @Test
    fun `the source has the time of the forecast, and its day when it is not today`() {
        assertEquals("ECMWF forecast of 12:00 UTC · CC BY 4.0", texts("en-GB").source(forecast, now))
        assertEquals("ECMWF 12:00 UTC 的预报 · CC BY 4.0", texts("zh-CN").source(forecast, now))
        val tomorrow = now + Duration.ofHours(12)
        assertEquals("ECMWF forecast of 23 Dec 12:00 UTC · CC BY 4.0", texts("en-GB").source(forecast, tomorrow))
        assertEquals("ECMWF 12月23日 12:00 UTC 的预报 · CC BY 4.0", texts("zh-CN").source(forecast, tomorrow))
    }

    /** The app has English and Chinese texts. A French day in an English sentence would look like a mistake. */
    @Test
    fun `on a phone in another language the days have the language of the texts`() {
        assertEquals("Dec 25 01:00", texts("fr-FR").time(pictures, 12, GlobeLayer.Temperature, now))
        assertEquals("12月25日 01:00", texts("fr-FR", "zh-CN").time(pictures, 12, GlobeLayer.Temperature, now))
    }

    @Test
    fun `there is a hint only when something is wrong`() {
        val texts = texts("en-GB")
        assertNull(texts.hint(state(), lack = null))
        assertNull(texts.hint(state(FailureReason.NoConnection, forecast = null), lack = null))
        val offline = state(FailureReason.NoConnection)
        assertEquals("No connection. This is the last saved forecast.", texts.hint(offline, lack = null))
        assertEquals("The picture for this time could not be loaded.", texts.hint(offline, Lack.Failed))
        assertEquals("No connection. No picture for this time.", texts.hint(offline, Lack.Offline))
        assertEquals("Loading the picture for this time…", texts.hint(state(), Lack.Loading))
        val refused = texts.hint(state(FailureReason.SourceError), lack = null)
        assertEquals("There is no newer forecast right now. This is the last saved one.", refused)
        val aDayLater = now + Duration.ofHours(22)
        assertEquals("These pictures are from 23 Dec 20:30. There are no newer ones.", texts.hint(state(now = aDayLater), lack = null))
    }

    @Test
    fun `a position has directions instead of signs`() {
        val texts = texts("en-GB")
        assertEquals("48.86° N, 2.29° E", texts.coordinates(GeoPoint(48.8584, 2.2945), digits = 2))
        assertEquals("23.0° S, 43.2° W", texts.coordinates(GeoPoint(-22.9519, -43.2105), digits = 1))
        assertEquals("0.0° N, 0.0° E", texts.coordinates(GeoPoint(-0.04, -0.04), digits = 1))
        assertEquals("北纬 48.86°，东经 2.29°", texts("zh-CN").coordinates(GeoPoint(48.8584, 2.2945), digits = 2))
    }

    @Test
    fun `a value has the unit of the user`() {
        val texts = texts("en-GB")
        val american = Units(TemperatureUnit.Fahrenheit, precipitation = PrecipitationUnit.Inches)
        assertEquals("7°", texts.value(GlobeLayer.Temperature, 7.2, Units()))
        assertEquals("45°", texts.value(GlobeLayer.Temperature, 7.2, american))
        assertEquals("1.2 mm over 3 hours", texts.value(GlobeLayer.Precipitation, 1.23, Units()))
        assertEquals("0 mm over 3 hours", texts.value(GlobeLayer.Precipitation, 0.0, Units()))
        assertEquals("0.05 in over 3 hours", texts.value(GlobeLayer.Precipitation, 1.23, american))
        assertEquals("1.2 millimeters over 3 hours", texts.value(GlobeLayer.Precipitation, 1.23, Units(), isSpoken = true))
        assertEquals("3 小时 1.2 mm", texts("zh-CN").value(GlobeLayer.Precipitation, 1.23, Units()))
    }
}
