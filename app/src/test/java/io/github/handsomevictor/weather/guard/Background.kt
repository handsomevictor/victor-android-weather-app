package io.github.handsomevictor.weather.guard

import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import org.robolectric.Shadows.shadowOf
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val PATIENCE = 10.seconds

/**
 * Ends what a test has started in the background, and waits until it is over. A query that still runs when the database is closed fails.
 *
 * @param meanwhile some of it ends on the main thread, which is the one that waits here.
 */
fun end(scopes: Collection<CoroutineScope>, meanwhile: () -> Unit = { shadowOf(Looper.getMainLooper()).idle() }) {
    val jobs = scopes.map { it.coroutineContext.job }
    jobs.forEach { it.cancel() }
    val latest = System.nanoTime() + PATIENCE.inWholeNanoseconds
    while (jobs.any { !it.isCompleted }) {
        check(System.nanoTime() < latest) { "This does not end: ${jobs.filter { !it.isCompleted }}" }
        meanwhile()
        Thread.sleep(1)
    }
}

/**
 * Waits until no thread works for the app any more, and fails when something has failed there. What a test has started belongs to
 * that test: without this, the exception comes up in some later test that has nothing to do with it.
 *
 * It does not see a coroutine that sleeps. One that wakes up after its test has to be ended by that test, see [end].
 */
fun assertBackgroundIsQuiet(patience: Duration = PATIENCE) {
    val latest = System.nanoTime() + patience.inWholeNanoseconds
    // Between two threads, a coroutine belongs to none of them. So one look is not enough.
    var quietLooks = 0
    while (quietLooks < 3) {
        val working = workingThreads()
        quietLooks = if (working.isEmpty()) quietLooks + 1 else 0
        if (System.nanoTime() > latest) throw AssertionError("The test is over, but this goes on:\n" + working.joinToString("\n"))
        Thread.sleep(2)
    }
    val failures = UncaughtExceptions.take()
    if (failures.isEmpty()) return
    // The library for tests of coroutines has noted it too, and would tell the next test that uses it.
    runCatching { runTest {} }
    throw AssertionError("This has failed in the background of this test:\n" + failures.joinToString("\n"))
}

private fun workingThreads(): List<String> = Thread.getAllStackTraces()
    .filter { (thread, stack) -> thread != Thread.currentThread() && stack.any { it.runsForTheApp() } }
    .map { (thread, stack) -> "$thread\n" + stack.joinToString("\n") { "    at $it" } }

private fun StackTraceElement.runsForTheApp() = className == "kotlinx.coroutines.DispatchedTask" || className.startsWith("androidx.room")
