package io.github.handsomevictor.weather.guard

import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import org.junit.platform.engine.TestExecutionResult
import org.junit.platform.launcher.TestExecutionListener
import org.junit.platform.launcher.TestIdentifier

/**
 * A test that never ends would stop CI without a word. This says which one it was and what all threads did, and ends the process.
 * No test takes longer than a minute, also on a slow computer.
 */
class TimeLimit : TestExecutionListener {
    private val clock = Executors.newSingleThreadScheduledExecutor { Thread(it, "time limit of the tests").apply { isDaemon = true } }
    private var alarm: Future<*>? = null

    override fun executionStarted(test: TestIdentifier) {
        if (test.isTest) alarm = clock.schedule({ giveUp(test) }, MINUTES, TimeUnit.MINUTES)
    }

    override fun executionFinished(test: TestIdentifier, result: TestExecutionResult) {
        if (test.isTest) alarm?.cancel(false)
    }

    private fun giveUp(test: TestIdentifier) {
        val name = test.source.map { it.toString() }.orElse(test.displayName)
        writeToLog("\nTHIS TEST DOES NOT END, it runs for $MINUTES minutes: $name\n")
        val (own, others) = Thread.getAllStackTraces().entries
            .partition { (thread, stack) -> thread != Thread.currentThread() && stack.any { "handsomevictor" in it.className } }
        for ((thread, stack) in own + others) writeToLog("$thread\n${stack.joinToString("") { "    at $it\n" }}")
        Runtime.getRuntime().halt(1)
    }

    private companion object {
        const val MINUTES = 10L
    }
}
