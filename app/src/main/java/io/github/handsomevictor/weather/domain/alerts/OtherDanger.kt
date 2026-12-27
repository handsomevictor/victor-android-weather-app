package io.github.handsomevictor.weather.domain.alerts

/**
 * What an alert of [Phenomenon.Other] can be about. The issuers write these names in their own language, so the app needs names of its own
 * for them too. They are no [Phenomenon]: most of them say little about the weather, and the key of an alert stays as it is.
 *
 * The order counts: "severe weather for sheep graziers" is about sheep. The most general ones are the last ones.
 *
 * @param pieces how issuers call it, see [spacedWords]. A piece of a language with spaces begins with one, so it is only found at the
 * beginning of a word.
 */
enum class OtherDanger(vararg pieces: String) {
    Tsunami(" tsunami", "海啸", "海嘯", " цунами", " maremoto"),
    Volcano(" volcan", "火山", " вулкан", " vulcã", " vulcâ"),
    Landslide(
        " landslide", " landslip", " debris flow", " mudflow", " mudslide", "地质灾害", "地質災害", "滑坡", "山泥", "泥石流", "土石流",
        " оползн", " сель ", " селев", " deslizamiento", " deslizamento",
    ),
    LowWater(" low water", " маловодье", "枯水"),
    RiverLevel(" hydrologic", " river", "水位"),
    DryAir(
        " dry air", " dryair", " dry weather", " low humidity", "干燥", "乾燥", "干热风", " сухост", " baixa umidade", " baja humedad", " humedad baja",
    ),
    Sun(" uv ", " ultraviolet", "紫外线", "紫外線", " ультрафиолет"),
    Visibility(" visibility", "能见度", "能見度", " видимост", " visibilidad", " visibilidade"),
    Thaw(" thaw", " tauwetter", " оттепел", " deshielo"),
    Livestock(" sheep", " livestock", " grazier"),
    Hiking(" bushwalker", " hiker", " mountain weather"),
    Traffic(" road", " traffic", " motorist", "道路", " дорог", " carretera", " rodovia"),
    SmallBoats(" small craft", " small boat", " small vessel"),
    Sea(" marine", " sea ", " seas ", " at sea", "海上", " море", " marítim"),
    SevereWeather(
        " severe weather", " hazardous weather", " dangerous weather", " adverse weather", "灾害性天气", " неблагоприятн", " опасные явлен",
        " опасных явлен", " fenómenos adversos", " mal tiempo",
    ),
    SpecialWeather(" special weather", " weather statement", " bulletin spécial", " bulletin météo"),
    Unnamed(" other danger", " other hazard", " other warning", " other alert", " прочие опасност", " прочее", " otros peligros", " outros perigos", "其他", "其它"),
    ;

    private val pieces = pieces.toList()

    companion object {
        /** Null for a name that the app does not know. [name] has no names of places in it. */
        fun of(name: String): OtherDanger? {
            val words = name.spacedWords()
            return entries.firstOrNull { danger -> danger.pieces.any { it in words } }
        }
    }
}

/** Only the words, in small letters, with a space before, between and after them. "HeavySnow" is two words. */
fun String.spacedWords(): String = " " + replace(TWO_WORDS_IN_ONE, " ").lowercase().replace(NO_LETTERS, " ") + " "

private val TWO_WORDS_IN_ONE = Regex("(?<=\\p{Ll})(?=\\p{Lu})")

/** The Chinese word for a risk has the character for wind. */
private val NO_LETTERS = Regex("风险|風險|[^\\p{L}]+")
