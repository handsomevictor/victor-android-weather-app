package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.domain.update.Release
import io.github.handsomevictor.weather.domain.update.UpdateProblem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds

/** Everything between the server and the file that Android gets. */
class UpdateRepositoryTest {
    @TempDir
    lateinit var folder: File
    private lateinit var backend: UpdateBackend
    private lateinit var updates: UpdateRepository
    private val gitHub get() = backend.gitHub
    private val clock get() = backend.clock

    @BeforeEach
    fun start() {
        backend = UpdateBackend(folder)
        updates = backend.repository()
    }

    @AfterEach
    fun stop() = backend.close()

    private fun test(block: suspend CoroutineScope.() -> Unit): Unit = runBlocking { withTimeout(30.seconds) { block() } }

    private suspend fun newRelease(): Release {
        assertNull(updates.check())
        return updates.lastCheck.first()!!.newest!!
    }

    private suspend fun UpdateRepository.loaded(release: Release): UpdateFile {
        load(release)
        return file.first { it !is UpdateFile.Loading && it !is UpdateFile.Checking }
    }

    private fun failed(problem: UpdateProblem) = UpdateFile.Failed(problem)
    private fun files() = backend.updates.listFiles().orEmpty().toList()

    // There is a new version.

    @Test
    fun `a new version is found, loaded and checked`() = test {
        gitHub.versions = listOf("0.1.1", "0.10.0", "0.9.0", "0.1.0")
        backend.downloaded = backend.downloaded!!.copy(versionName = "0.10.0")
        val release = newRelease()
        assertEquals("0.10.0", release.version.toString())
        assertEquals("Notes of 0.10.0", release.notes)
        assertEquals(clock.time, updates.lastCheck.first()!!.time)

        val steps = CopyOnWriteArrayList<UpdateFile>()
        val watching = launch(start = CoroutineStart.UNDISPATCHED) { updates.file.collect { steps += it } }
        val ready = updates.loaded(release) as UpdateFile.Ready
        watching.cancel()
        assertArrayEquals(gitHub.apk, ready.file.readBytes())
        assertEquals(listOf(ready.file), files())
        assertEquals(UpdateFile.None, steps.first())
        assertTrue(steps.filterIsInstance<UpdateFile.Loading>().zipWithNext().all { (a, b) -> a.loaded <= b.loaded && b.size == 300_000L }, "$steps")
        // The page asks for it again when the user wants to install it. It is still there.
        val before = gitHub.requests.size
        updates.load(release)
        assertEquals(ready, updates.file.value)
        assertEquals(before, gitHub.requests.size)
    }

    @Test
    fun `what was found survives a restart`() = test {
        val release = newRelease()
        assertEquals(release, backend.repository().lastCheck.first()!!.newest)
        // And it is gone after the update.
        assertNull(backend.repository("0.2.0").lastCheck.first()!!.newest)
    }

    // There is no new version.

    @Test
    fun `without a newer version there is nothing to offer`() = test {
        for (versions in listOf(emptyList(), listOf("0.1.0"), listOf("0.0.9", "0.1.0"))) {
            gitHub.versions = versions
            clock.time += Duration.ofMinutes(2)
            assertNull(updates.check())
            val check = updates.lastCheck.first()!!
            assertEquals(clock.time, check.time)
            assertNull(check.newest)
        }
    }

    @Test
    fun `after the update the file is deleted`() = test {
        updates.loaded(newRelease())
        assertEquals(1, files().size)
        assertNull(backend.repository("0.2.0").check())
        assertEquals(emptyList<File>(), files())
    }

    // The file is a wrong one.

    @Test
    fun `a file with another checksum is deleted`() = test {
        val release = newRelease()
        gitHub.apk[123_456]++
        assertEquals(failed(UpdateProblem.WrongChecksum), updates.loaded(release))
        assertEquals(emptyList<File>(), files())
        // The next attempt loads all of it again.
        gitHub.apk[123_456]--
        assertTrue(updates.loaded(release) is UpdateFile.Ready)
        assertNull(gitHub.requests.last().headers["Range"])
    }

    @Test
    fun `a file of somebody else is deleted`() = test {
        val release = newRelease()
        val right = backend.downloaded!!
        val wrong = listOf(
            right.copy(certificates = setOf("somebody else")) to UpdateProblem.WrongSignature,
            right.copy(certificates = right.certificates + "somebody else") to UpdateProblem.WrongSignature,
            right.copy(certificates = emptySet()) to UpdateProblem.WrongSignature,
            right.copy(packageName = "another") to UpdateProblem.WrongApp,
            right.copy(versionName = "0.1.9") to UpdateProblem.WrongApp,
            right.copy(versionCode = 0) to UpdateProblem.WrongApp,
            null to UpdateProblem.WrongApp,
        )
        for ((identity, problem) in wrong) {
            backend.downloaded = identity
            assertEquals(failed(problem), updates.loaded(release), "$identity")
            assertEquals(emptyList<File>(), files())
        }
        backend.downloaded = right
        assertTrue(updates.loaded(release) is UpdateFile.Ready)
    }

    @Test
    fun `never more is stored than was promised`() = test {
        val release = newRelease()
        gitHub.apk += ByteArray(5_000_000)
        assertEquals(failed(UpdateProblem.WrongChecksum), updates.loaded(release))
        assertEquals(emptyList<File>(), files())
    }

    @Test
    fun `a checksum that is none stops everything`() = test {
        val release = newRelease()
        gitHub.checksum = "<html>"
        assertEquals(failed(UpdateProblem.UnreadableAnswer), updates.loaded(release))
        assertEquals(emptyList<File>(), files())
    }

    // The connection breaks.

    @Test
    fun `a broken connection keeps the result of the last check`() = test {
        val release = newRelease()
        val time = clock.time
        clock.time += Duration.ofDays(1)
        gitHub.isOffline = true
        assertEquals(UpdateProblem.NoConnection, updates.check())
        assertEquals(release, updates.lastCheck.first()!!.newest)
        assertEquals(time, updates.lastCheck.first()!!.time)
    }

    @Test
    fun `without a network a check fails, also a moment after the last one`() = test {
        val release = newRelease()
        val time = clock.time
        clock.time += Duration.ofSeconds(30)
        gitHub.isOffline = true
        assertEquals(UpdateProblem.NoConnection, updates.check())
        assertEquals(release, updates.lastCheck.first()!!.newest)
        assertEquals(time, updates.lastCheck.first()!!.time)
        assertEquals(1, gitHub.requests.size)
    }

    @Test
    fun `the last check is the time of the answer, not of the tap`() = test {
        newRelease()
        val time = clock.time
        clock.time += Duration.ofSeconds(30)
        assertNull(updates.check())
        assertEquals(time, updates.lastCheck.first()!!.time)
        assertEquals(1, gitHub.requests.size)
        clock.time += Duration.ofSeconds(30)
        assertNull(updates.check())
        assertEquals(clock.time, updates.lastCheck.first()!!.time)
        assertEquals(2, gitHub.requests.size)
    }

    @Test
    fun `a download goes on by itself after a short interruption`() = test {
        val release = newRelease()
        gitHub.breakFile(times = 2)
        assertTrue(updates.loaded(release) is UpdateFile.Ready)
        assertEquals(2, gitHub.requests.mapNotNull { it.headers["Range"] }.distinct().size)
    }

    @Test
    fun `a download goes on later after a long interruption`() = test {
        val release = newRelease()
        gitHub.breakFile(times = 4)
        assertEquals(failed(UpdateProblem.Interrupted), updates.loaded(release))
        val part = files().single().length()
        assertTrue(part in 1..<300_000, "$part")
        // Also when Android has closed the app in the meantime.
        assertTrue(backend.repository().loaded(release) is UpdateFile.Ready)
        assertEquals("bytes=$part-", gitHub.requests.last().headers["Range"])
    }

    @Test
    fun `without any connection the download says so, and whether it is the fault of the phone`() = test {
        val release = newRelease()
        gitHub.isOffline = true
        assertEquals(failed(UpdateProblem.NoConnection), updates.loaded(release))
        gitHub.isOffline = false
        // The phone has a network, but there is no way to GitHub.
        backend.server.close()
        assertEquals(failed(UpdateProblem.Unreachable), backend.repository().loaded(release))
    }

    @Test
    fun `a server that cannot continue starts again`() = test {
        val release = newRelease()
        gitHub.breakFile(times = 1)
        val file = gitHub.onFile
        // The whole file, whatever was asked for.
        gitHub.onFile = { file(null) }
        assertTrue(updates.loaded(release) is UpdateFile.Ready)
    }

    @Test
    fun `a part that does not fit to the file is thrown away`() = test {
        val release = newRelease()
        backend.updates.mkdirs()
        File(backend.updates, "${gitHub.checksum}.apk").writeBytes(ByteArray(1_000))
        gitHub.onFile = { range -> if (range == null) gitHub.file(null) else MockResponse(code = 416) }
        assertEquals(failed(UpdateProblem.SourceError), updates.loaded(release))
        assertTrue(updates.loaded(release) is UpdateFile.Ready)
    }

    // The answer is an error.

    @Test
    fun `404 has its own problem for the list and for the files`() = test {
        val release = newRelease()
        clock.time += Duration.ofMinutes(2)
        gitHub.failures += MockResponse(code = 404)
        assertEquals(UpdateProblem.NotFound, updates.check())
        gitHub.failures += MockResponse(code = 404)
        assertEquals(failed(UpdateProblem.NotFound), updates.loaded(release))
        assertEquals(release, updates.lastCheck.first()!!.newest)
    }

    @Test
    fun `403 and 429 pause all requests, and the automatic check stays silent`() = test {
        for (status in listOf(403, 429)) {
            clock.time += Duration.ofDays(1)
            gitHub.requests.clear()
            gitHub.failures += MockResponse(code = status)
            updates.checkIfDue()
            assertEquals(1, gitHub.requests.size)
            assertNull(updates.lastCheck.first())
            // When the user asks, there is an answer, but still no request.
            assertEquals(UpdateProblem.Paused, updates.check())
            assertEquals(1, gitHub.requests.size)
        }
        clock.time += Duration.ofDays(1)
        updates.checkIfDue()
        assertEquals("0.2.0", updates.lastCheck.first()!!.newest!!.version.toString())
    }

    @Test
    fun `403 and 429 are explained when the user loads the file`() = test {
        val release = newRelease()
        for (status in listOf(403, 429)) {
            clock.time += Duration.ofDays(1)
            gitHub.failures += MockResponse(code = status)
            assertEquals(failed(UpdateProblem.Paused), updates.loaded(release))
        }
    }

    @Test
    fun `other errors and answers`() = test {
        repeat(4) { gitHub.failures += MockResponse(code = 500) }
        assertEquals(UpdateProblem.SourceError, updates.check())
        gitHub.failures += MockResponse(body = "<html>")
        assertEquals(UpdateProblem.UnreadableAnswer, updates.check())
        assertNull(updates.lastCheck.first())
    }

    // The rest.

    @Test
    fun `the automatic check comes once a day at most`() = test {
        updates.checkIfDue()
        clock.time += Duration.ofHours(23)
        updates.checkIfDue()
        assertEquals(1, gitHub.requests.size)
        clock.time += Duration.ofHours(1)
        updates.checkIfDue()
        assertEquals(2, gitHub.requests.size)
        // A clock that was set back does not stop it for a long time.
        clock.time -= Duration.ofDays(300)
        updates.checkIfDue()
        assertEquals(3, gitHub.requests.size)
    }

    @Test
    fun `a cancelled download keeps its part`() = test {
        val release = newRelease()
        // The second half never comes.
        gitHub.onFile = { gitHub.file(it).newBuilder().onResponseBody(SocketEffect.Stall).build() }
        updates.load(release)
        updates.file.first { it is UpdateFile.Loading && it.loaded > 0 }
        updates.cancel()
        updates.file.first { it == UpdateFile.None }
        val part = files().single().length()
        assertTrue(part in 1..<300_000, "$part")

        gitHub.onFile = gitHub::file
        assertTrue(updates.loaded(release) is UpdateFile.Ready)
        assertEquals("bytes=$part-", gitHub.requests.last().headers["Range"])
    }

    @Test
    fun `a check does not disturb a download, and a newer version replaces the file`() = test {
        val release = newRelease()
        val gate = CountDownLatch(1)
        gitHub.onFile = { gate.await(); gitHub.file(it) }
        updates.load(release)
        clock.time += Duration.ofMinutes(2)
        gitHub.versions = listOf("0.3.0", "0.2.0")
        assertNull(updates.check())
        assertEquals(release, updates.lastCheck.first()!!.newest)
        // A second tap changes nothing, either.
        updates.load(release)
        gate.countDown()
        val old = (updates.file.first { it is UpdateFile.Ready } as UpdateFile.Ready).file
        // Its address and the file itself.
        assertEquals(2, gitHub.names.count { it == "weather-v0.2.0.apk" })

        gitHub.apk = Random(2).nextBytes(100_000)
        gitHub.checksum = gitHub.apk.sha256()
        backend.downloaded = backend.downloaded!!.copy(versionName = "0.3.0", versionCode = 3)
        clock.time += Duration.ofMinutes(2)
        val next = newRelease()
        assertEquals("0.3.0", next.version.toString())
        assertEquals(UpdateFile.None, updates.file.value)
        assertArrayEquals(gitHub.apk, (updates.loaded(next) as UpdateFile.Ready).file.readBytes())
        assertFalse(old.exists())
        assertEquals(1, files().size)
    }

    @Test
    fun `a phone without space says so before it loads anything`() = test {
        val release = newRelease()
        val huge = release.copy(apk = release.apk.copy(size = 1L shl 60))
        assertEquals(failed(UpdateProblem.NoSpace), updates.loaded(huge))
        assertEquals(0, gitHub.names.count { it == "weather-v0.2.0.apk" })
    }

    @Test
    fun `Android may delete the file at any time`() = test {
        val release = newRelease()
        (updates.loaded(release) as UpdateFile.Ready).file.delete()
        assertTrue((updates.loaded(release) as UpdateFile.Ready).file.exists())
    }
}
