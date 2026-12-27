package io.github.handsomevictor.weather.ui.components

import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.domain.RainOutlook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class RainSentenceTest {
    private val now = Instant.parse("2026-12-23T12:00:00Z")
    private val resources get() = ApplicationProvider.getApplicationContext<WeatherApp>().resources
    private fun minutes(count: Long): Duration = Duration.ofMinutes(count)

    /** In Paris it is one hour later than in UTC. */
    private fun say(outlook: RainOutlook, snow: Boolean = false) = outlook.sentence(resources, now, ZoneId.of("Europe/Paris"), snow)

    private val cases = listOf(
        RainOutlook.Raining(null),
        RainOutlook.Raining(now + minutes(22)),
        RainOutlook.Raining(now + minutes(150)),
        RainOutlook.Raining(null, lasting = true),
        RainOutlook.Starts(now + minutes(20), minutes(60)),
        RainOutlook.Starts(now + minutes(60), minutes(180)),
        RainOutlook.Starts(now + minutes(120), minutes(90)),
        RainOutlook.Starts(now + minutes(120), null),
        RainOutlook.OnAndOff(now + minutes(60), now + minutes(420)),
        RainOutlook.Possible(60),
        RainOutlook.Dry,
        RainOutlook.AlmostDry,
        RainOutlook.Starts(now + minutes(58), minutes(58)),
        RainOutlook.Raining(now + minutes(10), again = now + minutes(120)),
    )

    @Test
    @Config(qualifiers = "en")
    fun english() {
        assertEquals(
            listOf(
                "It is raining",
                "Raining, stops in about 20 minutes",
                "Raining until about 15:30",
                "Raining, and it will not stop in the next hours",
                "Rain in about 20 minutes, for about 1 hour",
                "Rain from 14:00, for about 3 hours",
                "Rain from 15:00, for about 1.5 hours",
                "Rain from 15:00, for many hours",
                "Rain on and off from 14:00 to 20:00",
                "Rain is possible in the next 8 hours, chance up to 60%",
                "No rain in the next 8 hours",
                "Almost no rain in the next 8 hours",
                "Rain in about 1 hour, for about 1 hour",
                "Raining, stops in about 10 minutes, then again from 15:00",
            ),
            cases.map { say(it) },
        )
        assertEquals("Snow from 14:00, for about 3 hours", say(cases[5], snow = true))
        assertEquals("Almost no snow in the next 8 hours", say(RainOutlook.AlmostDry, snow = true))
        assertNull(say(RainOutlook.Unknown))
    }

    @Test
    @Config(qualifiers = "zh")
    fun chinese() {
        assertEquals(
            listOf(
                "正在下雨",
                "正在下雨，约 20 分钟后停",
                "正在下雨，约 15:30 停",
                "正在下雨，未来几小时不会停",
                "约 20 分钟后开始下雨，约 1 小时",
                "14:00 开始下雨，约 3 小时",
                "15:00 开始下雨，约 1.5 小时",
                "15:00 开始下雨，会下很久",
                "14:00 到 20:00 断断续续有雨",
                "未来 8 小时可能下雨，概率最高 60%",
                "未来 8 小时不会下雨",
                "未来 8 小时几乎不下雨",
                "约 1 小时后开始下雨，约 1 小时",
                "正在下雨，约 10 分钟后停，15:00 左右又会下",
            ),
            cases.map { say(it) },
        )
        assertEquals("14:00 开始下雪，约 3 小时", say(cases[5], snow = true))
        assertEquals("未来 8 小时几乎不下雪", say(RainOutlook.AlmostDry, snow = true))
    }
}
