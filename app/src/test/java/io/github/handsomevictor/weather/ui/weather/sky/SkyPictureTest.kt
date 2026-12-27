package io.github.handsomevictor.weather.ui.weather.sky

import android.os.Looper
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.domain.Sky
import io.github.handsomevictor.weather.domain.WeatherCondition
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.places.OpenPlace
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.LocalAppColors
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import io.github.handsomevictor.weather.ui.weather.PlacePage
import io.github.handsomevictor.weather.ui.weather.WeatherContent
import io.github.handsomevictor.weather.ui.weather.WeatherPager
import io.github.handsomevictor.weather.ui.weather.WeatherState
import io.github.handsomevictor.weather.ui.weather.weatherPage
import java.time.Duration
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Looks at the skies as a phone draws them, also with the texts and the cards of the whole page in front of them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h900dp-mdpi")
class SkyPictureTest {
    @get:Rule
    val compose = createComposeRule()

    private var sky by mutableStateOf(Sky(1f))
    private var dark by mutableStateOf(false)

    /** Null for the sky alone. */
    private var page by mutableStateOf<Inks?>(null)
    private var movesSky by mutableStateOf(false)

    /** The sky only moves in front of everything else. */
    private val window = object : WindowInfo {
        override val isWindowFocused = true
    }

    /** What of the page can be seen. */
    private enum class Inks { Nothing, SkyTexts, SoftSkyTexts, Cards }

    private object Front : InFront {
        override val textEnd get() = TEXT_END.toFloat()
        override val textRight get() = 200f
        override fun firstCard(size: Size) = Rect(16f, TEXT_END + 10f, size.width - 16f, size.height)
    }

    /** Android draws no shader with the processor. */
    @Before
    fun drawLikeAPhone() {
        System.setProperty(RENDER_MODE, "hardware")
        compose.setContent {
            val inks = page
            if (inks == null) {
                key(sky, dark) { AppTheme(dark) { SkyBackground(sky, front = Front) } }
            } else {
                key(dark) { AppTheme(dark) { CompositionLocalProvider(LocalReduceMotion provides !movesSky, LocalWindowInfo provides window) { Page(inks) } } }
            }
        }
    }

    /** The real page with long texts. Of its texts and lines only those can be seen that [inks] says. */
    @Composable
    private fun Page(inks: Inks) {
        val none = Color.Transparent
        val colors = AppTheme.colors.copy(
            textPrimary = none, textSecondary = none, textTertiary = none, rain = none, temperature = none, temperatureTrend = none, temperatureText = none, divider = none,
        ).let { if (inks == Inks.Cards) it.copy(cardOnSky = MARK) else it }
        val real = onSky()
        val onSky = OnSky(if (inks == Inks.SkyTexts) real.text else none, if (inks == Inks.SoftSkyTexts) real.soft else none, real.button, dot = none, line = none, skeleton = none)
        CompositionLocalProvider(LocalAppColors provides colors, LocalOnSky provides onSky, LocalContentColor provides none) {
            WeatherPager(listOf(1, 2), remember { OpenPlace() }, onOpenPlaces = {}) { _, _, away ->
                PlacePage(state(sky), onRefresh = {}, away = away, alerts = {})
            }
        }
    }

    private val weather by lazy {
        val now = Instant.parse("2026-12-23T07:17:00Z")
        val forecast = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), now)
        weatherPage(PlaceWeather(forecast, CurrentWeather(forecast.current!!, null)), now, Units(), ApplicationProvider.getApplicationContext<WeatherApp>().resources)!!
    }

    private fun state(sky: Sky) = WeatherState(
        null, "Saint-Germain-en-Laye and more", "Local time tomorrow 13:59 · Updated 08:17",
        WeatherContent.Loaded(weather.copy(sky = sky, summary = "Thunderstorm with hail · High 10°, low 6°", comparison = "Feels like 4° · 1° colder than yesterday at this time")),
    )

    @After
    fun drawAsBefore() {
        System.clearProperty(RENDER_MODE)
    }

    private fun picture(sky: Sky, dark: Boolean = false): PixelMap {
        // Otherwise it is sometimes a picture of the page before.
        compose.runOnIdle {
            this.sky = sky
            this.dark = dark
        }
        compose.waitForIdle()
        return compose.onRoot().captureToImage().toPixelMap()
    }

    private fun of(condition: WeatherCondition, daylight: Float = 1f, twilight: Float = 0f) =
        Sky.of(condition, Instant.EPOCH, null, isDay = true).copy(daylight = daylight, twilight = twilight)

    private val lights = listOf(1f to 0f, 0.5f to 1f, 0f to 0f)

    private fun contrast(one: Double, other: Double): Double = (maxOf(one, other) + 0.05) / (minOf(one, other) + 0.05)

    private fun PixelMap.luminances() = DoubleArray(width * height) { this[it % width, it / width].luminance().toDouble() }

    private fun page(sky: Sky, dark: Boolean, inks: Inks = Inks.Nothing): PixelMap {
        compose.runOnIdle { page = inks }
        return picture(sky, dark)
    }

    /** Every pixel of every letter, and all that are not further away than [AROUND]. */
    private fun letters(dark: Boolean, inks: Inks): IntArray {
        val sky = of(WeatherCondition.Clear, daylight = 0f)
        val (without, with) = page(sky, dark) to page(sky, dark, inks)
        val width = with.width
        val letters = (0 until width * with.height).filter { with[it % width, it / width] != without[it % width, it / width] }
        assertTrue("$inks are on the page: ${letters.size}", letters.size > 500)
        val around = (-AROUND..AROUND).flatMap { y -> (-AROUND..AROUND).map { x -> x to y } }
        return letters.flatMap { at -> around.map { (x, y) -> at % width + x to at / width + y } }
            .filter { (x, y) -> x in 0 until width && y in 0 until with.height }.map { (x, y) -> y * width + x }.distinct().toIntArray()
    }

    private fun cards(dark: Boolean): IntArray {
        val with = page(of(WeatherCondition.Clear), dark, Inks.Cards)
        return (0 until with.width * with.height).filter { with[it % with.width, it / with.width] == MARK }.toIntArray().also { assertTrue("cards: ${it.size}", it.size > 100_000) }
    }

    /** All kinds of weather by day, at sunset and in the night. What falls is somewhere else with every wind. */
    private fun allSkies(): List<Pair<String, Sky>> = WeatherCondition.entries.flatMap { condition ->
        lights.flatMap { (daylight, twilight) ->
            val sky = of(condition, daylight, twilight)
            val winds = if (sky.rain > 0 || sky.snow > 0) listOf(-0.6f, 0f, 0.3f) else listOf(0f)
            winds.map { "$condition, daylight $daylight, wind $it" to sky.copy(wind = it) }
        }
    }

    /** A colour of texts, and every pixel that can be behind or beside one of them. */
    private class Ink(val name: String, val color: Color, val places: IntArray)

    /** All texts of the page, on the sky and on the cards. */
    private fun inks(dark: Boolean, scrolled: Float): List<Ink> {
        page(Sky(1f), dark)
        if (scrolled > 0) compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, scrolled) }
        val letters = letters(dark, Inks.SkyTexts)
        val softLetters = letters(dark, Inks.SoftSkyTexts)
        val cards = cards(dark)
        return compose.runOnIdle {
            val resources = ApplicationProvider.getApplicationContext<WeatherApp>().resources
            fun color(name: String) = Color(resources.getColor(resources.getIdentifier("${if (dark) "dark" else "light"}_$name", "color", resources.getResourcePackageName(R.string.app_name)), null))
            listOf(Ink("white", Color(resources.getColor(R.color.sky_text, null)), letters), Ink("soft white", Color(resources.getColor(R.color.sky_text_soft, null)), softLetters)) +
                listOf("text_primary", "text_secondary", "text_tertiary", "temperature_text", "rain").map { Ink("$it on a card", color(it), cards) }
        }
    }

    /** What cannot be read on this picture. */
    private fun PixelMap.weak(inks: List<Ink>): List<String> {
        val behind = luminances()
        return inks.mapNotNull { ink ->
            val worst = ink.places.minBy { contrast(behind[it], ink.color.luminance().toDouble()) }
            val contrast = contrast(behind[worst], ink.color.luminance().toDouble())
            if (contrast < 4.5) "${ink.name}: %.2f at ${worst % width}, ${worst / width}".format(contrast) else null
        }
    }

    /** Every text of the page on every pixel behind it: beside clouds and beams, with drops and flakes around the letters, and through the cards. */
    private fun checkAllTexts(dark: Boolean, scrolled: Float) {
        val inks = inks(dark, scrolled)
        var before = 0
        val weak = allSkies().flatMap { (name, sky) ->
            val picture = page(sky, dark)
            assertFalse("$name: the picture still shows the sky before", picture.buffer.contentHashCode() == before)
            before = picture.buffer.contentHashCode()
            picture.weak(inks).map { "$name, $it" }
        }
        assertEquals("", weak.joinToString("\n"))
    }

    /**
     * The same while everything moves: at every moment other drops meet, and other clouds are behind the texts. A thunderstorm is seen in the
     * brightest moments of its flashes too, when the whole sky and all drops in it are lit.
     */
    private fun checkAllTextsInMotion(dark: Boolean) {
        val inks = inks(dark, scrolled = 0f)
        page(of(WeatherCondition.Thunderstorm), dark)
        compose.mainClock.autoAdvance = false
        // About the time of the sky. It begins to move in one of the next frames, see below.
        var start = compose.mainClock.currentTime - 100_000
        compose.runOnUiThread { movesSky = true }
        repeat(5) {
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idle()
        }
        fun seconds() = (compose.mainClock.currentTime - start) / 1_000.0
        fun wait(millis: Long) {
            if (sky.rain > 0 || sky.snow > 0) return compose.mainClock.advanceTimeBy(millis)
            // Between the frames of a dry sky, the app waits with the clock of Android.
            repeat((millis / 95).toInt()) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(95))
                compose.mainClock.advanceTimeBy(95)
            }
        }
        fun waitUntil(moment: Double) = wait(((moment - seconds()) * 1_000).toLong())
        fun picture() = compose.onRoot().captureToImage().toPixelMap()
        fun PixelMap.brightness() = (0 until height).sumOf { this[width - 2, it].luminance().toDouble() } / height
        var isExact = false
        val weak = mutableListOf<String>()
        // Thunderstorms first: the time of the sky is only known exactly before it was dry.
        for (condition in WeatherCondition.entries.sortedByDescending { of(it).thunder }) for ((daylight, twilight) in lights) {
            compose.runOnUiThread { sky = of(condition, daylight, twilight) }
            // Until this sky has replaced the one before.
            wait(2_000)
            fun look(what: String): Double {
                val picture = picture()
                weak += picture.weak(inks).map { "$condition, daylight $daylight, $what, second %.2f: $it".format(seconds()) }
                return picture.brightness()
            }
            repeat(4) {
                wait(570)
                if (lightning(seconds()) > 0) wait(1_000)
                look("in motion")
            }
            if (of(condition).thunder > 0) repeat(2) {
                val next = generateSequence(seconds()) { it + LIGHTNING_SECONDS }.map(::lastLightning).first { it > seconds() }
                waitUntil(next - 0.1)
                val before = picture().brightness()
                if (!isExact) {
                    val isSeen = (1..60).any { compose.mainClock.advanceTimeByFrame(); picture().brightness() > BRIGHTER * before }
                    assertTrue("no flash until ${seconds()}", isSeen)
                    start += ((seconds() - next) * 1_000).toLong()
                    isExact = true
                }
                for (after in listOf(0.02, 0.05, 0.1, 0.18, 0.42, 0.5)) {
                    waitUntil(next + after)
                    val brightness = look("$after seconds after a flash")
                    if (after < 0.06) assertTrue("no flash at ${seconds()}: $brightness, before it $before", brightness > BRIGHTER * before)
                }
            }
        }
        assertEquals("", weak.joinToString("\n"))
    }

    @Test
    fun `all texts are readable while the sky moves in the light theme`() = checkAllTextsInMotion(dark = false)

    @Test
    fun `all texts are readable while the sky moves in the dark theme`() = checkAllTextsInMotion(dark = true)

    @Test
    fun `all texts are readable on every sky in the light theme`() = checkAllTexts(dark = false, scrolled = 0f)

    @Test
    fun `all texts are readable on every sky in the dark theme`() = checkAllTexts(dark = true, scrolled = 0f)

    @Test
    fun `and when the header is small`() = checkAllTexts(dark = false, scrolled = 1_000f)

    @Test
    fun `and on the way there`() = checkAllTexts(dark = true, scrolled = 130f)

    @Test
    fun `day, evening and night are different`() {
        val (day, evening, night) = lights.map { (daylight, twilight) -> picture(of(WeatherCondition.Clear, daylight, twilight))[200, 700] }
        assertTrue("the day is blue: $day", day.blue > day.red + 0.2f && day.luminance() > 0.15f)
        assertTrue("the evening is red: $evening", evening.red > evening.blue)
        assertTrue("the night is dark: $night", night.luminance() < 0.05f)
    }

    @Test
    fun `without weather, the sky is grey and has no sun, clouds or stars`() {
        for (dark in listOf(false, true)) {
            val picture = picture(Sky.Unknown, dark)
            for (y in 0 until picture.height step 20) {
                val colors = (0 until picture.width).map { picture[it, y] }
                assertTrue("row $y", colors.maxOf { it.luminance() } - colors.minOf { it.luminance() } < 0.005f)
                assertTrue("row $y: ${colors[0]}", colors[0].blue - colors[0].red < 0.13f)
            }
        }
    }

    @Test
    fun `the dark theme has a darker sky`() {
        val sky = of(WeatherCondition.Overcast)
        assertTrue(picture(sky, dark = true)[200, 700].luminance() < 0.7f * picture(sky, dark = false)[200, 700].luminance())
    }

    /** The cards let the sky shine through. Snow behind them would look like a grey bar. */
    @Test
    fun `snow lies on the card and not behind it`() {
        val sky = of(WeatherCondition.HeavySnow, daylight = 0f)
        val picture = picture(sky, dark = true)
        val card = TEXT_END + 10
        fun rows(y: Int) = (60 until picture.width - 60).map { picture[it, y].luminance() }.sorted().let { it[it.size / 2] }
        assertTrue("on it: ${rows(card - 2)}", rows(card - 2) > 0.6f)
        assertTrue("behind it: ${rows(card + 2)}", rows(card + 2) < 0.2f)
        // At the sides it follows the round corners: nothing is in the air beside them.
        assertTrue(picture[18, card + 2].luminance() < 0.2f && picture[picture.width - 19, card + 2].luminance() < 0.2f)
    }

    /** Pixels that are much brighter than the ones a little to their left. */
    private fun PixelMap.bright(top: Int, bottom: Int): Int = (top until bottom).sumOf { y -> (3 until width).count { x -> this[x, y].luminance() > this[x - 3, y].luminance() + 0.04f } }

    @Test
    fun `more rain can be seen, and more snow too`() {
        for (falls in listOf(
            listOf(WeatherCondition.Overcast, WeatherCondition.Drizzle, WeatherCondition.LightRain, WeatherCondition.Rain, WeatherCondition.HeavyRain),
            listOf(WeatherCondition.Overcast, WeatherCondition.LightSnow, WeatherCondition.Snow, WeatherCondition.HeavySnow),
        )) {
            val bright = falls.map { picture(of(it)).bright(400, 880) }
            assertTrue("$falls: $bright", bright.zipWithNext().all { (less, more) -> more > 1.3 * less + 20 })
        }
    }

    @Test
    fun `snow lies on the first card, and there are stars in a clear night only`() {
        val y = TEXT_END + 9
        assertTrue(picture(of(WeatherCondition.HeavySnow, daylight = 0f)).let { snow -> (60 until 350).count { snow[it, y].luminance() > 0.6f } } > 250)
        val clear = picture(of(WeatherCondition.Clear, daylight = 0f)).bright(0, 300)
        val covered = picture(of(WeatherCondition.Overcast, daylight = 0f)).bright(0, 300)
        assertTrue("$clear stars, $covered on a covered sky", clear > 40 && covered == 0)
    }

    private companion object {
        const val RENDER_MODE = "robolectric.pixelCopyRenderMode"

        /** No sky has this colour. */
        val MARK = Color(0xFFFF00FF)

        /** So much brighter is the sky at least when it flashes. */
        const val BRIGHTER = 1.25

        /** In dp, which are pixels here. */
        const val AROUND = 4
        const val TEXT_END = 300
    }
}
