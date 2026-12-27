package io.github.handsomevictor.weather.core

import java.time.Duration

/** How often the widgets get new weather by themselves. */
enum class RefreshInterval(val duration: Duration) {
    HalfHour(Duration.ofMinutes(30)),
    Hour(Duration.ofHours(1)),
    TwoHours(Duration.ofHours(2)),
}
