package io.github.handsomevictor.weather.domain.alerts

import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.random.Random

/** What has to be true whatever the sources, the user and the phone do. */
class AlertRulesPropertyTest {
    /** Each number stands for one [Step]. */
    private val anything = Arb.list(Arb.int(), 1..15)

    /** Some time passes, a source says something or nothing, and the user may have changed the minimum. */
    private data class Step(val hour: Int, val report: AlertReport, val minimum: AlertLevel?, val isDead: Boolean)

    private fun stepsOf(numbers: List<Int>): List<Step> {
        var hour = 0
        var minimum: AlertLevel? = AlertLevel.Orange
        val published = mutableListOf(AlertReport())
        return numbers.map { number ->
            val random = Random(number)
            hour += random.nextInt(10)
            if (random.nextInt(6) == 0) minimum = (AlertLevel.entries + null).random(random)
            val report = when (random.nextInt(10)) {
                0, 1 -> nothing()
                2 -> published.random(random) // An old answer once more.
                else -> bulletin(random, hour).also { published += it }
            }
            Step(hour, report, minimum, isDead = random.nextInt(4) == 0)
        }
    }

    /** Two phenomena, each with none, one or two messages. The direct way also says what is not in force. */
    private fun bulletin(random: Random, hour: Int): AlertReport {
        val isBestEffort = random.nextInt(4) == 0
        val alerts = listOf(WIND, RAIN).filter { random.nextInt(3) > 0 }.flatMap { key ->
            List(random.nextInt(1, 3)) {
                val from = hour + if (random.nextBoolean()) 0 else random.nextInt(12)
                alert(key, AlertLevel.entries.random(random), from, from + random.nextInt(1, 12), published = hour)
                    .copy(isBestEffort = isBestEffort)
            }
        }
        val missing = setOf(WIND, RAIN) - alerts.map { it.key }.toSet()
        return AlertReport(alerts, if (isBestEffort) emptyMap() else missing.associateWith { at(hour) })
    }

    private fun AlertPhone.live(step: Step, report: AlertReport = step.report): List<AlertChange> {
        hour = step.hour
        minimum = step.minimum
        isDead = step.isDead
        return receives(report)
    }

    /** The highest level that is in force or ahead, or the last one when all of it is over. Without the code that is tested. */
    private fun AlertState.levelAt(time: Instant): AlertLevel = when (endedAt) {
        null, alert.end -> alert.periods.filter { it.end > time }.maxOfOrNull { it.level } ?: alert.periods.last().level
        else -> alert.level
    }

    /** The messages that have led to [state]. None when the source has said nothing about it, or something older. */
    private fun AlertReport.newsIn(state: AlertState): List<Alert> {
        val parts = alerts.filter { it.key == state.alert.key }
        val isAccepted = parts.any { it.sourceTime == state.alert.sourceTime && it.isBestEffort == state.alert.isBestEffort }
        return if (isAccepted) parts else emptyList()
    }

    /**
     * The main rule: "the same alert never sounds twice, except when its level has risen", and it always sounds then. The user knows the
     * level that has sounded last. When the alert falls, its next rise is news again.
     */
    @Tag("core")
    @Test
    fun `an alert sounds exactly when its level is above the one that the user knows`() = runBlocking<Unit> {
        checkAll(anything) { numbers ->
            val phone = AlertPhone()
            val known = mutableMapOf<AlertKey, AlertLevel>()
            for (step in stepsOf(numbers).map { it.copy(isDead = false) }) {
                val now = at(step.hour)
                val minimum = step.minimum
                fun fall(key: AlertKey, level: AlertLevel) {
                    if (minimum != null) known.computeIfPresent(key) { _, last -> minOf(last, level) }
                }
                val before = phone.states.associateBy { it.alert.key }
                phone.live(step)
                val done = phone.takeDone().filter { it.action != AlertAction.Over }.associateBy { it.alert.key }
                for (state in phone.states) {
                    val key = state.alert.key
                    val old = before[key]
                    // What counts is what was known when the source has said something new, and not when the phone has heard of it.
                    val news = step.report.newsIn(state)
                    val clearedAt = step.report.ended[key]?.takeIf { it == state.alert.sourceTime }
                    val saidAt = minOf(now, news.maxOfOrNull { it.sourceTime } ?: clearedAt ?: now)
                    val over = old?.run { endedAt ?: alert.end.takeIf { it <= saidAt } }
                    if (old != null) fall(key, old.levelAt(saidAt))
                    val isAnother = over != null && state.endedAt == null && news.isNotEmpty() && news.minOf { it.start } > over
                    if (old == null || isAnother) known -= key

                    val level = state.levelAt(now)
                    val isWanted = state.endedAt == null && minimum != null && level >= minimum
                    val isNews = known[key].let { it == null || level > it }
                    assertEquals(isWanted && isNews, done[key]?.action?.sounds == true) { "$level after ${known[key]}: ${done[key]}" }
                    if (isWanted && isNews) known[key] = level
                    fall(key, level)
                }
            }
        }
    }

    @Test
    fun `the notifications always say what is known, and nothing is left to do`() = runBlocking<Unit> {
        checkAll(anything) { numbers ->
            val phone = AlertPhone()
            for (step in stepsOf(numbers).map { it.copy(isDead = false) }) {
                phone.live(step)
                for (state in phone.states) {
                    assertNull(state.action)
                    val minimum = step.minimum
                    if (state.endedAt != null || minimum == null) {
                        assertNull(state.shownLevel)
                    } else if (state.alert.level >= minimum) {
                        assertNotNull(state.shownLevel)
                        assertEquals(state.alert.level to state.alert.periods, state.told?.level to state.told?.periods)
                    }
                    assertTrue(state.endedAt != null || state.alert.end > at(step.hour))
                }
            }
        }
    }

    @Test
    fun `the same data twice changes nothing the second time`() = runBlocking<Unit> {
        checkAll(anything) { numbers ->
            val phone = AlertPhone()
            for (step in stepsOf(numbers).map { it.copy(isDead = false) }) {
                phone.live(step)
                phone.takeDone()
                val before = phone.states
                assertEquals(emptyList<AlertChange>(), phone.live(step))
                assertEquals(emptyList<AlertPhone.Done>(), phone.takeDone())
                assertEquals(before, phone.states)
            }
        }
    }

    @Test
    fun `the order of the alerts in an answer does not matter`() = runBlocking<Unit> {
        checkAll(anything) { numbers ->
            val phone = AlertPhone()
            val other = AlertPhone()
            for (step in stepsOf(numbers)) {
                phone.live(step)
                other.live(step, step.report.copy(alerts = step.report.alerts.reversed()))
                assertEquals(phone.takeDone().toSet(), other.takeDone().toSet())
                assertEquals(phone.states.toSet(), other.states.toSet())
            }
        }
    }

    @Test
    fun `checks without an answer in between change nothing`() = runBlocking<Unit> {
        checkAll(anything) { numbers ->
            val phone = AlertPhone()
            val other = AlertPhone()
            for (step in stepsOf(numbers).map { it.copy(isDead = false) }) {
                phone.live(step)
                other.live(step)
                other.live(step, nothing())
                assertEquals(phone.takeDone(), other.takeDone())
                assertEquals(phone.states, other.states)
            }
        }
    }

    @Test
    fun `an app that is killed again and again does not make more sounds`() = runBlocking<Unit> {
        checkAll(anything) { numbers ->
            val phone = AlertPhone()
            val killed = AlertPhone()
            for (step in stepsOf(numbers)) {
                phone.live(step.copy(isDead = false))
                killed.live(step)
            }
            assertTrue(killed.takeDone().count { it.action.sounds } <= phone.takeDone().count { it.action.sounds })
        }
    }

    @Test
    fun `merged parts have the highest level of every hour`() = runBlocking<Unit> {
        checkAll(anything) { numbers ->
            val parts = numbers.map { number ->
                val random = Random(number)
                val from = random.nextInt(24)
                AlertPeriod(at(from), at(from + random.nextInt(-2, 12)), AlertLevel.entries.random(random))
            }
            val merged = parts.merged()
            for (hour in 0..40) {
                fun List<AlertPeriod>.levels() = filter { it.start <= at(hour) && it.end >= at(hour + 1) }.map { it.level }
                assertEquals(listOfNotNull(parts.levels().maxOrNull()), merged.levels())
            }
            merged.zipWithNext { a, b -> assertTrue(a.end < b.start || a.end == b.start && a.level != b.level) }
        }
    }
}
