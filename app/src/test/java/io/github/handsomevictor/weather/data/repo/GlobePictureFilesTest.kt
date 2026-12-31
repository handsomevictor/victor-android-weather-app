package io.github.handsomevictor.weather.data.repo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class GlobePictureFilesTest {
    @field:TempDir
    lateinit var cache: File
    private var time = Instant.parse("2026-12-23T12:05:00Z")
    private val clock = object : Clock() {
        override fun instant() = time
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
    }
    private val folder by lazy { cache.resolve("globe") }
    private val files by lazy { GlobePictureFiles(folder, limit = 100, clock, Dispatchers.IO) }

    private suspend fun save(name: String, size: Int) {
        files.save(name, ByteArray(size))
        time += Duration.ofMinutes(1)
    }

    private fun test(block: suspend () -> Unit) = runBlocking { block() }

    @Test
    fun `a picture is found again`() = test {
        assertNull(files.find("a.png"))
        val picture = byteArrayOf(1, 2, 3)
        files.save("a.png", picture)
        assertArrayEquals(picture, files.find("a.png")!!.readBytes())
        assertEquals(setOf("a.png"), files.names())
        files.delete("a.png")
        assertNull(files.find("a.png"))
    }

    @Test
    fun `the one that was not used for the longest time goes first`() = test {
        for (name in listOf("a", "b", "c")) save(name, 30)
        // The user looks at the oldest one again.
        assertNotNull(files.find("a"))
        time += Duration.ofMinutes(1)
        save("d", 30)
        assertEquals(setOf("a", "c", "d"), files.names())
        save("e", 95)
        assertEquals(setOf("e"), files.names())
    }

    @Test
    fun `the newest one stays, even when it is larger than allowed`() = test {
        save("a", 30)
        save("huge", 500)
        assertEquals(setOf("huge"), files.names())
    }

    @Test
    fun `Android may delete everything at any time`() = test {
        save("a", 30)
        folder.deleteRecursively()
        assertNull(files.find("a"))
        assertEquals(emptySet<String>(), files.names())
        save("a", 30)
        assertEquals(setOf("a"), files.names())
        files.deleteAll()
        assertEquals(emptySet<String>(), files.names())
    }

    @Test
    fun `everybody hears which pictures are there, after every change`() = test {
        folder.mkdirs()
        folder.resolve("old").apply { writeText("from the last time") }.setLastModified(1_000)
        val seen = mutableListOf<Set<String>>()
        coroutineScope {
            val hearing = launch(Dispatchers.Unconfined) { files.all.collect { seen += it } }
            suspend fun hear(vararg names: String) = withTimeout(5_000) { while (seen.lastOrNull() != names.toSet()) delay(1) }
            hear("old")
            save("a", 40)
            hear("old", "a")
            // The oldest one makes room.
            save("b", 55)
            hear("a", "b")
            files.delete("a")
            hear("b")
            files.deleteAll()
            hear()
            hearing.cancel()
        }
    }

    @Test
    fun `without room on the phone it fails like a request that fails`() = test {
        folder.writeText("not a folder")
        assertThrows<IOException> { runBlocking { files.save("a", ByteArray(1)) } }
    }
}
