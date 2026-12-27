package io.github.handsomevictor.weather.domain

/** What the WMO weather codes of Open-Meteo mean. The icons and names are in ui/components. */
enum class WeatherCondition(private vararg val codes: Int) {
    Clear(0),
    MostlyClear(1),
    PartlyCloudy(2),
    Overcast(3),
    Fog(45, 48),
    Drizzle(51, 53, 55),
    FreezingRain(56, 57, 66, 67),
    LightRain(61, 80),
    Rain(63, 81),
    HeavyRain(65, 82),
    LightSnow(71, 77, 85),
    Snow(73),
    HeavySnow(75, 86),
    Thunderstorm(95),
    ThunderstormWithHail(96, 99),
    ;

    val isSnow: Boolean get() = this == LightSnow || this == Snow || this == HeavySnow

    /** Something falls, however little. */
    val isWet: Boolean get() = this >= Drizzle

    companion object {
        private val byCode = entries.flatMap { condition -> condition.codes.map { it to condition } }.toMap()

        fun of(code: Int?): WeatherCondition? = byCode[code]
    }
}
