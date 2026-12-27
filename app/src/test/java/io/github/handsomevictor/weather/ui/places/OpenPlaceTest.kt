package io.github.handsomevictor.weather.ui.places

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** How long the search waits for the page of a new place. The time is not that of the computer. */
@OptIn(ExperimentalCoroutinesApi::class)
class OpenPlaceTest {
    private val open = OpenPlace()

    private suspend fun TestScope.waitedFor(key: Long): Long {
        val before = currentTime
        open.awaitPage(key)
        return currentTime - before
    }

    @Test
    fun `it waits until the page is ready`() = runTest {
        open.onReady(1)
        launch { delay(300); open.onReady(2); delay(300); open.onReady(3) }
        assertEquals(600, waitedFor(3))
        assertEquals(0, waitedFor(3))
    }

    @Test
    fun `it does not wait for ever, and not at all without a weather page`() = runTest {
        open.onReady(1)
        assertEquals(1_000, waitedFor(2))
        open.onReady(null)
        assertEquals(0, waitedFor(2))
    }
}
