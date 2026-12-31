package io.github.handsomevictor.weather.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OnlyOnceTest {
    private val onlyOnce = OnlyOnce()
    private val done = mutableMapOf<String, Int>()
    private var works = 0

    private suspend fun ask(key: String): Int = onlyOnce.run(key) {
        done[key] ?: run {
            val number = ++works
            delay(100)
            number.also { done[key] = it }
        }
    }

    @Test
    fun `who asks at the same time gets the same answer, and other things do not wait`() = runTest {
        assertEquals(listOf(1, 1, 1, 2), listOf("a", "a", "a", "b").map { async { ask(it) } }.awaitAll())
        assertEquals(100, currentTime)
    }

    @Test
    fun `when the first one gives up, another one does the work, and still only one`() = runTest {
        val first = launch { ask("a") }
        val others = List(2) { async { ask("a") } }
        delay(50)
        // A third one leaves while it waits.
        val third = launch { ask("a") }
        runCurrent()
        third.cancel()
        first.cancel()
        runCurrent()
        val late = async { ask("a") }
        assertEquals(listOf(2, 2, 2), (others + late).awaitAll())
        assertEquals(150, currentTime)
    }
}
