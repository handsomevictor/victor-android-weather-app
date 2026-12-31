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
        assertEquals("23 Dec 13:00", english.time(pictures, 0, GlobeLayer.Temperature))
        assertEquals("24 Dec 01:00", english.time(pictures, 4, GlobeLayer.Temperature))
        assertEquals("25 Dec 01:00", english.time(pictures, 12, GlobeLayer.Temperature))
        assertEquals("23 Dec 22:00–01:00", english.time(pictures, 3, GlobeLayer.Precipitation))
        val chinese = texts("zh-CN", zone = "Asia/Shanghai")
        assertEquals("12月23日 20:00", chinese.time(pictures, 0, GlobeLayer.Temperature))
        assertEquals("12月24日 02:00–05:00", chinese.time(pictures, 2, GlobeLayer.Precipitation))
        assertEquals("12月25日 02:00–05:00", chinese.time(pictures, 10, GlobeLayer.Precipitation))
        assertEquals("12月26日 02:00", chinese.time(pictures, 18, GlobeLayer.Temperature))
    }

    @Test
    fun `the source says how often there are new pictures, and when this forecast begins on the clock of the phone`() {
        val (english, chinese) = texts("en-GB") to texts("zh-CN")
        assertEquals("Data: ECMWF (CC BY 4.0) · 4 updates a day", english.source)
        assertEquals("数据：ECMWF（CC BY 4.0）· 每天更新 4 次", chinese.source)
        // Always with the date, because it can be an old one.
        assertEquals("Forecast of 23 Dec 13:00 · zoom with two fingers", english.run(forecast))
        assertEquals("预报：12月23日 13:00 · 双指放大", chinese.run(forecast))
    }

    /** The app has English and Chinese texts. A French day in an English sentence would look like a mistake. */
    @Test
    fun `on a phone in another language the days have the language of the texts`() {
        assertEquals("Dec 25 01:00", texts("fr-FR").time(pictures, 12, GlobeLayer.Temperature))
        assertEquals("12月25日 01:00", texts("fr-FR", "zh-CN").time(pictures, 12, GlobeLayer.Temperature))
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
        assertEquals("The source of the data has a problem. This is the last saved forecast.", refused)
        val aDayLater = now + Duration.ofHours(22)
        assertEquals("These pictures are old. They are from 23 Dec 20:30.", texts.hint(state(now = aDayLater), lack = null))
    }

    /** Whether there is a newer forecast, the app only knows when somebody has answered. */
    @Test
    fun `the hint says what the problem is, also when the saved forecast is old`() {
        for (time in listOf(now, now + Duration.ofHours(22))) for ((language, expected) in listOf(
            "en-GB" to listOf(
                "No connection. This is the last saved forecast.", "The source of the data cannot be reached. This is the last saved forecast.",
                "The source of the data has a problem. This is the last saved forecast.",
                "Too many requests, so the app waits a few minutes. This is the last saved forecast.",
                "The source of the data has a problem. This is the last saved forecast.",
            ),
            "zh-CN" to listOf(
                "没有网络。这是上次保存的预报。", "连不上数据来源。这是上次保存的预报。", "数据来源现在有问题。这是上次保存的预报。",
                "请求太多，APP 会暂停几分钟。这是上次保存的预报。", "数据来源现在有问题。这是上次保存的预报。",
            ),
        )) {
            assertEquals(expected, FailureReason.entries.map { texts(language).hint(state(it, now = time), lack = null) })
        }
    }

    @Test
    fun `when the user decides about the updates, the text beside the button says what is going on`() {
        val texts = texts("en-GB")
        assertEquals("Automatic updates are off.", texts.update(GlobeUpdate.Possible, hint = null))
        assertEquals("This is the newest forecast.", texts.update(GlobeUpdate.Newest, hint = null))
        val missing = texts.hint(state(), Lack.NotAsked)
        assertEquals("The picture for this time was not downloaded yet.", missing)
        for (update in listOf(GlobeUpdate.Possible, GlobeUpdate.Newest)) assertEquals(missing, texts.update(update, missing))
        assertEquals("Updating…", texts.update(GlobeUpdate.Running, missing))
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
