package io.github.handsomevictor.weather.data.local

import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.AlertPeriod
import io.github.handsomevictor.weather.domain.alerts.AlertState
import io.github.handsomevictor.weather.domain.alerts.OfficialText
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import io.github.handsomevictor.weather.testJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class AlertJsonTest {
    private val start = Instant.parse("2026-12-23T15:00:00Z")
    private val alert = Alert(
        key = AlertKey("someone", "29", Phenomenon.Other, "Power cut"),
        level = AlertLevel.Orange,
        areaName = "Finistère",
        start = start,
        end = start.plusSeconds(7_200),
        sourceTime = start.minusSeconds(60),
        issuerName = "Someone",
        periods = listOf(
            AlertPeriod(start, start.plusSeconds(3_600), AlertLevel.Orange),
            AlertPeriod(start.plusSeconds(3_600), start.plusSeconds(7_200), AlertLevel.Yellow),
        ),
        texts = listOf(OfficialText("fr-FR", "Coupure", "Une phrase.", "Description", "Conseils"), OfficialText("en-GB")),
        link = "https://vigilance.meteofrance.fr",
        isBestEffort = true,
        isEndKnown = false,
    )

    @Test
    fun `everything comes back`() {
        val states = listOf(
            AlertState(alert),
            AlertState(alert, told = alert, AlertLevel.Red, isWanted = true, endedAt = start, AlertLevel.Yellow, isQuiet = true),
        )
        for (state in states) {
            assertEquals(state, testJson.readOrNull(AlertStateJson, testJson.encodeToString(AlertStateJson, state)))
        }
    }

    /** What is on the phones of the users now. A new version of the app has to read it. */
    @Test
    fun `the form of the first version can be read`() {
        val period = """{"start":1798038000,"end":1798045200,"level":"Orange"}"""
        val saved = """{"issuer":"meteofrance","area":"29","phenomenon":"Wind","level":"Orange","areaName":"Finistère",""" +
            """"start":1798038000,"end":1798045200,"sourceTime":1798037940,"issuerName":"Météo-France","periods":[$period],"new":1}"""
        val state = checkNotNull(testJson.readOrNull(AlertStateJson, """{"alert":$saved,"shownLevel":"Orange","isWanted":true}"""))
        assertEquals("meteofrance|29|Wind", state.alert.id)
        assertEquals(start, state.alert.start)
        assertEquals(AlertLevel.Orange, state.shownLevel)
        assertNull(state.knownLevel)
        assertEquals(AlertLevel.Orange, testJson.readOrNull(AlertStateJson, """{"alert":$saved,"told":$saved}""")?.knownLevel)
        assertTrue(state.alert.isEndKnown)
    }

    @Test
    fun `something else is nothing`() {
        for (text in listOf("", "{}", """{"alert":{"phenomenon":"Meteor"}}""")) assertNull(testJson.readOrNull(AlertStateJson, text))
    }
}
