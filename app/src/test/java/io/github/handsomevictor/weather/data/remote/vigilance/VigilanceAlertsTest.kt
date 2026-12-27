package io.github.handsomevictor.weather.data.remote.vigilance

import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Orange
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Yellow
import io.github.handsomevictor.weather.domain.alerts.AlertPeriod
import io.github.handsomevictor.weather.domain.alerts.AlertPhone
import io.github.handsomevictor.weather.domain.alerts.FrenchZones
import io.github.handsomevictor.weather.domain.alerts.OfficialText
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import java.time.Duration
import java.time.Instant

/** Three real bulletins, one after the other, on a day with a red alert in Corsica. */
class VigilanceAlertsTest {
    private val names = FrenchZones { File("src/main/assets/alert-zones-france.txt").readText() }
    private val phone = AlertPhone().apply { now = Instant.EPOCH }

    private fun bulletin(time: String) = parseBulletin(testJson, fixture("vigilance/map_2026-10-20_$time.json"))
        .with(parseBulletinTexts(testJson, fixture("vigilance/texts_2026-10-20_$time.json")))

    private fun key(zone: String, phenomenon: Phenomenon) = AlertKey(METEO_FRANCE, zone, phenomenon)

    /** What happens to the notifications of all zones, some minutes after the publication. */
    private fun AlertPhone.receives(bulletin: Bulletin): Set<String> {
        now = maxOf(now, bulletin.updatedAt + Duration.ofMinutes(5))
        receives(bulletin.report(bulletin.zones.keys, states.map { it.alert }, names))
        return takeDone().map { (action, alert) -> "$action ${alert.areaName} ${alert.key.phenomenon} ${alert.level}" }.toSet()
    }

    @Test
    fun `an alert that goes on in the next real bulletin does not sound again`() {
        assertEquals(
            setOf("New Haute-Corse Rain Red", "New Corse-du-Sud Rain Orange", "New Gard Flood Orange"),
            phone.receives(bulletin("1401")),
        )
        // All of them start at 17:00 now instead of 14:00. The flood is the same, and the rain ends later.
        assertEquals(
            setOf("Changed Haute-Corse Rain Orange", "Changed Corse-du-Sud Rain Orange"),
            phone.receives(bulletin("1708")),
        )
        assertEquals(Instant.parse("2026-10-20T14:00:00Z"), phone.state(key("2A", Phenomenon.Rain)).alert.start)
        assertEquals(Instant.parse("2026-10-20T14:00:00Z"), phone.state(key("30", Phenomenon.Flood)).alert.start)
        assertEquals(
            setOf(
                "New Var Rain Orange", "New Alpes-Maritimes Rain Orange",
                "Changed Haute-Corse Rain Yellow", "Changed Corse-du-Sud Rain Yellow",
            ),
            phone.receives(bulletin("2001")),
        )
    }

    @Test
    fun `the same bulletin again, or an older one, changes nothing`() {
        val bulletins = listOf(bulletin("1401"), bulletin("1708"))
        bulletins.forEach { phone.receives(it) }
        val before = phone.states
        assertEquals(emptySet<String>(), phone.receives(bulletins.last()))
        assertEquals(emptySet<String>(), phone.receives(bulletins.first()))
        assertEquals(before, phone.states)
    }

    @Test
    fun `yellow alerts too, when the user wants them`() {
        phone.minimum = Yellow
        val first = phone.receives(bulletin("1401"))
        assertEquals(15, first.size)
        assertEquals("New Finistère Wind Yellow", first.single { "Finistère" in it })
        // The thunderstorm in the Var has the same end as before, and in Corsica too.
        assertEquals(
            setOf("Changed Var Rain Yellow", "Changed Haute-Corse Rain Orange", "Changed Corse-du-Sud Rain Orange"),
            phone.receives(bulletin("1708")),
        )
        assertEquals(
            setOf(
                "Raised Var Rain Orange", "Raised Alpes-Maritimes Rain Orange", "Over Var Thunderstorm Yellow",
                "Changed Haute-Corse Rain Yellow", "Changed Corse-du-Sud Rain Yellow", "Changed Haute-Corse Thunderstorm Yellow",
            ),
            phone.receives(bulletin("2001")),
        )
    }

    @Test
    fun `one alert with everything`() {
        phone.receives(bulletin("1401"))
        val alert = phone.state(key("2A", Phenomenon.Rain)).alert
        assertEquals("Corse-du-Sud", alert.areaName)
        assertEquals("Météo-France", alert.issuerName)
        assertEquals(Instant.parse("2026-10-20T14:01:48Z"), alert.sourceTime)
        assertEquals("https://vigilance.meteofrance.fr/fr/corse-du-sud", alert.link)
        assertEquals(listOf(Orange, Yellow), alert.periods.map(AlertPeriod::level))
        assertEquals("fr-FR", alert.textIn("zh")?.language)
        assertEquals(false, alert.isBestEffort)
    }

    @Test
    fun `an alert is only over when the bulletin says so`() {
        val first = bulletin("1401")
        phone.receives(first)
        val flood = phone.state(key("30", Phenomenon.Flood)).alert

        // The next one does not know the zone, or does not reach as far as the alert.
        val next = first.copy(updatedAt = first.updatedAt + Duration.ofHours(3))
        fun Bulletin.withGard(warnings: ZoneWarnings?) = copy(zones = if (warnings == null) zones - "30" else zones + ("30" to warnings))
        fun Bulletin.ended(known: Alert) = report(listOf("30", "83"), listOf(known), names).ended
        assertEquals(emptyMap<AlertKey, Instant>(), next.withGard(null).ended(flood))
        assertEquals(emptyMap<AlertKey, Instant>(), next.withGard(ZoneWarnings(flood.end.minusSeconds(1), emptyMap())).ended(flood))

        val green = next.withGard(ZoneWarnings(flood.end, emptyMap()))
        assertEquals(mapOf(flood.key to green.updatedAt), green.ended(flood))
        assertEquals(emptyMap<AlertKey, Instant>(), green.ended(flood.copy(key = flood.key.copy(issuer = "someone else"))))
        assertEquals(setOf("Over Gard Flood Orange"), phone.receives(green))
    }

    @Test
    fun `an alert goes on although nobody asks for its zone any more`() {
        val flood = bulletin("1401").report(listOf("30"), emptyList(), names).alerts.single()
        val next = bulletin("1708")
        assertEquals(emptyMap<AlertKey, Instant>(), next.report(listOf("75"), listOf(flood), names).ended)
        val green = next.copy(zones = next.zones + ("30" to ZoneWarnings(flood.end, emptyMap())))
        assertEquals(mapOf(flood.key to next.updatedAt), green.report(listOf("75"), listOf(flood), names).ended)
    }

    @Test
    fun `an unknown phenomenon is an alert too, and the app gives it a general name`() {
        val warning = Warning(listOf(AlertPeriod(Instant.EPOCH, Instant.EPOCH.plusSeconds(60), AlertLevel.Red)))
        val bulletin = Bulletin(Instant.EPOCH, Instant.EPOCH, mapOf("29" to ZoneWarnings(Instant.EPOCH, mapOf("12" to warning))))
        val alert = bulletin.report(listOf("29", "99"), emptyList(), names).alerts.single()
        assertEquals("meteofrance|29|Other|12", alert.id)
        assertEquals(Phenomenon.Other to emptyList<OfficialText>(), alert.key.phenomenon to alert.texts)
    }

    @Test
    fun `the pages of the departments`() {
        fun page(zone: String) = pageOf(zone, names.nameOf(zone)).substringAfterLast('/')
        assertEquals(listOf("haute-corse", "cote-d-or", "val-d-oise", "finistere"), listOf("2B", "21", "95", "2910").map(::page))
        assertEquals(listOf("terr-de-belfort", "seine-st-denis", "cotes-d-armor"), listOf("90", "93", "2210").map(::page))
    }
}
