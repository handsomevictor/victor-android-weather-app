package io.github.handsomevictor.weather.domain.alerts

import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.random.Random

/**
 * What the user hears follows from the bulletins, and not from the moments when the phone looks. What has to be heard is written here a
 * second time, from the bulletins alone.
 */
class CheckTimesPropertyTest {
    /**
     * As Météo-France does it: published on the hour or some minutes before, for the time after that hour, and the phone can get it some
     * minutes later. All parts begin and end on the hour. Without parts the alert is not in force.
     */
    private class Bulletin(val published: Instant, val arrives: Instant, val parts: List<AlertPeriod>) {
        fun report(isBestEffort: Boolean): AlertReport {
            if (parts.isEmpty()) return AlertReport(ended = mapOf(WIND to published))
            val whole = Alert(WIND, parts.maxOf { it.level }, "Finistère", parts.first().start, parts.last().end, published, "Someone")
            return AlertReport(listOfNotNull(whole.withPeriods(parts)?.copy(isBestEffort = isBestEffort)))
        }
    }

    private fun minutes(count: Int) = Duration.ofMinutes(count.toLong())

    /** One number for every hour. */
    private fun bulletinsOf(numbers: List<Int>): List<Bulletin?> = numbers.mapIndexed { index, number ->
        val random = Random(number)
        val hour = 13 + index
        val published = at(hour) - minutes(if (random.nextInt(3) == 0) 10 else 0)
        val parts = buildList {
            var from = hour + if (random.nextInt(4) == 0) random.nextInt(4) else 0
            repeat(random.nextInt(4)) {
                val to = from + random.nextInt(1, 4)
                add(AlertPeriod(at(from), at(to), AlertLevel.entries.random(random)))
                from = to + if (random.nextInt(4) == 0) random.nextInt(3) else 0
            }
        }
        Bulletin(published, maxOf(published, at(hour) - minutes(10)) + minutes(random.nextInt(6)), parts).takeIf { random.nextInt(3) > 0 }
    }

    /**
     * Every bulletin is seen in its hour. The phone can look at any other time too, and then gets the newest one again, or no answer.
     *
     * @return the levels that were heard.
     */
    private fun soundsOf(bulletins: List<Bulletin?>, minimum: AlertLevel, isBestEffort: Boolean, random: Random): List<AlertLevel> {
        val checks = bulletins.flatMapIndexed { index, bulletin ->
            val others = List(random.nextInt(3)) { random.nextInt(60) }
            (others + listOfNotNull(random.nextInt(5, 50).takeIf { bulletin != null })).map { at(13 + index) + minutes(it) }
        }
        val phone = AlertPhone().apply { this.minimum = minimum }
        var seen: Bulletin? = null
        for (time in checks.sorted()) {
            phone.now = time
            val newest = bulletins.filterNotNull().lastOrNull { it.arrives <= time }
            val isAnswered = newest !== seen || random.nextBoolean()
            phone.receives(newest?.takeIf { isAnswered }?.report(isBestEffort) ?: nothing())
            if (isAnswered) seen = newest
        }
        return phone.takeDone().filter { it.action.sounds }.map { it.alert.level }
    }

    /**
     * The table of docs/06-notifications.md for the whole time line: an alert that is new or that comes back after a gap is heard, and
     * so is every rise. Nothing below the minimum is.
     */
    private fun soundsThatAreRight(bulletins: List<Bulletin>, minimum: AlertLevel): List<AlertLevel> {
        val sounds = mutableListOf<AlertLevel>()
        // Of the last bulletin with an alert: its parts, when it was over, and the level that the user knows.
        var parts = emptyList<AlertPeriod>()
        var over: Instant? = null
        var known: AlertLevel? = null
        fun fallTo(level: AlertLevel) {
            known = known?.let { minOf(it, level) }
        }
        for (bulletin in bulletins) {
            if (parts.isNotEmpty() && over == null) {
                val ahead = parts.filter { it.end > bulletin.published }
                fallTo(ahead.maxOfOrNull { it.level } ?: parts.last().level)
                if (ahead.isEmpty()) over = parts.last().end
            }
            if (bulletin.parts.isEmpty()) {
                if (over == null) over = bulletin.published
                continue
            }
            if (parts.isEmpty() || over?.let { bulletin.parts.first().start > it } == true) known = null
            val level = bulletin.parts.maxOf { it.level }
            if (level >= minimum && known.let { it == null || level > it }) {
                sounds += level
                known = level
            }
            fallTo(level)
            parts = bulletin.parts
            over = null
        }
        return sounds
    }

    @Test
    fun `the moments of the checks do not change what is heard`() = runBlocking<Unit> {
        checkAll(Arb.list(Arb.int(), 1..15), Arb.int()) { numbers, seed ->
            val random = Random(seed)
            val bulletins = bulletinsOf(numbers)
            val minimum = AlertLevel.entries.random(random)
            val isBestEffort = random.nextInt(4) == 0
            val expected = soundsThatAreRight(bulletins.filterNotNull(), minimum)
            repeat(3) { assertEquals(expected, soundsOf(bulletins, minimum, isBestEffort, random)) }
        }
    }
}
