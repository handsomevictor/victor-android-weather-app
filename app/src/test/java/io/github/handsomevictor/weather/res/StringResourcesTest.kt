package io.github.handsomevictor.weather.res

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** English and Chinese must always have the same texts with the same placeholders. */
@Tag("core")
class StringResourcesTest {
    private val placeholder = Regex("""%(\d+\$)?[-+0-9.,]*[a-zA-Z%]""")

    private fun texts(folder: String): Map<String, List<String>> =
        File("src/main/res/$folder").listFiles { file -> file.name.startsWith("strings") }!!.map(::texts).reduce { all, more -> all + more }

    private fun texts(file: File): Map<String, List<String>> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val nodes = (0 until root.childNodes.length).map { root.childNodes.item(it) }.filterIsInstance<Element>()
        return nodes.filter { it.getAttribute("translatable") != "false" }.associate { node ->
            // Plural forms differ between languages, so compare the placeholders of all forms together.
            "${node.tagName}/${node.getAttribute("name")}" to placeholder.findAll(node.textContent).map { it.value }.distinct().sorted().toList()
        }
    }

    @Test
    fun `both languages have the same texts`() = assertEquals(texts("values").toSortedMap(), texts("values-zh").toSortedMap())

    @Test
    fun `both languages have the same files`() {
        fun files(folder: String) = File("src/main/res/$folder").list { _, name -> name.startsWith("strings") }!!.sorted()
        assertEquals(files("values"), files("values-zh"))
    }
}
