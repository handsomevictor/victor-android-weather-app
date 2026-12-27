package io.github.handsomevictor.weather.domain.alerts

/**
 * How the alerts reach the phone. Asking the sources again and again is the first way. A server that pushes them would be the
 * second one, see docs/06-notifications.md.
 */
interface AlertTransport {
    /** Safe to call again. */
    fun start()

    fun stop()
}
