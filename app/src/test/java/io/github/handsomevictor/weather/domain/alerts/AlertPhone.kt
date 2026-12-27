package io.github.handsomevictor.weather.domain.alerts

import java.time.Duration
import java.time.Instant

internal val WIND = AlertKey("someone", "29", Phenomenon.Wind)
internal val RAIN = AlertKey("someone", "29", Phenomenon.Rain)

/** The hours go on after 24, into the next days. */
internal fun at(hour: Int): Instant = Instant.parse("2026-12-22T00:00:00Z").plus(Duration.ofHours(hour.toLong()))

internal fun alert(key: AlertKey, level: AlertLevel, from: Int, to: Int, published: Int = 13) = Alert(
    key = key,
    level = level,
    areaName = "Finistère",
    start = at(from),
    end = at(to),
    sourceTime = at(published),
    issuerName = "Someone",
)

internal fun wind(level: AlertLevel, from: Int, to: Int, published: Int = 13) = alert(WIND, level, from, to, published)

internal fun rain(level: AlertLevel, from: Int, to: Int, published: Int = 13) = alert(RAIN, level, from, to, published)

/** The source says that this alert is not in force. */
internal fun cleared(key: AlertKey, hour: Int) = AlertReport(ended = mapOf(key to at(hour)))

/** An empty answer, or none at all. */
internal fun nothing() = AlertReport()

/** Stands for the app: applies the rules, does to the notifications what has to be done, and writes it down. */
internal class AlertPhone {
    data class Done(val action: AlertAction, val alert: Alert)

    var minimum: AlertLevel? = AlertLevel.Orange
    var now: Instant = at(13)
    var hour: Int
        get() = Duration.between(at(0), now).toHours().toInt()
        set(value) {
            now = at(value)
        }

    /** The app is killed each time after it has saved and before it can show anything. */
    var isDead = false
    var states = emptyList<AlertState>()
        private set
    private val done = mutableListOf<Done>()

    fun receives(vararg alerts: Alert) = receives(AlertReport(alerts.toList()))

    fun receives(report: AlertReport): List<AlertChange> {
        val update = updateAlerts(states, report, now) { minimum }
        states = if (isDead) update.states else update.states.map(::show)
        return update.changes
    }

    private fun show(state: AlertState): AlertState {
        val action = state.action ?: return state
        done += Done(action, state.alert)
        return state.done(action, state.alert)
    }

    fun state(key: AlertKey = WIND) = states.single { it.alert.key == key }

    fun takeDone(): List<Done> = done.toList().also { done.clear() }

    fun takeActions(): List<AlertAction> = takeDone().map { it.action }
}
