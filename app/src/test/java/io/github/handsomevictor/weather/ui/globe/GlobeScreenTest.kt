package io.github.handsomevictor.weather.ui.globe

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.LocaleList
import android.provider.Settings
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.FontSize
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.local.Cities
import io.github.handsomevictor.weather.data.remote.globe.parseGlobeManifest
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.assertTextsAreReadable
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.weather.weatherPage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.ByteBuffer
import java.time.Duration
import java.time.Instant
import java.util.TimeZone
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h800dp")
class GlobeScreenTest {
    private var animationScale = 1f
    private val animations = object : MotionDurationScale {
        override val scaleFactor get() = animationScale
    }

    @get:Rule
    val compose = createComposeRule(animations)
    private val zone = TimeZone.getDefault()

    @Before
    fun moveToParis() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"))

    @After
    fun moveBack() = TimeZone.setDefault(zone)

    private val now = Instant.parse("2026-12-23T12:20:00Z")
    private val forecast = parseGlobeManifest(testJson, fixture("globe/manifest.json"))
    private val paris = GlobePlace("Paris", isCurrentLocation = true, GeoPoint(48.86, 2.29), 7.2, mapOf(now to 7.2))
    private val loading = GlobeState(forecast = null, problem = null, places = listOf(paris), now)
    private val loaded = loading.copy(forecast = forecast)

    /** With everything that the card can say. */
    private val states =
        listOf(loaded, loaded.copy(problem = FailureReason.SourceError), loading.copy(problem = FailureReason.SourceError))

    /** 7 degrees and 1 mm everywhere. */
    private val pictures by lazy {
        fun picture(pixel: Int): GlobePicture {
            val bitmap = Bitmap.createBitmap(4, 2, Bitmap.Config.ALPHA_8)
            bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(ByteArray(8) { pixel.toByte() }))
            return GlobePicture(bitmap)
        }
        val (temperature, rain) = picture(164) to picture(45)
        LoadedPictures(
            opened = forecast.layers.flatMap { (layer, pictures) ->
                pictures.frames.map { it.file to if (layer == GlobeLayer.Temperature) temperature else rain }
            }.toMap(),
        )
    }

    private val tokyo = GeoPoint(35.66, 139.75)
    private val calls = mutableListOf<String>()
    private val looks = mutableListOf<GlobeLook>()
    private val actions = object : GlobeActions {
        override fun onLook(new: GlobeLook) {
            looks += new
        }

        override fun retry() = record("retry")
        override fun downloadAll() = record("download")
        override fun stopDownload() = record("stop")
        override fun choose(target: GlobeTarget) = with(target) {
            record("choose ${point.latitude.roundToInt()} ${point.longitude.roundToInt()} ${saved?.name ?: city?.city?.english}")
        }
        override fun askForWeather() = record("weather")
        override fun add() = record("add")
        override fun close() = record("close")
        private fun record(call: String) {
            calls += call
        }
    }

    private var state by mutableStateOf(loaded)
    private var point by mutableStateOf<GlobePointState?>(null)
    private val shown = mutableStateOf(LoadedPictures())
    private var fontScale by mutableStateOf(1f)
    private var isDark by mutableStateOf(true)
    private var units by mutableStateOf(Units())
    private var goBack: () -> Unit = {}
    private var cities = emptyList<GlobeCity>()
    private var download by mutableStateOf<GlobeDownload?>(null)

    /** Another number is a new page that remembers nothing. */
    private var visit by mutableIntStateOf(0)

    private fun show(state: GlobeState = loaded, pictures: LoadedPictures = this.pictures) {
        this.state = state
        shown.value = pictures
        val lines = mutableStateOf<GlobeLines?>(null)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark = isDark) { key(visit) { GlobeScreen(this.state, shown, lines, point, units, actions, cities, download) } }
            }
            goBack = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher::onBackPressed
        }
        compose.waitForIdle()
    }

    private fun globe() = compose.onNodeWithContentDescription("Globe")
    private fun center() = globe().fetchSemanticsNode().config[SemanticsProperties.StateDescription]
    private fun slider() = compose.onNodeWithContentDescription("Time on the globe")
    private fun assertText(text: String) = compose.onNodeWithText(text).assertExists()
    private fun assertNoText(text: String) = compose.onNodeWithText(text).assertDoesNotExist()

    /** The legend is one sentence for a screen reader. */
    private fun legend() = compose.onNodeWithContentDescription("Colour scale from", substring = true)
    private fun assertLegend(text: String) = legend().assertContentDescriptionEquals(text)

    @Test
    fun `it shows the time, the unit, the source and the value in the centre`() {
        show()
        assertText("Dec 23 13:00")
        assertLegend("Colour scale from -40° to 40°")
        assertText("Data: ECMWF (CC BY 4.0) · 4 updates a day")
        assertText("Forecast of Dec 23 01:00 · zoom with two fingers")
        assertEquals("Centre: 48.9° N, 2.3° E, 7°", center())
        assertEquals(GlobeLook(GlobeLayer.Temperature, time = null), looks.single())
        units = Units(TemperatureUnit.Fahrenheit, precipitation = PrecipitationUnit.Inches)
        compose.waitForIdle()
        assertLegend("Colour scale from -40° to 80°")
        assertEquals("Centre: 48.9° N, 2.3° E, 44°", center())
    }

    /** The ring comes at once and pushes the name away, before it is certain that there is no second tap. */
    @Test
    fun `a tap on any part of the name of a city opens this city`() {
        cities = runBlocking { globeCities(Cities { ApplicationProvider.getApplicationContext<Context>().assets.open("cities.tsv") }.all()) }
        show()
        fun labels() = globe().fetchSemanticsNode().config[DrawnGlobeKey]()!!.labels.filter { it.key is GlobeCity }
        val names = labels().map { it.text }
        assertTrue("$names", names.size >= 2)
        for (name in names) for (part in listOf(0.05f, 0.5f, 0.95f)) {
            // The ring of the tap before has gone.
            compose.waitUntil { labels().any { it.text == name && it.alpha == 1f } }
            val area = labels().single { it.text == name }.area
            calls.clear()
            globe().performTouchInput { click(Offset(area.left + part * area.width, area.center.y)) }
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            assertTrue("$name at $part: $calls", calls.single().startsWith("choose ") && calls.single().endsWith(" $name"))
            visit++
            compose.waitForIdle()
        }
    }

    @Test
    fun `all days are one tap, and the size is written there before`() {
        show()
        assertNoText("Download all 12 days")
        fun phase(phase: GlobeDownload.Phase) {
            download = GlobeDownload(phase, total = 193, missing = 100, megabytes = 38)
            compose.waitForIdle()
        }
        phase(GlobeDownload.Phase.Possible)
        fun button(text: String) = compose.onNode(hasClickAction() and hasText(text))
        button("about 38 MB").assertTextEquals("Download all 12 days", "about 38 MB").performClick()
        phase(GlobeDownload.Phase.Running)
        button("Stop").assertTextEquals("Downloading 93 of 193", "Stop").performClick()
        phase(GlobeDownload.Phase.Waiting)
        button("Stop").assertTextEquals("No connection. It goes on when there is one.", "Stop").performClick()
        phase(GlobeDownload.Phase.Incomplete)
        button("Try again").assertTextEquals("Pictures that did not come: 100", "Try again").performClick()
        assertEquals(listOf("download", "stop", "stop", "download"), calls)
        phase(GlobeDownload.Phase.Done)
        compose.onNodeWithText("All 12 days are on your phone").assertHasNoClickAction()
        // Without a forecast there is nothing to load.
        phase(GlobeDownload.Phase.Possible)
        state = loading
        compose.waitForIdle()
        assertNoText("Download all 12 days")
    }

    @Test
    fun `when the user decides about the updates, there is a button for them`() {
        show(loaded.copy(update = GlobeUpdate.Possible))
        assertText("Automatic updates are off.")
        assertText("Forecast of Dec 23 01:00 · zoom with two fingers")
        compose.onNodeWithText("Update").assertIsEnabled().performClick()
        assertEquals(listOf("retry"), calls)
        state = loaded.copy(update = GlobeUpdate.Running)
        compose.onNodeWithText("Update").assertIsNotEnabled()
        assertText("Updating…")
        state = loaded.copy(update = GlobeUpdate.Newest)
        assertText("This is the newest forecast.")
        shown.value = LoadedPictures(saved = emptySet(), mayLoad = false)
        assertText("The picture for this time was not downloaded yet.")
        assertNoText("Try again")
        state = loading.copy(update = GlobeUpdate.Possible)
        assertText("Automatic updates are off, and there are no pictures yet.")
        compose.onNodeWithText("Update").assertIsEnabled()
        state = loaded
        shown.value = pictures
        assertNoText("Update")
    }

    @Test
    fun `another layer keeps the time and has its own unit`() {
        show()
        slider().performSemanticsAction(SemanticsActions.SetProgress) { it(8f) }
        compose.waitForIdle()
        assertText("Dec 24 01:00")
        compose.onNodeWithText("Precipitation").performClick().assertIsSelected()
        compose.waitForIdle()
        assertText("Dec 24 01:00–04:00")
        assertLegend("Colour scale from 1 millimeter to 50 millimeters over 3 hours")
        assertTrue(center(), center().endsWith("1 millimeter over 3 hours"))
        assertEquals(GlobeLook(GlobeLayer.Precipitation, Instant.parse("2026-12-24T00:00:00Z")), looks.last())
        compose.onNodeWithText("Back to now").performClick()
        compose.waitForIdle()
        assertText("Dec 23 13:00–16:00")
        assertEquals(GlobeLook(GlobeLayer.Precipitation, time = null), looks.last())
        assertNoText("Back to now")
    }

    @Test
    fun `while a finger moves the slider, nothing is loaded`() {
        show()
        looks.clear()
        slider().performTouchInput { down(center); repeat(5) { moveBy(Offset(20f, 0f)) } }
        // The page tells where the finger is, because what is on the phone can be shown.
        assertTrue(looks.isNotEmpty() && looks.all { it.isMoving })
        slider().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(1, looks.filterNot { it.isMoving }.map { it.time }.distinct().size)
    }

    @Test
    fun `where the finger rests, the picture is loaded`() {
        show()
        looks.clear()
        compose.mainClock.autoAdvance = false
        slider().performTouchInput { down(center); repeat(5) { moveBy(Offset(20f, 0f)) } }
        compose.mainClock.advanceTimeBy(200)
        assertTrue(looks.isNotEmpty() && looks.all { it.isMoving })
        compose.mainClock.advanceTimeBy(200)
        assertEquals(1, looks.count { !it.isMoving })
        slider().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, looks.filterNot { it.isMoving }.map { it.time }.distinct().size)
    }

    /** A globe without colours looks like a world without rain. */
    @Test
    fun `without a connection it says at once that a picture is missing`() {
        compose.mainClock.autoAdvance = false
        show(pictures = LoadedPictures(isOffline = true))
        compose.mainClock.advanceTimeBy(1_000)
        assertNoText(NOT_ON_PHONE)
        val (first, second) = forecast.layers.getValue(GlobeLayer.Temperature).frames.slice(4..5).map { it.file }
        shown.value = LoadedPictures(opened = pictures.opened.filterKeys { it == first }, saved = setOf(first), isOffline = true)
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        assertNoText(NOT_ON_PHONE)
        slider().performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        compose.mainClock.advanceTimeUntil(1_000) { compose.onAllNodesWithText("Dec 23 16:00").fetchSemanticsNodes().isNotEmpty() }
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        assertText(NOT_ON_PHONE)
        assertText("Try again")
        // It is on the phone, and is only being opened.
        shown.value = shown.value.copy(saved = setOf(first, second))
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
        assertNoText(NOT_ON_PHONE)
    }

    @Test
    fun `a slow connection is mentioned, a quick one is not`() {
        compose.mainClock.autoAdvance = false
        show(pictures = LoadedPictures(saved = emptySet()))
        compose.mainClock.advanceTimeBy(300)
        assertNoText(LOADING)
        compose.mainClock.advanceTimeBy(200)
        assertText(LOADING)
        assertNoText("Try again")
        assertText("Forecast of Dec 23 01:00 · zoom with two fingers")
        shown.value = pictures
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        assertNoText(LOADING)
        // The next one has its own time to come.
        shown.value = LoadedPictures(saved = emptySet())
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
        assertNoText(LOADING)
    }

    @Test
    fun `while the time runs, it says why it stands still`() {
        val ready = forecast.layers.getValue(GlobeLayer.Temperature).frames.take(7).map { it.file }
        val some = LoadedPictures(opened = pictures.opened.filterKeys { it in ready }, saved = emptySet())
        show(pictures = some)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Play").performClick()
        compose.mainClock.advanceTimeBy(900)
        assertNoText(LOADING)
        compose.mainClock.advanceTimeBy(2_000)
        assertText("Dec 23 19:00")
        assertText(LOADING)
        // Nothing can come, so there is no reason to wait.
        shown.value = some.copy(isOffline = true)
        compose.mainClock.advanceTimeBy(20_000)
        assertText("Dec 25 01:00")
    }

    private fun changeTheLanguage(tag: String) = compose.runOnUiThread {
        val windows = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
        for (window in windows) {
            val (resources, new) = window.resources to Configuration(window.resources.configuration)
            new.setLocales(LocaleList.forLanguageTags(tag))
            // Like Android: the resources are the same object, with other texts.
            @Suppress("DEPRECATION") resources.updateConfiguration(new, resources.displayMetrics)
            window.onConfigurationChanged(new)
            window.window.decorView.dispatchConfigurationChanged(new)
        }
    }

    /** Everything that can be read or heard, in one text. */
    private fun allTexts(): String {
        val nodes = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes()
        return nodes.joinToString("\n") { node ->
            val spoken = listOf(SemanticsProperties.ContentDescription, SemanticsProperties.StateDescription, SemanticsProperties.PaneTitle)
                .map { node.config.getOrNull(it) }
            val texts = node.config.getOrNull(SemanticsProperties.Text)?.map(Any::toString)
            val actions = node.config.getOrNull(SemanticsActions.CustomActions)?.map { it.label }
            listOf(texts, spoken, actions, node.config.getOrNull(SemanticsActions.OnClick)?.label).toString()
        }
    }

    /** From the settings of Android, while the page is open. Many texts are drawn, so the pictures are compared, too. */
    @Test
    fun `in another language, no text stays behind`() {
        val precipitation = isSelectable() and (hasText("Precipitation") or hasText("降水"))
        val steps = listOf<() -> Unit>(
            {},
            // Without a finger, because its ripple is still there for a while.
            { compose.onNode(precipitation).performSemanticsAction(SemanticsActions.OnClick) },
            { showSheet { it.copy(problem = FailureReason.NoConnection, saving = Saving.Possible) } },
        )
        show()
        for (step in steps) {
            changeTheLanguage("en")
            point = null
            visit++
            compose.waitForIdle()
            step()
            compose.waitForIdle()
            changeTheLanguage("zh")
            compose.waitForIdle()
            val (texts, picture) = allTexts() to compose.onRoot().captureToImage().toPixelMap()
            // The same page, opened in the new language.
            point = null
            visit++
            compose.waitForIdle()
            step()
            compose.waitForIdle()
            assertEquals(allTexts(), texts)
            assertTrue(texts, "温度" in texts)
            val fresh = compose.onRoot().captureToImage().toPixelMap()
            val different = picture.buffer.indices.count { picture.buffer[it] != fresh.buffer[it] }
            assertEquals("different pixels in step ${steps.indexOf(step)}", 0, different)
        }
    }

    /** The labels of the places, the days and the legend are measured by hand, and must not keep what they have measured before. */
    @Test
    fun `an open page with a new font size looks like one that is opened with it`() {
        val sheet = GlobePointState(tokyo, PointName.Known("Tokyo", "Japan"), weather = null, FailureReason.NoConnection, Saving.Possible)
        fun picture() = compose.onRoot().captureToImage().toPixelMap().buffer
        show()
        for (chosen in listOf(null, sheet)) {
            fontScale = 1f
            point = chosen
            var last = picture()
            for (next in listOf(FontSize.VeryLarge, FontSize.Small)) {
                fontScale = next.scale(1f)
                val changed = picture()
                point = null
                visit++
                compose.waitForIdle()
                point = chosen
                assertArrayEquals("$next, ${chosen?.name}", picture(), changed)
                assertFalse("$next, ${chosen?.name} has changed nothing", changed.contentEquals(last))
                last = changed
            }
        }
    }

    @Test
    fun `play runs to the end`() {
        show()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Play").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithContentDescription("Pause").assertExists()
        assertTrue(looks.last().isPlaying)
        compose.mainClock.advanceTimeBy(20_000)
        compose.onNodeWithContentDescription("Play").assertExists()
        assertText("Dec 25 01:00")
    }

    @Test
    fun `without a forecast it says why, and the globe can be used`() {
        show(loading.copy(problem = FailureReason.NoConnection), LoadedPictures())
        assertText("No connection, so there are no weather colours yet.")
        assertText("Data: ECMWF (CC BY 4.0) · 4 updates a day")
        legend().assertDoesNotExist()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf("retry"), calls)
        assertEquals("Centre: 48.9° N, 2.3° E", center())
        state = loading.copy(problem = FailureReason.SourceError)
        assertText("The weather is not available right now, so there are no colours.")
    }

    @Test
    fun `while it loads there is no error, and nothing moves when it is there`() {
        compose.mainClock.autoAdvance = false
        show(loading, LoadedPictures())
        compose.mainClock.advanceTimeBy(500)
        assertNoText("Try again")
        assertText("Loading the forecast…")
        fun top() = legend().fetchSemanticsNode().positionInRoot.y
        val before = top()
        state = loaded
        shown.value = pictures
        compose.mainClock.advanceTimeBy(2_000)
        assertText("Dec 23 13:00")
        assertEquals(before, top(), 2f)
    }

    @Test
    fun `an old forecast stays, with a sentence`() {
        show(loaded.copy(problem = FailureReason.NoConnection))
        assertText("No connection. This is the last saved forecast.")
        assertText("Forecast of Dec 23 01:00 · zoom with two fingers")
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf("retry"), calls)
        state = loaded.copy(now = now + Duration.ofHours(30))
        assertText("These pictures are old. They are from Dec 23 12:39.")
        val file = forecast.layers.getValue(GlobeLayer.Temperature).frames[4].file
        state = loaded
        shown.value = LoadedPictures(failed = mapOf(file to FailureReason.NoConnection))
        assertText("The picture for this time could not be loaded.")
    }

    @Test
    fun `the source says more, and from there opens the complete text of ECMWF`() {
        show()
        compose.onNodeWithText("Forecast of Dec 23 01:00 · zoom with two fingers").performClick()
        compose.onNodeWithText("Creative Commons Attribution 4.0", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Copyright and licence of ECMWF").performScrollTo().performClick()
        compose.onNodeWithText("Creative Commons Attribution 4.0", substring = true).assertExists()
        compose.onAllNodesWithText("Close")[1].performClick()
        assertText("About the data")
        compose.onNodeWithText("Close").performClick()
        assertNoText("About the data")
    }

    @Test
    fun `a tap chooses the place, a marker the saved place, and the space around closes`() {
        show()
        // The user is in the middle.
        val middle = middle()
        globe().performTouchInput { click(center.copy(y = middle)) }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals("choose 49 2 Paris", calls.last())
        globe().performTouchInput { click(Offset(center.x, middle + 100f)) }
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue(calls.last(), calls.last().matches(Regex("choose \\d+ 2 null")))
        globe().performTouchInput { click(Offset(4f, 4f + middle - width / 2)) }
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals("close", calls.last())
    }

    /** What a tap at a fixed place of the page finds. It tells where the globe is: 3 pixels are about 1 degree. */
    private fun tapped(): String {
        globe().performTouchInput { click(Offset(center.x, 300f)) }
        compose.mainClock.advanceTimeBy(1_000)
        return calls.last()
    }

    @Test
    fun `the globe is where it is when the page is opened again, also after a failure and after a success`() {
        show(loading, LoadedPictures())
        val above = tapped()
        for (next in listOf(loading.copy(problem = FailureReason.SourceError), loading, loaded)) {
            state = next
            val after = tapped()
            visit++
            assertEquals("${next.problem}", tapped(), after)
            if (next.problem == null) assertEquals(above, after) else assertNotEquals(above, after)
        }
    }

    @Test
    fun `the open sheet covers no part of the globe`() {
        show(loading, LoadedPictures())
        for (next in listOf(loading.copy(problem = FailureReason.SourceError), loaded)) {
            state = next
            point = null
            compose.waitForIdle()
            showSheet { it.copy(saving = Saving.Possible) }
            val text = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)).fetchSemanticsNode().boundsInRoot
            globe().performTouchInput { click(Offset(center.x, text.top - HANDLE - 3)) }
            compose.mainClock.advanceTimeBy(1_000)
            assertEquals("just above the sheet, ${next.problem}", "close", calls.last())
            globe().performTouchInput { click(center.copy(y = text.top - HANDLE - width / 2f)) }
            compose.mainClock.advanceTimeBy(1_000)
            assertTrue(calls.last(), calls.last().startsWith("choose"))
        }
    }

    /** The middle of the globe on the screen: the marker of the user is there at the start. */
    private fun middle(): Float {
        val layers = compose.onNodeWithText("Temperature").fetchSemanticsNode().boundsInRoot
        val card = compose.onNodeWithContentDescription("Play").fetchSemanticsNode().boundsInRoot
        return (layers.bottom + card.top) / 2
    }

    private fun showSheet(change: (GlobePointState) -> GlobePointState = { it }) {
        point = change(GlobePointState(tokyo, PointName.Known("Tokyo", "Japan"), weather = null, problem = null, saving = null))
        compose.waitForIdle()
    }

    @Test
    fun `the sheet has the name, the weather and the value from the globe`() {
        show()
        val morning = Instant.parse("2026-12-23T07:17:00Z")
        val weather = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), morning)
        val resources = ApplicationProvider.getApplicationContext<WeatherApp>().resources
        val page = weatherPage(PlaceWeather(weather, CurrentWeather(weather.current!!, null)), morning, Units(), resources)!!
        showSheet { it.copy(name = PointName.Searching) }
        compose.onNodeWithContentDescription("Loading the weather").assertExists()
        assertText("On the globe · Dec 23 13:00: 7°")
        assertText("35.66° N, 139.75° E")
        point = point!!.copy(name = PointName.Known("Tokyo", "Japan"), weather = page)
        assertText("Tokyo")
        assertText("Japan · 35.66° N, 139.75° E")
        compose.onNode(hasText(page.temperature) and hasText(page.summary!!)).assertExists()
        // The page behind has given its place.
        legend().assertDoesNotExist()
        compose.onNodeWithContentDescription("Close").performClick()
        assertEquals("close", calls.last())
        point = null
        compose.waitForIdle()
        assertNoText("Tokyo")
        legend().assertExists()
    }

    @Test
    fun `the back gesture closes the sheet first`() {
        show()
        showSheet()
        compose.runOnUiThread { goBack() }
        assertEquals(listOf("close"), calls)
    }

    @Test
    fun `a problem in the sheet has a button`() {
        show()
        showSheet { it.copy(problem = FailureReason.NoConnection) }
        assertText("There is no internet connection.")
        compose.onNodeWithText("Try again").performClick()
        assertEquals(listOf("weather"), calls)
    }

    @Test
    fun `the button for saving says honestly what has happened`() {
        show()
        showSheet()
        assertNoText("Add to my places")
        point = point!!.copy(saving = Saving.Possible)
        compose.onNodeWithText("Add to my places").performClick()
        assertEquals(listOf("add"), calls)
        point = point!!.copy(saving = Saving.Running)
        compose.onNodeWithText("Add to my places").assertIsNotEnabled()
        assertNoText("In my places")
        point = point!!.copy(saving = Saving.Saved)
        assertText("In my places")
        assertNoText("Add to my places")
        point = point!!.copy(saving = Saving.TooMany)
        assertText("There is room for 20 places. Please delete one first.")
    }

    /** Everything that a finger can do. */
    @Test
    fun `a screen reader can turn the globe and ask for the weather`() {
        show()
        fun run(label: String) {
            val action = globe().fetchSemanticsNode().config[SemanticsActions.CustomActions].single { it.label == label }
            compose.runOnUiThread { action.action() }
            compose.waitForIdle()
        }
        run("Turn to the east")
        assertEquals("Centre: 48.9° N, 32.3° E, 7°", center())
        run("Zoom in")
        run("Turn to the south")
        assertEquals("Centre: 33.9° N, 32.3° E, 7°", center())
        globe().performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("choose 34 32 null", calls.last())
        compose.onNodeWithContentDescription("Back to my place").performClick()
        compose.waitForIdle()
        assertEquals("Centre: 48.9° N, 2.3° E, 7°", center())
        compose.onNodeWithContentDescription("Back to my place").assertDoesNotExist()
    }

    /** Only drawing may follow the finger. Everything else costs time in every frame. */
    @Test
    fun `turning the globe composes nothing`() {
        show()
        fun compositions() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
        val middle = middle()
        globe().performTouchInput { down(center.copy(y = middle)); repeat(4) { moveBy(Offset(15f, 0f)) } }
        compose.waitForIdle()
        val before = compositions()
        globe().performTouchInput { repeat(30) { moveBy(Offset(3f, 1f)) } }
        compose.waitForIdle()
        assertEquals(before, compositions())
        globe().performTouchInput { up() }
        compose.waitForIdle()
        assertTrue(center(), center() != "Centre: 48.9° N, 2.3° E, 7°")
    }

    @Test
    fun `the user is found, and the globe turns there only when nobody has touched it`() {
        val berlin = paris.copy(point = GeoPoint(52.52, 13.41))
        show(loaded.copy(places = emptyList()))
        assertEquals("Centre: 25.0° N, 15.0° E, 7°", center())
        state = loaded
        compose.waitForIdle()
        assertEquals("Centre: 48.9° N, 2.3° E, 7°", center())
        val middle = middle()
        globe().performTouchInput { down(center.copy(y = middle)); repeat(9) { moveBy(Offset(15f, 0f)) }; advanceEventTime(500); up() }
        compose.waitForIdle()
        val turned = center()
        state = loaded.copy(places = listOf(berlin))
        compose.waitForIdle()
        assertEquals(turned, center())
    }

    @Test
    fun `without animations everything is there in one frame`() {
        val resolver = ApplicationProvider.getApplicationContext<WeatherApp>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        animationScale = 0f
        show()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Precipitation").performClick()
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        assertLegend("Colour scale from 1 millimeter to 50 millimeters over 3 hours")
        slider().performSemanticsAction(SemanticsActions.SetProgress) { it(8f) }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        assertText("Dec 24 01:00–04:00")
    }

    @Test
    fun `everything that can be tapped has a name`() {
        show(loaded.copy(problem = FailureReason.NoConnection))
        for (node in compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()) {
            val name = node.config.getOrNull(SemanticsProperties.ContentDescription) ?: node.config.getOrNull(SemanticsProperties.Text)
            assertTrue("${node.config}", !name.isNullOrEmpty())
        }
    }

    /** Opens the text about the source of the pictures, and from there the one that ECMWF asks for. Closes both again. */
    private fun inAboutDialog(check: () -> Unit) {
        state = loaded
        val resources = ApplicationProvider.getApplicationContext<WeatherApp>().resources
        val about = resources.getString(R.string.globe_about_data)
        val opens = SemanticsMatcher("opens '$about'") { it.config.getOrNull(SemanticsActions.OnClick)?.label == about }
        compose.onNode(opens).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(isDialog()).assertExists()
        // A screen reader can jump from one part to the next.
        for (title in listOf(R.string.globe_about_from, R.string.globe_about_way, R.string.globe_about_detail, R.string.globe_about_problem)) {
            compose.onNode(hasText(resources.getString(title)) and isHeading()).assertExists()
        }
        check()
        val attribution = hasText("does not accept any liability", substring = true)
        compose.onNode(attribution).assertDoesNotExist()
        compose.onNode(hasText(resources.getString(R.string.globe_about_words)) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(attribution).assertExists()
        check()
        val close = compose.onAllNodesWithText(resources.getString(R.string.globe_close))
        close[1].performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(attribution).assertDoesNotExist()
        close[0].performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun `every text can be read in both themes`() {
        show()
        for (dark in listOf(true, false)) {
            isDark = dark
            for (next in states) {
                state = next
                compose.assertTextsAreReadable("dark: $dark, ${next.problem}")
            }
            inAboutDialog { compose.assertTextsAreReadable("dark: $dark, about the data") }
            for (saving in Saving.entries) {
                showSheet { it.copy(problem = FailureReason.NoConnection, saving = saving) }
                compose.assertTextsAreReadable("dark: $dark, sheet, $saving")
            }
            point = null
        }
    }

    /** In both languages, from a normal phone to the smallest one, and with the largest fonts. */
    private fun checkTexts() {
        val sheet = GlobePointState(
            tokyo, PointName.Known("Saint-Paul-Trois-Châteaux", "France"), weather = null, FailureReason.NoConnection, Saving.Possible,
        )
        show()
        for (scale in listOf(1f, 1.3f, 2f)) {
            fontScale = scale
            for (next in states) {
                state = next
                compose.assertPageFits("$scale ${next.problem}")
            }
            inAboutDialog { compose.assertPageFits("about the data at $scale") }
            for (saving in listOf(Saving.Possible, Saving.Saved, Saving.TooMany)) {
                point = sheet.copy(saving = saving)
                compose.assertPageFits("sheet at $scale")
            }
            point = null
        }
    }

    @Test
    fun `no text is cut on a normal phone`() = checkTexts()

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun `no text is cut on the smallest phone`() = checkTexts()

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp")
    fun `no text is cut on the smallest phone in Chinese`() = checkTexts()

    @Test
    @Config(qualifiers = "w800dp-h380dp-land")
    fun `no text is cut in landscape`() = checkTexts()

    /** The room for a text beside a button is the smallest here. */
    @Test
    @Config(qualifiers = "w568dp-h320dp-land")
    fun `no text is cut on the smallest phone in landscape`() = checkTexts()

    @Test
    @Config(qualifiers = "zh-w568dp-h320dp-land")
    fun `no text is cut on the smallest phone in landscape in Chinese`() = checkTexts()

    private companion object {
        /** The height of the handle of a sheet. */
        const val HANDLE = 48f
        const val LOADING = "Loading the picture for this time…"
        const val NOT_ON_PHONE = "No connection. No picture for this time."
    }
}
