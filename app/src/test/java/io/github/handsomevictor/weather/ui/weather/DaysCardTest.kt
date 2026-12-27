package io.github.handsomevictor.weather.ui.weather

import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.theme.AppTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class DaysCardTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = Instant.parse("2026-12-23T07:17:00Z")
    private val real = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), now)

    /** The card when every day has this [probability]. Without the percentages and their name, so that only the drops are different. */
    private fun card(probability: Int?): DaysCard {
        val forecast = real.copy(days = real.days.map { it.copy(precipitationProbability = probability) })
        val card = weatherPage(PlaceWeather(forecast, null), now, Units(), ApplicationProvider.getApplicationContext<WeatherApp>().resources)!!.days!!
        return card.copy(chanceName = "", days = card.days.map { day -> day.copy(chance = day.chance?.let { "" }) })
    }

    /** As in the widget: a row of blue drops looks like rain. */
    @Test
    fun `a day without rain has the outline of a drop in the colour of the text`() {
        var card by mutableStateOf(card(null))
        var isDark by mutableStateOf(false)
        lateinit var view: View
        var rain = 0
        compose.setContent {
            view = LocalView.current
            AppTheme(isDark) {
                rain = AppTheme.colors.rain.toArgb()
                DaysCard(card)
            }
        }
        fun picture(probability: Int?): IntArray {
            card = card(probability)
            compose.waitForIdle()
            val bitmap = createBitmap(view.width, view.height)
            compose.runOnIdle { view.draw(Canvas(bitmap)) }
            return IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        }
        for (theme in listOf(false, true)) {
            isDark = theme
            val (none, dry, wet) = listOf(null, 0, 1).map(::picture)
            fun drops(picture: IntArray) = picture.indices.count { picture[it] != none[it] }
            fun blue(picture: IntArray) = picture.count { it == rain }
            assertTrue("dark $theme: ${blue(wet)} blue pixels", blue(wet) > 1000)
            assertEquals("dark $theme", 0, blue(dry))
            // Empty inside, and still well visible.
            assertTrue("dark $theme: ${drops(dry)} of ${drops(wet)} pixels", drops(dry) > drops(wet) / 4 && drops(dry) < drops(wet) * 0.9)
        }
    }
}
