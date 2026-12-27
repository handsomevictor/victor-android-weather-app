package io.github.handsomevictor.weather.ui.alerts

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.alert
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Orange
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Yellow
import io.github.handsomevictor.weather.domain.alerts.AlertPeriod
import io.github.handsomevictor.weather.domain.alerts.leftAt
import io.github.handsomevictor.weather.domain.alerts.withPeriods
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** The time beside a level says how long that level lasts, and not the whole alert. Card, notification and page have the same text. */
@RunWith(RobolectricTestRunner::class)
class AlertTimeTest {
    private val zone = ZoneId.of("Europe/Athens")
    private fun at(time: String): Instant = Instant.parse("2026-12-${time}:00+02:00")
    private fun part(start: String, end: String, level: AlertLevel) = AlertPeriod(at(start), at(end), level)
    private fun alertOf(vararg parts: AlertPeriod): Alert = checkNotNull(alert().withPeriods(parts.toList()))

    /** What the user reads at [time]: the level and its time, in English and in Chinese. */
    private fun Alert.saysAt(time: String, english: String, chinese: String) {
        val now = at(time)
        val left = checkNotNull(leftAt(now))
        for ((language, expected) in listOf(Locale.ENGLISH to english, Locale.CHINA to chinese)) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val resources = context.createConfigurationContext(Configuration().apply { setLocale(language) }).resources
            assertEquals(time, expected, "${resources.getString(left.level.label)}: ${resources.alertTime(left, now, zone)}")
        }
    }

    /** As once in Athens. The card said "Orange alert … until Dec 26 00:00". */
    @Test
    fun `a lower level after a pause does not make the higher one longer`() {
        val alert = alertOf(part("24T12:00", "25T00:00", Orange), part("25T18:00", "26T00:00", Yellow))
        alert.saysAt("24T10:00", "Orange alert: 12:00 – Dec 25 00:00", "橙色预警: 12:00 – 12月25日 00:00")
        alert.saysAt("24T21:00", "Orange alert: until Dec 25 00:00", "橙色预警: 至 12月25日 00:00")
        alert.saysAt("25T00:00", "Yellow alert: 18:00 – Dec 26 00:00", "黄色预警: 18:00 – 12月26日 00:00")
        alert.saysAt("25T18:00", "Yellow alert: until Dec 26 00:00", "黄色预警: 至 12月26日 00:00")
    }

    @Test
    fun `a lower level that follows directly has its own time`() {
        val alert = alertOf(part("24T12:00", "24T18:00", Orange), part("24T18:00", "25T06:00", Yellow))
        alert.saysAt("24T13:00", "Orange alert: until 18:00", "橙色预警: 至 18:00")
        alert.saysAt("24T18:00", "Yellow alert: until Dec 25 06:00", "黄色预警: 至 12月25日 06:00")
    }

    @Test
    fun `before a higher level begins the text says when that will be`() {
        val alert = alertOf(part("24T12:00", "26T00:00", Yellow), part("25T06:00", "25T18:00", Orange))
        alert.saysAt("24T13:00", "Orange alert: Dec 25 06:00 – 18:00", "橙色预警: 12月25日 06:00 – 18:00")
        alert.saysAt("25T07:00", "Orange alert: until 18:00", "橙色预警: 至 18:00")
        alert.saysAt("25T19:00", "Yellow alert: until Dec 26 00:00", "黄色预警: 至 12月26日 00:00")
    }

    @Test
    fun `a level that comes back is not taken for over`() {
        val parts = Array(3) { part("${24 + it}T12:00", "${24 + it}T18:00", Orange) }
        for (alert in listOf(alertOf(*parts), alertOf(*parts, part("24T10:00", "26T20:00", Yellow)))) {
            alert.saysAt("24T11:00", "Orange alert: 12:00 – 18:00, again from Dec 25 12:00", "橙色预警: 12:00 – 18:00，12月25日 12:00 起再次生效")
            alert.saysAt("24T13:00", "Orange alert: until 18:00, again from Dec 25 12:00", "橙色预警: 至 18:00，12月25日 12:00 起再次生效")
            alert.saysAt("24T18:00", "Orange alert: Dec 25 12:00 – 18:00, again from Dec 26 12:00", "橙色预警: 12月25日 12:00 – 18:00，12月26日 12:00 起再次生效")
            alert.saysAt("25T12:00", "Orange alert: until 18:00, again from Dec 26 12:00", "橙色预警: 至 18:00，12月26日 12:00 起再次生效")
            alert.saysAt("26T12:00", "Orange alert: until 18:00", "橙色预警: 至 18:00")
        }
    }

    @Test
    fun `no end is claimed for any level when one of them is not known`() {
        val alert = alertOf(part("24T12:00", "25T00:00", Yellow), part("25T00:00", "25T12:00", Orange)).copy(isEndKnown = false)
        alert.saysAt("24T13:00", "Orange alert: from Dec 25 00:00", "橙色预警: 12月25日 00:00 起")
        alert.saysAt("25T01:00", "Orange alert: end not announced", "橙色预警: 结束时间未公布")
        alertOf(part("24T12:00", "25T00:00", Orange), part("25T00:00", "25T12:00", Yellow)).copy(isEndKnown = false)
            .saysAt("24T13:00", "Orange alert: end not announced", "橙色预警: 结束时间未公布")
    }

    /** The app has not looked at the alert since the end of the level. */
    @Test
    fun `an old level keeps its own time`() {
        val alert = alertOf(part("24T12:00", "24T18:00", Orange), part("24T18:00", "25T06:00", Yellow))
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        assertEquals("until 18:00", resources.alertTime(alert, at("24T18:03"), zone))
        val twice = alertOf(part("24T12:00", "24T18:00", Orange), part("25T12:00", "25T18:00", Orange))
        assertEquals("until 18:00", resources.alertTime(twice, at("25T18:03"), zone))
        // Without parts of its level, the alert is one part.
        assertEquals("until Dec 25 06:00", resources.alertTime(alert.copy(level = AlertLevel.Red), at("24T18:03"), zone))
    }
}
