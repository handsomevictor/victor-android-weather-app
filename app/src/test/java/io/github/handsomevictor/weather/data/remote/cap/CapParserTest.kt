package io.github.handsomevictor.weather.data.remote.cap

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.fixture
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant

class CapParserTest {
    private val biarritz = Cell.of(GridPoint.of(43.48, -1.56)).box
    private val niagara = Cell.of(GridPoint.of(43.08, -79.07)).box

    private fun parse(vararg infos: String, box: Box = niagara) = checkNotNull(parseCapMessage(messageText(*infos), box))

    @Test
    fun `a real message of Météo-France`() {
        val message = checkNotNull(parseCapMessage(fixture("cap/france_waves_tomorrow.xml"), biarritz))
        assertEquals("vigilance-france", message.sender)
        assertEquals(Instant.parse("2026-12-23T15:00:23Z"), message.sent)
        assertEquals("Alert", message.type)
        assertEquals(emptySet<String>(), message.references)

        assertEquals(listOf("fr-FR", "en-GB"), message.infos.map { it.language })
        val info = message.infos.first()
        assertEquals("Vigilance jaune vagues-submersion", info.event)
        assertEquals(setOf("Met"), info.categories)
        assertEquals(Instant.parse("2026-12-23T23:00:00Z"), info.onset)
        assertEquals(Instant.parse("2026-12-24T23:00:00Z"), info.expires)
        assertEquals("METEO-FRANCE", info.senderName)
        assertEquals("https://vigilance.meteofrance.fr/", info.web)
        assertTrue(checkNotNull(info.description).startsWith("Des phénomènes habituels"))
        assertEquals(mapOf("awareness_level" to "2; yellow; Moderate", "awareness_type" to "7; coastalevent"), info.parameters)
        // The third one, Finistère, is far away.
        assertEquals(listOf("Pyrénées-Atlantiques", "Landes"), info.areas.map { it.name })
    }

    @Test
    fun `only the areas around the cell are kept, and only the part of them that is there`() {
        val message = parse(
            infoText(
                areas = listOf(
                    areaText("here", outline = "10,-120 60,-120 60,-60 10,-60 10,-120"),
                    areaText("far away", outline = "10,10 20,10 20,20 10,20 10,10"),
                    areaText("only a name", outline = null),
                    areaText("not readable", outline = "42,-80 43,west 42,-79"),
                    areaText("a circle", outline = null, more = "<circle>43.1,-79.1 25.0</circle>"),
                    areaText("no circle", outline = null, more = "<circle>143.1,-79.1 25.0</circle><circle>43.1,-79.1</circle>"),
                ),
            ),
        )
        val areas = message.infos.single().areas
        assertEquals(listOf("here", "a circle"), areas.map { it.name })
        with(areas.first().borders.single()) {
            assertEquals(niagara.south to niagara.north, latitudes.min() to latitudes.max())
            assertEquals(niagara.west to niagara.east, longitudes.min() to longitudes.max())
        }
        assertEquals(listOf(Circle(43.1, -79.1, 25.0)), areas.last().circles)
    }

    @Test
    fun `texts in Chinese, in English and in the original language are kept`() {
        val languages = listOf("en-GB", "de", "de-CH", "fr", "it", "zh-CN", "zh-TW", "EN")
        val message = parse(*languages.map { infoText(language = it) }.toTypedArray())
        assertEquals(listOf("en-GB", "de", "de-CH", "zh-CN", "zh-TW", "EN"), message.infos.map { it.language })
        assertTrue(message.infos.all { it.areas.size == 1 })
        assertEquals("en-US", parse(infoText().replace("<language>en-US</language>", "")).infos.single().language)
    }

    @Test
    fun `parameters that the app does not use are left out, and the code of the event is none`() {
        val parameters = mapOf(
            "PIL" to "BUFWSWBUF",
            "eventEndingTime" to "2026-12-26T07:00:00-05:00",
            "layer:EC-MSC-SMC:1.1:Event_End_Time" to "2026-12-25T00:00:00.000Z",
            "layer:EC-MSC-SMC:1.0:Alert_Name" to "special weather statement",
        )
        assertEquals(
            mapOf(
                "eventEndingTime" to "2026-12-26T07:00:00-05:00",
                "Event_End_Time" to "2026-12-25T00:00:00.000Z",
                "Alert_Name" to "special weather statement",
            ),
            parse(infoText(parameters = parameters)).infos.single().parameters,
        )
    }

    @Test
    fun `an area has a code only when it is the only one of a fixed system`() {
        fun codeOf(vararg codes: Pair<String, String>) =
            parse(infoText(areas = listOf(areaText(codes = codes.toList())))).infos.single().areas.single().code
        assertEquals("EMMA_ID:IT005", codeOf("EMMA_ID" to "IT005"))
        assertEquals("NUTS3:FR615", codeOf("other" to "a", "NUTS3" to "FR615"))
        assertNull(codeOf("SAME" to "036029", "SAME" to "036037", "UGC" to "NYZ010"))
        assertNull(codeOf("EMMA_ID" to "IT005", "EMMA_ID" to "IT006"))
        assertNull(codeOf())
    }

    @Test
    fun `holes in an area, and the height from which on it counts`() {
        val hole = "EXCLUDE_POLYGON" to "43.0,-79.1 43.1,-79.1 43.1,-79.0 43.0,-79.0 43.0,-79.1"
        val area = areaText(codes = listOf(hole), more = "<altitude>3280.8399</altitude><ceiling>9842.5197</ceiling>")
        with(parse(infoText(areas = listOf(area))).infos.single().areas.single()) {
            assertEquals(1, holes.size)
            assertEquals(1000, aboveMetres)
        }
        // Switzerland does not follow the standard.
        val swiss = areaText(more = "<altitude>2000.0</altitude><ceiling>3000.0</ceiling>")
        assertEquals(2000, parse(infoText(areas = listOf(swiss))).infos.single().areas.single().aboveMetres)
        val low = areaText(more = "<altitude>0.0</altitude><ceiling>9842.5197</ceiling>")
        assertNull(parse(infoText(areas = listOf(low))).infos.single().areas.single().aboveMetres)
    }

    @Test
    fun `the messages that an update replaces`() {
        val text = messageText(
            infoText(),
            id = "m3",
            type = "Update",
            references = "weather-service,m1,2026-12-22T18:50:18-00:00 weather-service,m2,2026-12-23T08:59:19-00:00",
        )
        val message = checkNotNull(parseCapMessage(text, niagara))
        assertEquals("Update", message.type)
        assertEquals(setOf("m1", "m2"), message.references)
    }

    @Test
    fun `all ways to write a time`() {
        fun startOf(onset: String) = parse(infoText(onset = onset)).infos.single().onset
        assertEquals(Instant.parse("2026-12-23T23:00:00Z"), startOf("2026-12-23T18:00:00-05:00"))
        assertEquals(Instant.parse("2026-12-23T18:00:00Z"), startOf("2026-12-23T18:00:00-00:00"))
        assertEquals(Instant.parse("2026-12-23T18:00:00Z"), startOf("2026-12-23T18:00:00.750Z"))
    }

    @Test
    fun `exercises and tests are nothing`() {
        for (status in listOf("Exercise", "System", "Test", "Draft")) {
            assertNull(parseCapMessage(messageText(infoText(), status = status), niagara), status)
        }
    }

    @Test
    fun `what is no message is refused`() {
        val good = messageText(infoText())
        assertNotNull(parseCapMessage(good, niagara))
        val bad = listOf(
            "",
            "Bad gateway",
            good.dropLast(20),
            "<html><body>Not found</body></html>",
            good.replace("<identifier>m1</identifier>", ""),
            good.replace("<alert ", "<!DOCTYPE alert [<!ENTITY a SYSTEM \"file:///etc/hosts\">]>\n<alert "),
        )
        for (text in bad) {
            assertThrows<IllegalArgumentException>(text.take(40)) { parseCapMessage(text, niagara) }
        }
    }
}
