package io.github.handsomevictor.weather.domain.alerts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class OtherDangerTest {
    /** Names that weather services really use, and that are no [Phenomenon]. */
    @ParameterizedTest
    @CsvSource(
        "Other dangers, Unnamed",
        "Прочие опасности, Unnamed",
        "Special Weather Statement, SpecialWeather",
        "special weather statement, SpecialWeather",
        "Severe Weather Statement, SevereWeather",
        "Severe Weather Warning, SevereWeather",
        "Hazardous Weather Outlook, SevereWeather",
        "Small Craft Advisory, SmallBoats",
        "Small Craft Advisory for Rough Bar, SmallBoats",
        "Marine Weather Statement, Sea",
        "Special Marine Warning, Sea",
        "Low Water Advisory, LowWater",
        "Маловодье, LowWater",
        "Hydrologic Outlook, RiverLevel",
        "Tsunami Watch, Tsunami",
        "KILAUEA VOLCANO VOLCANIC_ACTIVITY UPDATE, Volcano",
        "Landslip Warning, Landslide",
        "地质灾害气象风险, Landslide",
        "土石流, Landslide",
        "DryWeather Advisory, DryAir",
        "Baixa Umidade, DryAir",
        "Sheep Grazier Warning, Livestock",
        "Severe weather for sheep graziers, Livestock",
        "Bushwalkers Weather Alert, Hiking",
        "Road Weather Alert, Traffic",
        "Traffic weather warning, Traffic",
        "TAUWETTER, Thaw",
        "Something new,",
        "Weather,",
        // Only the beginning of a word counts: this is no road.
        "Broadcast,",
    )
    fun `a name of an issuer says which danger it is`(name: String, danger: OtherDanger?) {
        assertEquals(danger, OtherDanger.of(name))
    }
}
