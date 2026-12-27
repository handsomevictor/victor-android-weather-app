package io.github.handsomevictor.weather.data.remote.cap

import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import io.github.handsomevictor.weather.domain.alerts.spacedWords

/** Any event at the coast. In Norway that is also ice on ships. */
private const val COAST = 7

/** The numbers of [CapInfo.AWARENESS_TYPE]. */
private val EUROPEAN_NUMBERS = mapOf(
    1 to Phenomenon.Wind,
    2 to Phenomenon.SnowIce,
    3 to Phenomenon.Thunderstorm,
    4 to Phenomenon.Fog,
    5 to Phenomenon.Heat,
    6 to Phenomenon.Cold,
    COAST to Phenomenon.Waves,
    8 to Phenomenon.ForestFire,
    9 to Phenomenon.Avalanche,
    10 to Phenomenon.Rain,
    12 to Phenomenon.Flood,
    // Rain that is strong enough for a flood. France has a colour of its own for it, next to the one for floods.
    13 to Phenomenon.Rain,
)

/**
 * How issuers without these numbers call it, for example the USA and China. Nearly all others send an English text too. Russia and
 * Kazakhstan can have a message only in Russian, South America writes only in Spanish or Portuguese, Indonesia only in Indonesian, and
 * some countries of Africa and Arabia only in French or Arabic. The order counts: "freezing fog" is fog, a "cold wave" is no wave, a
 * "winter storm" is not only wind, and a "tormenta de nieve" has no thunder. What has no word here can still have a name, see
 * [io.github.handsomevictor.weather.domain.alerts.OtherDanger].
 *
 * A piece of a language with spaces begins with one, so it is only found at the beginning of a word.
 */
private val WORDS = listOf(
    // Not the kind that comes with the weather.
    null to listOf(" structure fire", " hazmat"),
    Phenomenon.Tornado to listOf(" tornado", " waterspout", "龙卷", "龍捲", " смерч", " tromba"),
    Phenomenon.Wind to listOf(" hurricane force"),
    Phenomenon.Waves to listOf(
        " storm surge", " stormsurge", " coastal", " lakeshore", " surf ", " rip current", " beach", " high seas", "风暴潮", "風暴潮", "海浪", "巨浪",
        " hazardous sea", " rough sea", " high tide", " волнение", " oleaje", " marejada", " marea alta", " mareas altas", " ressaca",
        " gelombang tinggi", " أمواج", " امواج",
    ),
    Phenomenon.TropicalStorm to listOf(
        " hurricane", " typhoon", " tropical", " cyclone", "台风", "颱風", "热带", "熱帶", " тайфун", " huracán", " furacão",
    ),
    Phenomenon.Avalanche to listOf(" avalanche", "雪崩", " лавин", " avalancha"),
    Phenomenon.Fog to listOf(" fog", "雾", "霧", " туман", " niebla", " neblina", " nevoeiro", " brouillard", " ضباب", " الضباب"),
    Phenomenon.SnowIce to listOf(" tormenta de nieve", " tormentas de nieve", " tempestade de neve"),
    Phenomenon.Thunderstorm to listOf(
        " thunder", " lightning", "雷", "强对流", "強對流", " гроз", " tormenta", " tempestade", " trovoada", " orage", " petir", " رعد",
        " عواصف رعدية",
    ),
    Phenomenon.Hail to listOf(" hail", "冰雹", " град ", " granizo"),
    Phenomenon.Heat to listOf(
        " heat", " hot ", " high temperature", "高温", "高溫", "酷热", "酷熱", " жар", " calor", " temperaturas maximas", " temperaturas máximas",
        " altas temperaturas", " высокая температура", " chaleur", " موجة حر", " حارة",
    ),
    Phenomenon.SnowIce to listOf(
        " snow", " blizzard", " winter", " ice ", " icy", " icing", " glaze", " sleet",
        " freezing rain", " freezing drizzle", " freezing spray", "雪", "结冰", "結冰", "冰冻", "冰凍", "积冰",
        " снег", " метел", " голол", " nieve", " nevada", " neve ", " hielo", " ثلوج",
    ),
    Phenomenon.Cold to listOf(
        " cold", " frost", " freez", " wind chill", " low temperature", "寒", "霜", "低温", "低溫",
        " мороз", " заморозк", " холод", " frío", " frio", " helada", " geada", " temperaturas minimas", " temperaturas mínimas",
        " низкая температура", " похолодан", " froid", " arctic outflow", " declínio de temperatura", " descenso de temperatura", "降温",
        "降溫", " موجة برد", " صقيع",
    ),
    Phenomenon.Waves to listOf(" wave", " swell"),
    Phenomenon.ForestFire to listOf(
        " fire", " red flag", " wildfire", " bushfire", "火险", "火險", "火灾", " пожар", " incendio", " incêndio",
    ),
    Phenomenon.Dust to listOf(" dust", " sand", "沙", "浮尘", "扬尘", " пыль", " polvo", " poeira", " poussière", " غبار", " أتربة", " اتربة"),
    Phenomenon.AirQuality to listOf(" air quality", " air stagnation", " smoke", " smog", " haze", " ash", "霾", "污染", " humo ", " fumaça"),
    Phenomenon.Drought to listOf(" drought", "干旱", "乾旱", " засух", " sequía", " sécheresse", " estiagem"),
    // Germany has a service for high water that writes only in German.
    Phenomenon.Flood to listOf(
        " flood", " hochwasser", "洪", "涝", "水浸", " наводнен", " паводок", " паводк", " половодь", " inundaci", " inundaç", " alagamento",
        " inondation", " high water", "淹水", " banjir", " سيول",
    ),
    Phenomenon.Rain to listOf(
        " rain", " shower", " precipitation", " downpour", "雨", " дожд", " ливень", " ливн", " осадк", " lluvia", " precipitacion",
        " chuva", " hujan", " pluie", " أمطار", " امطار",
    ),
    Phenomenon.Wind to listOf(
        " wind", " gale", " gust", " squall", " storm", "风", "風", " ветер", " ветр", " шквал", " viento", " vento", " vendaval",
        " strong monsoon", " vent ", " vents ", " angin", " رياح",
    ),
)

/** Null when the text does not say what it is about, as in "special weather statement". There must be no names of places in it. */
internal fun phenomenonIn(text: String): Phenomenon? {
    val words = text.spacedWords()
    return WORDS.firstOrNull { (_, pieces) -> pieces.any { it in words } }?.first
}

/** @param named what the name of the alert says. That is more exact than the number of any event at the coast. */
internal fun phenomenonOf(awarenessType: String, named: Phenomenon? = null): Phenomenon? {
    val number = awarenessType.substringBefore(';').trim().toIntOrNull()
    return named.takeIf { number == COAST } ?: EUROPEAN_NUMBERS[number] ?: phenomenonIn(awarenessType)
}

/**
 * What a headline says before it says where and when: "Severe Weather Warning" for "Severe Weather Warning for Sydney and Snowy
 * Mountains". The name of a place can sound like a danger, and a wrong danger is worse than none.
 */
internal fun String.withoutPlaces(areas: List<CapArea>): String {
    val names = areas.flatMap { it.name.split(BETWEEN_NAMES) }.filter { it.length > 2 }.distinct().sortedByDescending { it.length }
    // Whole words: "rain" has nothing to do with the river Ain.
    val anyName = names.joinToString("|", "(?<!\\p{L})(", ")(?!\\p{L})", transform = Regex::escape)
    val rest = if (names.isEmpty()) this else replace(Regex(anyName, RegexOption.IGNORE_CASE), " ")
    return rest.replace(PLACE_OR_TIME, "").trim { !it.isLetterOrDigit() }
}

private val BETWEEN_NAMES = Regex("[,;:]\\s*| and ")
private val PLACE_OR_TIME = Regex(
    "(?<=\\S)(\\s+(for|issued|in|at|on|near|over|across|by|from|between|until|para|en|em|por|sobre|desde|в|на|по|для)\\s|" +
        "\\s+[-–—]\\s|\\s*[(\\[:]).*",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
)
