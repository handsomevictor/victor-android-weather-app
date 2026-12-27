package io.github.handsomevictor.weather.data.remote.cap

import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class PhenomenonNamesTest {
    /** Names that weather services really use. */
    @ParameterizedTest
    @CsvSource(
        "Tornado Warning, Tornado",
        "Hurricane Force Wind Warning, Wind",
        "HURRICANE-FORCE GUSTS, Wind",
        "Hurricane Warning, TropicalStorm",
        "Tropical Storm Watch, TropicalStorm",
        "Storm Surge Warning, Waves",
        "Coastal Flood Advisory, Waves",
        "Lakeshore Flood Advisory, Waves",
        "High Surf Advisory, Waves",
        "Rip Current Statement, Waves",
        "Moderate coastalevent warning, Waves",
        "Dense Fog Advisory, Fog",
        "Freezing Fog Advisory, Fog",
        "Severe Thunderstorm Warning, Thunderstorm",
        "Moderate thunderstorms warning, Thunderstorm",
        "Hail Warning, Hail",
        "Extreme Heat Warning, Heat",
        "Moderate high-temperature warning, Heat",
        "Heat wave, Heat",
        "Winter Storm Warning, SnowIce",
        "Lake Effect Snow Warning, SnowIce",
        "Snow Squall Warning, SnowIce",
        "Freezing Rain Advisory, SnowIce",
        "Ice Storm Warning, SnowIce",
        "BLACK ICE, SnowIce",
        "icy surfaces, SnowIce",
        "cold wave, Cold",
        "Wind Chill Warning, Cold",
        "Freeze Warning, Cold",
        "FROST, Cold",
        "Severe low-temperature warning, Cold",
        "Red Flag Warning, ForestFire",
        "Fire Weather Watch, ForestFire",
        "Dust Storm Warning, Dust",
        "sandstorm, Dust",
        "Air Quality Alert, AirQuality",
        "Dense Smoke Advisory, AirQuality",
        "Drought, Drought",
        "Flood Warning, Flood",
        "Flash Flood Watch, Flood",
        "HEAVY RAIN, Rain",
        "Moderate rain warning, Rain",
        "Wind Advisory, Wind",
        "Gale Warning, Wind",
        "Storm Warning, Wind",
        "Moderate avalanches warning, Avalanche",
        "Ветер, Wind",
        "Туман, Fog",
        "Лавины, Avalanche",
        "Наводнение, Flood",
        "Гололедно - изморозевое отложение, SnowIce",
        "Сильный снег, SnowIce",
        "Tempestade, Thunderstorm",
        "Onda de Calor, Heat",
        "Acumulado de Chuva, Rain",
        "Nevoeiro, Fog",
        "Vendaval, Wind",
        "Tormentas, Thunderstorm",
        "Tormenta de nieve, SnowIce",
        "Tormenta tropical, TropicalStorm",
        "Viento Moderado, Wind",
        "Temperaturas maximas elevadas, Heat",
        "寒潮, Cold",
        "霜冻, Cold",
        "低温雨雪冰冻, SnowIce",
        "道路结冰, SnowIce",
        "暴雪, SnowIce",
        "暴雨, Rain",
        "雷雨大风, Thunderstorm",
        "强对流, Thunderstorm",
        "冰雹, Hail",
        "大风, Wind",
        "台风, TropicalStorm",
        "颱風, TropicalStorm",
        "沙尘暴, Dust",
        "高温, Heat",
        "大雾, Fog",
        "霾, AirQuality",
        "空气重污染, AirQuality",
        "森林火险, ForestFire",
        "干旱, Drought",
        "山洪灾害, Flood",
        "Очень низкая температура, Cold",
        "Очень высокая температура, Heat",
        "Altas Temperaturas, Heat",
        "STORMSURGE WARNING, Waves",
        "風暴潮警告, Waves",
        "渍涝, Flood",
        "山洪灾害气象风险, Flood",
        "高温中暑气象风险, Heat",
        "地质灾害气象风险,",
        "Structure Fire,",
        "Прочие опасности,",
        "Baixa Umidade,",
        "Special Weather Statement,",
        "Small Craft Advisory,",
        "Tsunami Warning,",
        "Police notice,",
        "地质灾害,",
        // Korea writes two words as one. Indonesia, Arabia and parts of Africa write no English.
        "HeavySnow Advisory, SnowIce",
        "ColdWave Warning, Cold",
        "Hazardous Seas Warning, Waves",
        "Strong Monsoon Signal, Wind",
        "Hujan Lebat dan Petir, Thunderstorm",
        "Hujan Lebat, Rain",
        "أمطار, Rain",
        "اجواء باردة وأمطار,",
        "ضباب, Fog",
        "غبار, Dust",
        "أتربة مثارة, Dust",
        "Pluie/période humide, Rain",
        "Precipitaciones Moderadas, Rain",
        "Marea Alta, Waves",
        "Declínio de Temperatura, Cold",
        "Маловодье,",
    )
    fun `the name of an alert says what it is about`(name: String, phenomenon: Phenomenon?) {
        assertEquals(phenomenon, phenomenonIn(name))
    }

    @ParameterizedTest
    @CsvSource(
        "1; Wind, Wind",
        "2; snow-ice, SnowIce",
        "7; coastalevent, Waves",
        "9; avalanches, Avalanche",
        "12; flooding, Flood",
        "13; rain-flood, Rain",
        "Fog, Fog",
        "99; something new,",
    )
    fun `the number that European services use`(type: String, phenomenon: Phenomenon?) {
        assertEquals(phenomenon, phenomenonOf(type))
    }

    @Test
    fun `an event at the coast is what its name says`() {
        assertEquals(Phenomenon.SnowIce, phenomenonOf("7; coastalevent", named = Phenomenon.SnowIce))
        assertEquals(Phenomenon.Wind, phenomenonOf("1; Wind", named = Phenomenon.SnowIce))
    }

    /** Names of places that are dangers in other contexts. The first ones are real. */
    @ParameterizedTest
    @CsvSource(
        "Severe Weather Warning for Sydney Metropolitan and Snowy Mountains forecast districts, Severe Weather Warning",
        "Air Quality Alert for NW Coastal LA, Air Quality Alert",
        "Wildfire - West Melson, Wildfire",
        "HAZMAT FIRE IN MOUNT BARKER, HAZMAT FIRE",
        "Special Weather Statement issued December 24 at 9:39AM EST by NWS Las Vegas NV, Special Weather Statement",
        "На дорогах гололедица., На дорогах гололедица",
        "Метель на Ямале, Метель",
        "Aviso especial en Sierra Nevada, Aviso especial",
        "Snowy Mountains: severe weather, severe weather",
        "Weather warning (Storm Bay), Weather warning",
        "Snowy River severe weather, severe weather",
        "Heavy rain alert, Heavy rain alert",
        "Alert of heavy rain [Ain], Alert of heavy rain",
    )
    fun `a headline without the places`(headline: String, rest: String) {
        assertEquals(rest, headline.withoutPlaces(listOf(CapArea("Victoria: Snowy River and Snowy Mountains"), CapArea("Ain"))))
    }
}
