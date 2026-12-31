package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.alert
import io.github.handsomevictor.weather.data.local.AlertDetectionRow
import io.github.handsomevictor.weather.data.local.AlertLogRow
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.paris
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class AlertLogTest {
    private val now = Instant.parse("2026-12-23T12:00:00Z")

    private fun check(minutesAgo: Long, reason: CheckReason = CheckReason.Periodic, result: String = "Unchanged", failures: String = "") =
        AlertLogRow(
            checkedAt = (now - Duration.ofMinutes(minutesAgo)).epochSecond,
            sourceUpdatedAt = null,
            detectedAt = null,
            notifiedAt = null,
            result = result,
            reason = reason.name,
            providerInFrance = "VigilanceArchive".takeIf { failures.isEmpty() },
            providerElsewhere = null,
            failures = failures,
        )

    private fun diagnosticsOf(vararg checks: AlertLogRow, isNeeded: Boolean = true) =
        diagnosticsOf(checks.toList(), emptyList(), lastSuccess = null, isNeeded, now)

    private fun minutes(count: Long) = Duration.ofMinutes(count)

    @Test
    fun `the intervals are the times before the checks in the background`() {
        val checks = arrayOf(check(10), check(25), check(35, CheckReason.WidgetRefresh), check(100))
        assertEquals(minutes(15), diagnosticsOf(*checks).medianInterval)
        assertEquals(minutes(65), diagnosticsOf(*checks).longestInterval)
        assertEquals(minutes(25), diagnosticsOf(check(10), check(20), check(60)).medianInterval)
    }

    @Test
    fun `a check of the user does not hide that the phone has stopped the others`() {
        // Whoever looks at this page has opened the app, and that was a check.
        val stopped = arrayOf(check(0, CheckReason.AppOpened), check(27), check(42), check(57))
        assertEquals(minutes(27), diagnosticsOf(*stopped).longestInterval)
        assertEquals(minutes(15), diagnosticsOf(*stopped).medianInterval)
        val asleep = arrayOf(check(0, CheckReason.Manual), check(1, CheckReason.AppOpened), check(251), check(266))
        assertEquals(minutes(250), diagnosticsOf(*asleep).longestInterval)
    }

    @Test
    fun `a check of the user cuts an interval short, and the median does not count that`() {
        // Every check moves the next one by a whole interval.
        val opened = diagnosticsOf(check(5), check(20, CheckReason.AppOpened), check(22), check(37))
        assertEquals(minutes(15), opened.medianInterval)
        assertEquals(minutes(15), opened.longestInterval)
        val onlyTheUser = diagnosticsOf(check(0, CheckReason.AppOpened), check(300, CheckReason.AppOpened))
        assertNull(onlyTheUser.medianInterval)
        assertEquals(minutes(300), onlyTheUser.longestInterval)
    }

    @Test
    fun `opening the app often does not hide what happens in the background`() {
        val opened = Array(30) { check(it.toLong(), CheckReason.AppOpened) }
        val shown = diagnosticsOf(*opened, check(40), check(55, CheckReason.WidgetRefresh)).checks
        assertEquals(listOf(CheckReason.Periodic, CheckReason.WidgetRefresh), shown.map { it.reason })
    }

    @Test
    fun `a phone that has stopped the checks shows it`() {
        val checks = arrayOf(check(300), check(315), check(330))
        assertEquals(minutes(300), diagnosticsOf(*checks).longestInterval)
        // Nobody expects a check when alerts are switched off.
        assertEquals(minutes(15), diagnosticsOf(*checks, isNeeded = false).longestInterval)
        assertEquals(minutes(300), diagnosticsOf(check(300)).longestInterval)
        assertNull(diagnosticsOf(check(300)).medianInterval)
        assertNull(diagnosticsOf().longestInterval)
    }

    @Test
    fun `two checks in the same moment are no short interval`() {
        fun second(before: Long, reason: CheckReason) = check(0, reason).let { it.copy(checkedAt = it.checkedAt - before) }
        val checks = arrayOf(
            second(0, CheckReason.Periodic), second(3, CheckReason.AppOpened),
            second(900, CheckReason.FixedTime), second(900, CheckReason.Periodic), second(1859, CheckReason.Periodic),
        )
        assertEquals(Duration.ofSeconds(959), diagnosticsOf(*checks).medianInterval)
        assertEquals(Duration.ofSeconds(959), diagnosticsOf(*checks).longestInterval)
        assertNull(diagnosticsOf(second(0, CheckReason.Periodic), second(59, CheckReason.Periodic)).medianInterval)
        assertEquals(minutes(1), diagnosticsOf(second(0, CheckReason.Periodic), second(60, CheckReason.Periodic)).medianInterval)
    }

    @Test
    fun `a clock that was set back is no interval`() {
        val checks = arrayOf(check(10), check(25), check(-240, CheckReason.AppOpened), check(40))
        assertEquals(minutes(15), diagnosticsOf(*checks).medianInterval)
        assertEquals(minutes(280), diagnosticsOf(*checks).longestInterval)
        assertNull(diagnosticsOf(check(-240)).longestInterval)
    }

    @Test
    fun `only the last day counts`() {
        val before = arrayOf(check(60 * 25), check(60 * 40))
        assertNull(diagnosticsOf(*before, isNeeded = false).longestInterval)
        assertEquals(minutes(30), diagnosticsOf(check(10), check(40), check(70, CheckReason.AppOpened), *before).medianInterval)
    }

    private fun detection(time: Long, level: AlertLevel, notifiedAt: Long? = null) = AlertDetectionRow(
        id = time, checkId = time, alertId = alert().id, action = "Raised", level = level.name, phenomenon = "Wind", areaName = "Paris",
        sourceUpdatedAt = time, detectedAt = time, notifiedAt = notifiedAt, isOwed = false, delay = null,
    )

    @Test
    fun `a notification does not tell what was found while it was on its way`() {
        val found = listOf(detection(300, AlertLevel.Red), detection(200, AlertLevel.Orange), detection(100, AlertLevel.Orange, 101))
        fun told(revision: Long) = found.toldBy(PendingNotification(alert(), AlertAction.Raised, listOf(paris), revision), AlertLevel.Orange)
        assertEquals(listOf(200L), told(revision = 200).map { it.id })
        assertEquals(listOf(300L, 200L), told(revision = 300).map { it.id })
    }

    private fun line(time: Long, action: AlertAction, id: String = alert().id, level: AlertLevel = AlertLevel.Orange, notifiedAt: Long? = null) =
        detection(time, level, notifiedAt).copy(alertId = id, action = action.name, delay = time)

    @Test
    fun `each alert is there once, with what it was at last and when the user had to hear of it`() {
        val lines = listOf(
            line(900, AlertAction.Over), line(800, AlertAction.New, id = "rain", notifiedAt = 801), line(700, AlertAction.Changed),
            line(600, AlertAction.Raised, level = AlertLevel.Red, notifiedAt = 601), line(500, AlertAction.New, notifiedAt = 501),
        )
        val (wind, rain) = detectionsOf(lines.byAlert(), listOf(alert()), emptyList(), emptyMap()).also { assertEquals(2, it.size) }
        assertEquals(listOf(alert().id, "rain"), listOf(wind.alertId, rain.alertId))
        assertEquals(listOf(true, false), listOf(wind.isOver, rain.isOver))
        assertEquals(AlertAction.Changed to AlertLevel.Orange, wind.action to wind.level, "not that it is over, and not the level of before")
        assertEquals(Instant.ofEpochSecond(600) to Instant.ofEpochSecond(601), wind.detectedAt to wind.notifiedAt, "the last time that it was news")
        assertEquals(Duration.ofSeconds(600), wind.delay)
        assertEquals(listOf(alert(), null), listOf(wind.alert, rain.alert))
    }

    /** The page of an alert belongs to its kind and its area. So the page of the first one now shows the second one. */
    @Test
    fun `when the same comes again, these are two alerts, and only the second one has a page`() {
        // Nobody says that the first one is over: its time has just passed.
        val lines = listOf(line(900, AlertAction.New, level = AlertLevel.Yellow), line(500, AlertAction.Changed), line(400, AlertAction.New))
        val (second, first) = detectionsOf(lines.byAlert(), listOf(alert()), emptyList(), emptyMap()).also { assertEquals(2, it.size) }
        assertEquals(listOf(alert(), null), listOf(second.alert, first.alert))
        assertEquals(listOf(AlertLevel.Yellow, AlertLevel.Orange), listOf(second.level, first.level))
        assertEquals(Instant.ofEpochSecond(400), first.detectedAt)
    }

    @Test
    fun `an end without anything before it is still a line`() {
        val alone = detectionsOf(listOf(line(900, AlertAction.Over)).byAlert(), emptyList(), emptyList(), emptyMap()).single()
        assertEquals(AlertAction.Over to true, alone.action to alone.isOver)
    }

    @Test
    fun `the lines say who has answered and who has not`() {
        val failures = mapOf(
            AlertProvider.VigilanceArchive to AlertFailure.TooOld,
            AlertProvider.VigilanceApi to AlertFailure.KeyRefused,
            AlertProvider.PublicAlertServer to AlertFailure.NoConnection,
        )
        val diagnostics = diagnosticsOf(check(1, result = "TooOld", failures = failuresText(failures)), check(20, result = "Updated"))
        val (failed, worked) = diagnostics.checks
        assertEquals(CheckOutcome.Failed(AlertFailure.TooOld), failed.outcome)
        assertEquals(failures, failed.failures)
        assertEquals(emptyList<AlertProvider>(), failed.providers)
        assertEquals(CheckOutcome.Updated, worked.outcome)
        assertEquals(listOf(AlertProvider.VigilanceArchive), worked.providers)
        assertEquals(AlertProvider.VigilanceArchive, diagnostics.providerInFrance)
    }

    @Test
    fun `a line of another version of the app is left out`() {
        assertEquals(1, diagnosticsOf(check(1), check(20, result = "Something new")).checks.size)
        assertEquals(AlertDiagnostics.CHECKS, diagnosticsOf(*Array(50) { check(it * 15L) }).checks.size)
    }
}
