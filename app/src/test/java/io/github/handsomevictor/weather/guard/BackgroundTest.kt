package io.github.handsomevictor.weather.guard

import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The guard is called after this test too, as after every test. It must find nothing then. */
class BackgroundTest {
    private val scope = CoroutineScope(Dispatchers.Default + Job())

    @Test
    fun `an exception that nobody has caught belongs to the test that is over`() {
        scope.launch { error("the database is closed") }
        val found = assertThrows(AssertionError::class.java) { assertBackgroundIsQuiet() }
        assertTrue("the database is closed" in found.message!!, found.message)
        // It is not told twice, and the next test does not hear of it.
        assertBackgroundIsQuiet()
        runTest { }
    }

    @Test
    fun `work that goes on after the test is found`() {
        val gate = CountDownLatch(1)
        scope.launch { gate.await() }
        val found = assertThrows(AssertionError::class.java) { assertBackgroundIsQuiet(patience = 100.milliseconds) }
        assertTrue("CountDownLatch.await" in found.message!!, found.message)
        gate.countDown()
    }

    @Test
    fun `work that ends soon is waited for`() {
        var isOver = false
        scope.launch(Dispatchers.IO) {
            Thread.sleep(100)
            isOver = true
        }
        assertBackgroundIsQuiet(patience = 20.seconds)
        assertTrue(isOver)
    }
}
