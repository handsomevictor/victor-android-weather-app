package io.github.handsomevictor.weather.domain.update

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ReleaseTest {
    private fun files(tag: String) =
        listOf("weather-$tag.apk", "weather-$tag.apk.sha256").map { ReleaseFile(it, "https://example.org/$tag/$it", 5_000_000) }

    private fun release(tag: String, isDraft: Boolean = false, files: List<ReleaseFile> = files(tag)) =
        PublishedRelease(tag, isDraft, "Notes of $tag", files)

    private fun newest(vararg releases: PublishedRelease) = releases.toList().newest()?.version?.toString()

    @Test
    fun `the highest version counts, not the first or the last one`() {
        assertEquals("0.10.0", newest(release("v0.9.0"), release("v0.10.0"), release("v0.2.0")))
        assertEquals("0.10.0", newest(release("v0.10.0"), release("v0.9.1"), release("v0.9.0")))
        assertNull(newest())
    }

    @Test
    fun `it brings everything that is needed to install it`() {
        val release = listOf(release("v0.2.0")).newest()!!
        assertEquals("Notes of v0.2.0", release.notes)
        assertEquals(ReleaseFile("weather-v0.2.0.apk", "https://example.org/v0.2.0/weather-v0.2.0.apk", 5_000_000), release.apk)
        assertEquals("https://example.org/v0.2.0/weather-v0.2.0.apk.sha256", release.checksumUrl)
    }

    @Test
    fun `drafts, other tags and incomplete releases do not count`() {
        val apk = files("v0.9.0").take(1)
        val checksum = files("v0.9.0").drop(1)
        assertEquals(
            "0.2.0",
            newest(
                release("v0.9.0", isDraft = true), release("0.9.0"), release("v0.9.0-test"), release("globe-20261223"), release("latest"),
                release("v0.9.0", files = emptyList()), release("v0.9.0", files = apk), release("v0.9.0", files = checksum),
                // The files of another version are not the files of this one.
                release("v0.9.0", files = files("v0.8.0")),
                release("v0.2.0"),
            ),
        )
        assertNull(newest(release("v0.9.0", isDraft = true)))
    }

    @Test
    fun `a checksum file is read with and without the name of the file`() {
        val sum = "0123456789abcdef".repeat(4)
        assertEquals(sum, checksumIn("$sum  weather-v0.2.0.apk\n"))
        assertEquals(sum, checksumIn("$sum *weather-v0.2.0.apk"))
        assertEquals(sum, checksumIn(sum))
        assertEquals(sum, checksumIn("\n${sum.uppercase()}\r\n"))
        val others = listOf("", "\n", "<html>", sum.dropLast(1), sum + "0", sum.replaceFirst('0', 'x'), "weather-v0.2.0.apk $sum")
        others.forEach { assertNull(checksumIn(it), it) }
    }
}
