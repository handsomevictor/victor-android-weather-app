package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.data.local.AlertDetectionRow
import io.github.handsomevictor.weather.data.remote.vigilance.Bulletin
import io.github.handsomevictor.weather.data.remote.vigilance.METEO_FRANCE
import io.github.handsomevictor.weather.data.remote.vigilance.Warning
import io.github.handsomevictor.weather.data.remote.vigilance.ZoneWarnings
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Orange
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Red
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Yellow
import io.github.handsomevictor.weather.domain.alerts.AlertPeriod
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import io.github.handsomevictor.weather.domain.alerts.withPeriods
import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.random.Random

class AlertComparisonTest {
    private val brest = WatchedPlace(placeAt(1, "Brest", 48.39, -4.49), listOf("29", "2910"), isOn = true, isKnown = true)
    private val quimper = WatchedPlace(placeAt(2, "Quimper", 48.00, -4.10), listOf("29"), isOn = true, isKnown = true)

    /** At the grid point of Brest, but a little farther away from the sea. */
    private val hill = WatchedPlace(placeAt(5, "Hill", 48.39, -4.49), listOf("29"), isOn = true, isKnown = true)
    private val niagara = WatchedPlace(placeAt(3, "Niagara Falls", 43.08, -79.07, "US"), emptyList(), isOn = true, isKnown = true)
    private val buffalo = WatchedPlace(placeAt(4, "Buffalo", 42.89, -78.88, "US"), emptyList(), isOn = true, isKnown = true)

    /** The current location, at home and on a journey. */
    private val here = brest.copy(place = brest.place.copy(isCurrentLocation = true))
    private val away = here.copy(place = placeAt(1, "Paris", 48.86, 2.35).copy(isCurrentLocation = true), zones = listOf("75"))

    private fun hours(count: Int) = Duration.ofHours(count.toLong())
    private val wind = "meteofrance|29|Wind"
    private val waves = "meteofrance|2910|Waves"
    private val storm = AlertKey("weather-service", "place", Phenomenon.Wind)

    /** For the next 12 hours, in the department and at its coast. The numbers of the phenomena are those of Météo-France. */
    private fun SmallApp.bulletin(vararg warnings: Triple<String, String, AlertLevel>, published: Instant = now): AlertAnswers {
        val zones = listOf("29", "2910").associateWith { zone ->
            val phenomena = warnings.filter { it.first == zone }
                .associate { (_, number, level) -> number to Warning(listOf(AlertPeriod(published, published + hours(12), level))) }
            ZoneWarnings(end = published + hours(24), phenomena)
        }
        return AlertAnswers(Bulletin(published, published, zones), providerInFrance = AlertProvider.VigilanceArchive)
    }

    private fun SmallApp.foreign(level: AlertLevel, key: AlertKey = storm, published: Instant = now) =
        Alert(key, level, "Niagara", published, published + hours(6), sourceTime = published, issuerName = "Someone", isBestEffort = true)

    /** From the public alert server. The app then also has the last bulletin that it knows. */
    private fun answersFor(vararg alerts: Pair<WatchedPlace, List<Alert>>, saved: Bulletin? = null) =
        AlertAnswers(saved, collected = alerts.associate { (place, list) -> place.position to list })

    private fun AlertComparison.found(): List<Pair<String, AlertDetectionRow>> = detections.map { "${it.action} ${it.alertId}" to it }

    private fun SmallApp.sounds() = phone.takeSounds().map { item -> "${item.alert.id} ${item.alert.level} ${item.places.map { it.name }}" }

    @Test
    fun `two places in the same zone have one notification that names both`() {
        val app = SmallApp(brest, quimper)
        app.learn(app.bulletin(Triple("29", "1", Orange), Triple("2910", "9", Red)))
        app.post()
        assertEquals(setOf("$wind Orange [Brest, Quimper]", "$waves Red [Brest]"), app.sounds().toSet())
        assertEquals(setOf(wind, waves), app.at(brest).map { it.id }.toSet())
        assertEquals(listOf(wind), app.at(quimper).map { it.id })
    }

    @Test
    fun `switching a place off changes the notification silently, and the last one removes it`() {
        val app = SmallApp(brest, quimper)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.post()
        app.sounds()

        app.places = listOf(brest.copy(isOn = false), quimper)
        app.learn()
        assertEquals(listOf(AlertAction.Changed), app.pending.map { it.action })
        app.post()
        assertEquals(listOf("Quimper"), app.phone.shown.getValue(wind).places.map { it.name })

        app.places = listOf(brest.copy(isOn = false), quimper.copy(isOn = false))
        app.learn()
        app.post()
        assertEquals(emptySet<String>(), app.phone.shown.keys)
        // The pages still show it.
        assertEquals(listOf(wind), app.at(brest).map { it.id })

        app.places = listOf(brest, quimper)
        app.learn()
        assertEquals(listOf(AlertAction.Back), app.pending.map { it.action })
        app.post()
        assertEquals(setOf(wind), app.phone.shown.keys)
        assertEquals(emptyList<String>(), app.sounds())
    }

    @Test
    fun `an alert goes with its last place, and comes back with it`() {
        val inland = quimper.copy(place = quimper.place.copy(isCurrentLocation = true))
        val app = SmallApp(brest, inland)
        app.learn(app.bulletin(Triple("29", "1", Orange), Triple("2910", "9", Red)))
        app.post()
        app.sounds()

        // The other place is in the department too, but not at the sea.
        val restore = app.delete(brest)
        assertEquals(listOf(wind), app.known.map { it.state.alert.id })
        app.learn()
        app.post()
        assertEquals(listOf("Quimper"), app.phone.shown.getValue(wind).places.map { it.name })
        assertEquals(setOf(wind), app.phone.shown.keys)

        restore()
        app.learn()
        app.post()
        assertEquals(setOf(wind, waves), app.phone.shown.keys)
        assertEquals(listOf("Brest", "Quimper"), app.phone.shown.getValue(wind).places.map { it.name })
        assertEquals(emptyList<String>(), app.sounds())
    }

    @Test
    fun `an alert also goes with its last place when another one at the same grid point has other zones`() {
        val app = SmallApp(brest, hill)
        app.learn(app.bulletin(Triple("29", "1", Orange), Triple("2910", "9", Red)))
        app.post()
        assertEquals(setOf("$wind Orange [Brest, Hill]", "$waves Red [Brest]"), app.sounds().toSet())
        val restore = app.delete(brest)
        app.post()
        assertEquals(setOf(wind), app.phone.shown.keys)
        restore()
        app.post()
        assertEquals(setOf(wind, waves), app.phone.shown.keys)
        app.delete(hill)
        app.post()
        assertEquals(setOf(wind, waves), app.phone.shown.keys, "nothing goes that the other one needs")
        assertEquals(emptyList<String>(), app.sounds())
    }

    @Test
    fun `a sound that was owed when its place was deleted comes after the undo, but only once`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.delete(brest)()
        app.post(killedAt = 0)
        assertEquals(listOf("$wind Orange [Brest]"), app.sounds())
        // Heard, and the app could not write that down before the place was deleted.
        val restore = app.delete(brest)
        app.post()
        assertEquals(emptySet<String>(), app.phone.shown.keys)
        restore()
        app.post()
        assertEquals(setOf(wind), app.phone.shown.keys)
        assertEquals(emptyList<String>(), app.sounds())
    }

    @Test
    fun `an undo does not bring back a notification that the user had removed`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.post()
        app.phone.shown.clear()
        val restore = app.delete(brest)
        app.post()
        restore()
        app.post()
        assertEquals(emptySet<String>(), app.phone.shown.keys)
        assertEquals(emptyList<PendingNotification>(), app.pending)
    }

    @Test
    fun `a journey and the way back do not repeat an alert`() {
        val app = SmallApp(here)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.post()
        assertEquals(1, app.sounds().size)

        app.places = listOf(away)
        repeat(3) {
            app.learn()
            app.post()
            app.now += Duration.ofMinutes(30)
        }
        assertEquals(emptySet<String>(), app.phone.shown.keys)
        app.places = listOf(here)
        app.learn()
        app.post()
        assertEquals(setOf(wind), app.phone.shown.keys)
        assertEquals(emptyList<String>(), app.sounds())

        // Without the current location there is no way back.
        app.places = listOf(quimper.copy(zones = listOf("75")))
        app.learn()
        app.post()
        app.learn()
        assertEquals(emptyList<TrackedAlert>(), app.known)
    }

    @Test
    fun `another name of a place changes the notification silently`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.post()
        app.sounds()
        app.places = listOf(brest.copy(place = brest.place.copy(name = "布雷斯特")))
        app.learn()
        app.post()
        assertEquals("布雷斯特", app.phone.shown.getValue(wind).places.single().name)
        assertEquals(emptyList<String>(), app.sounds())
    }

    @Test
    fun `a new place gets its alerts from the saved bulletin`() {
        val app = SmallApp(brest)
        val saved = app.bulletin(Triple("29", "1", Orange))
        app.learn(app.bulletin())
        app.places = listOf(brest.copy(zones = listOf("75")), quimper)
        app.learn(AlertAnswers(saved.bulletin, failure = AlertFailure.NoConnection))
        app.post()
        assertEquals(listOf("$wind Orange [Quimper]"), app.sounds())
    }

    @Test
    fun `a place that has moved loses its notification, and the alert is not over`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.post()
        app.places = listOf(brest.copy(place = placeAt(1, "Paris", 48.86, 2.35), zones = listOf("75")))
        app.learn()
        app.post()
        assertEquals(emptySet<String>(), app.phone.shown.keys)
        assertNull(app.known.single().state.endedAt)
    }

    @Test
    fun `an alert that the server does not mention any more is over`() {
        val app = SmallApp(niagara, buffalo)
        app.learn(answersFor(niagara to listOf(app.foreign(Red)), buffalo to listOf(app.foreign(Red))))
        app.post()
        assertEquals(listOf("${storm.id} Red [Niagara Falls, Buffalo]"), app.sounds())
        app.now += hours(1)

        // Nothing about both places, then nothing about one of them only.
        app.learn(AlertAnswers(failure = AlertFailure.NoConnection))
        assertEquals(emptyList<PendingNotification>(), app.pending)
        app.learn(answersFor(niagara to emptyList(), buffalo to listOf(app.foreign(Red))))
        assertEquals(listOf(AlertAction.Changed), app.pending.map { it.action })
        assertEquals(listOf("Buffalo"), app.pending.single().places.map { it.name })
        app.post()

        // One place is not asked about, because it is switched off. The answer about the other one is enough.
        app.now += hours(1)
        val last = app.learn(answersFor(buffalo to emptyList()))
        app.post()
        assertEquals(emptySet<String>(), app.phone.shown.keys)
        assertEquals(app.now, app.known.single().state.endedAt)
        // Nobody has published that, so it says nothing about the delay.
        assertEquals(emptyList<AlertDetectionRow>(), last.detections)
        assertTrue(last.hasChanges)
    }

    @Test
    fun `an answer with a gap takes nothing back`() {
        val app = SmallApp(niagara, buffalo)
        val storms = listOf(app.foreign(Orange))
        app.learn(answersFor(niagara to storms, buffalo to storms))
        app.now += hours(1)
        fun answer(vararg incomplete: WatchedPlace) = AlertAnswers(
            collected = listOf(niagara, buffalo).associate { it.position to emptyList() },
            incomplete = incomplete.map { it.position }.toSet(),
        )
        app.learn(answer(niagara))
        assertEquals(listOf(storm.id), app.at(niagara).map { it.id })
        assertEquals(emptyList<Alert>(), app.at(buffalo))
        app.learn(answer())
        assertEquals(app.now, app.known.single().state.endedAt)
    }

    @Test
    fun `an alert stays when there was no answer about its place`() {
        val app = SmallApp(niagara, buffalo)
        val other = AlertKey("weather-service", "other place", Phenomenon.Rain)
        app.learn(answersFor(niagara to listOf(app.foreign(Orange)), buffalo to listOf(app.foreign(Orange, other))))
        app.now += hours(1)
        app.learn(answersFor(niagara to listOf(app.foreign(Orange))))
        assertEquals(listOf(other.id), app.at(buffalo).map { it.id })
    }

    @Test
    fun `only what somebody has published is news`() {
        val app = SmallApp(niagara)
        val worse = AlertPeriod(app.now, app.now + hours(1), Red)
        val storms = listOfNotNull(app.foreign(Orange).run { withPeriods(listOf(worse) + periods) })
        app.learn(answersFor(niagara to storms))
        app.now += hours(2)
        val passed = app.learn(answersFor(niagara to storms))
        assertEquals(Orange, app.at(niagara).single().level)
        assertTrue(passed.hasChanges)
        assertEquals(emptyList<AlertDetectionRow>(), passed.detections)

        val taken = app.now - Duration.ofMinutes(3)
        val last = app.learn(AlertAnswers(collected = mapOf(niagara.position to emptyList()), cancelled = mapOf(storm to taken)))
        assertEquals(listOf("Over ${storm.id}"), last.found().map { it.first })
        assertEquals(180L, last.detections.single().delay)
        assertEquals(taken, app.known.single().state.endedAt)
    }

    @Test
    fun `what comes directly is not over because the server is silent`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.now += hours(2)
        app.learn(answersFor(brest to emptyList()))
        assertNull(app.known.single().state.endedAt)
    }

    /** Seen on December 24, 2026: the waves were over at 7:00, and the server said until midnight. */
    @Test
    fun `the server cannot bring back what is over in the bulletin`() {
        val app = SmallApp(brest)
        val saved = app.bulletin(Triple("29", "1", Yellow))
        app.learn(saved)
        val key = AlertKey(METEO_FRANCE, "2910", Phenomenon.Waves)
        val same = app.foreign(Orange, key, published = app.now + Duration.ofSeconds(14))
        app.now += hours(1)
        app.learn(answersFor(brest to listOf(same), saved = saved.bulletin))
        app.post()
        assertEquals(emptyList<String>(), app.sounds())
        assertEquals(listOf(wind), app.at(brest).map { it.id })

        app.learn(answersFor(brest to listOf(app.foreign(Orange, key)), saved = saved.bulletin))
        app.post()
        assertEquals(listOf("$waves Orange [Brest]"), app.sounds())
    }

    @Test
    fun `an alert that the server has brought is over with the next bulletin`() {
        val app = SmallApp(brest)
        val key = AlertKey(METEO_FRANCE, "29", Phenomenon.Wind)
        app.learn(answersFor(brest to listOf(app.foreign(Orange, key))))
        app.post()
        assertEquals(listOf("$wind Orange [Brest]"), app.sounds())
        app.now += hours(1)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.post()
        assertEquals(emptyList<String>(), app.sounds())
        app.now += hours(1)
        app.learn(app.bulletin())
        app.post()
        assertEquals(emptySet<String>(), app.phone.shown.keys)
    }

    /** The second sound was once missing when the notification had gone away at 18:00. */
    @Test
    fun `an alert that has fallen at the end of its orange part is heard when it rises`() {
        for (hasLookedAtTheEnd in listOf(true, false)) {
            val app = SmallApp(brest)
            app.learn(app.bulletin(Triple("29", "1", Orange)))
            app.post()
            app.now = app.known.single().state.alert.end
            if (hasLookedAtTheEnd) {
                app.learn()
                app.post()
                assertEquals(emptySet<String>(), app.phone.shown.keys)
            }
            app.learn(app.bulletin(Triple("29", "1", Yellow)))
            app.post()
            app.now += hours(1)
            app.learn(app.bulletin(Triple("29", "1", Orange)))
            app.post()
            assertEquals(listOf("$wind Orange [Brest]", "$wind Orange [Brest]"), app.sounds()) { "$hasLookedAtTheEnd" }
        }
    }

    @Test
    fun `news are written down with their delay, once`() {
        val app = SmallApp(brest.copy(isKnown = false))
        val first = app.bulletin(Triple("29", "1", Orange))
        app.now += Duration.ofMinutes(8)
        val (action, row) = app.learn(first).found().single()
        assertEquals("New $wind", action)
        assertNull(row.delay)
        assertTrue(row.isOwed)
        assertEquals(emptyList<AlertDetectionRow>(), app.learn(first).detections)

        app.places = listOf(brest)
        app.now += hours(1)
        val second = app.bulletin(Triple("29", "1", Yellow), Triple("29", "3", Yellow), published = app.now - Duration.ofMinutes(4))
        val news = app.learn(second).found().toMap()
        assertEquals(setOf("Changed $wind", "New meteofrance|29|Thunderstorm"), news.keys)
        assertEquals(setOf(240L), news.values.map { it.delay }.toSet())
        // Yellow is below the minimum, and nothing was shown before.
        assertEquals(false, news.getValue("New meteofrance|29|Thunderstorm").isOwed)
    }

    @Test
    fun `alerts are forgotten 90 days after their end, once nothing is owed`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.post()
        app.now += hours(24)
        app.learn()
        assertTrue(app.learn().matches.isNotEmpty())
        app.now += hours(24 * 89)
        app.learn()
        assertEquals(1, app.known.size)
        app.now += hours(24 * 2)
        app.learn()
        assertEquals(listOf(AlertAction.Over), app.pending.map { it.action })
        app.post()
        app.learn()
        assertEquals(emptyList<TrackedAlert>(), app.known)
        assertEquals(emptySet<Any>(), app.matches)
    }

    @Test
    fun `a sound that comes while an older notification is shown is not lost`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        val older = app.pending.single()
        app.now += hours(1)
        app.learn(app.bulletin(Triple("29", "1", Red)))
        // The first one was already on its way.
        app.phone.show(older)
        assertEquals(listOf("$wind Orange [Brest]"), app.sounds())
        assertTrue(older.revision < app.pending.single().soundsSince)
        assertTrue(app.known.single().confirmed(older).action?.sounds == true)
        app.post()
        assertEquals(listOf("$wind Red [Brest]"), app.sounds())
    }

    @Test
    fun `an alert that falls while its notification is on its way is heard when it rises`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        val older = app.pending.single()
        app.now += hours(1)
        app.learn(app.bulletin(Triple("29", "1", Yellow)))
        val confirmed = app.known.single().confirmed(older).state
        assertEquals(Orange to Yellow, confirmed.told?.level to confirmed.knownLevel)
    }

    @Test
    fun `a sound that was heard before the app was killed is not repeated when the times change`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        assertEquals(false, app.post(killedAt = 0))
        app.now += hours(1)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        assertEquals(AlertAction.New, app.pending.single().action)
        app.post()
        assertEquals(listOf("$wind Orange [Brest]"), app.sounds())
        assertEquals(emptyList<PendingNotification>(), app.pending)
    }

    /** The random test below has found this one. */
    @Test
    fun `a notification that was shown just before the app was killed goes away too`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        assertEquals(false, app.post(killedAt = 0))
        assertEquals(setOf(wind), app.phone.shown.keys)
        app.now += hours(1)
        app.learn(app.bulletin())
        assertEquals(listOf(AlertAction.Over), app.pending.map { it.action })
        app.post()
        assertEquals(emptySet<String>(), app.phone.shown.keys)
        assertEquals(emptyList<PendingNotification>(), app.pending)
    }

    @Test
    fun `what is still on the phone does not sound again when it is wanted again`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        assertEquals(false, app.post(killedAt = 0))
        app.places = listOf(brest.copy(isOn = false))
        app.learn()
        app.places = listOf(brest)
        app.learn()
        app.post()
        assertEquals(listOf("$wind Orange [Brest]"), app.sounds())
        // But it does when it has become worse in between.
        app.now += hours(1)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        assertEquals(false, app.post(killedAt = 0))
        app.places = listOf(brest.copy(isOn = false))
        app.learn(app.bulletin(Triple("29", "1", Red), published = app.now + hours(1)))
        app.places = listOf(brest)
        app.learn()
        app.post()
        assertEquals(listOf("$wind Red [Brest]"), app.sounds())
    }

    /** The random test below has found this one too. */
    @Test
    fun `another alert is heard although the notification of the first one is still there`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        assertEquals(false, app.post(killedAt = 0))
        app.now += hours(1)
        app.learn(app.bulletin())
        app.now += hours(1)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.post()
        assertEquals(listOf("$wind Orange [Brest]", "$wind Orange [Brest]"), app.sounds())
    }

    /** This one too: the notification was removed, and the app did not know. */
    @Test
    fun `a notification that was removed just before the app was killed comes back`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.post()
        app.places = listOf(brest.copy(isOn = false))
        app.learn()
        assertEquals(false, app.post(killedAt = 0))
        assertEquals(emptySet<String>(), app.phone.shown.keys)
        app.places = listOf(brest)
        app.learn()
        app.post()
        assertEquals(setOf(wind), app.phone.shown.keys)
        assertEquals(listOf("$wind Orange [Brest]"), app.sounds())
        assertEquals(emptyList<PendingNotification>(), app.pending)
    }

    @Test
    fun `a change that was shown just before the app was killed is taken back`() {
        val app = SmallApp(brest, quimper)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        app.post()
        app.places = listOf(brest, quimper.copy(isOn = false))
        app.learn()
        assertEquals(false, app.post(killedAt = 0))
        assertEquals(listOf("Brest"), app.phone.shown.getValue(wind).places.map { it.name })
        app.places = listOf(brest, quimper)
        app.learn()
        app.post()
        assertEquals(listOf("Brest", "Quimper"), app.phone.shown.getValue(wind).places.map { it.name })
        assertEquals(1, app.sounds().size)
    }

    @Test
    fun `a confirmation that comes late does not hide another alert`() {
        val app = SmallApp(brest)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        val older = app.pending.single()
        app.now += hours(14)
        app.learn(app.bulletin(Triple("29", "1", Orange)))
        assertEquals(AlertAction.New, app.known.single().confirmed(older).action)
    }

    // Whatever happens.

    private val anything = Arb.list(Arb.int(), 1..15)

    /** Something the sources say, or nothing. */
    private fun SmallApp.someAnswer(random: Random, saved: Bulletin?): AlertAnswers {
        fun level() = AlertLevel.entries.random(random)
        val wind = Triple("29", "1", level()).takeIf { random.nextInt(3) > 0 }
        val waves = Triple("2910", "9", level()).takeIf { random.nextInt(3) > 0 }
        return when (random.nextInt(5)) {
            0 -> AlertAnswers()
            1 -> answersFor(brest to emptyList(), niagara to List(random.nextInt(2)) { foreign(level()) }, saved = saved)
            2 -> answersFor(
                brest to List(random.nextInt(2)) { foreign(level(), AlertKey(METEO_FRANCE, "29", Phenomenon.Wind)) },
                niagara to List(random.nextInt(2)) { foreign(level()) },
                saved = saved,
            )
            else -> bulletin(*listOfNotNull(wind, waves).toTypedArray())
        }
    }

    private fun SmallApp.someChoice(random: Random) {
        if (random.nextInt(5) == 0) places = places.map { it.copy(isOn = random.nextInt(4) > 0) }
        if (random.nextInt(8) == 0) minimum = AlertLevel.entries.random(random)
    }

    /** The user deletes a place and takes that back, or the current location makes a journey. Nobody is asked in the meantime. */
    private fun SmallApp.someAbsence(random: Random, listen: () -> Unit) {
        if (random.nextInt(4) > 0) return
        val all = places
        val isJourney = random.nextBoolean()
        var restore = { places = all }
        if (isJourney) {
            places = all.map { if (it.place.isCurrentLocation) away else it }
        } else {
            restore = delete(all.filterNot { it.place.isCurrentLocation }.random(random))
        }
        repeat(random.nextInt(1, 4)) {
            learn()
            post(killedAt = random.nextInt(4))
            listen()
            now += Duration.ofMinutes(if (isJourney) random.nextLong(5, 300) else 3)
        }
        restore()
        learn()
    }

    /** The source answers for the area and does not name the alert. Read from the answer, without the code that is tested. */
    private fun SmallApp.isTakenBack(id: String, answer: AlertAnswers): Boolean {
        val alert = known.first { it.state.alert.id == id }.state.alert
        // One that the app already had takes nothing back.
        val zone = answer.bulletin?.takeIf { it.updatedAt == now }?.zones?.get(alert.key.area)
        val number = if (id == wind) "1" else "9"
        val place = if (id == storm.id) niagara else brest
        val isSilent = alert.isBestEffort && answer.collected[place.position]?.none { it.id == id } == true
        return isSilent || (zone != null && number !in zone.phenomena)
    }

    /** Knows what the user has heard, from the notifications on the phone and from what the sources say. */
    private inner class Judge(private val app: SmallApp) {
        /** The level that the user knows, until when the alert was announced, and the highest level that has made a sound. */
        private inner class Heard(var level: AlertLevel, var end: Instant, val loudest: AlertLevel?) {
            /** The sources have said another level since then, or its notification was removed. */
            var isPast = false
        }

        private val heard = mutableMapOf<String, Heard>()

        /** Notifications of alerts that were taken back, by their revision. They stay until the app runs again. */
        private val outdated = mutableMapOf<String, Long>()

        /** The app was killed and cannot know whether the user has heard these. */
        private var unsure = emptySet<String>()

        /**
         * An alert that has fallen is heard again when it rises, also when no notification has said that it fell. Before and after an
         * answer, because the parts of the known alert can be over since the last one.
         */
        fun lookForFalls() {
            for (alert in app.known.map { it.state }.filter { it.endedAt == null }.map { it.alert }) {
                val isOn = app.places.any { place ->
                    place.isOn && (alert.key.area in place.zones || (place.zones.isEmpty() && alert.id == storm.id))
                }
                val last = heard[alert.id]?.takeIf { isOn && alert.start <= it.end } ?: continue
                val level = alert.periods.filter { it.end > app.now }.maxOfOrNull { it.level } ?: alert.periods.last().level
                if (level < last.level) last.isPast = true
                last.level = minOf(last.level, level)
            }
        }

        fun takeBack(answer: AlertAnswers) {
            for (id in heard.keys.filter { app.isTakenBack(it, answer) }) {
                heard -= id
                app.phone.shown[id]?.let { outdated[id] = it.revision }
            }
        }

        /**
         * A second sound is right for a higher level than the user knows, or when the alert was over and another one has begun. When the
         * app cannot know what the user has heard, it is also right after another level or without a notification, because a sound too
         * many is better than none.
         */
        fun listen() {
            for ((alert, action) in app.phone.takeSounds()) {
                val last = heard[alert.id]?.takeIf { alert.start <= it.end }
                val isAllowed = last == null || alert.level > last.level || (alert.id in unsure && last.isPast)
                assertTrue(isAllowed) { "$action after ${last?.level} until ${last?.end}: $alert" }
                heard[alert.id] = Heard(alert.level, alert.end, maxOf(alert.level, last?.loudest ?: alert.level))
            }
            for ((id, item) in app.phone.shown.filter { (id, item) -> outdated[id] != item.revision }) {
                val isNew = heard[id]?.takeIf { item.alert.start <= it.end } == null
                if (isNew) heard[id] = Heard(item.alert.level, item.alert.end, loudest = null)
            }
            for (state in app.known.map { it.state }.filter { it.endedAt == null }) {
                val last = heard[state.alert.id]?.takeIf { state.alert.start <= it.end } ?: continue
                last.end = state.alert.end
                if (state.alert.level != last.level) last.isPast = true
            }
            heard.filterKeys { it !in app.phone.shown }.values.forEach { it.isPast = true }
            unsure = app.unconfirmed.toSet()
        }

        fun assertNothingIsLost() {
            assertEquals(emptyList<PendingNotification>(), app.pending)
            val wanted = app.known.filter { it.state.isWanted }.associate { it.state.alert.id to (it.state.alert.level to it.places) }
            assertEquals(wanted, app.phone.shown.mapValues { (_, item) -> item.alert.level to TrackedAlert.textOf(item.places) })
            for (place in app.places.filter { it.zones.isNotEmpty() }) {
                assertTrue(app.at(place).all { it.key.area in place.zones }, "$place has the alerts of another one")
            }
            for ((id, item) in app.phone.shown) {
                val loudest = heard.getValue(id).loudest
                assertTrue(loudest != null && loudest >= item.alert.level) { "$id is ${item.alert.level}, and the user has heard $loudest" }
            }
        }
    }

    /** The app can be killed at any moment, and start again before or after the next check. */
    @Test
    fun `nothing sounds twice and nothing is lost, also when the app is killed`() = runBlocking<Unit> {
        checkAll(anything) { numbers ->
            val app = SmallApp(here, hill, quimper, niagara)
            val judge = Judge(app)
            var saved: Bulletin? = null
            for (number in numbers) {
                val random = Random(number)
                app.now += Duration.ofMinutes(random.nextLong(5, 600))
                app.someChoice(random)
                if (random.nextBoolean()) app.post()
                judge.listen()
                app.someAbsence(random, judge::listen)

                val answer = app.someAnswer(random, saved)
                saved = answer.bulletin ?: saved
                judge.lookForFalls()
                judge.takeBack(answer)
                app.learn(answer)
                judge.lookForFalls()
                val isFinished = app.post(killedAt = random.nextInt(4))
                judge.listen()
                if (isFinished) judge.assertNothingIsLost()
            }
            app.post()
            judge.listen()
            judge.assertNothingIsLost()
        }
    }

    /** The random test above has found this one. It is right: the bulletin in the middle has ended the first alert. */
    @Test
    fun `an alert that comes back after its end is heard again`() {
        val app = SmallApp(brest)
        val red = Triple("29", "1", Red)
        for (warnings in listOf(arrayOf(red), arrayOf(red), arrayOf(Triple("2910", "9", Yellow)), arrayOf(red))) {
            app.learn(app.bulletin(*warnings))
            app.post()
            app.now += hours(2)
        }
        assertEquals(listOf("$wind Red [Brest]", "$wind Red [Brest]"), app.sounds())
    }

    @Test
    fun `the same answer again changes nothing`() = runBlocking<Unit> {
        checkAll(anything) { numbers ->
            val app = SmallApp(brest, hill, quimper, niagara)
            var saved: Bulletin? = null
            for (number in numbers) {
                val random = Random(number)
                app.now += Duration.ofMinutes(random.nextLong(5, 600))
                app.someChoice(random)
                val answer = app.someAnswer(random, saved)
                saved = answer.bulletin ?: saved
                app.learn(answer)
                app.post()
                val before = app.known to app.matches
                val again = app.learn(answer)
                assertEquals(false to emptyList<AlertDetectionRow>(), again.hasChanges to again.detections)
                assertEquals(before, app.known to app.matches)
            }
        }
    }
}
