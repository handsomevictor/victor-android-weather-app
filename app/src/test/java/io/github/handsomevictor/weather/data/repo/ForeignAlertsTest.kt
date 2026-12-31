package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.local.RemovedPlace
import io.github.handsomevictor.weather.data.remote.cap.areaText
import io.github.handsomevictor.weather.data.remote.cap.infoText
import io.github.handsomevictor.weather.data.remote.cap.messageText
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.time.Year

/** Places outside of France, with messages that are made up after real ones. */
@RunWith(RobolectricTestRunner::class)
class ForeignAlertsTest : OfficialAlertsTestBase() {
    private suspend fun niagara() = add("Niagara Falls", "43.08,-79.07", "US")

    private suspend fun start() {
        niagara()
        alertSettings.setOn(true)
        at("2026-12-23T12:10:00Z")
    }

    /** The name on the server is the id of the message. */
    private fun publish(id: String, severity: String = "Severe", type: String = "Alert", replaces: String? = null, sent: String = "12:00") {
        servers.messages[id] = messageText(
            infoText(severity = severity), id = id, type = type, sent = "2026-12-23T$sent:00-00:00",
            references = replaces?.let { "weather-service,$it,2026-12-23T12:00:00-00:00" }.orEmpty(),
        )
    }

    private suspend fun active(): List<Alert> = alerts.active(places.all.first().first()).first()

    @Test
    fun `an alert that is updated and then cancelled`() = test {
        start()
        publish("a")
        assertEquals(CheckOutcome.Updated, alerts.check(CheckReason.Periodic))
        assertEquals(setOf("Wind Orange Niagara Falls"), post())
        assertTrue(active().single().isBestEffort)
        assertEquals(listOf("/alert/area", "/alert/a", "/sources/area_status"), servers.takeRequests())

        // Nothing new: only the list.
        restart()
        assertEquals(CheckOutcome.Unchanged, later(30))
        assertEquals(listOf("/alert/area"), servers.takeRequests())

        // The server lists the old one for some more time.
        publish("b", severity = "Extreme", type = "Update", replaces = "a", sent = "13:00")
        later(30)
        assertEquals(setOf("Wind Red Niagara Falls"), post())
        servers.messages -= "a"
        later(30)
        assertEquals(emptySet<String>(), post())

        publish("c", type = "Cancel", replaces = "b", sent = "14:00")
        later(30)
        assertEquals(emptySet<String>(), post())
        assertEquals(emptySet<String>(), shown())
        assertEquals(emptyList<Alert>(), active())
        assertEquals(Instant.parse("2026-12-23T14:00:00Z"), alerts.alert("weather-service|place:1|Wind").first()?.endedAt)
        later(30)
        assertEquals(emptyList<PendingNotification>(), alerts.pending())
    }

    @Test
    fun `the diagnostics name the place as long as it is there`() = test {
        start()
        publish("a")
        alerts.check(CheckReason.Periodic)
        val found = alerts.diagnostics.first().detections.single()
        assertEquals(listOf("Niagara Falls") to "Wind Advisory", found.places.map { it.name } to found.alert?.texts?.single()?.event)
        // Long after its end it can still be opened, as long as it is in the list.
        clock.time += Duration.ofDays(80)
        servers.messages.clear()
        repeat(3) { later(15) }
        val old = alerts.diagnostics.first().detections.single()
        assertEquals(listOf("Niagara Falls") to "Wind Advisory", old.places.map { it.name } to old.alert?.texts?.single()?.event)
        assertEquals(old.alert, alerts.alert(old.alertId).first()?.alert)
        remove("Niagara Falls")
        assertEquals(emptyList<AlertDetection>(), alerts.diagnostics.first().detections)
    }

    @Test
    fun `the diagnostics do not name the place where the phone is now for an alert of another place`() = test {
        val here = add("Niagara Falls", "43.08,-79.07", "US", isCurrentLocation = true)
        alertSettings.setOn(true)
        at("2026-12-23T12:10:00Z")
        publish("a")
        alerts.check(CheckReason.Periodic)
        assertEquals(listOf(here), alerts.diagnostics.first().detections.single().places)
        database.places().put(checkNotNull(database.places().currentLocation()).copy(name = "Reykjavík", gridId = "64.14,-21.90"))
        later(15)
        assertEquals(emptyList<Place>(), alerts.diagnostics.first().detections.single().places)
    }

    @Test
    fun `a message that the server has lost for a moment is still there`() = test {
        start()
        publish("a")
        alerts.check(CheckReason.Periodic)
        post()
        val lost = servers.messages.remove("a")!!
        later(15)
        assertEquals(emptyList<PendingNotification>(), alerts.pending())
        servers.messages["a"] = lost
        later(15)
        servers.takeRequests()
        servers.messages.clear()
        later(15)
        later(15)
        assertEquals(1, active().size)
        later(15)
        post()
        assertEquals(emptyList<Alert>(), active())
        assertEquals(emptySet<String>(), shown())
        // It was never loaded again.
        assertEquals(setOf("/alert/area"), servers.takeRequests().toSet())
    }

    @Test
    fun `one broken message does not hide the others, and is loaded once`() = test {
        start()
        publish("a")
        servers.messages["broken"] = "<html>"
        servers.messages["test"] = messageText(infoText(event = "Tornado Warning"), id = "test", status = "Test")
        assertEquals(CheckOutcome.Failed(AlertFailure.UnreadableAnswer), alerts.check(CheckReason.Periodic))
        assertEquals(setOf("Wind Orange Niagara Falls"), post())
        servers.takeRequests()
        assertEquals(CheckOutcome.Unchanged, later(30))
        assertEquals(listOf("/alert/area"), servers.takeRequests())
    }

    // One place, or one message, that cannot be reached.

    private fun HttpUrl.isListOf(south: String) = queryParameter("min_lat") == south
    private fun HttpUrl.isMessage(name: String) = encodedPath == "/alert/$name"

    /** Three places in three parts of the world, each one with its own alert. */
    private suspend fun startWithThree() {
        start()
        add("Reykjavík", "64.14,-21.90", "IS")
        add("Rio de Janeiro", "-22.95,-43.21", "BR")
        publish("a")
        val outlines = mapOf(
            "b" to "64.0,-22.2 64.3,-22.2 64.3,-21.5 64.0,-21.5 64.0,-22.2",
            "c" to "-23.4,-43.8 -22.6,-43.8 -22.6,-42.8 -23.4,-42.8 -23.4,-43.8",
        )
        for ((id, outline) in outlines) {
            servers.messages[id] = messageText(infoText(severity = "Severe", areas = listOf(areaText(outline = outline))), id = id)
        }
    }

    @Test
    fun `a broken connection for one place does not stop the others`() = test {
        startWithThree()
        trouble = { url -> Trouble.TimesOut.takeIf { url.isListOf("42.95") } }
        assertEquals(CheckOutcome.Failed(AlertFailure.Unreachable), alerts.check(CheckReason.Periodic))
        assertEquals(setOf("Wind Orange Reykjavík", "Wind Orange Rio de Janeiro"), post())
        assertEquals(4, attempts.count { it.isListOf("42.95") })

        trouble = { null }
        assertEquals(CheckOutcome.Updated, later(15))
        assertEquals(setOf("Wind Orange Niagara Falls"), post())

        // It is not asked any more than that, and its alert goes on.
        servers.messages -= "a"
        trouble = { url -> Trouble.TimesOut.takeIf { url.isListOf("42.95") } }
        repeat(4) { later(15) }
        assertEquals(emptySet<String>(), post())
        assertEquals(3, shown().size)
    }

    @Test
    fun `a bad network costs little, and ends nothing`() = test {
        startWithThree()
        alerts.check(CheckReason.Periodic)
        assertEquals(3, post().size)
        clock.time += Duration.ofMinutes(15)
        trouble = { Trouble.TimesOut }
        attempts.clear()
        alerts.check(CheckReason.Periodic)
        assertEquals("only the first one is tried again", 4 + 1 + 1, attempts.count { it.encodedPath == "/alert/area" })
        isOffline = true
        attempts.clear()
        assertEquals(CheckOutcome.Failed(AlertFailure.NoConnection), later(15))
        assertEquals("Android knows it", 1, attempts.count { it.encodedPath == "/alert/area" })
        repeat(3) { later(15) }
        assertEquals(emptySet<String>(), post())
        assertEquals(3, shown().size)
    }

    @Test
    fun `a message that never comes does not hide the others, and ends nothing`() = test {
        start()
        publish("a")
        alerts.check(CheckReason.Periodic)
        assertEquals(setOf("Wind Orange Niagara Falls"), post())
        // The newer one cannot be loaded. The server has already dropped the older one.
        servers.messages.clear()
        publish("b", severity = "Extreme", type = "Update", replaces = "a", sent = "13:00")
        for (event in listOf("Flood Warning", "Tornado Warning", "Heat Advisory")) {
            servers.messages[event.take(4)] = messageText(infoText(event), id = event)
        }
        trouble = { url -> Trouble.TimesOut.takeIf { url.isMessage("b") } }
        assertEquals(CheckOutcome.Failed(AlertFailure.Unreachable), later(15))
        assertEquals(setOf("Wind", "Flood", "Tornado", "Heat"), active().map { it.key.phenomenon.name }.toSet())
        repeat(3) { later(15) }
        assertEquals(4, active().size)
        // What is known counts for a new place in the same area too.
        val other = add("Clifton Hill", "43.09,-79.07", "CA")
        later(1, CheckReason.PlacesChanged)
        assertTrue(alerts.active(other).first().any { it.key.phenomenon == Phenomenon.Wind })
        remove(other.name)
        post()

        trouble = { null }
        later(15)
        assertEquals(setOf("Wind Red Niagara Falls"), post())
    }

    @Test
    fun `a message whose second half never comes ends nothing`() = test {
        start()
        val (wind, tornado) = infoText(severity = "Severe") to infoText("Tornado Warning", severity = "Severe")
        servers.messages["a"] = messageText(wind, tornado, id = "a")
        alerts.check(CheckReason.Periodic)
        val both = setOf("Wind Orange Niagara Falls", "Tornado Orange Niagara Falls")
        assertEquals(both, post())
        servers.messages.clear()
        val replaced = "weather-service,a,2026-12-23T12:00:00-00:00"
        servers.messages["b"] = messageText(wind, id = "b", type = "Update", sent = "2026-12-23T12:20:00-00:00", references = replaced)
        servers.messages["c"] = messageText(tornado, id = "c", type = "Update", sent = "2026-12-23T12:20:00-00:00", references = replaced)
        trouble = { url -> Trouble.TimesOut.takeIf { url.isMessage("c") } }
        repeat(4) { later(15) }
        assertEquals(emptySet<String>(), post())
        assertEquals(both, shown())
    }

    @Test
    fun `a place without any answer leaves time for the others`() = test {
        startWithThree()
        restart(patience = Duration.ofMillis(300))
        trouble = { url -> Trouble.NeverEnds.takeIf { url.isListOf("42.95") } }
        val heard = mutableSetOf<String>()
        // Every time in another order.
        repeat(30) {
            if (heard.size < 2) assertEquals(CheckOutcome.Failed(AlertFailure.Unreachable), later(1))
            heard += post()
        }
        assertEquals(setOf("Wind Orange Reykjavík", "Wind Orange Rio de Janeiro"), heard)
    }

    @Test
    fun `a message without an end leaves time for the others`() = test {
        start()
        restart(patience = Duration.ofMillis(300))
        publish("a")
        servers.messages["b"] = messageText(infoText("Tornado Warning", severity = "Extreme"), id = "b")
        trouble = { url -> Trouble.NeverEnds.takeIf { url.isMessage("a") } }
        val heard = mutableSetOf<String>()
        repeat(30) {
            if (heard.isEmpty()) assertEquals(CheckOutcome.Failed(AlertFailure.Unreachable), later(1))
            heard += post()
        }
        assertEquals(setOf("Tornado Red Niagara Falls"), heard)
    }

    @Test
    fun `an alert does not wait for the list of the countries`() = test {
        start()
        publish("a")
        trouble = { url -> Trouble.NeverEnds.takeIf { url.encodedPath == "/sources/area_status" } }
        val heard = CompletableDeferred<Set<String>>()
        val check = CoroutineScope(Dispatchers.Default).launch { alerts.check(CheckReason.Periodic) { heard.complete(post()) } }
        assertEquals(setOf("Wind Orange Niagara Falls"), heard.await())
        check.cancelAndJoin()
    }

    @Test
    fun `a message with an impossible time is a broken one`() = test {
        start()
        publish("a")
        servers.messages["b"] = messageText(infoText("Tornado Warning", expires = "+${Year.MAX_VALUE}-12-31T23:59:59-00:00"), id = "b")
        assertEquals(CheckOutcome.Failed(AlertFailure.UnreadableAnswer), alerts.check(CheckReason.Periodic))
        assertEquals(setOf("Wind Orange Niagara Falls"), post())
    }

    /** It has got through all the other tests of the app, whatever is wrong with it. */
    @Test
    fun `a place whose messages cannot be used does not stop the others`() = test {
        startWithThree()
        alerts.check(CheckReason.Periodic)
        assertEquals(3, post().size)
        val saved = database.alerts().messagesIn("43.0,-79.5").single { it.name == "a" }
        val sent = Regex("\"sent\":\\d+").find(saved.content)!!.value
        val content = saved.content.replace(sent, "\"sent\":${Instant.MAX.epochSecond}").replace(Regex(",\"expires\":\\d+"), "")
        database.alerts().putMessages(listOf(saved.copy(content = content)))
        servers.messages -= "b"
        repeat(4) { assertEquals(CheckOutcome.Failed(AlertFailure.UnreadableAnswer), later(15)) }
        post()
        assertEquals(setOf("Wind Orange Niagara Falls", "Wind Orange Rio de Janeiro"), shown())
    }

    @Test
    fun `without an answer a known alert stays until its own end`() = test {
        start()
        publish("a")
        alerts.check(CheckReason.Periodic)
        post()
        servers.isServerDown = true
        assertEquals(CheckOutcome.Failed(AlertFailure.SourceError), later(600))
        assertEquals(setOf("Wind Orange Niagara Falls"), shown())
        assertEquals(1, active().size)
        at("2026-12-24T06:00:00Z")
        alerts.check(CheckReason.Periodic)
        post()
        assertEquals(emptySet<String>(), shown())
    }

    @Test
    fun `a second place in the same area is named in the same notification`() = test {
        start()
        fun publish(id: String) {
            val area = areaText(codes = listOf("EMMA_ID" to "XX001"))
            servers.messages[id] = messageText(infoText(severity = "Severe", areas = listOf(area)), id = id)
        }
        publish("a")
        alerts.check(CheckReason.Periodic)
        assertEquals(setOf("Wind Orange Niagara Falls"), post())
        add("St. Catharines", "43.16,-79.25", "CA")
        later(1, CheckReason.PlacesChanged)
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Wind Orange Niagara Falls+St. Catharines"), shown())
    }

    @Test
    fun `what the app can say about a place`() = test {
        val niagara = niagara()
        val paris = add("Paris", "48.86,2.35")
        val reunion = add("Saint-Denis", "-20.88,55.45", "RE")
        val overseas = add("Overseas", "16.24,-61.53", "FR")
        val nowhere = add("Nowhere", "0.00,-30.00", null)
        assertEquals(AlertCoverage.Official, alerts.coverage(paris).first())
        assertNull(alerts.coverage(niagara).first())
        at("2026-12-23T12:10:00Z")
        alerts.check(CheckReason.AppOpened)
        assertEquals(AlertCoverage.BestEffort, alerts.coverage(niagara).first())
        assertEquals(AlertCoverage.None, alerts.coverage(reunion).first())
        assertEquals(AlertCoverage.None, alerts.coverage(overseas).first())
        assertNull(alerts.coverage(nowhere).first())

        // Asked again on the next day only.
        servers.takeRequests()
        later(60 * 23, CheckReason.AppOpened)
        assertTrue("/sources/area_status" !in servers.takeRequests())
        servers.countries = emptySet()
        later(61, CheckReason.AppOpened)
        assertEquals(AlertCoverage.None, alerts.coverage(niagara).first())
    }

    /** Every table that can say something about a place where an alert was. */
    private suspend fun traces(): List<Any> = with(database.alerts()) {
        alerts() + matches() + messagesIn("43.0,-79.5") + observeCountries().first() + observeDetections(count = 9).first()
    }

    private suspend fun remove(name: String): RemovedPlace = checkNotNull(places.remove(places.all.first().single { it.name == name }.id))

    @Test
    fun `everything about the alerts of a place goes with it at once`() = test {
        start()
        publish("a")
        alerts.check(CheckReason.Periodic)
        assertEquals(setOf("Wind Orange Niagara Falls"), post())
        assertEquals(5, traces().size)
        remove("Niagara Falls")
        assertEquals(emptyList<Any>(), traces())
        assertEquals(emptySet<String>(), post())
        assertEquals(emptySet<String>(), shown())
        assertEquals(CheckOutcome.NothingToCheck, later(11, CheckReason.PlacesChanged))
        assertEquals(emptyList<Any>(), traces())
    }

    @Test
    fun `what concerns another place too stays`() = test {
        start()
        add("Toronto", "43.65,-79.38", "CA")
        // Not the same alert, but in the same cell and in the same country.
        val buffalo = add("Lewiston", "43.17,-79.04", "US")
        publish("a")
        alerts.check(CheckReason.Periodic)
        assertEquals(setOf("Wind Orange Niagara Falls", "Wind Orange Lewiston"), post())
        remove("Niagara Falls")
        assertEquals(listOf("weather-service|place:${buffalo.id}|Wind"), database.alerts().alerts().map { it.id })
        assertEquals(1, database.alerts().messagesIn("43.0,-79.5").size)
        assertEquals(listOf("CA", "US"), database.alerts().observeCountries().first().map { it.code }.sorted())
        later(0, CheckReason.PlacesChanged)
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Wind Orange Lewiston"), shown())
    }

    @Test
    fun `a place that comes back brings everything with it and makes no sound`() = test {
        start()
        publish("a")
        alerts.check(CheckReason.Periodic)
        post()
        val before = traces()
        add("Paris", "48.86,2.35")
        val removed = remove("Niagara Falls")
        later(0, CheckReason.PlacesChanged)
        assertEquals(emptySet<String>(), post())
        assertEquals(emptySet<String>(), shown())
        // Also without a connection.
        servers.isServerDown = true
        places.restore(removed)
        assertEquals(1, active().size)
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Wind Orange Niagara Falls"), shown())
        assertEquals(before, traces())
        later(15)
        servers.isServerDown = false
        later(15)
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Wind Orange Niagara Falls"), shown())
    }

    @Test
    fun `a check that is on its way leaves nothing of a deleted place`() = test {
        start()
        publish("a")
        var removed: RemovedPlace? = null
        for (moment in listOf("/alert/area", "/alert/a", "/sources/area_status")) {
            removed?.let { places.restore(it) }
            servers.whileAsked = { if (it == moment) runBlocking { removed = remove("Niagara Falls") } }
            later(5, CheckReason.AppOpened)
            servers.whileAsked = {}
            assertEquals(moment, emptyList<Any>(), places.all.first())
            assertEquals(moment, emptyList<Any>(), traces())
        }
        // The answer is there, and compared with what the app knew before.
        places.restore(removed!!)
        beforeSaving = {
            beforeSaving = {}
            removed = remove("Niagara Falls")
        }
        later(5, CheckReason.AppOpened)
        assertEquals(emptyList<Any>(), traces())
        assertEquals(emptySet<String>(), post())
    }

    @Test
    fun `a check that is on its way does not lose an alert that comes back`() = test {
        start()
        publish("a")
        alerts.check(CheckReason.Periodic)
        post()
        add("Paris", "48.86,2.35")
        val removed = remove("Niagara Falls")
        beforeSaving = {
            beforeSaving = {}
            places.restore(removed)
        }
        later(1)
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Wind Orange Niagara Falls"), shown())
    }

    /** The phone is at a saved place, whichever of the two was there first. */
    private suspend fun meetAt(point: String, first: String, second: String) {
        suspend fun add(name: String) = add(name, point, "US", isCurrentLocation = name == "Here")
        alertSettings.setOn(true)
        at("2026-12-23T12:10:00Z")
        publish("a")
        add(first)
        alerts.check(CheckReason.Periodic)
        assertEquals(setOf("Wind Orange $first"), post())
        add(second)
        later(1, CheckReason.PlacesChanged)
        assertEquals("one alert for both", emptySet<String>(), post())
        assertEquals(setOf("Wind Orange Here+Saved"), shown())
        val removed = remove("Saved")
        later(1, CheckReason.PlacesChanged)
        assertEquals("still the same one", emptySet<String>(), post())
        assertEquals(setOf("Wind Orange Here"), shown())
        places.restore(removed)
        later(1, CheckReason.PlacesChanged)
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Wind Orange Here+Saved"), shown())
    }

    @Test
    fun `the phone comes to the position of a saved place`() = test { meetAt("43.08,-79.07", first = "Saved", second = "Here") }

    @Test
    fun `the user saves the place where the phone is`() = test { meetAt("43.08,-79.07", first = "Here", second = "Saved") }

    private suspend fun movePhoneTo(point: String) {
        database.places().put(checkNotNull(database.places().currentLocation()).copy(gridId = point))
    }

    @Test
    fun `a place goes with its alert, also when the phone was there once`() = test {
        meetAt("43.08,-79.07", first = "Saved", second = "Here")
        movePhoneTo("64.14,-21.90")
        later(1, CheckReason.PlacesChanged)
        assertEquals(emptySet<String>(), post())
        assertEquals(setOf("Wind Orange Saved"), shown())
        remove("Saved")
        assertEquals(emptyList<Any>(), database.alerts().alerts() + database.alerts().matches())
    }

    @Test
    fun `the phone moves on to an area with another alert`() = test {
        meetAt("43.08,-79.07", first = "Here", second = "Saved")
        val reykjavik = areaText("Reykjavík", outline = "64.0,-22.2 64.3,-22.2 64.3,-21.5 64.0,-21.5 64.0,-22.2")
        servers.messages["b"] = messageText(infoText(severity = "Extreme", areas = listOf(reykjavik)), id = "b")
        movePhoneTo("64.14,-21.90")
        later(1, CheckReason.PlacesChanged)
        post()
        assertEquals(setOf("Wind Red Here", "Wind Orange Saved"), shown())
    }
}
