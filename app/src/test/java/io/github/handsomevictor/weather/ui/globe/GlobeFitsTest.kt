package io.github.handsomevictor.weather.ui.globe

import android.graphics.Bitmap
import android.provider.Settings
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.FontSize
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.data.remote.globe.parseGlobeManifest
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.local.Cities
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.CurrentWeather
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeCamera
import io.github.handsomevictor.weather.domain.globe.GlobeView
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.weather.weatherPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.ByteBuffer
import java.time.Instant
import kotlin.math.hypot
import kotlinx.coroutines.runBlocking

/**
 * Measures the page with the globe on phones of many sizes, with every size of the letters: nothing lies on the globe while all of it is
 * shown, and nothing ever cuts the temperature of a place. One dp is one pixel here.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w1000dp-h1000dp")
class GlobeFitsTest {
    private var animationScale = 0f
    private val animations = object : MotionDurationScale {
        override val scaleFactor get() = animationScale
    }

    @get:Rule
    val compose = createComposeRule(animations)

    private val now = Instant.parse("2026-12-23T12:20:00Z")
    private val app get() = ApplicationProvider.getApplicationContext<WeatherApp>()

    /** The first one is where the phone is. The second one looks like the same place, and others are close to each other. */
    private val places = listOf(
        "Paris" to GeoPoint(48.86, 2.29) to 7.2, "Versailles" to GeoPoint(48.80, 2.13) to 7.4, "Lyon" to GeoPoint(45.77, 4.83) to 5.1,
        "Paris, Kentucky" to GeoPoint(38.21, -84.25) to 0.3, "Reykjavik" to GeoPoint(64.14, -21.90) to -2.8,
        "Longyearbyen" to GeoPoint(78.22, 15.65) to -14.6, "Rio de Janeiro" to GeoPoint(-22.95, -43.21) to 31.4,
        "Manaus" to GeoPoint(-3.13, -60.02) to 29.0, "Beijing" to GeoPoint(39.92, 116.40) to -8.0, "Vostok" to GeoPoint(-78.46, 106.84) to -31.0,
    ).mapIndexed { index, (place, temperature) ->
        GlobePlace(place.first, isCurrentLocation = index == 0, place.second, temperature, emptyMap())
    }
    private val loaded = GlobeState(parseGlobeManifest(testJson, fixture("globe/manifest.json")), problem = null, places, now)
    private val cards = mapOf(
        "the weather" to loaded, "the weather and a problem" to loaded.copy(problem = FailureReason.SourceError),
        "only a problem" to loaded.copy(forecast = null, problem = FailureReason.SourceError), "nothing yet" to loaded.copy(forecast = null),
        "an update by hand" to loaded.copy(update = GlobeUpdate.Possible), "nothing yet by hand" to loaded.copy(forecast = null, update = GlobeUpdate.Possible),
    )
    private val pictures = run {
        val bitmap = Bitmap.createBitmap(4, 2, Bitmap.Config.ALPHA_8).apply { copyPixelsFromBuffer(ByteBuffer.wrap(ByteArray(8) { 120 })) }
        LoadedPictures(opened = loaded.forecast!!.layers.values.flatMap { it.frames }.associate { it.file to GlobePicture(bitmap) })
    }
    /** Those of the app. They must make room for everything else, too. */
    private val cities by lazy { globeCities(runBlocking { Cities { app.assets.open("cities.tsv") }.all() }) }
    private val sheets by lazy {
        val morning = Instant.parse("2026-12-23T07:17:00Z")
        val forecast = parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), morning)
        val weather = weatherPage(PlaceWeather(forecast, CurrentWeather(forecast.current!!, null)), morning, Units(), app.resources)!!
        listOf(
            GlobePointState(places[0].point, PointName.CurrentLocation, weather, problem = null, Saving.Saved),
            GlobePointState(places[7].point, PointName.Known("Manaus", "Brazil"), weather, problem = null, Saving.Possible),
            GlobePointState(GeoPoint(-22.95, -43.21), PointName.Unknown, weather = null, FailureReason.NoConnection, Saving.TooMany),
        )
    }

    private var width by mutableIntStateOf(320)
    private var height by mutableIntStateOf(459)
    private var fontScale by mutableStateOf(1f)
    private var state by mutableStateOf(loaded)
    private var point by mutableStateOf<GlobePointState?>(null)
    private var download by mutableStateOf<GlobeDownload?>(GlobeDownload(GlobeDownload.Phase.Possible, total = 193, missing = 193, megabytes = 74))

    /** Another number is a new page that remembers nothing. */
    private var visit by mutableIntStateOf(0)
    private val actions = object : GlobeActions {
        override fun onLook(new: GlobeLook) = Unit
        override fun retry() = Unit
        override fun downloadAll() = Unit
        override fun stopDownload() = Unit
        override fun choose(target: GlobeTarget) = Unit
        override fun askForWeather() = Unit
        override fun add() = Unit
        override fun close() = Unit
    }

    @Before
    fun removeAnimations() = setAnimations(0f)

    private fun setAnimations(scale: Float) {
        animationScale = scale
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    }

    private fun show() {
        lateinit var view: View
        val (shown, lines) = mutableStateOf(pictures) to mutableStateOf<GlobeLines?>(null)
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                AppTheme(dark = false) {
                    Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(width.dp, height.dp)) {
                        key(visit) { GlobeScreen(state, shown, lines, point, Units(), actions, cities, download) }
                    }
                }
            }
        }
        compose.runOnIdle {
            val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0)).build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        compose.waitForIdle()
    }

    private fun nodes(): List<SemanticsNode> = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes()
        .filter { it.layoutInfo.isPlaced }

    /** Everything on the page that one can see, beside the globe itself. */
    private fun covers(nodes: List<SemanticsNode>): List<Pair<String, Rect>> = nodes.filter { DrawnGlobeKey !in it.config }.mapNotNull { node ->
        val seen = listOf(
            SemanticsProperties.Text, SemanticsProperties.ContentDescription, SemanticsActions.OnClick, SemanticsProperties.PaneTitle,
            // The whole card.
            SemanticsProperties.VerticalScrollAxisRange,
        )
        if (seen.any { it in node.config } && !node.boundsInRoot.isEmpty) "${node.config}" to node.boundsInRoot else null
    } + ("the status bar" to Rect(0f, 0f, width.toFloat(), STATUS_BAR.toFloat()))

    /** @param isWhole when all of the globe is shown. Zoomed in, it is larger than the page. */
    private fun check(where: String, isWhole: Boolean = true): List<ShownLabel> {
        compose.waitForIdle()
        val nodes = nodes()
        val globe = nodes.single { DrawnGlobeKey in it.config }
        val drawn = globe.config[DrawnGlobeKey]()!!
        val covers = covers(nodes)
        val labels = drawn.labels
        val saved = labels.filter { it.key !is GlobeCity }
        // The places of the user come first, and there are ten of them here.
        assertTrue("$where: ${labels.map { it.text }}", labels.size - saved.size <= 6)
        for ((index, label) in labels.withIndex()) {
            assertEquals("$where: ${label.text}", 1f, label.alpha)
            assertTrue("$where: ${label.text} at ${label.area} leaves the page", label.area.left >= 0 && label.area.right <= width && label.area.bottom <= height)
            for ((name, cover) in covers) assertTrue("$where: ${label.text} at ${label.area} is cut by $name at $cover", !label.area.overlaps(cover))
            for (other in labels.drop(index + 1)) assertTrue("$where: $label and $other", !label.area.overlaps(other.area))
        }
        if (isWhole) {
            val (x, y, radius) = drawn.window
            for ((name, cover) in covers) {
                val nearest = Offset(x.toFloat().coerceIn(cover.left, cover.right), y.toFloat().coerceIn(cover.top, cover.bottom))
                val distance = hypot(nearest.x - x, nearest.y - y)
                // The round button in the corner reaches a little over the globe, in the empty corner of its square.
                val allowed = if (app.getString(R.string.globe_home) in name) 0.6 * radius else radius - 0.5
                assertTrue("$where: $name at $cover covers the globe, which is ${drawn.window}", distance >= allowed)
            }
            assertTrue("$where: the globe has only $radius", radius * 2 >= minOf(136, height * 3 / 10) - 1)
        }
        return labels
    }

    /** The place that the sheet is about can be seen. */
    private fun checkChosen(where: String, chosen: GeoPoint) {
        val nodes = nodes()
        val globe = nodes.single { DrawnGlobeKey in it.config }
        val window = globe.config[DrawnGlobeKey]()!!.window
        val camera = Regex("-?[\\d.]+").findAll(globe.config[SemanticsProperties.StateDescription]).map { it.value.toDouble() }.take(2).toList()
        // A state description has no signs. Here the globe never goes to the other side of the Earth.
        val centers = listOf(1, -1).flatMap { a -> listOf(1, -1).map { b -> GlobeCamera(camera[0] * a, camera[1] * b) } }
        val isSeen = centers.any { center ->
            val position = GlobeView(center, window.centerX, window.centerY, window.radius).positionOf(chosen)
            val dot = Offset(position.x.toFloat(), position.y.toFloat())
            position.height > 0.1 && covers(nodes).none { (_, cover) -> cover.contains(dot) }
        }
        assertTrue("$where: the chosen place is hidden", isSeen)
    }

    private fun act(label: Int) {
        val globe = nodes().single { DrawnGlobeKey in it.config }
        val action = globe.config[SemanticsActions.CustomActions].single { it.label == app.getString(label) }
        compose.runOnUiThread { action.action() }
        compose.waitForIdle()
    }

    private fun reopen(chosen: GlobePointState?) {
        point = null
        visit++
        compose.waitForIdle()
        point = chosen
        compose.waitForIdle()
    }

    private fun checkPage() {
        val where = "$width x $height, letters $fontScale"
        for ((name, next) in cards) {
            state = next
            reopen(null)
            assertTrue("$where, $name: no label", check("$where, $name").isNotEmpty())
        }
        state = loaded
        val possible = download
        for (phase in GlobeDownload.Phase.entries) {
            download = GlobeDownload(phase, total = 193, missing = 93, megabytes = 37)
            reopen(null)
            check("$where, download $phase")
        }
        download = possible
        for ((index, chosen) in sheets.withIndex()) {
            for (name in listOf("the weather", "only a problem")) {
                state = cards.getValue(name)
                reopen(chosen)
                check("$where, $name, sheet $index")
                checkChosen("$where, $name, sheet $index", chosen.point)
            }
        }
        // Zoomed in, places are below the buttons and the card, and leave the page.
        state = loaded
        for (chosen in listOf(null, sheets[1])) {
            reopen(chosen)
            for (zoom in 1..2) {
                act(R.string.globe_zoom_in)
                for (turn in listOf(R.string.globe_turn_west, R.string.globe_turn_north, R.string.globe_turn_east, R.string.globe_turn_south)) {
                    act(turn)
                    check("$where, zoom $zoom, ${app.getString(turn)}, sheet ${chosen != null}", isWhole = false)
                }
            }
        }
    }

    private fun checkPages(pages: List<Pair<Int, Int>>, scales: Collection<Float>) {
        show()
        for ((pageWidth, pageHeight) in pages) for (scale in scales) {
            width = pageWidth
            height = pageHeight
            fontScale = scale
            checkPage()
        }
    }

    /** Everything that the settings of the phone and of the app make together. */
    private val allScales = listOf(1f, 1.3f, 2f).flatMap { phone -> FontSize.entries.map { it.scale(phone) } }.toSortedSet()

    @Test
    fun `on the smallest phone, with letters of every size`() = checkPages(listOf(320 to 459), allScales)

    @Test
    @Config(qualifiers = "zh-w1000dp-h1000dp")
    fun `on the smallest phone in Chinese, with letters of every size`() = checkPages(listOf(320 to 459), allScales)

    @Test
    fun `on phones of every size`() = checkPages(PHONES, SOME_SCALES)

    @Test
    @Config(qualifiers = "zh-w1000dp-h1000dp")
    fun `on phones of every size in Chinese`() = checkPages(PHONES, SOME_SCALES)

    @Test
    fun `in landscape`() = checkPages(LANDSCAPE, SOME_SCALES)

    @Test
    @Config(qualifiers = "zh-w1000dp-h1000dp")
    fun `in landscape in Chinese`() = checkPages(LANDSCAPE, SOME_SCALES)

    /** With the animations of a normal phone, in every frame. */
    @Test
    fun `while the globe turns and while the sheet comes and goes, nothing cuts a label`() {
        setAnimations(1f)
        fontScale = 1.3f
        show()
        compose.mainClock.autoAdvance = false
        var changes = 0
        fun watch(where: String, frames: Int = 60, change: () -> Unit) {
            compose.runOnUiThread(change)
            var last: Set<Pair<Any, Offset>>? = null
            repeat(frames) { frame ->
                compose.mainClock.advanceTimeByFrame()
                val nodes = nodes()
                val drawn = nodes.single { DrawnGlobeKey in it.config }.config[DrawnGlobeKey]()!!
                val covers = covers(nodes)
                for (label in drawn.labels) {
                    val cut = covers.filter { (_, cover) -> label.area.overlaps(cover) }
                    assertTrue("$where, frame $frame: $label is cut by $cut", cut.isEmpty())
                    for (other in drawn.labels) assertTrue("$where, frame $frame: $label $other", other == label || !label.area.overlaps(other.area))
                }
                assertEquals("$where, frame $frame: one label for each place", drawn.labels.size, drawn.labels.distinctBy { it.key }.size)
                val seen = drawn.labels.mapTo(mutableSetOf()) { it.key to Offset(it.area.left, it.area.top) }
                if (last != null && seen != last) changes++
                last = seen
            }
        }
        for (name in listOf("only a problem", "the weather")) {
            watch("$name comes") { state = cards.getValue(name) }
            for (sheet in sheets) {
                watch("$name, the sheet comes") { point = sheet }
                watch("$name, the sheet goes") { point = null }
            }
        }
        val turns = nodes().single { DrawnGlobeKey in it.config }.config[SemanticsActions.CustomActions]
        for (turn in turns + turns) watch(turn.label) { turn.action() }
        assertTrue("$changes", changes > 100)
    }

    private companion object {
        const val STATUS_BAR = 24
        val SOME_SCALES = listOf(1f, 1.3f, 1.69f, 2f)

        /** The page without the tabs below it and the buttons of the phone. The first one is for a screen of 320 x 480 dp. */
        val PHONES = listOf(320 to 371, 320 to 690, 360 to 531, 411 to 806, 450 to 850)
        val LANDSCAPE = listOf(488 to 259, 520 to 235, 700 to 300, 860 to 351)
    }
}
