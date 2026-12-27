package io.github.handsomevictor.weather.guard

import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineExceptionHandler

/** Notes every exception of a coroutine that nobody has caught. The coroutines find it through META-INF/services. */
class UncaughtExceptions : AbstractCoroutineContextElement(CoroutineExceptionHandler), CoroutineExceptionHandler {
    override fun handleException(context: CoroutineContext, exception: Throwable) {
        noted += "$context\n${exception.stackTraceToString()}"
    }

    companion object {
        private val noted = ConcurrentLinkedQueue<String>()

        fun take(): List<String> = generateSequence(noted::poll).toList()
    }
}
