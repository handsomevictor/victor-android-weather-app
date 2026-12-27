package io.github.handsomevictor.weather.domain.update

import io.github.handsomevictor.weather.BuildConfig
import io.kotest.property.Arb
import io.kotest.property.arbitrary.choice
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.string
import io.kotest.property.arbitrary.triple
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.math.sign

class AppVersionTest {
    private fun version(text: String) = checkNotNull(AppVersion.of(text)) { text }

    /** Small numbers, so that equal parts are common, and the borders where the number of digits changes. */
    private val number = Arb.choice(Arb.int(0..3), Arb.int(8..11), Arb.int(98..101), Arb.int(0..999_999_999))
    private val versions = Arb.triple(number, number, number).map { (major, minor, patch) -> AppVersion(major, minor, patch) }

    @Tag("core")
    @Test
    fun `parts are compared as numbers`() {
        assertTrue(version("0.9.0") < version("0.10.0"))
        assertTrue(version("0.9.10") > version("0.9.9"))
        assertTrue(version("0.99.99") < version("1.0.0"))
        assertTrue(version("0.1.0") < version("0.1.1"))
        assertEquals(0, version("0.10.0").compareTo(version("0.10.0")))
    }

    @Test
    fun `versions have a total order`() = runBlocking<Unit> {
        checkAll(versions, versions, versions) { a, b, c ->
            // Both directions agree, equal in the order means equal, and nothing goes round in a circle.
            assertEquals(a.compareTo(b).sign, -b.compareTo(a).sign)
            assertEquals(a == b, a.compareTo(b) == 0)
            val (low, middle, high) = listOf(a, b, c).sorted()
            assertTrue(low <= middle && middle <= high && low <= high)
            // The first part that differs decides.
            val parts = listOf(a.major to b.major, a.minor to b.minor, a.patch to b.patch)
            assertEquals(parts.map { (x, y) -> x.compareTo(y).sign }.firstOrNull { it != 0 } ?: 0, a.compareTo(b).sign)
        }
    }

    @Test
    fun `the highest version does not depend on the order of the list`() = runBlocking<Unit> {
        checkAll(Arb.list(versions, 1..20)) { list ->
            val highest = list.max()
            assertEquals(highest, list.shuffled().max())
            assertTrue(list.all { it <= highest })
        }
    }

    @Test
    fun `a version survives being written and read`() = runBlocking<Unit> {
        checkAll(versions) {
            assertEquals(it, AppVersion.of(it.toString()))
            assertEquals(it, AppVersion.ofTag("v$it"))
        }
    }

    @Test
    fun `other texts are no versions`() = runBlocking<Unit> {
        val texts = listOf(
            "", "v", "0", "0.1", "0.1.0.0", "0.1.", ".1.0", "0..1", "0.1.0-beta", "0.1.0+1", " 0.1.0", "0.1.0\n", "0.01.0", "00.1.0", "-1.0.0",
            "a.b.c", "1234567890.0.0", "٠.١.٠", "2026.12.23-1-android",
        )
        texts.forEach { assertNull(AppVersion.of(it), it) }
        listOf("0.1.0", "V0.1.0", "vv0.1.0", "v 0.1.0", "version-0.1.0", "v0.1").forEach { assertNull(AppVersion.ofTag(it), it) }
        // Never an exception, whatever somebody writes into a tag.
        checkAll(Arb.string(0..20)) { text -> AppVersion.of(text)?.let { assertEquals(text, it.toString()) } }
    }

    @Test
    fun `this app has a version itself`() {
        assertNotNull(AppVersion.of(BuildConfig.VERSION_NAME))
    }
}
