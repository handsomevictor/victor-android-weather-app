package io.github.handsomevictor.weather.ui.alerts

import android.Manifest
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import io.github.handsomevictor.weather.alert
import io.github.handsomevictor.weather.beijing
import io.github.handsomevictor.weather.data.repo.AlertChoices
import io.github.handsomevictor.weather.data.repo.AlertCoverage
import io.github.handsomevictor.weather.data.repo.AlertDetails
import io.github.handsomevictor.weather.data.repo.AlertDetection
import io.github.handsomevictor.weather.data.repo.AlertDiagnostics
import io.github.handsomevictor.weather.data.repo.AlertFailure
import io.github.handsomevictor.weather.data.repo.AlertProvider
import io.github.handsomevictor.weather.data.repo.CheckInterval
import io.github.handsomevictor.weather.data.repo.CheckOutcome
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.CheckRecord
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.AlertPeriod
import io.github.handsomevictor.weather.domain.alerts.OfficialText
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import io.github.handsomevictor.weather.domain.alerts.withPeriods
import io.github.handsomevictor.weather.notify.AlertChannel
import io.github.handsomevictor.weather.paris
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.assertTextsAreReadable
import io.github.handsomevictor.weather.ui.navigation.AlertDiagnosticsRoute
import io.github.handsomevictor.weather.ui.navigation.AlertHistoryRoute
import io.github.handsomevictor.weather.ui.navigation.AlertRoute
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h2000dp")
class AlertPagesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val now = Instant.parse("2026-12-23T15:05:00Z")
    private val everything = PhoneAccess(notifications = true, blocked = emptySet(), battery = true, exactAlarms = true)
    private val nothing = PhoneAccess(notifications = false, blocked = emptySet(), battery = false, exactAlarms = false)
    private val done = mutableListOf<Any>()

    private val actions = object : AlertSettingsActions {
        override fun setOn(on: Boolean) { done += on }
        override fun setOn(place: Place, on: Boolean) { done += place.name to on }
        override fun setMinimumLevel(level: AlertLevel) { done += level }
        override fun setInterval(interval: CheckInterval) { done += interval }
    }

    @Before
    fun phoneInFrance() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"))

    private fun show(content: @Composable () -> Unit) = compose.setContent { AppTheme(dark = true, content) }
    private fun text(text: String) = compose.onNodeWithText(text, substring = true)

    /** Also of the switches and buttons that cannot be used. */
    @Test
    fun `every text can be read in both themes`() {
        val alerts = AlertLevel.entries.map { alert(it) }
        val late = state(diagnostics.copy(lastSuccess = null))
        val pages = mapOf<String, @Composable () -> Unit>(
            "off" to { AlertSettingsScreen(settings(false), nothing, actions, {}, {}) },
            "on" to { AlertSettingsScreen(settings(true), nothing, actions, {}, {}) },
            "on and allowed" to { AlertSettingsScreen(settings(true), everything, actions, {}, {}) },
            "an alert" to { AlertScreen(details()) {} },
            "an alert that is over" to { AlertScreen(details(endedAt = now - Duration.ofMinutes(5))) {} },
            "the cards" to { AlertCards(alerts, now, paris.zone, {}) },
            "diagnostics" to { AlertDiagnosticsScreen(state(), everything, {}, {}) },
            "diagnostics, late and not allowed" to { AlertDiagnosticsScreen(late, nothing, {}, {}) },
            "diagnostics without a place" to { AlertDiagnosticsScreen(state(hasPlace = false), everything, {}, {}) },
            "past alerts" to { AlertHistoryScreen(history(), {}, {}) },
        )
        var page by mutableStateOf(pages.keys.first())
        var dark by mutableStateOf(true)
        compose.setContent {
            AppTheme(dark) { Box(Modifier.fillMaxSize().background(AppTheme.colors.background)) { key(page) { pages.getValue(page)() } } }
        }
        for (theme in listOf(true, false)) for (next in pages.keys) {
            page = next
            dark = theme
            compose.assertTextsAreReadable("$next, dark: $theme")
        }
    }

    // --- settings ---

    private val places = listOf(CoveredPlace(paris, AlertCoverage.Official), CoveredPlace(beijing, AlertCoverage.BestEffort))
    private fun settings(on: Boolean) = AlertSettingsState(AlertChoices(isOn = on, mutedPlaces = setOf(beijing.id)), places)

    @Test
    fun `the permission is explained before Android asks for it`() {
        show { AlertSettingsScreen(settings(false), nothing, actions, {}, {}) }
        compose.onNode(isToggleable() and hasText("Notifications for alerts")).performClick()
        assertEquals(listOf<Any>(true), done)
        text("Android asks you now.").assertExists()
        assertNull("not yet", shadowOf(compose.activity).lastRequestedPermission)
        text("Continue").performClick()
        compose.waitForIdle()
        val asked = shadowOf(compose.activity).lastRequestedPermission.requestedPermissions
        assertArrayEquals(arrayOf(Manifest.permission.POST_NOTIFICATIONS), asked)
        text("Android asks you now.").assertDoesNotExist()
    }

    @Test
    fun `not now leaves the alerts switched on without asking`() {
        show { AlertSettingsScreen(settings(false), nothing, actions, {}, {}) }
        compose.onNode(isToggleable() and hasText("Notifications for alerts")).performClick()
        text("Not now").performClick()
        compose.waitForIdle()
        assertNull(shadowOf(compose.activity).lastRequestedPermission)
        assertEquals(listOf<Any>(true), done)
    }

    @Test
    fun `with the permission, or when switching off, nothing is asked`() {
        var state by mutableStateOf(settings(false))
        show { AlertSettingsScreen(state, everything, actions, {}, {}) }
        compose.onNode(isToggleable() and hasText("Notifications for alerts")).performClick()
        text("Android asks you now.").assertDoesNotExist()
        state = settings(true)
        compose.onNode(isToggleable() and hasText("Notifications for alerts")).performClick()
        text("Android asks you now.").assertDoesNotExist()
        assertEquals(listOf<Any>(true, false), done)
    }

    @Test
    fun `while alerts are off there is nothing to choose`() {
        var state by mutableStateOf(settings(false))
        show { AlertSettingsScreen(state, nothing, actions, {}, {}) }
        val titles = listOf("Places", "From this level on", "Check every", "Notifications are not allowed")
        for (title in titles) text(title).assertDoesNotExist()
        state = settings(true)
        for (title in titles) text(title).assertExists()
    }

    @Test
    fun `every choice of the settings arrives`() {
        val opened = mutableListOf<Any>()
        val access = everything.copy(blocked = setOf(AlertChannel.Yellow, AlertChannel.Red))
        show { AlertSettingsScreen(settings(true), access, actions, {}, { opened += it }) }
        compose.onNode(isToggleable() and hasText("Paris")).assertIsOn().performClick()
        compose.onNode(isToggleable() and hasText("北京")).performClick()
        compose.onNode(isSelectable() and hasText("Orange")).assertIsSelected()
        compose.onNode(isSelectable() and hasText("Red")).performClick()
        compose.onNode(isSelectable() and hasText("30 minutes")).assertIsSelected()
        compose.onNode(isSelectable() and hasText("15 minutes")).performClick()
        text("Diagnostics").performClick()
        assertEquals(listOf<Any>("Paris" to false, "北京" to true, AlertLevel.Red, CheckInterval.Minutes15), done)
        assertEquals(listOf<Any>(AlertDiagnosticsRoute), opened)
        // Yellow is below the level that the user has chosen.
        text("Red alerts are switched off").assertExists()
        text("Yellow alerts are switched off").assertDoesNotExist()
        text("Best effort, from the public server of KDE").assertExists()
        text("Official, from Météo-France").assertExists()
    }

    // --- one alert ---

    private val calm = alert(phenomenon = Phenomenon.Rain).copy(
        periods = listOf(
            AlertPeriod(Instant.parse("2026-12-23T15:00:00Z"), Instant.parse("2026-12-23T20:00:00Z"), AlertLevel.Yellow),
            AlertPeriod(Instant.parse("2026-12-23T20:00:00Z"), Instant.parse("2026-12-24T05:00:00Z"), AlertLevel.Orange),
        ),
    )

    private fun details(alert: Alert = calm, endedAt: Instant? = null, vararg places: Place = arrayOf(paris)) =
        AlertPageState(AlertDetails(alert, places.toList(), endedAt), now)

    @Test
    fun `the page has everything that is known about the alert`() {
        show { AlertScreen(details()) {} }
        for (expected in listOf(
            "Orange alert · Heavy rain", "16:00 – 21:00",
            "Vent violent sur Paris.", "Rafales de 110 km/h.", "Limitez vos déplacements.",
            "Météo-France", "Published 16:00", "vigilance.\u200Bmeteofrance.\u200Bfr",
        )) text(expected).assertExists()
        // At the top, because orange has not begun, and in the list of the times.
        compose.onAllNodesWithText("21:00 – Dec 24 06:00").assertCountEquals(2)
        text("Best effort").assertDoesNotExist()
        text("In the local time of").assertDoesNotExist()
        text("Open the official page").performClick()
        compose.waitForIdle()
        assertEquals("https://vigilance.meteofrance.fr", shadowOf(compose.activity).nextStartedActivity.dataString)
    }

    /** Orange until midnight, 18 hours without anything, and then only yellow. */
    private val pausing = checkNotNull(alert(phenomenon = Phenomenon.Rain).copy(isBestEffort = true).withPeriods(listOf(
        AlertPeriod(now - Duration.ofHours(1), Instant.parse("2026-12-23T23:00:00Z"), AlertLevel.Orange),
        AlertPeriod(Instant.parse("2026-12-24T17:00:00Z"), Instant.parse("2026-12-24T23:00:00Z"), AlertLevel.Yellow),
    )))

    @Test
    fun `the time beside the level is the one of this level, and the page has the rest`() {
        show { AlertScreen(details(pausing)) {} }
        text("Orange alert · Heavy rain").assertExists()
        compose.onNodeWithText("until Dec 24 00:00").assertExists()
        text("until Dec 25").assertDoesNotExist()
        for (expected in listOf("15:05 – Dec 24 00:00", "Dec 24 18:00 – Dec 25 00:00", "Yellow alert")) compose.onNodeWithText(expected).assertExists()
    }

    @Test
    fun `a card and the screen reader have the time of the level too`() {
        show { AlertCards(listOf(pausing), now, paris.zone, {}) }
        val card = text("Orange alert · Heavy rain").fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf("Orange alert · Heavy rain", "until Dec 24 00:00 · Best effort", "Details"), card)
    }

    @Test
    fun `outside of France it is best effort, in the time of the place`() {
        val foreign = alert(phenomenon = Phenomenon.Rain).copy(isBestEffort = true, texts = emptyList(), link = "javascript:alert(1)")
        show { AlertScreen(details(foreign, places = arrayOf(beijing))) {} }
        text("Best effort: from the public server of KDE. It can arrive late or not at all.").assertExists()
        text("In the local time of 北京").assertExists()
        text("until Dec 24 13:00").assertExists()
        text("The issuer has published no text").assertExists()
        // Only a page of the web can be opened.
        text("Open the official page").assertDoesNotExist()
    }

    @Test
    fun `the page shows the words of the issuer without its odd spaces`() {
        val description = "Winds ease on Friday. \n     \n     \n     Rain\tis expected."
        val alert = calm.copy(texts = listOf(OfficialText("en-AU", description = description, instruction = " Stay   inside.\n")))
        show { AlertScreen(details(alert)) {} }
        compose.onNodeWithText("Winds ease on Friday.\n\nRain is expected.").assertExists()
        compose.onNodeWithText("Stay inside.").assertExists()
    }

    @Test
    fun `an alert that is over says so`() {
        var state by mutableStateOf<AlertPageState?>(null)
        show { AlertScreen(state) {} }
        text("over").assertDoesNotExist()
        state = details(endedAt = now - Duration.ofMinutes(5))
        text("This alert has been over since 16:00.").assertExists()
        text("Vent violent sur Paris.").assertExists()
        state = AlertPageState(null, now)
        text("This alert is over. It is only kept for 90 days.").assertExists()
    }

    @Test
    fun `a test cannot be taken for a real alert`() {
        show { AlertScreen(details(alert(issuer = "test"))) {} }
        text("Test: Orange alert · Strong wind").assertExists()
        text("You have sent this test yourself.").assertExists()
        text("Official text").assertDoesNotExist()
    }

    // --- cards of the home page ---

    @Test
    fun `a card says what, until when and whether it is best effort`() {
        val opened = mutableListOf<String>()
        val alerts = listOf(alert(AlertLevel.Red), alert(phenomenon = Phenomenon.Rain).copy(isBestEffort = true))
        show { AlertCards(alerts, now, paris.zone, { opened += it }) }
        text("Red alert · Strong wind").performClick()
        text("until Dec 24 06:00 · Best effort").assertExists()
        assertEquals(listOf(alerts[0].id), opened)
    }

    @Test
    @Config(qualifiers = "w320dp-h4000dp")
    fun `no word of a card is broken on the smallest phone with the largest font`() {
        val alerts = Phenomenon.entries.map { alert(phenomenon = it).copy(isBestEffort = true) }
        var widthOf: (String) -> Int = { 0 }
        show {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                val measurer = rememberTextMeasurer()
                val style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
                widthOf = { measurer.measure(it, style).size.width }
                AlertCards(alerts, now, paris.zone, {}, Modifier.padding(Dimens.pagePadding))
            }
        }
        for (alert in alerts) {
            val title = compose.activity.resources.alertTitle(alert)
            // A broken word needs more room than any of its lines has.
            val width = compose.onNodeWithText(title, useUnmergedTree = true).fetchSemanticsNode().size.width
            for (word in title.split(" ")) assertTrue("$word in $width", widthOf(word) <= width)
        }
    }

    /** The base lines of the title and of the time. */
    private fun linesOfTheCard(): Pair<Float, Float> {
        show { AlertCards(listOf(alert()), now, paris.zone, {}, Modifier.padding(Dimens.pagePadding)) }
        fun line(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .run { positionInRoot.y + getAlignmentLinePosition(FirstBaseline) }
        return compose.activity.resources.run { line(alertTitle(alert())) to line(alertTime(alert(), now, paris.zone)) }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h1000dp")
    fun `a card has one line as in the design`() = linesOfTheCard().let { (title, time) -> assertEquals(title, time) }

    @Test
    @Config(qualifiers = "w320dp-h1000dp")
    fun `without enough room the time is below the title`() = linesOfTheCard().let { (title, time) -> assertTrue(time > title + 10) }

    @Test
    fun `no end is claimed when the issuer has not said one`() {
        val open = alert().copy(isEndKnown = false)
        val later = AlertPeriod(open.end, open.end + Duration.ofDays(1), open.level)
        show {
            Column {
                AlertCards(listOf(open), now, paris.zone, {})
                AlertScreen(details(checkNotNull(open.withPeriods(listOf(later))))) {}
            }
        }
        text("end not announced").assertExists()
        text("until").assertDoesNotExist()
        text("–").assertDoesNotExist()
        // In the summary and in the list of the times.
        compose.onAllNodesWithText("from Dec 24 06:00").assertCountEquals(2)
    }

    @Test
    fun `an alert outside of the table has the name of the issuer`() {
        val fog = Alert(
            AlertKey("x", "y", Phenomenon.Other, "Smog"), AlertLevel.Yellow, "", now, now + Duration.ofHours(1), now, "x",
            texts = listOf(OfficialText("en", event = "Smog")),
        )
        show { AlertCards(listOf(fog), now, paris.zone, {}) }
        text("Yellow alert · Smog").assertExists()
    }

    /** Where the text below the cards is, frame by frame after a change. */
    private fun positionsAfter(change: () -> Unit): List<Float> {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        change()
        return List(60) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("below").fetchSemanticsNode().positionInRoot.y
        }.also { compose.mainClock.autoAdvance = true }
    }

    private var cards by mutableStateOf(emptyList<Alert>())

    private fun showCards() = show {
        Column {
            AlertCards(cards, now, paris.zone, {})
            Text("below")
        }
    }

    @Test
    fun `cards that come and go move the page gently`() {
        showCards()
        val down = positionsAfter { cards = listOf(alert()) }
        assertTrue("$down", down.last() > 40 && down.zipWithNext().all { (a, b) -> b >= a && b - a < down.last() / 2 })
        val further = positionsAfter { cards = listOf(alert(AlertLevel.Red, Phenomenon.Flood), alert()) }
        assertTrue("$further", further.last() > down.last() + 40 && further.zipWithNext().all { (a, b) -> b >= a })
        val up = positionsAfter { cards = emptyList() }
        assertTrue("$up", up.last() == 0f && up.zipWithNext().all { (a, b) -> b <= a && a - b < further.last() / 2 })
    }

    @Test
    fun `without animations a card is there in one frame`() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        showCards()
        val down = positionsAfter { cards = listOf(alert()) }.filter { it > 0 }
        assertEquals(1, down.toSet().size)
    }

    // --- diagnostics ---

    private fun ago(minutes: Long) = now - Duration.ofMinutes(minutes)

    private fun check(time: Instant, reason: CheckReason, outcome: CheckOutcome, vararg failures: Pair<AlertProvider, AlertFailure>) =
        CheckRecord(
            time, reason, outcome, providers = listOf(AlertProvider.VigilanceArchive).takeIf { outcome !is CheckOutcome.Failed }.orEmpty(),
            failures.toMap(), sourceTime = null,
        )

    private val diagnostics = AlertDiagnostics(
        lastSuccess = ago(5),
        checks = listOf(
            check(ago(5), CheckReason.Periodic, CheckOutcome.Updated, AlertProvider.VigilanceApi to AlertFailure.KeyRefused),
            check(ago(35), CheckReason.FixedTime, CheckOutcome.Unchanged),
            check(
                ago(65), CheckReason.WidgetRefresh, CheckOutcome.Failed(AlertFailure.NoConnection),
                AlertProvider.VigilanceArchive to AlertFailure.NoConnection,
            ),
            check(
                ago(70), CheckReason.AppOpened, CheckOutcome.Failed(AlertFailure.Paused),
                AlertProvider.PublicAlertServer to AlertFailure.Paused,
            ),
        ),
        detections = listOf(
            AlertDetection(
                "a", AlertAction.New, AlertLevel.Orange, Phenomenon.Wind, "Paris",
                sourceTime = ago(12), detectedAt = ago(5), notifiedAt = now, delay = Duration.ofMinutes(7), alert = alert(AlertLevel.Orange),
            ),
            AlertDetection(
                "b", AlertAction.Raised, AlertLevel.Red, Phenomenon.Flood, "Pyrénées-Atlantiques",
                sourceTime = ago(26 * 60), detectedAt = ago(24 * 60), notifiedAt = null, delay = Duration.ofMinutes(125),
            ),
        ),
        medianInterval = Duration.ofMinutes(30), longestInterval = Duration.ofMinutes(75),
        providerInFrance = AlertProvider.VigilanceArchive,
    )

    private fun state(diagnostics: AlertDiagnostics = this.diagnostics, isNeeded: Boolean = true, hasPlace: Boolean = true) =
        DiagnosticsState(diagnostics, isNeeded, hasPlace, now)

    private fun history(alerts: List<AlertDetection> = diagnostics.detections) = AlertHistory(alerts, now)

    private fun lines(text: String) = SemanticsMatcher("has \"$text\"") { node ->
        node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { text in it.text }
    }

    @Test
    fun `the diagnostics show what was measured`() {
        show { AlertDiagnosticsScreen(state(), everything, {}, {}) }
        for (expected in listOf(
            "Dec 23, 16:00:00 · Something new", "Median 30 min, longest 1 h 15 min", "Exactly on time",
            "06:05, 06:20, 10:05, 16:05, 16:20, 22:05", "Météo-France, API with your key: Key refused", "Fixed time", "No connection",
            "Paused to protect the source", "Not used yet",
        )) assertTrue(expected, compose.onAllNodes(lines(expected)).fetchSemanticsNodes().isNotEmpty())
        text("No successful check").assertDoesNotExist()
        // They have a page of their own, which is easier to find.
        text("Orange alert · Strong wind").assertDoesNotExist()
    }

    @Test
    fun `the past alerts say what was announced and when, and open their pages`() {
        val opened = mutableListOf<Any>()
        show { AlertHistoryScreen(history(), {}, { opened += it }) }
        for (expected in listOf(
            "Past alerts", "The last 10", "Published 15:53, seen 16:00, notified 16:05", "Detection delay: 7 min", "Detection delay: 2 h 5 min",
            "no notification",
        )) assertTrue(expected, compose.onAllNodes(lines(expected)).fetchSemanticsNodes().isNotEmpty())
        text("No alert so far").assertDoesNotExist()
        text("Orange alert · Strong wind").performClick()
        assertEquals(listOf<Any>(AlertRoute("a")), opened)
    }

    @Test
    fun `without a past alert the page says so`() {
        show { AlertHistoryScreen(history(emptyList()), {}, {}) }
        text("No alert so far").assertExists()
    }

    @Test
    fun `the settings lead to the past alerts, directly below the official alerts`() {
        val opened = mutableListOf<Any>()
        show { AlertSettingsCard { opened += it } }
        val official = text("Official alerts").fetchSemanticsNode().boundsInRoot
        assertTrue(text("Past alerts").fetchSemanticsNode().boundsInRoot.top >= official.bottom)
        text("Past alerts").performClick()
        assertEquals(listOf<Any>(AlertHistoryRoute), opened)
    }

    @Test
    fun `a long time without a check is there from the first day on`() {
        var state by mutableStateOf(state(AlertDiagnostics(longestInterval = Duration.ofMinutes(242))))
        show { AlertDiagnosticsScreen(state, everything, {}, {}) }
        text("Longest 4 h 2 min").assertExists()
        state = state(AlertDiagnostics(longestInterval = Duration.ofSeconds(20)))
        text("Not enough checks yet").assertExists()
    }

    /** Its area has this many names on the server. */
    private val seattle = "San Juan County; Foothills and Valleys of the North Cascades; Lowlands of Western Skagit and Northwestern " +
        "Snohomish Counties; Eastside; City of Seattle"

    @Test
    fun `a past alert is easy to recognise`() {
        fun wave(event: String, name: String) = alert(phenomenon = Phenomenon.Waves).let {
            it.copy(key = it.key.copy(event = event), texts = listOf(OfficialText("en-US", name)))
        }
        val watch = diagnostics.detections.first().copy(
            alertId = "watch", phenomenon = Phenomenon.Waves, areaName = seattle,
            alert = wave("KSEW.CF.A.0009", "Coastal Flood Watch"), places = listOf(paris, beijing),
        )
        val other = alert(phenomenon = Phenomenon.Other).copy(texts = listOf(OfficialText("en-US", "Special Weather Statement")))
        val detections = listOf(
            watch,
            watch.copy(alertId = "advisory", alert = wave("KSEW.CF.Y.0036", "Coastal Flood Advisory"), places = listOf(beijing)),
            watch.copy(alertId = "other", phenomenon = Phenomenon.Other, alert = other, places = listOf(paris), areaName = "Paris"),
            // Nobody has a place there any more: only what the log has.
            watch.copy(alertId = "old", alert = null, places = emptyList()),
        )
        show { AlertHistoryScreen(history(detections), {}, {}) }
        val area = "San Juan County; Foothills and Valleys of the North Cascades and 3 more"
        val times = "Published 15:53, seen 16:00, notified 16:05\nDetection delay: 7 min"
        for (expected in listOf(
            "Paris, 北京 · New · Coastal Flood Watch\n$area\n$times", "北京 · New · Coastal Flood Advisory\n$area\n$times",
            "Paris · New\n$times", "$area · New\n$times",
        )) compose.onNodeWithText(expected).assertExists()
        text("Orange alert · Special Weather Statement").assertExists()
    }

    @Test
    fun `a long area is short on the page of the past alerts`() {
        fun assertShort(expected: String, area: String) {
            assertEquals(expected, compose.activity.resources.shortArea(area))
        }
        assertShort("Gironde", "Gironde")
        assertShort("", " ; ")
        assertShort("Eastside; City of Seattle", " Eastside;City of Seattle ; Eastside")
        assertShort(
            "Lowlands of Western Skagit and Northwestern Snohomish Counties and 1 more",
            "Lowlands of Western Skagit and Northwestern Snohomish Counties; Eastside",
        )
        assertShort(
            "New South Wales: Hunter, Metropolitan, Illawarra, South Coast…",
            "New South Wales: Hunter, Metropolitan, Illawarra, South Coast, Southern Tablelands and Snowy Mountains",
        )
        assertShort("北".repeat(32) + "… and 1 more", "北".repeat(40) + "; Beijing")
    }

    @Test
    fun `minutes are rounded and not cut, because the page is there to find delays`() {
        var state by mutableStateOf(state(AlertDiagnostics()))
        show { AlertDiagnosticsScreen(state, everything, {}, {}) }
        fun intervals(median: Duration, longest: Duration) {
            state = state(AlertDiagnostics(medianInterval = median, longestInterval = longest))
        }
        intervals(Duration.ofSeconds(17 * 60 + 42), Duration.ofSeconds(25 * 60 + 30))
        text("Median 18 min, longest 26 min").assertExists()
        intervals(Duration.ofSeconds(59 * 60 + 29), Duration.ofSeconds(59 * 60 + 30))
        text("Median 59 min, longest 1 h 0 min").assertExists()
        intervals(Duration.ofSeconds(89), Duration.ofSeconds(2 * 3600 - 20))
        text("Median 1 min, longest 2 h 0 min").assertExists()
    }

    @Test
    fun `the delay of a past alert is rounded, too`() {
        var state by mutableStateOf(history(listOf(diagnostics.detections.first().copy(delay = Duration.ofSeconds(59)))))
        show { AlertHistoryScreen(state, {}, {}) }
        text("Detection delay: 59 s").assertExists()
        state = history(listOf(diagnostics.detections.first().copy(delay = Duration.ofSeconds(281))))
        text("Detection delay: 5 min").assertExists()
    }

    @Test
    fun `an alert that is over keeps its times, and one without a page cannot be opened`() {
        val opened = mutableListOf<Any>()
        val over = diagnostics.detections.first().copy(isOver = true)
        val replaced = over.copy(alertId = "c", phenomenon = Phenomenon.Flood, alert = null)
        show { AlertHistoryScreen(history(listOf(over, replaced)), {}, { opened += it }) }
        assertEquals(2, compose.onAllNodes(lines("Paris · Over")).fetchSemanticsNodes().size)
        assertEquals(2, compose.onAllNodes(lines("Published 15:53, seen 16:00, notified 16:05")).fetchSemanticsNodes().size)
        text("Orange alert · Flood").assertHasNoClickAction()
        text("Orange alert · Strong wind").performClick()
        assertEquals(listOf<Any>(AlertRoute("a")), opened)
    }

    @Test
    fun `an end needs no notification, so the page says nothing about one`() {
        val end = diagnostics.detections.first().copy(action = AlertAction.Over, notifiedAt = null)
        show { AlertHistoryScreen(history(listOf(end)), {}, {}) }
        text("Published 15:53, seen 16:00").assertExists()
        text("otif").assertDoesNotExist()
    }

    @Test
    fun `after three hours without success there is a warning with a button`() {
        var state by mutableStateOf(state(diagnostics.copy(lastSuccess = now - Duration.ofMinutes(181))))
        show { AlertDiagnosticsScreen(state, nothing, {}, {}) }
        text("No successful check in the last 3 hours").assertExists()
        text("Battery settings").assertExists()
        text("Can be late").assertExists()
        state = state(diagnostics.copy(lastSuccess = now - Duration.ofMinutes(179)))
        text("No successful check in the last 3 hours").assertDoesNotExist()
        // Never, although the app has tried.
        state = state(diagnostics.copy(lastSuccess = null))
        text("No successful check in the last 3 hours").assertExists()
        // Nobody expects a check when alerts are off.
        state = state(diagnostics.copy(lastSuccess = null), isNeeded = false)
        text("No successful check in the last 3 hours").assertDoesNotExist()
        text("Alerts are switched off.").assertExists()
    }

    @Test
    fun `the test needs a place and the permission`() {
        var state by mutableStateOf(state(hasPlace = false))
        var access by mutableStateOf(everything)
        var sent = 0
        show { AlertDiagnosticsScreen(state, access, { sent++ }, {}) }
        text("Send a test alert").assertIsNotEnabled()
        text("Add a place first.").assertExists()
        state = state()
        access = nothing
        text("Send a test alert").assertIsNotEnabled()
        text("Notifications are not allowed").assertExists()
        access = everything
        text("Send a test alert").assertIsEnabled().performClick()
        assertEquals(1, sent)
    }

    // --- every page in every form ---

    private val longest = Place(3, false, "Saint-Paul-Trois-Châteaux", null, null, "FR", "Europe/Paris", paris.point)

    private fun checkEverything() {
        val pages: Map<String, @Composable () -> Unit> = mapOf(
            "settings off" to { AlertSettingsScreen(settings(false), nothing, actions, {}, {}) },
            "settings on" to {
                val more = listOf(CoveredPlace(longest, AlertCoverage.None), CoveredPlace(longest, null))
                AlertSettingsScreen(AlertSettingsState(AlertChoices(isOn = true), places + more), nothing, actions, {}, {})
            },
            "channels off" to {
                AlertSettingsScreen(settings(true), everything.copy(blocked = AlertChannel.entries.toSet()), actions, {}, {})
            },
            "no place" to { AlertSettingsScreen(AlertSettingsState(AlertChoices(isOn = true), emptyList()), everything, actions, {}, {}) },
            "alert" to { AlertScreen(details(places = arrayOf(paris, beijing, longest))) {} },
            "best effort" to { AlertScreen(details(calm.copy(isBestEffort = true, texts = emptyList()), places = arrayOf(beijing))) {} },
            "a level that comes back" to {
                val again = AlertPeriod(now + Duration.ofDays(2), now + Duration.ofDays(3), AlertLevel.Orange)
                val alert = checkNotNull(pausing.withPeriods(pausing.periods + again))
                Column {
                    AlertCards(listOf(alert), now, paris.zone, {})
                    AlertScreen(details(alert, places = arrayOf(longest))) {}
                }
            },
            "over" to { AlertScreen(details(endedAt = now - Duration.ofDays(8))) {} },
            "gone" to { AlertScreen(AlertPageState(null, now)) {} },
            "test" to { AlertScreen(details(alert(issuer = "test"))) {} },
            "cards" to {
                AlertCards(Phenomenon.entries.map { alert(phenomenon = it).copy(isBestEffort = true) }, now, paris.zone, {})
            },
            "diagnostics" to { AlertDiagnosticsScreen(state(), everything, {}, {}) },
            "late" to { AlertDiagnosticsScreen(state(diagnostics.copy(lastSuccess = null)), nothing, {}, {}) },
            "past alerts" to { AlertHistoryScreen(history(), {}, {}) },
            "past alerts of a long area" to {
                AlertHistoryScreen(history(listOf(diagnostics.detections.first().copy(areaName = seattle, places = listOf(paris, beijing, longest)))), {}, {})
            },
            "no past alert" to { AlertHistoryScreen(history(emptyList()), {}, {}) },
            "nothing yet" to {
                AlertDiagnosticsScreen(state(AlertDiagnostics(), isNeeded = false, hasPlace = false), everything, {}, {})
            },
        )
        var page by mutableStateOf(pages.keys.first())
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark = true) { pages.getValue(page)() }
            }
        }
        for (name in pages.keys) {
            for (scale in listOf(1f, 1.3f, 2f)) {
                page = name
                fontScale = scale
                compose.assertPageFits("$name at $scale")
            }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h4000dp")
    fun `all pages are readable on a normal phone`() = checkEverything()

    @Test
    @Config(qualifiers = "w320dp-h4000dp")
    fun `all pages are readable on the smallest phone`() = checkEverything()

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h4000dp")
    fun `all pages are readable on the smallest phone in Chinese`() = checkEverything()

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h2000dp")
    fun `the page is Chinese in Chinese`() {
        show { AlertScreen(details(alert(phenomenon = Phenomenon.Rain).copy(isBestEffort = true))) {} }
        for (expected in listOf("橙色预警 · 强降雨", "至 12月24日 06:00", "16:00 – 12月24日 06:00", "官方原文", "发布于 16:00", "尽力而为", "Vent violent sur Paris.")) {
            text(expected).performScrollTo().assertExists()
        }
    }
}
