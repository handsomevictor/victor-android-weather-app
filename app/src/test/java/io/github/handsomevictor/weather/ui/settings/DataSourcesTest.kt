package io.github.handsomevictor.weather.ui.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

class DataSourcesTest {
    /** People read NOTICE in the repository, and the about page in the app. */
    @Test
    fun `NOTICE and the about page name the same sources`() {
        val notice = File("../NOTICE").readText()
        val addresses = DATA_SOURCES.flatMap { it.links }.map { it.url.removePrefix("https://").removeSuffix("/") }
        assertEquals(emptyList<String>(), addresses.filterNot(notice::contains))

        val data = notice.substringAfter("\nDATA\n").substringBefore("\nLIBRARIES\n")
        val servers = Regex("https://([^/)]+)").findAll(data).map { it.groupValues[1] }
        assertEquals(emptySet<String>(), servers.toSet() - addresses.map { it.substringBefore('/') }.toSet())
    }
}
