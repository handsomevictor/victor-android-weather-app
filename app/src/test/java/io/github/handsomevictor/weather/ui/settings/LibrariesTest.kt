package io.github.handsomevictor.weather.ui.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.io.File

/** The about page must name everything that is in the release build. gradle/release-libraries.gradle.kts writes the list. */
@Tag("core")
class LibrariesTest {
    private val modules = File(System.getProperty("release.libraries")!!).readLines()

    /** The most exact name wins, because AndroidX also contains code of others. */
    private fun entryOf(module: String): Library? = LIBRARIES
        .flatMap { library -> library.modules.filter(module::startsWith).map { it to library } }
        .maxByOrNull { (beginning, _) -> beginning.length }?.second

    @Test
    fun `every library of the release build is on the page`() {
        assertTrue(modules.size > 50, "$modules")
        assertEquals(emptyList<String>(), modules.filter { entryOf(it) == null }, "Add them to LIBRARIES, with their licence")
    }

    /** AndroidX calls them "external". They keep their own licence. */
    @Test
    fun `code of others inside of AndroidX has its own entry`() =
        assertEquals(emptyList<String>(), modules.filter { "-external-" in it && entryOf(it)?.name == "AndroidX" })

    @Test
    fun `the page has no library that is not in the release build`() {
        val used = modules.mapNotNull(::entryOf)
        assertEquals(listOf("Public Suffix List"), LIBRARIES.filterNot { it in used }.map { it.name })
        assertTrue(modules.any { it.startsWith("com.squareup.okhttp3:") }, "The Public Suffix List is a part of OkHttp")
    }

    @Test
    fun `the page shows the same licence as the repository`() =
        assertEquals(File("../LICENSE").readText(), File("src/main/res/raw/licence_apache.txt").readText())
}
