package io.github.handsomevictor.weather.res

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The texts of the climate pages. StringResourcesTest compares the two languages. */
class ClimateStringsTest {
    private fun nodes(folder: String): List<Element> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/$folder/strings_climate.xml")).documentElement
        return (0 until root.childNodes.length).map { root.childNodes.item(it) }.filterIsInstance<Element>()
    }

    private fun text(folder: String, name: String) = nodes(folder).single { it.getAttribute("name") == name }.textContent

    @Test
    fun `every list of months is complete`() {
        for (folder in listOf("values", "values-zh")) {
            val lists = nodes(folder).filter { it.tagName == "string-array" }
            assertEquals(3, lists.size)
            for (list in lists) {
                val items = list.getElementsByTagName("item")
                assertEquals(12, items.length)
                assertTrue((0 until 12).all { items.item(it).textContent.isNotBlank() })
            }
        }
    }

    @Test
    fun `the note says what docs 07 asks for`() {
        val note = text("values-zh", "climate_note_source").replace("%1\$s", "2023–2025") + text("values-zh", "climate_note_meaning")
        assertEquals("基于 2023–2025 年的再分析数据。这是气候统计，不是预报。山区、海岸和峡湾地区的局部偏差可能较大。", note)
        assertTrue("not a forecast" in text("values", "climate_note_meaning"))
        assertEquals("看这个地方其他月份的气候", text("values-zh", "climate_link"))
        assertEquals("去年今天", text("values-zh", "climate_last_year"))
    }
}
