package io.github.handsomevictor.weather.ui.alerts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** Parts of real alerts, with the spacing of their issuers. */
class ReadableTextTest {
    /** The line breaks of a warning by the weather service of the USA. */
    private val what = """
        * WHAT...Heavy lake effect snow expected. Total snow accumulations 8
        to 14 inches in the most persistent lake snows, with very localized
        amounts of 15 to 20 inches possible. Winds gusting as high as 50
        mph will produce blowing and drifting snow and very poor
        visibility, especially in open areas.
    """.trimIndent()
    private val whatInOneLine = what.replace('\n', ' ')

    private fun staysAsItIs(text: String) = assertEquals(text, text.asReadable())

    @Test
    fun `Australia indents its lines and leaves several of them empty`() = assertEquals(
        "Winds may weaken on Friday morning, with peak gusts around 110 km/h.\n\nWinds are expected to ease by early Saturday " +
            "afternoon. Rainfall is expected to increase.\n\nPlease see the map.",
        ("\n  Winds may weaken on Friday morning, with peak gusts around 110 km/h. \n          \n" +
            "          Winds are expected to ease by early Saturday  \t afternoon.   Rainfall is expected to increase.\n" +
            "\n\n\t\n          Please see the\tmap.\n   \n").asReadable(),
    )

    @Test
    fun `a list with tabs stays a list`() = assertEquals(
        "La combinaison\n- de vents forts d'est\n- et d’une marée de forte amplitude\n" +
            "risque de provoquer un débordement le long du littoral.",
        ("La combinaison\t\t\t\t\t\n- de vents\tforts d'est\t\t\t\t\t\n- et d’une marée de\tforte amplitude\t\t\t\t\t\t\t\t\t\t\t\t\t\t\n" +
            "risque de provoquer un débordement le long du littoral.\t\n").asReadable(),
    )

    @Test
    fun `lines of a teletype become paragraphs`() {
        val where = "* WHERE...Erie, Genesee, and Wyoming Counties."
        assertEquals("$whatInOneLine\n\n$where", "$what\n\n$where".asReadable())
        assertEquals(whatInOneLine, what.replace("\n", "\r\n").asReadable())
    }

    @Test
    fun `a line with a name or a number at its beginning can be something new`() {
        val counties = "* WHERE...Blue Earth, Le Sueur, Sibley, Brown, Martin, Watonwan, and\nRedwood Counties."
        staysAsItIs(counties)
        // The rest of the text shows that the lines end where the teletype had no more room.
        assertEquals("$whatInOneLine\n" + counties.replace('\n', ' '), "$what\n$counties".asReadable())
        // Germany writes headings in this place, and longer lines too.
        staysAsItIs("Existe un riesgo de que se produzca lluvia persistente. (Nivel 2 de 4)\nPluviosidad: 40-50 l/m²")
        val long = "Do not drive cars through flooded areas. Turn around, and do not drown when you encounter flooded roads."
        assertEquals("$whatInOneLine\n$counties\n$long", "$what\n$counties\n$long".asReadable())
    }

    @Test
    fun `what begins after the end of a sentence stays in its own line`() {
        for ((line, next) in listOf(
            "Expect: light objects flying through the air, and isolated branches." to "Recommendations for what to do:",
            "Reduced visibility due to heavy snow and blowing snow this morning." to "Local snowfall amounts of 10 to 15 cm.",
            "Some locations that will experience flooding along the river include..." to "Remington, Sumerduck and Rixeyville.",
            "The Department of Fire and Emergency Services advises you to do this:" to "avoid the area.",
            "SW wind 20 kt. Seas 22 ft subsiding to 18 ft late. (Freezing spray.)" to "Rough waves will be dangerous.",
            "SW wind 20 kt. Seas 22 ft subsiding to 18 ft late, with freezing spray" to ".FRI...SE wind 20 kt becoming SW.",
            "Take shelter inside a strong building, away from all of the windows" to "2. Listen to the radio.",
            "Take shelter inside a strong building, away from all of the windows" to "b) listen to the radio.",
            "Take shelter inside a strong building, away from all of the windows" to "(3) Listen to the radio.",
            "Take shelter inside a strong building, away from all of the windows" to "- listen to the radio.",
        )) assertEquals("$whatInOneLine\n$line\n$next", "$what\n$line\n$next".asReadable())
    }

    @Test
    fun `the rows of a table stay rows`() {
        val before = "The next high tides along the lower part of the Columbia River are"
        val rows = "Astoria Tongue Point     Friday 12/25 10 AM     8.9 feet     Minor\n" +
            "Warrenton Skipanon River     Friday 12/25 11 AM     9.1 feet     None"
        val after = "Times and heights of the tides will be different at other places."
        assertEquals("$whatInOneLine\n" + "$before\n$rows\n$after".replace(Regex(" +"), " "), "$what\n$before\n$rows\n$after".asReadable())
    }

    @Test
    fun `a line that ends early, or is too long for a teletype, stays as it is`() {
        for (text in listOf(
            "Avoid these places near the river and the coast\nlow areas\nbridges and roads that are often under water",
            "More about this warning\nwww.weather.gov/safety/winter-ice-frost-and-snow",
            "Bring everything inside that the wind could blow away from your garden, from your balcony or from your roof\nstay inside",
        )) assertEquals("$whatInOneLine\n$text", "$what\n$text".asReadable())
    }

    @Test
    fun `an item goes on in an indented line`() = assertEquals(
        "* People should stay away. If you are already in the area take advice from emergency services personnel.\n" +
            "* People with medical concerns should contact their local doctor or call 1800MEDICARE.",
        ("* People should stay away. If you are already in the area take\n   advice from emergency services personnel.\n" +
            " * People with medical concerns should contact their local doctor or call\n   1800MEDICARE.").asReadable(),
    )

    @Test
    fun `lists and real paragraphs stay as they are`() {
        staysAsItIs(
            """
            Des vents violents sont attendus sur le littoral, avec des rafales de 110 à 130 km/h, et localement plus sur les caps.
            Limitez vos déplacements.
            - Rangez les objets exposés au vent, et fermez les fenêtres et volets.
            - Ne touchez en aucun cas aux fils électriques tombés au sol !
            • Prenez garde aux chutes d'arbres.
            """.trimIndent(),
        )
        staysAsItIs("预计今天夜间有大风。\n请注意防范。")
        // One special space keeps a number and its unit together.
        staysAsItIs("Huonon ajokelin todennäköisyys on 20\u00A0%")
        staysAsItIs("")
        assertEquals("", " \n\t\n ".asReadable())
    }

    @Test
    fun `no word is changed, and no item leaves the beginning of its line`() {
        val random = Random(1)
        val words = listOf("snow", "Friday", "and", "14", "ft.", "possible,", "forecasted", "雨", "d’est", "(a)", "2.") +
            listOf("- wind", "* WHERE...Erie", "• hail")
        val spaces = List(6) { " " } + listOf("  ", "\t", "\n", "\n", "\r\n", "\n\n", "\n \n\t\n", "\n   ", "\u00A0", "\u3000 ")
        repeat(20_000) {
            val text = buildString { repeat(random.nextInt(60)) { append(words.random(random)).append(spaces.random(random)) } }
            val shown = text.asReadable()
            assertEquals(text.words(), shown.words(), text)
            assertEquals(text.items(), shown.items(), text)
            assertEquals(shown, shown.lines().joinToString("\n") { it.trim() }, text)
            assertEquals(null, Regex("\n\n\n|\t|  ").find(shown), text)
        }
    }

    private fun String.words() = split(Regex("[\\s\\u00A0\\u3000]+")).filter { it.isNotEmpty() }
    private fun String.items() = lines().map { it.trim() }.filter { it.isNotEmpty() && it.first() in "-*•" }.map { it.first() }
}
