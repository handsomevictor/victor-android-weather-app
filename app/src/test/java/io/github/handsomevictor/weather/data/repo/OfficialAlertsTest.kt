package io.github.handsomevictor.weather.data.repo

import androidx.lifecycle.viewModelScope
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.cap.areaText
import io.github.handsomevictor.weather.data.remote.cap.infoText
import io.github.handsomevictor.weather.data.remote.cap.messageText
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.ui.alerts.PlaceAlertsViewModel
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import mockwebserver3.MockResponse
import okhttp3.Headers.Companion.headersOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Places in France, with real bulletins of October 20, 2026. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class OfficialAlertsTest : OfficialAlertsTestBase() {
    private suspend fun bastia() = add("Bastia", "42.70,9.45")
    private suspend fun nimes() = add("Nîmes", "43.84,4.36")

    private fun publishFirst() = servers.archive.publish("2026/10/20/140145", map = "2026-10-20_1401", texts = "2026-10-20_1401")

    /** The first bulletin, but everything is green. Made up. */
    private val green = fixture("vigilance/map_2026-10-20_1401.json").replace(Regex("""color_id":\d"""), "color_id\":1")

    private fun publishGreenOneDayLater() {
        val text = green.replace("2026-10-21T", "2026-10-22T").replace("2026-10-20T", "2026-10-21T")
        servers.archive.files["2026/10/21/140145/CDP_CARTE_EXTERNE.json"] = text
    }

    @Test
    fun `an alert from its first bulletin to its end, with a restart before every step`() = test {
        bastia()
        nimes()
        alertSettings.setOn(true)
        publishFirst()
        at("2026-10-20T14:06:00Z")
        assertEquals(CheckOutcome.Updated, alerts.check(CheckReason.FixedTime))
        restart()
        assertEquals(setOf("Rain Red Bastia", "Flood Orange Nîmes"), post())
        assertTrue(alerts.hasSerious())

        restart()
        servers.archive.takeRequests()
        assertEquals(CheckOutcome.Unchanged, later(30))
        assertEquals(emptySet<String>(), post())
        // The list of the day, and nothing else.
        assertEquals(listOf("2026/10/20/"), servers.archive.takeRequests())

        // The start times are others now, and the rain is orange.
        servers.archive.publish("2026/10/20/170850", map = "2026-10-20_1708", texts = "2026-10-20_1708")
        restart()
        at("2026-10-20T17:12:00Z")
        assertEquals(CheckOutcome.Updated, alerts.check(CheckReason.Periodic))
        restart()
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Rain Orange Bastia", "Flood Orange Nîmes"), shown())

        servers.archive.publish("2026/10/20/200110", map = "2026-10-20_2001")
        at("2026-10-20T20:05:00Z")
        alerts.check(CheckReason.Periodic)
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Rain Yellow Bastia", "Flood Orange Nîmes"), shown())

        // The rain ends by itself, without a connection. The flood ends because the source says so.
        restart()
        server.close()
        assertEquals(Instant.parse("2026-10-21T04:00:00Z"), alerts.nextEnd())
        at("2026-10-21T04:00:00Z")
        alerts.expire()
        restart()
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Flood Orange Nîmes"), shown())
    }

    /** A made-up bulletin with rain in Haute-Corse, from the hour of [update] on. */
    private fun publishRain(update: String, color: Int, end: String) = publishRain(update, end, "2B" to color)

    private fun publishRain(update: String, end: String, vararg colors: Pair<String, Int>) {
        val start = update.take(13) + ":00:00Z"
        val areas = colors.joinToString { (zone, color) ->
            val part = """{"begin_time":"$start","end_time":"$end","color_id":$color}"""
            val rain = """{"phenomenon_id":"2","phenomenon_max_color_id":$color,"timelaps_items":[$part]}"""
            """{"domain_id":"$zone","max_color_id":$color,"phenomenon_items":[$rain]}"""
        }
        val period = """{"begin_validity_time":"$start","end_validity_time":"$end","timelaps":{"domain_ids":[$areas]}}"""
        val folder = update.take(10).replace('-', '/') + "/" + update.substring(11, 19).replace(":", "")
        servers.archive.files["$folder/CDP_CARTE_EXTERNE.json"] = """{"product":{"update_time":"$update","periods":[$period]}}"""
    }

    /** Orange has gone away at its own end, and the next orange part was silent. */
    @Test
    fun `a rise is heard whether the phone has looked at the end of the last orange part or not`() = test {
        bastia()
        alertSettings.setOn(true)
        for ((day, looksAtTheEnd) in listOf("2026-10-20" to true, "2026-10-23" to false)) {
            publishRain("${day}T14:01:00Z", color = 3, end = "${day}T18:00:00Z")
            at("${day}T14:06:00Z")
            assertEquals(CheckOutcome.Updated, alerts.check(CheckReason.Periodic))
            assertEquals(setOf("Rain Orange Bastia"), post())
            if (looksAtTheEnd) {
                at("${day}T18:00:00Z")
                alerts.expire()
                post()
                assertEquals(emptySet<String>(), shown())
            }
            restart()
            publishRain("${day}T18:01:00Z", color = 2, end = "${day}T22:00:00Z")
            at("${day}T18:05:00Z")
            assertEquals(CheckOutcome.Updated, alerts.check(CheckReason.Periodic))
            assertEquals(emptySet<String>(), post())
            restart()
            publishRain("${day}T19:01:00Z", color = 3, end = "${day}T22:00:00Z")
            at("${day}T19:05:00Z")
            assertEquals(CheckOutcome.Updated, alerts.check(CheckReason.Periodic))
            assertEquals(day, setOf("Rain Orange Bastia"), post())
        }
    }

    @Test
    fun `the source says that it is over`() = test {
        val nimes = nimes()
        alertSettings.setOn(true)
        publishFirst()
        at("2026-10-20T14:06:00Z")
        alerts.check(CheckReason.Periodic)
        post()
        publishGreenOneDayLater()
        at("2026-10-21T14:10:00Z")
        val id = alerts.active(nimes).first().single().id
        assertEquals(CheckOutcome.Updated, alerts.check(CheckReason.Periodic))
        assertEquals(emptySet<String>(), post())
        assertEquals(emptySet<String>(), shown())
        assertEquals(emptyList<Any>(), alerts.active(nimes).first())
        assertFalse(alerts.hasSerious())
        assertNull(alerts.nextEnd())

        // Somebody can still have its page open.
        val details = alerts.alert(id).first()
        assertEquals(Instant.parse("2026-10-21T14:01:48Z"), details?.endedAt)
        assertEquals(listOf(nimes), details?.places)
        assertNull(alerts.alert("something else").first())
    }

    @Test
    fun `a fresh install without a key has complete alerts`() = test {
        val bastia = bastia()
        publishFirst()
        at("2026-10-20T14:06:00Z")
        assertEquals(CheckOutcome.Updated, alerts.check(CheckReason.AppOpened))
        val active = alerts.active(bastia).first()
        assertEquals(listOf(AlertLevel.Red, AlertLevel.Yellow), active.map { it.level }.distinct())
        val rain = active.first()
        assertEquals("meteofrance|2B|Rain", rain.id)
        assertFalse(rain.isBestEffort)
        assertNotNull(rain.textIn("zh")?.description)
        assertEquals(AlertCoverage.Official, alerts.coverage(bastia).first())
        // Alerts are switched off, so there is no notification.
        assertEquals(emptyList<PendingNotification>(), alerts.pending())
        assertEquals(CheckOutcome.NothingToCheck, later(30))

        // The alert is there at once when the user switches them on.
        alertSettings.setOn(true)
        alerts.check(CheckReason.PlacesChanged)
        assertEquals(setOf("Rain Red Bastia"), post())
    }

    @Test
    fun `the page of an alert follows the time`() = test {
        val bastia = bastia()
        publishFirst()
        at("2026-10-20T14:06:00Z")
        alerts.check(CheckReason.Manual)
        // Red until 18:00, then orange until 22:00, then yellow.
        at("2026-10-20T18:00:00Z")
        assertEquals(AlertLevel.Orange, alerts.active(bastia).first().first().level)
        val details = checkNotNull(alerts.alert("meteofrance|2B|Rain").first())
        assertEquals(AlertLevel.Orange to 3, details.alert.level to details.alert.periods.size)
        at("2026-10-21T01:00:00Z")
        assertEquals(details.alert.end, alerts.alert("meteofrance|2B|Rain").first()?.endedAt)
        assertTrue(alerts.active(bastia).first().none { it.id == "meteofrance|2B|Rain" })
    }

    @Test
    fun `what was not shown before the app was killed comes later, once`() = test {
        nimes()
        alertSettings.setOn(true)
        publishFirst()
        at("2026-10-20T14:06:00Z")
        alerts.check(CheckReason.Periodic)
        // Killed before anything was shown, and then after showing it and before saying so.
        restart()
        val pending = alerts.pending().single()
        phone.show(pending)
        assertEquals(1, phone.takeSounds().size)
        restart()
        assertEquals(CheckOutcome.Unchanged, later(15))
        assertEquals(pending, alerts.pending().single())
        assertEquals(emptySet<String>(), post())
        assertEquals(emptyList<PendingNotification>(), alerts.pending())
        // Without the permission nothing is confirmed, and it stays.
        assertEquals(setOf("Flood Orange Nîmes"), shown())
    }

    @Test
    fun `the phone is put right when the app was killed before it could write anything down`() = test {
        nimes()
        alertSettings.setOn(true)
        publishFirst()
        at("2026-10-20T14:06:00Z")
        alerts.check(CheckReason.Periodic)
        phone.show(alerts.pending().single())
        assertEquals(1, phone.takeSounds().size)
        restart()

        // Shown and killed: it goes away.
        alertSettings.setOn(false)
        assertEquals(CheckOutcome.NothingToCheck, later(15))
        phone.show(alerts.pending().single())
        assertEquals(emptySet<String>(), shown())
        restart()
        assertEquals(listOf(AlertAction.Over), alerts.pending().map { it.action })
        post()
        assertEquals(emptyList<PendingNotification>(), alerts.pending())

        // Nobody knows whether the first sound was heard, so there is a second one.
        alertSettings.setOn(true)
        later(15)
        assertEquals(setOf("Flood Orange Nîmes"), post())

        // Removed and killed: it comes back too, and there is nothing left to do.
        alertSettings.setOn(false)
        later(15)
        phone.show(alerts.pending().single())
        restart()
        alertSettings.setOn(true)
        later(15)
        assertEquals(listOf(AlertAction.Back), alerts.pending().map { it.action })
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Flood Orange Nîmes"), shown())
        assertEquals(emptyList<PendingNotification>(), alerts.pending())
    }

    @Test
    fun `without an answer everything stays as it is`() = test {
        val nimes = nimes()
        alertSettings.setOn(true)
        publishFirst()
        at("2026-10-20T14:06:00Z")
        alerts.check(CheckReason.Periodic)
        post()
        servers.archive.isStoreBroken = true
        servers.archive.isPageBroken = true
        servers.isServerDown = true
        assertEquals(CheckOutcome.Failed(AlertFailure.SourceError), later(30))
        assertEquals(emptyList<PendingNotification>(), alerts.pending())
        assertEquals(1, alerts.active(nimes).first().size)

        // A new place in the meantime: the last bulletin knows it.
        bastia()
        assertEquals(CheckOutcome.Failed(AlertFailure.SourceError), later(2, CheckReason.PlacesChanged))
        assertEquals(setOf("Rain Red Bastia"), post())
        val checks = alerts.diagnostics.first().checks
        assertEquals(emptyList<AlertProvider>(), checks.first().providers)
        assertEquals(setOf(AlertProvider.VigilanceArchive, AlertProvider.PublicAlertServer), checks.first().failures.keys)
    }

    @Test
    fun `an empty answer ends nothing`() = test {
        nimes()
        alertSettings.setOn(true)
        publishFirst()
        at("2026-10-20T14:06:00Z")
        alerts.check(CheckReason.Periodic)
        post()
        servers.archive.files.clear()
        later(30)
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Flood Orange Nîmes"), shown())
    }

    @Test
    fun `the public alert server takes over when the archive is down, and nothing is repeated`() = test {
        add("Bordeaux", "44.84,-0.58")
        add("Biarritz", "43.48,-1.56")
        alertSettings.setOn(true)
        alertSettings.setMinimumLevel(AlertLevel.Yellow)
        servers.archive.publish("2026/12/23/150007", map = "2026-12-23_1500")
        for (name in listOf("avalanches_today", "avalanches_tomorrow", "waves_tomorrow", "floods_today", "floods_tomorrow")) {
            servers.messages[name] = fixture("cap/france_$name.xml")
        }
        val all = setOf("Flood Yellow Bordeaux", "Avalanche Yellow Biarritz", "Waves Yellow Biarritz")

        at("2026-12-23T15:06:00Z")
        alerts.check(CheckReason.Periodic)
        assertEquals(all, post())
        assertEquals(emptyList<String>(), servers.takeRequests())

        servers.archive.isStoreBroken = true
        servers.archive.isPageBroken = true
        assertTrue(later(30) !is CheckOutcome.Failed)
        assertEquals(emptySet<String>(), post())
        assertEquals(all, shown())
        val diagnostics = alerts.diagnostics.first()
        assertEquals(AlertProvider.PublicAlertServer, diagnostics.providerInFrance)
        assertEquals(mapOf(AlertProvider.VigilanceArchive to AlertFailure.SourceError), diagnostics.checks.first().failures)
        assertEquals(clock.time, diagnostics.lastSuccess)

        // A message about the flood is gone: nothing happens, because the bulletin itself had it.
        servers.messages -= "floods_today"
        servers.messages -= "floods_tomorrow"
        later(60)
        assertEquals(emptySet<String>(), post())
        assertEquals(all, shown())

        servers.archive.isStoreBroken = false
        later(30)
        assertEquals(emptySet<String>(), post())
        assertEquals(all, shown())
        assertEquals(AlertProvider.VigilanceArchive, alerts.diagnostics.first().providerInFrance)
    }

    private suspend fun addAt(name: String, latitude: Double, longitude: Double) {
        val place = FoundPlace(
            name, null, "France", "FR", "Europe/Paris", GridPoint.of(latitude, longitude), exact = GeoPoint(latitude, longitude),
        )
        assertTrue(places.add(place) is AddResult.Added)
    }

    /** The two ends of a footbridge over the Rhône, at the grid point 45.07,4.83. For the app this is one position, but one is in Ardèche and the other one in Drôme. */
    private suspend fun addNeighbours() {
        addAt("Tournon", 45.0680, 4.8310)
        addAt("Tain", 45.0705, 4.8345)
        alertSettings.setOn(true)
    }

    private suspend fun cardsOf(place: Place): List<String> {
        // The test itself waits on the main thread.
        Dispatchers.setMain(Dispatchers.Default)
        val model = PlaceAlertsViewModel(places, alerts, clock)
        return try {
            model.state.mapNotNull { it?.at?.get(place.id) }.first().map { it.id }
        } finally {
            model.viewModelScope.coroutineContext.job.cancelAndJoin()
            Dispatchers.resetMain()
        }
    }

    private suspend fun assertEverybodyHasTheirOwn(phenomenon: String) {
        for ((name, zone) in listOf("Tournon" to "07", "Tain" to "26")) {
            val place = places.all.first().single { it.name == name }
            val id = "meteofrance|$zone|$phenomenon"
            assertEquals(listOf(id), alerts.active(place).first().map { it.id })
            assertEquals("the cards on its page", listOf(id), cardsOf(place))
            assertEquals(listOf(place), alerts.alert(id).first()?.places)
            assertEquals(listOf(place), alerts.diagnostics.first().detections.single { it.alertId == id }.places)
        }
    }

    @Test
    fun `two places at one grid point in two departments have their own alerts`() = test {
        addNeighbours()
        publishRain("2026-10-20T14:01:00Z", "2026-10-20T18:00:00Z", "26" to 3, "07" to 4)
        at("2026-10-20T14:06:00Z")
        alerts.check(CheckReason.Periodic)
        assertEquals("one question for both", 1, servers.archive.takeRequests().count { it.endsWith("CARTE_EXTERNE.json") })
        val all = setOf("Rain Red Tournon", "Rain Orange Tain")
        assertEquals(all, post())
        assertEverybodyHasTheirOwn("Rain")

        for ((zone, deleted) in listOf("07" to "Tournon", "26" to "Tain")) {
            val other = all.single { !it.endsWith(deleted) }
            val removed = places.remove(places.all.first().single { it.name == deleted }.id)!!
            // At once, not only with the next check.
            assertNull(alerts.alert("meteofrance|$zone|Rain").first())
            assertEquals(emptySet<String>(), post())
            assertEquals(setOf(other), shown())
            alerts.expire()
            post()
            assertEquals(setOf(other), shown())

            places.restore(removed)
            assertEquals("silently", emptySet<String>(), post())
            assertEquals(all, shown())
            assertEverybodyHasTheirOwn("Rain")
        }
        assertEquals(emptyList<String>(), servers.takeRequests())
    }

    /** Android tells the app where the phone is only roughly, so it has no exact zones. */
    @Test
    fun `the phone is at the grid point of a place in the next department`() = test {
        add("Tournon", "45.07,4.83", isCurrentLocation = true)
        addAt("Tain", 45.0705, 4.8345)
        alertSettings.setOn(true)
        publishRain("2026-10-20T14:01:00Z", "2026-10-20T18:00:00Z", "26" to 3, "07" to 4)
        at("2026-10-20T14:06:00Z")
        alerts.check(CheckReason.Periodic)
        assertEquals(setOf("Rain Red Tournon", "Rain Orange Tain"), post())
        assertEverybodyHasTheirOwn("Rain")
        places.remove(places.all.first().last().id)
        assertNull(alerts.alert("meteofrance|26|Rain").first())
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Rain Red Tournon"), shown())
    }

    @Test
    fun `the public alert server also tells two departments at one grid point apart`() = test {
        addNeighbours()
        servers.archive.isDown = true
        for ((area, severity) in listOf("Drôme" to "Severe", "Ardèche" to "Extreme")) {
            val areas = listOf(areaText(area, outline = "44.0,4.0 46.0,4.0 46.0,6.0 44.0,6.0 44.0,4.0"))
            val info = infoText(severity = severity, more = "<senderName>Meteo France</senderName>", areas = areas)
            servers.messages[severity] = messageText(info, id = severity)
        }
        at("2026-12-23T12:10:00Z")
        alerts.check(CheckReason.Periodic)
        val all = setOf("Wind Red Tournon", "Wind Orange Tain")
        assertEquals(all, post())
        assertEquals("one question for both", 1, servers.takeRequests().count { it == "/alert/area" })
        assertEverybodyHasTheirOwn("Wind")
        later(30)
        assertEquals(emptySet<String>(), post())
        assertEquals("nothing is over", all, shown())
    }

    /** Of the public alert server there is never an answer. */
    private suspend fun waitForServer() {
        bastia()
        add("Niagara Falls", "43.08,-79.07", "US")
        alertSettings.setOn(true)
        publishFirst()
        at("2026-10-20T14:06:00Z")
        trouble = { url -> Trouble.NeverEnds.takeIf { url.encodedPath == "/alert/area" } }
    }

    @Test
    fun `an alert of Météo-France does not wait for the public alert server`() = test {
        waitForServer()
        restart(patience = Duration.ofMillis(300))
        val heard = mutableListOf<Set<String>>()
        assertEquals(CheckOutcome.Failed(AlertFailure.Unreachable), alerts.check(CheckReason.Periodic) { heard += post() })
        assertEquals("before the other answer, and once", listOf(setOf("Rain Red Bastia"), emptySet()), heard)

        // One check is one line in the log.
        val line = database.alerts().observeLog(10).first().single()
        assertEquals(listOf(clock.time.epochSecond, clock.time.epochSecond), listOf(line.detectedAt, line.notifiedAt))
        val diagnostics = alerts.diagnostics.first()
        assertEquals(listOf(AlertProvider.VigilanceArchive), diagnostics.checks.single().providers)
        assertEquals(mapOf(AlertProvider.PublicAlertServer to AlertFailure.Unreachable), diagnostics.checks.single().failures)
        assertEquals(clock.time, diagnostics.detections.single { it.level == AlertLevel.Red }.notifiedAt)

        trouble = { null }
        assertEquals(CheckOutcome.Unchanged, later(15))
        assertEquals(2, alerts.diagnostics.first().checks.size)
    }

    @Test
    fun `a check with news from only one of two sources has brought something new`() = test {
        waitForServer()
        trouble = { null }
        assertEquals(CheckOutcome.Updated, alerts.check(CheckReason.Periodic))
        assertEquals(CheckOutcome.Updated, alerts.diagnostics.first().checks.single().outcome)
    }

    @Test
    fun `an alert of Météo-France is not lost when Android ends the app during a check`() = test {
        waitForServer()
        val isSaved = CompletableDeferred<Unit>()
        val check = CoroutineScope(Dispatchers.Default).launch { alerts.check(CheckReason.Periodic) { isSaved.complete(Unit) } }
        isSaved.await()
        check.cancelAndJoin()
        restart()
        assertEquals(setOf("Rain Red Bastia"), post())
    }

    @Test
    fun `without a network a check fails, also a moment after the last one`() = test {
        add("Bordeaux", "44.84,-0.58")
        alertSettings.setOn(true)
        servers.archive.publish("2026/12/23/150007", map = "2026-12-23_1500")
        at("2026-12-23T15:06:00Z")
        assertTrue(alerts.check(CheckReason.Manual) !is CheckOutcome.Failed)
        at("2026-12-23T15:06:30Z")
        isOffline = true
        assertEquals(CheckOutcome.Failed(AlertFailure.NoConnection), alerts.check(CheckReason.Manual))
    }

    @Test
    fun `an archive that was down gets only a short look for an hour, also after a restart`() = test {
        add("Bordeaux", "44.84,-0.58")
        alertSettings.setOn(true)
        servers.archive.publish("2026/12/23/150007", map = "2026-12-23_1500")
        servers.archive.isDown = true
        at("2026-12-23T14:55:00Z")
        isOffline = true
        assertEquals(CheckOutcome.Failed(AlertFailure.NoConnection), alerts.check(CheckReason.Periodic))
        isOffline = false
        at("2026-12-23T15:06:00Z")
        for ((minutes, attempts) in listOf(0L to 4, 15L to 2, 44L to 2, 1L to 4, 15L to 2)) {
            restart()
            servers.takeRequests()
            assertTrue(later(minutes) !is CheckOutcome.Failed)
            assertEquals(attempts, servers.archive.takeRequests().size)
            assertTrue(servers.takeRequests().isNotEmpty())
            val diagnostics = alerts.diagnostics.first()
            assertEquals(AlertProvider.PublicAlertServer, diagnostics.providerInFrance)
            assertEquals(mapOf(AlertProvider.VigilanceArchive to AlertFailure.SourceError), diagnostics.checks.first().failures)
        }

        // The first check after its return finds it.
        servers.archive.isDown = false
        later(15)
        assertEquals(AlertProvider.VigilanceArchive, alerts.diagnostics.first().providerInFrance)
        assertEquals(emptyMap<AlertProvider, AlertFailure>(), alerts.diagnostics.first().checks.first().failures)
        servers.archive.takeRequests()
        servers.archive.isDown = true
        later(15)
        assertEquals(4, servers.archive.takeRequests().size)
    }

    @Test
    fun `a first alert can come from the public alert server`() = test {
        val bordeaux = add("Bordeaux", "44.84,-0.58")
        alertSettings.setOn(true)
        alertSettings.setMinimumLevel(AlertLevel.Yellow)
        servers.archive.isStoreBroken = true
        servers.archive.isPageBroken = true
        servers.messages["floods_today"] = fixture("cap/france_floods_today.xml")
        at("2026-12-23T15:06:00Z")
        alerts.check(CheckReason.Periodic)
        assertEquals(setOf("Flood Yellow Bordeaux"), post())
        assertTrue(alerts.active(bordeaux).first().single().isBestEffort)
        assertEquals("meteofrance|33|Flood", alerts.active(bordeaux).first().single().id)

        // The archive comes back with the same alert.
        servers.archive.isStoreBroken = false
        servers.archive.publish("2026/12/23/150007", map = "2026-12-23_1500")
        later(30)
        assertEquals(emptySet<String>(), post())
    }

    @Test
    fun `a refused key is asked once, and the alerts still come`() = test {
        for ((status, refusal) in listOf(401 to KeyRefusal.Invalid, 403 to KeyRefusal.NotSubscribed)) {
            keyAccess.reset()
            restart()
            servers.takeRequests()
            if (places.all.first().isEmpty()) add("Bordeaux", "44.84,-0.58")
            alertSettings.setOn(true)
            alertSettings.setMinimumLevel(AlertLevel.Yellow)
            key = "k"
            servers.archive.isStoreBroken = true
            servers.archive.isPageBroken = true
            servers.api = MockResponse(code = status)
            servers.messages["floods_today"] = fixture("cap/france_floods_today.xml")
            at("2026-12-23T15:06:00Z")
            assertTrue(alerts.check(CheckReason.Periodic) !is CheckOutcome.Failed)
            assertEquals("meteofrance|33|Flood", alerts.pending().single().alert.id)
            val api = "/DPVigilance/v1/cartevigilance/encours"
            assertEquals(1, servers.takeRequests().count { it == api })
            assertEquals(mapOf(MeteoFranceApi.Vigilance to refusal), keyAccess.refusals.first())
            assertEquals(AlertFailure.KeyRefused, alerts.diagnostics.first().checks.first().failures[AlertProvider.VigilanceApi])

            // Not again, also after a restart, until the user has changed the key.
            restart()
            later(30)
            assertEquals(0, servers.takeRequests().count { it == api })
            assertEquals(AlertFailure.KeyRefused, alerts.diagnostics.first().checks.first().failures[AlertProvider.VigilanceApi])
            keyAccess.reset()
            later(30)
            assertEquals(1, servers.takeRequests().count { it == api })
        }
    }

    @Test
    fun `a key helps when the archive is too old`() = test {
        nimes()
        alertSettings.setOn(true)
        publishFirst()
        at("2026-10-20T14:06:00Z")
        alerts.check(CheckReason.Periodic)
        post()
        key = "k"
        // The bulletin of the next morning is missing in the archive.
        val next = fixture("vigilance/map_2026-10-20_2001.json").replace("\"2026-10-20T20:01:13Z\"", "\"2026-10-21T04:01:00Z\"")
        servers.api = MockResponse(body = next, headers = headersOf("ETag", "\"a\""))
        at("2026-10-21T05:10:00Z")
        assertTrue(alerts.check(CheckReason.Periodic) !is CheckOutcome.Failed)
        val diagnostics = alerts.diagnostics.first()
        assertEquals(AlertProvider.VigilanceApi, diagnostics.providerInFrance)
        assertEquals(mapOf(AlertProvider.VigilanceArchive to AlertFailure.TooOld), diagnostics.checks.first().failures)
        assertEquals(Instant.parse("2026-10-21T04:01:00Z"), diagnostics.checks.first().sourceTime)

        // Not changed since then.
        servers.api = MockResponse(code = 304)
        assertEquals(CheckOutcome.Unchanged, later(30))
        assertEquals(AlertProvider.VigilanceApi, alerts.diagnostics.first().providerInFrance)
    }

    @Test
    fun `in the background only the places with notifications count`() = test {
        val bastia = bastia()
        val nimes = nimes()
        alertSettings.setOn(true)
        alertSettings.setOn(bastia, false)
        assertTrue(alerts.isNeeded.first())
        publishFirst()
        at("2026-10-20T14:06:00Z")
        alerts.check(CheckReason.Periodic)
        assertEquals(setOf("Flood Orange Nîmes"), post())
        alertSettings.setOn(nimes, false)
        assertFalse(alerts.isNeeded.first())
        servers.archive.takeRequests()
        assertEquals(CheckOutcome.NothingToCheck, later(30))
        assertEquals(emptyList<String>(), servers.archive.takeRequests())
        // The check has noticed the change of the settings.
        assertEquals(listOf(AlertAction.Over), alerts.pending().map { it.action })
        assertFalse(alerts.hasSerious())
        assertEquals(1, alerts.diagnostics.first().checks.size)
    }

    @Test
    fun `callers at the same time are served with one request`() = test {
        nimes()
        alertSettings.setOn(true)
        publishFirst()
        at("2026-10-20T14:06:00Z")
        val outcomes = coroutineScope {
            listOf(CheckReason.Periodic, CheckReason.WidgetRefresh, CheckReason.AppOpened)
                .map { async(Dispatchers.Default) { alerts.check(it) } }.awaitAll()
        }
        assertEquals(1, outcomes.count { it == CheckOutcome.Updated })
        val requests = servers.archive.takeRequests()
        assertEquals(requests.distinct(), requests)
        assertEquals(setOf("Flood Orange Nîmes"), post())
    }

    @Test
    fun `the diagnostics show how late an alert was`() = test {
        nimes()
        alertSettings.setOn(true)
        servers.archive.files["2026/10/20/080009/CDP_CARTE_EXTERNE.json"] =
            green.replace("2026-10-20T14:01:48Z", "2026-10-20T08:00:09Z")
        at("2026-10-20T14:00:00Z")
        alerts.check(CheckReason.Periodic)
        publishFirst()
        later(15)
        later(15)
        alerts.pending()
        clock.time += Duration.ofSeconds(20)
        post()
        later(45)
        val diagnostics = alerts.diagnostics.first()
        val detection = diagnostics.detections.single { it.alertId == "meteofrance|30|Flood" }
        assertEquals(Instant.parse("2026-10-20T14:01:48Z"), detection.sourceTime)
        assertEquals(Instant.parse("2026-10-20T14:15:00Z"), detection.detectedAt)
        assertEquals(Instant.parse("2026-10-20T14:30:20Z"), detection.notifiedAt)
        assertEquals(Duration.ofSeconds(792), detection.delay)
        assertEquals(4, diagnostics.checks.size)
        assertEquals(Duration.ofMinutes(45) + Duration.ofSeconds(20), diagnostics.longestInterval)
        assertEquals(Duration.ofMinutes(15), diagnostics.medianInterval)
    }

    @Test
    fun `the log is kept for 90 days`() = test {
        nimes()
        alertSettings.setOn(true)
        publishFirst()
        at("2026-10-20T14:06:00Z")
        alerts.check(CheckReason.Periodic)
        post()
        clock.time += Duration.ofDays(91)
        servers.archive.isStoreBroken = true
        servers.archive.isPageBroken = true
        servers.isServerDown = true
        alerts.check(CheckReason.Periodic)
        assertEquals(1, alerts.diagnostics.first().checks.size)
        assertTrue(alerts.diagnostics.first().detections.none { it.alertId == "meteofrance|30|Flood" && it.action == AlertAction.New })
    }

    @Test
    fun `the test alert goes the same way and touches nothing else`() = test {
        val end = Instant.parse("2026-10-20T14:16:00Z")
        at("2026-10-20T14:06:00Z")
        alerts.setTestAlert(AlertLevel.Orange, end)
        assertEquals(emptyList<PendingNotification>(), alerts.pending())

        // Alerts are switched off, and a second place comes later.
        val nimes = nimes()
        alerts.setTestAlert(AlertLevel.Orange, end)
        assertEquals(setOf("Wind Orange Nîmes"), post())
        assertEquals(end, alerts.nextEnd())
        assertFalse(alerts.hasSerious())
        assertEquals(emptyList<Any>(), alerts.active(nimes).first())
        val id = phone.shown.keys.single()
        assertEquals(listOf(nimes), alerts.alert(id).first()?.places)

        clock.time += Duration.ofMinutes(1)
        alerts.setTestAlert(AlertLevel.Orange, end)
        assertEquals(emptySet<String>(), post())
        alerts.setTestAlert(AlertLevel.Red, end)
        assertEquals(setOf("Wind Red Nîmes"), post())
        alerts.setTestAlert(AlertLevel.Yellow, end)
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Wind Yellow Nîmes"), shown())
        alerts.setTestAlert(AlertLevel.Yellow, end, startAgain = true)
        assertEquals(setOf("Wind Yellow Nîmes"), post())

        // A real check in between, then its own end, then a new one that is ended by hand.
        publishFirst()
        alerts.check(CheckReason.Manual)
        assertEquals(setOf("Wind Yellow Nîmes"), shown())
        clock.time = end
        alerts.expire()
        post()
        assertEquals(emptySet<String>(), shown())
        alerts.setTestAlert(AlertLevel.Orange, end.plusSeconds(600))
        assertEquals(setOf("Wind Orange Nîmes"), post())
        alerts.setTestAlert(null, end)
        post()
        assertEquals(emptySet<String>(), shown())
        assertTrue(alerts.diagnostics.first().detections.none { it.alertId == id })
    }
}
