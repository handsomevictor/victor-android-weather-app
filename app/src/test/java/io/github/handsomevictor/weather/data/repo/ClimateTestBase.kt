package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.MemoryLimiterStore
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.climate.dayOfYear
import io.github.handsomevictor.weather.testJson
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.cos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Before

/** A source of history that answers for every range of days. */
abstract class ClimateTestBase : RepositoryTestBase() {
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    protected val climates by lazy { climateRepository() }

    /** A new one is what the app has after a restart. */
    protected fun climateRepository(): ClimateRepository {
        val now = { clock.time.toEpochMilli() }
        val years = RequestLimiter(MemoryLimiterStore(), perMinute = 20, perDay = 300, now = now, uptime = now)
        val url = server.url("/")
        return ClimateRepository(database.climate(), http, years, url, url, testJson, clock, scope, Dispatchers.Default)
    }

    /** "2025-01-01..2025-12-31", or "past 5" for the forecast API. In the order of the requests. */
    protected val asked = CopyOnWriteArrayList<String>()

    /** Answers that are not the normal ones, by the same text as in [asked]. */
    protected val otherAnswers = ConcurrentHashMap<String, MockResponse>()

    /** A request in here waits until its latch is open. */
    protected val held = ConcurrentHashMap<String, CountDownLatch>()
    private val running = AtomicInteger()
    protected val mostAtOnce = AtomicInteger()

    protected fun place(name: String, point: GridPoint = eiffelTower, timezone: String = "Europe/Paris") =
        Place(0, false, name, null, null, null, timezone, point)

    @Before
    fun answerHistory() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.url
                val past = url.queryParameter("past_days")
                val today = clock.time.atZone(clock.zone).toLocalDate()
                val from = url.queryParameter("start_date")?.let(LocalDate::parse) ?: today.minusDays(past!!.toLong())
                val to = url.queryParameter("end_date")?.let(LocalDate::parse) ?: today
                val name = if (past == null) "$from..$to" else "past $past"
                asked += name
                mostAtOnce.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                try {
                    held[name]?.await(10, TimeUnit.SECONDS)
                } finally {
                    running.decrementAndGet()
                }
                return otherAnswers[name] ?: MockResponse(body = history(from, to))
            }
        }
    }

    @After
    fun stopDownloads() = end(scope)

    /** Until everything that was started in [scope] is over, also what does nothing. */
    protected suspend fun downloadsEnd() = scope.coroutineContext.job.children.toList().joinAll()

    /** The download of this place has ended, in one way or another. */
    protected suspend fun ClimateRepository.waitFor(place: Place, state: (HistoryDownload?) -> Boolean) {
        withTimeout(10_000) { downloads.first { state(it[place.point.id]) } }
    }

    companion object {
        /** An answer of the source. The coldest day is in January, and it rains on every third day. @param missing days without values. */
        fun history(from: LocalDate, to: LocalDate, missing: Set<LocalDate> = emptySet(), warmer: Double = 0.0): String {
            val offset = 3_600
            val days = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.toList()
            fun values(value: (LocalDate) -> Double) =
                days.joinToString(",", "[", "]") { if (it in missing) "null" else "%.2f".format(Locale.ROOT, value(it)) }
            fun mean(day: LocalDate) = 11 + warmer + day.year % 3 - 8 * cos((dayOfYear(day) - 14) / 366.0 * 2 * PI)
            val hours = days.flatMap { day -> (0..23).map { day.toEpochDay() * 86_400 - offset + it * 3_600 } }
            return """{"latitude":48.86,"longitude":2.29,"utc_offset_seconds":$offset,"timezone":"Europe/Paris",
                "daily":{"time":${days.map { it.toEpochDay() * 86_400 - offset }},
                "temperature_2m_max":${values { mean(it) + 4 }},"temperature_2m_min":${values { mean(it) - 4 }},
                "temperature_2m_mean":${values(::mean)},
                "precipitation_sum":${values { if (it.dayOfMonth % 3 == 0) 5.0 else 0.2 }},"snowfall_sum":${values { 0.0 }},
                "wind_gusts_10m_max":${values { 30.0 + it.dayOfMonth }},
                "sunshine_duration":${values { 9_000.0 }},"daylight_duration":${values { 30_000.0 }}},
                "hourly":{"time":$hours,"snow_depth":${hours.map { "0.00" }}}}"""
        }
    }
}
