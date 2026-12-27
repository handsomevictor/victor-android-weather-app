package io.github.handsomevictor.weather.domain.alerts

import io.github.handsomevictor.weather.domain.alerts.AlertAction.Back
import io.github.handsomevictor.weather.domain.alerts.AlertAction.Changed
import io.github.handsomevictor.weather.domain.alerts.AlertAction.New
import io.github.handsomevictor.weather.domain.alerts.AlertAction.Over
import io.github.handsomevictor.weather.domain.alerts.AlertAction.Raised
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Orange
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Red
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Yellow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/** Every row of the table in docs/06-notifications.md, and the ways in which data can mislead. */
class AlertRulesTest {
    private val phone = AlertPhone()

    // The rows of the table.

    @Tag("core")
    @Test
    fun `a new alert makes one notification`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        assertEquals(listOf(New), phone.takeActions())
        assertEquals(Orange, phone.state().shownLevel)
    }

    @Test
    fun `an alert below the level of the user is known but not notified`() {
        phone.receives(wind(Yellow, from = 14, to = 18))
        assertEquals(emptyList<AlertAction>(), phone.takeActions())
        assertEquals(Yellow, phone.state().alert.level)
    }

    @Test
    fun `an alert that rises to the level of the user counts as new`() {
        phone.receives(wind(Yellow, from = 14, to = 18))
        phone.receives(wind(Orange, from = 14, to = 18))
        assertEquals(listOf(New), phone.takeActions())
    }

    @Tag("core")
    @Test
    fun `every rise reminds again`() {
        phone.minimum = Yellow
        phone.receives(wind(Yellow, from = 14, to = 18))
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.receives(wind(Red, from = 14, to = 18))
        assertEquals(listOf(New, Raised, Raised), phone.takeActions())
    }

    @Test
    fun `a lower level and other times change the notification silently`() {
        phone.receives(wind(Red, from = 14, to = 18))
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.receives(wind(Orange, from = 14, to = 20))
        assertEquals(listOf(New, Changed, Changed), phone.takeActions())
        assertFalse(Changed.sounds)
    }

    @Test
    fun `a notification stays when the alert is lowered below the level of the user`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.receives(wind(Yellow, from = 14, to = 18))
        phone.receives(nothing())
        assertEquals(listOf(New, Changed), phone.takeActions())
        assertEquals(Yellow, phone.state().told?.level)
    }

    @Tag("core")
    @Test
    fun `the notification goes away when the source ends the alert, and when its own end has passed`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.hour = 15
        phone.receives(cleared(WIND, hour = 15))
        assertEquals(listOf(New, Over), phone.takeActions())
        assertEquals(at(15), phone.state().endedAt)

        phone.receives(rain(Orange, from = 16, to = 18))
        phone.hour = 18
        phone.receives(nothing())
        assertEquals(listOf(New, Over), phone.takeActions())
        assertEquals(at(18), phone.state(RAIN).endedAt)
    }

    @Tag("core")
    @Test
    fun `the same data twice changes nothing`() {
        phone.receives(wind(Orange, from = 14, to = 18), rain(Red, from = 13, to = 20))
        phone.takeActions()
        val before = phone.states
        assertEquals(emptyList<AlertChange>(), phone.receives(wind(Orange, from = 14, to = 18), rain(Red, from = 13, to = 20)))
        assertEquals(emptyList<AlertAction>(), phone.takeActions())
        assertEquals(before, phone.states)
    }

    @Test
    fun `an empty answer and a failed request end nothing`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.hour = 17
        repeat(3) { assertEquals(emptyList<AlertChange>(), phone.receives(nothing())) }
        assertEquals(listOf(New), phone.takeActions())
        assertNull(phone.state().endedAt)
    }

    // The level that the user was told last.

    @Test
    fun `orange, yellow and orange again sounds twice`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.receives(wind(Yellow, from = 14, to = 18))
        phone.receives(wind(Orange, from = 14, to = 18))
        assertEquals(listOf(New, Changed, Raised), phone.takeActions())
        assertTrue(Raised.sounds)
    }

    /** The bulletins of Météo-France begin and end on the hour, so this really happens. */
    @Test
    fun `it also sounds twice when the yellow part begins at the end of the orange one`() {
        // Yellow is known before the end, at the end, or only after the notification has gone away.
        for (sources in listOf(listOf(17), listOf(18), listOf(null, 18))) {
            val phone = AlertPhone()
            phone.receives(wind(Orange, from = 14, to = 18))
            for (published in sources) {
                phone.hour = published ?: 18
                phone.receives(if (published == null) nothing() else AlertReport(listOf(wind(Yellow, from = 18, to = 24, published))))
            }
            phone.hour = 19
            phone.receives(wind(Orange, from = 19, to = 24, published = 19))
            assertEquals(listOf(New, Raised), phone.takeActions().filter { it.sounds }) { "$sources" }
        }
    }

    /**
     * A random test has found this one: seed 2884189571587621880, after 1285 attempts. The phone that was
     * killed at 14:00 has never removed its notification of the rain. It was right, and the other one was silent at 16:00.
     */
    @Test
    fun `a phone that was killed at the end of the orange part hears the same as one that was not`() {
        val sounds = listOf(false, true).map { isKilled ->
            val phone = AlertPhone()
            phone.hour = 5
            phone.receives(wind(Orange, from = 5, to = 14, published = 5), rain(Orange, from = 5, to = 14, published = 5))
            phone.hour = 14
            phone.isDead = isKilled
            phone.receives(AlertReport(listOf(wind(Red, from = 18, to = 21, published = 14)), cleared(RAIN, hour = 14).ended))
            phone.isDead = false
            phone.receives(
                wind(Yellow, from = 14, to = 19, published = 14),
                wind(Red, from = 14, to = 17, published = 14),
                rain(Yellow, from = 14, to = 25, published = 14),
            )
            phone.hour = 16
            phone.receives(wind(Red, from = 16, to = 27, published = 16), rain(Orange, from = 18, to = 31, published = 16))
            phone.takeDone().filter { it.action.sounds }.map { it.alert.key to it.alert.level }
        }
        assertEquals(listOf(WIND to Orange, RAIN to Orange, WIND to Red, RAIN to Orange), sounds[0])
        assertEquals(sounds[0], sounds[1])
    }

    @Test
    fun `it also sounds twice when the phone hears of the yellow part and of the next orange one together`() {
        val parts = listOf(AlertPeriod(at(14), at(18), Orange), AlertPeriod(at(18), at(24), Yellow))
        phone.receives(wind(Orange, from = 14, to = 24).copy(periods = parts))
        phone.hour = 20
        // Nobody has looked since the fall at 18:00.
        assertEquals(listOf(Raised), phone.receives(wind(Orange, from = 19, to = 24, published = 19)).map { it.action })
        assertEquals(listOf(New, Raised), phone.takeActions())
    }

    @Test
    fun `an alert that was made longer before it fell does not sound again`() {
        val parts = listOf(AlertPeriod(at(14), at(18), Orange), AlertPeriod(at(18), at(24), Yellow))
        phone.receives(wind(Orange, from = 14, to = 24).copy(periods = parts))
        phone.hour = 20
        phone.receives(wind(Orange, from = 17, to = 24, published = 17))
        assertEquals(listOf(New, Changed), phone.takeActions())
    }

    /** The only case in which the moment of a check counts: the user can have read "yellow" before the newer bulletin has arrived. */
    @Test
    fun `an alert that was made longer sounds when the phone has already told its fall`() {
        val parts = listOf(AlertPeriod(at(14), at(18), Orange), AlertPeriod(at(18), at(20), Yellow))
        // It is yellow, or all of it is over.
        for ((hour, action) in listOf(18 to Changed, 20 to Over)) {
            val phone = AlertPhone()
            phone.receives(wind(Orange, from = 14, to = 20).copy(periods = parts))
            phone.hour = hour
            phone.receives(nothing())
            assertEquals(listOf(Raised), phone.receives(wind(Orange, from = 17, to = 24, published = 17)).map { it.action })
            assertEquals(listOf(New, action, Raised), phone.takeActions())
        }
    }

    @Test
    fun `what happens while the places are switched off is not heard later`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.minimum = null
        phone.receives(wind(Yellow, from = 14, to = 18))
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.minimum = Orange
        phone.receives(nothing())
        assertEquals(listOf(New, Over, Back), phone.takeActions())
    }

    /** Android has removed its notification at 18:00. A silent change of a missing one would not be shown at all. */
    @Test
    fun `the notification comes back when the phone was off at the end and the alert goes on`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.hour = 20
        phone.receives(wind(Orange, from = 17, to = 23, published = 17))
        assertEquals(listOf(New, Back), phone.takeActions())
    }

    @Test
    fun `below the level of the user nothing sounds, also when a notification is still there`() {
        phone.minimum = Red
        phone.receives(wind(Red, from = 14, to = 18))
        phone.receives(wind(Yellow, from = 14, to = 18))
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.receives(wind(Red, from = 14, to = 18))
        assertEquals(listOf(New, Changed, Changed, Raised), phone.takeActions())
    }

    /** Without a notification, and with one that was only changed silently. */
    @Test
    fun `what has risen below the level of the user is heard when the user lowers that level`() {
        for (first in listOf(Orange, Red)) {
            val phone = AlertPhone()
            phone.receives(wind(first, from = 14, to = 18))
            phone.minimum = Red
            phone.receives(wind(Yellow, from = 14, to = 18))
            phone.receives(wind(Orange, from = 14, to = 18))
            phone.takeActions()
            phone.minimum = Orange
            phone.receives(nothing())
            assertEquals(listOf(Raised), phone.takeActions()) { "$first" }
        }
    }

    @Test
    fun `an alert is over from the time when the source has said so`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.hour = 18
        phone.receives(nothing())
        phone.receives(cleared(WIND, hour = 17))
        assertEquals(at(17), phone.state().endedAt)
        phone.receives(wind(Orange, from = 18, to = 20, published = 18))
        assertEquals(listOf(New, Over, New), phone.takeActions())
    }

    @Test
    fun `the same bulletin by another way never sounds again`() {
        phone.receives(wind(Orange, from = 14, to = 18, published = 13))
        phone.takeActions()
        // The other server has it some seconds later, with other texts, and only knows the highest level of the day.
        val other = wind(Orange, from = 13, to = 24, published = 13).copy(
            sourceTime = at(13).plusSeconds(19),
            texts = listOf(OfficialText("en-GB", event = "Orange wind warning")),
            isBestEffort = true,
        )
        phone.hour = 19 // The orange part is over by now, and the other way says something else.
        phone.receives(nothing())
        phone.receives(other)
        phone.receives(wind(Orange, from = 14, to = 18, published = 13))
        assertEquals(listOf(Over), phone.takeActions())
    }

    @Test
    fun `the direct way corrects the other one silently`() {
        val other = wind(Orange, from = 13, to = 24, published = 13).copy(sourceTime = at(13).plusSeconds(19), isBestEffort = true)
        phone.receives(other)
        phone.receives(wind(Orange, from = 14, to = 18, published = 13))
        assertEquals(listOf(New, Changed), phone.takeActions())
        assertEquals(at(18), phone.state().alert.end)
        assertFalse(phone.state().alert.isBestEffort)
    }

    @Test
    fun `an older bulletin changes nothing`() {
        phone.receives(wind(Orange, from = 14, to = 18, published = 13))
        phone.receives(wind(Red, from = 14, to = 23, published = 6))
        phone.receives(cleared(WIND, hour = 12))
        assertEquals(listOf(New), phone.takeActions())
        assertEquals(Orange, phone.state().alert.level)
    }

    @Test
    fun `an older bulletin does not bring back an alert that is over`() {
        phone.hour = 8
        phone.receives(wind(Orange, from = 8, to = 23, published = 8))
        phone.hour = 12
        phone.receives(cleared(WIND, hour = 12))
        phone.hour = 13
        phone.receives(wind(Orange, from = 10, to = 23, published = 10))
        assertEquals(listOf(New, Over), phone.takeActions())
        assertEquals(at(12), phone.state().endedAt)
    }

    // One alert or another one.

    @Test
    fun `the next bulletin starts an alert anew, but it is the same one`() {
        phone.receives(wind(Orange, from = 14, to = 23, published = 13))
        phone.hour = 16
        assertEquals(emptyList<AlertChange>(), phone.receives(wind(Orange, from = 16, to = 23, published = 16)))
        assertEquals(listOf(New), phone.takeActions())
        assertEquals(at(14), phone.state().alert.start)
        assertEquals(at(16), phone.state().alert.sourceTime)
    }

    @Test
    fun `an alert that is postponed has the new start`() {
        phone.hour = 6
        phone.receives(wind(Orange, from = 14, to = 18, published = 6))
        phone.hour = 10
        phone.receives(wind(Orange, from = 16, to = 20, published = 10))
        assertEquals(listOf(New, Changed), phone.takeActions())
        assertEquals(at(16), phone.state().alert.start)
    }

    @Test
    fun `an alert that comes back after a gap is new`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.hour = 18
        phone.receives(nothing())
        phone.hour = 22
        phone.receives(wind(Orange, from = 30, to = 34, published = 22))
        assertEquals(listOf(New, Over, New), phone.takeActions())
    }

    /** The random tests have found this one. What the user has heard was another alert. */
    @Test
    fun `an alert that comes back below the level of the user is heard when it rises`() {
        phone.receives(wind(Red, from = 16, to = 20))
        phone.receives(cleared(WIND, 13))
        phone.receives(wind(Yellow, from = 14, to = 22))
        assertEquals(listOf(New, Over), phone.takeActions())
        phone.receives(wind(Red, from = 13, to = 19))
        assertEquals(listOf(New), phone.takeActions())
    }

    @Test
    fun `it is also new when the phone was off in between`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.hour = 48
        phone.receives(wind(Orange, from = 48, to = 60, published = 48))
        assertEquals(listOf(New, New), phone.takeActions())
        assertEquals(at(48), phone.state().alert.start)
    }

    @Test
    fun `an alert that goes on without a gap is the same, even when the phone hears of it after the first end`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.hour = 18
        phone.receives(nothing())
        phone.receives(wind(Orange, from = 17, to = 23, published = 17))
        assertEquals(listOf(New, Over, Back), phone.takeActions())
        assertEquals(at(14) to at(23), phone.state().alert.start to phone.state().alert.end)
    }

    @Test
    fun `today and tomorrow are one alert, in any order`() {
        val today = wind(Yellow, from = 14, to = 24)
        val tomorrow = wind(Orange, from = 24, to = 40)
        for (parts in listOf(listOf(today, tomorrow), listOf(tomorrow, today))) {
            val phone = AlertPhone()
            phone.receives(AlertReport(parts))
            assertEquals(listOf(New), phone.takeActions())
            val alert = phone.state().alert
            assertEquals(listOf(AlertPeriod(at(14), at(24), Yellow), AlertPeriod(at(24), at(40), Orange)), alert.periods)
            assertEquals(Orange, alert.level)
        }
    }

    // What time does.

    @Test
    fun `an end that becomes known changes the notification silently`() {
        val open = wind(Orange, from = 14, to = 24).copy(isEndKnown = false)
        phone.receives(open)
        phone.receives(open.copy(isEndKnown = true))
        assertEquals(listOf(New, Changed), phone.takeActions())
        // One of two messages about the same has no end: then there is none for both of them.
        phone.receives(AlertReport(listOf(open, wind(Orange, from = 24, to = 30))))
        assertEquals(false, phone.state().alert.isEndKnown)
    }

    @Test
    fun `the level falls silently when the worst part is over`() {
        val parts = listOf(AlertPeriod(at(14), at(18), Orange), AlertPeriod(at(18), at(24), Yellow))
        phone.receives(wind(Orange, from = 14, to = 24).copy(periods = parts))
        phone.hour = 18
        phone.receives(nothing())
        assertEquals(listOf(New, Changed), phone.takeActions())
        assertEquals(Yellow, phone.state().alert.level)
        assertEquals(parts, phone.state().alert.periods)
    }

    @Test
    fun `a part before a gap is forgotten when it is over`() {
        val parts = listOf(AlertPeriod(at(14), at(16), Orange), AlertPeriod(at(30), at(34), Orange))
        phone.receives(wind(Orange, from = 14, to = 34).copy(periods = parts))
        phone.hour = 16
        phone.receives(nothing())
        assertEquals(listOf(New, Changed), phone.takeActions())
        assertEquals(at(30), phone.state().alert.start)
    }

    @Test
    fun `an alert that is over before the phone hears of it is ignored`() {
        phone.hour = 20
        assertEquals(emptyList<AlertChange>(), phone.receives(wind(Red, from = 14, to = 18)))
        assertEquals(emptyList<AlertState>(), phone.states)
    }

    // What the user does.

    @Test
    fun `without notifications an alert is only known, and switching them on tells it`() {
        phone.minimum = null
        phone.receives(wind(Red, from = 14, to = 18))
        assertEquals(emptyList<AlertAction>(), phone.takeActions())
        phone.minimum = Orange
        phone.receives(nothing())
        assertEquals(listOf(New), phone.takeActions())
    }

    @Test
    fun `switching off removes the notification, and switching on brings it back silently`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.minimum = null
        phone.receives(nothing())
        phone.minimum = Orange
        phone.receives(nothing())
        assertEquals(listOf(New, Over, Back), phone.takeActions())
        assertFalse(Back.sounds)
        phone.receives(wind(Red, from = 14, to = 18))
        assertEquals(listOf(Raised), phone.takeActions())
    }

    @Test
    fun `what has risen while notifications were off is told with a sound`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.minimum = null
        phone.receives(wind(Red, from = 14, to = 18))
        phone.minimum = Orange
        phone.receives(nothing())
        assertEquals(listOf(New, Over, Raised), phone.takeActions())
        assertEquals(Red, phone.state().shownLevel)
    }

    @Test
    fun `a higher minimum removes the notifications below it`() {
        phone.minimum = Yellow
        phone.receives(wind(Yellow, from = 14, to = 18), rain(Red, from = 14, to = 18))
        phone.takeActions()
        phone.minimum = Orange
        phone.receives(nothing())
        assertEquals(listOf(Over), phone.takeActions())
        assertNull(phone.state(WIND).shownLevel)
        assertEquals(Red, phone.state(RAIN).shownLevel)
    }

    // The app is killed before it could show or confirm something.

    @Test
    fun `what was not shown is still to be done`() {
        phone.isDead = true
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.receives(nothing())
        assertEquals(New, phone.state().action)
        phone.receives(wind(Red, from = 14, to = 18))
        assertEquals(New, phone.state().action)
        phone.isDead = false
        phone.receives(nothing())
        assertEquals(listOf(New), phone.takeActions())
        assertEquals(Red, phone.state().told?.level)
    }

    @Test
    fun `what was not shown in time is not shown at all`() {
        phone.isDead = true
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.receives(wind(Yellow, from = 14, to = 18))
        assertNull(phone.state().action)
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.hour = 18
        phone.receives(nothing())
        assertNull(phone.state().action)
    }

    @Test
    fun `an old notification makes way for a new alert that nobody wants`() {
        phone.receives(wind(Orange, from = 14, to = 18))
        phone.isDead = true
        phone.hour = 18
        phone.receives(nothing())
        phone.hour = 22
        repeat(2) { phone.receives(wind(Yellow, from = 30, to = 34, published = 22)) }
        assertEquals(Over, phone.state().action)
    }

    @Test
    fun `a confirmation that comes late does not hide what has changed since`() {
        val first = wind(Orange, from = 14, to = 18)
        phone.isDead = true
        phone.receives(first)
        phone.receives(wind(Orange, from = 14, to = 20))
        assertEquals(Changed, phone.state().done(New, first).action)
        phone.receives(wind(Red, from = 14, to = 20))
        assertEquals(Raised, phone.state().done(New, first).action)
    }

    @Test
    fun `only another headline by the same way changes the notification`() {
        val french = listOf(OfficialText("fr-FR", headline = "Vent fort"))
        val english = listOf(OfficialText("en-GB", headline = "Strong wind"))
        phone.receives(wind(Orange, from = 14, to = 18, published = 13).copy(texts = french))
        phone.receives(wind(Orange, from = 14, to = 18, published = 13)) // The same bulletin, but its texts could not be loaded.
        assertEquals(listOf(New), phone.takeActions())
        assertEquals(french, phone.state().alert.texts)
        phone.receives(wind(Orange, from = 14, to = 18, published = 14).copy(texts = english, isBestEffort = true))
        assertEquals(emptyList<AlertAction>(), phone.takeActions())
        phone.receives(wind(Orange, from = 14, to = 18, published = 15).copy(texts = french))
        phone.receives(wind(Orange, from = 14, to = 18, published = 16).copy(texts = english))
        assertEquals(listOf(Changed), phone.takeActions())
        val longer = english.map { it.copy(description = "Stay at home.") }
        phone.receives(wind(Orange, from = 14, to = 18, published = 17).copy(texts = longer))
        assertEquals(emptyList<AlertAction>(), phone.takeActions())
        assertEquals(longer, phone.state().alert.texts)
    }

    @Test
    fun `the id of an alert`() {
        assertEquals("someone|29|Wind", WIND.id)
        assertEquals("a b|29|Other|Volcano", AlertKey("a|b", "29", Phenomenon.Other, "Volcano").id)
    }
}
