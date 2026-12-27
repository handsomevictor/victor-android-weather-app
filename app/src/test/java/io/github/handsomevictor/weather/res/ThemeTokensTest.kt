package io.github.handsomevictor.weather.res

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Contrast rules of docs/05-design.md: 4.5:1 for text, 3:1 for graphics. */
@Tag("core")
class ThemeTokensTest {
    /** Alpha, red, green and blue. */
    private val tokens = Regex("""<color name="(\w+)">#([0-9A-F]{2})?([0-9A-F]{6})</color>""")
        .findAll(File("src/main/res/values/theme_tokens.xml").readText())
        .associate { token ->
            val (name, alpha, color) = token.destructured
            name to (alpha.ifEmpty { "FF" } + color).chunked(2).map { it.toInt(16) / 255.0 }
        }

    private fun luminance(color: List<Double>): Double {
        val (r, g, b) = color.takeLast(3).map { c -> if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrast(a: List<Double>, b: List<Double>): Double {
        val (x, y) = luminance(a) to luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    private fun contrast(a: String, b: String): Double = contrast(tokens.getValue(a), tokens.getValue(b))

    private fun check(minimum: Double, pairs: List<Pair<String, String>>) {
        val tooLow = listOf("dark", "light").flatMap { theme ->
            pairs.mapNotNull { (front, back) ->
                val ratio = contrast("${theme}_$front", "${theme}_$back")
                if (ratio < minimum) "$theme $front on $back is %.2f, needs $minimum".format(ratio) else null
            }
        }
        assertEquals(emptyList<String>(), tooLow)
    }

    private val surfaces = listOf("background", "surface", "nav_bar")
    private val texts = listOf("text_primary", "text_secondary", "text_tertiary", "rain", "temperature_text")

    @Test
    fun `text is readable on every surface`() = check(
        4.5,
        texts.flatMap { t -> surfaces.map { t to it } } + listOf("red", "orange", "yellow").map { "alert_${it}_text" to "alert_${it}_surface" },
    )

    /** The sky shines through the cards of the weather page. Whatever it looks like, it is somewhere between black and white, like a flake of snow. */
    @Test
    fun `text is readable on the cards in front of every sky`() {
        val tooLow = listOf("dark", "light").flatMap { theme ->
            val card = tokens.getValue("${theme}_card_on_sky")
            assertEquals(tokens.getValue("${theme}_surface").drop(1), card.drop(1), "the card has the colour of the other cards")
            listOf(0.0, 1.0).flatMap { sky ->
                val mixed = card.map { it * card[0] + sky * (1 - card[0]) }
                texts.mapNotNull { text ->
                    val ratio = contrast(tokens.getValue("${theme}_$text"), mixed)
                    if (ratio < 4.5) "$theme $text on a card before a sky of $sky is %.2f".format(ratio) else null
                }
            }
        }
        assertEquals(emptyList<String>(), tooLow)
    }

    @Test
    fun `the colours of the climate pages are visible, and the places also differ in brightness`() {
        val places = listOf("climate_first", "climate_second", "climate_third")
        val graphics = places + listOf("climate_cold", "climate_mild", "climate_warm")
        check(3.0, graphics.flatMap { t -> listOf("background", "surface").map { t to it } })
        check(1.7, listOf(places[0] to places[1], places[1] to places[2], places[0] to places[2]))
    }

    @Test
    fun `chart graphics are visible on every surface`() =
        check(3.0, listOf("rain", "temperature", "temperature_trend").flatMap { t -> surfaces.map { t to it } } + ("temperature" to "divider"))
}
