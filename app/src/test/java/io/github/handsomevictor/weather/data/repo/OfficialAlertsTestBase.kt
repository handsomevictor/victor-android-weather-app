package io.github.handsomevictor.weather.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.AlertDao
import io.github.handsomevictor.weather.data.local.AlertDetectionRow
import io.github.handsomevictor.weather.data.local.AlertLogRow
import io.github.handsomevictor.weather.data.local.AlertMatchRow
import io.github.handsomevictor.weather.data.local.AlertRow
import io.github.handsomevictor.weather.data.local.PlacePosition
import io.github.handsomevictor.weather.data.local.PlaceRow
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.MemoryLimiterStore
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.data.remote.cap.CapAlerts
import io.github.handsomevictor.weather.data.remote.cap.PublicAlertServer
import io.github.handsomevictor.weather.data.remote.vigilance.VigilanceApi
import io.github.handsomevictor.weather.data.remote.vigilance.VigilanceArchive
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.testJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import java.util.Collections
import kotlin.time.Duration.Companion.milliseconds

/** The whole way of an alert: from the servers through the real tables to the notifications of a phone. */
abstract class OfficialAlertsTestBase : RepositoryTestBase() {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private lateinit var store: DataStore<Preferences>
    internal val servers = AlertServers()
    internal val phone = Notifications()
    protected lateinit var alertSettings: AlertSettings
    protected lateinit var keyAccess: MeteoFranceAccess
    protected lateinit var alerts: OfficialAlerts

    /** The phone has no connection. */
    protected var isOffline = false

    /** What happens to the requests that cannot be answered, although the phone has a network. */
    protected enum class Trouble { TimesOut, NeverEnds }

    protected var trouble: (HttpUrl) -> Trouble? = { null }

    /** Every attempt, also when nothing has reached the server. */
    protected val attempts: MutableList<HttpUrl> = Collections.synchronizedList(mutableListOf())

    /** What the user does after the app has compared and before it saves. */
    protected var beforeSaving: suspend () -> Unit = {}

    @Before
    fun startAlerts() {
        server.dispatcher = servers
        store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "alerts.preferences_pb") }
        alertSettings = AlertSettings(store)
        keyAccess = MeteoFranceAccess(store)
        restart()
    }

    @After
    fun stopAlerts() = end(scope)

    /** The app starts again: only the tables and the settings are still there. */
    protected fun restart(patience: Duration = Duration.ofMinutes(5)) {
        val now = { clock.time.toEpochMilli() }
        val limiter = RequestLimiter(MemoryLimiterStore(), perMinute = 1_000, perDay = 10_000, now = now, uptime = now)
        val client = OkHttpClient.Builder().addInterceptor {
            attempts += it.request().url
            if (isOffline) throw UnknownHostException()
            when (trouble(it.request().url)) {
                Trouble.TimesOut -> throw SocketTimeoutException()
                Trouble.NeverEnds -> {
                    while (!it.call().isCanceled()) Thread.sleep(5)
                    throw IOException("Nobody waits any more")
                }
                null -> it.proceed(it.request())
            }
        }.build()
        val http = LimitedHttp(client, limiter, now, now, firstPause = 1.milliseconds, hasNetwork = { !isOffline })
        val real = database.alerts()
        val dao = object : AlertDao by real {
            override suspend fun save(
                before: List<PlacePosition>,
                alerts: List<AlertRow>?,
                matches: List<AlertMatchRow>?,
                zones: Map<Long, String>,
                check: AlertLogRow?,
                detections: List<AlertDetectionRow>,
            ): Long? {
                beforeSaving()
                return real.save(before, alerts, matches, zones, check, detections)
            }
        }
        val archive = VigilanceArchive(http, server.url("/store/"), server.url("/"), testJson, clock)
        val api = VigilanceApi(http, server.url("/"), testJson)
        val publicServer = PublicAlertServer(http, server.url("/"), testJson)
        alerts = OfficialAlerts(
            dao, places.all, alertSettings,
            FrenchBulletins(archive, api, { key }, keyAccess, dao, testJson, clock),
            CollectedAlerts(publicServer, CapAlerts(realZones), dao, testJson, clock, { !isOffline }, patience),
            realZones, testJson, clock, Dispatchers.Default,
        )
    }

    protected fun at(time: String) {
        clock.time = Instant.parse(time)
    }

    protected suspend fun later(minutes: Long, reason: CheckReason = CheckReason.Periodic): CheckOutcome {
        clock.time += Duration.ofMinutes(minutes)
        return alerts.check(reason)
    }

    /** @param point two decimals, as in "48.86,2.35". */
    protected suspend fun add(name: String, point: String, country: String? = "FR", isCurrentLocation: Boolean = false): Place {
        val row = PlaceRow(
            isCurrentLocation = isCurrentLocation, name = name, region = null, country = null, countryCode = country,
            timezone = "Europe/Paris", gridId = GridPoint.parse(point).id, sortOrder = places.all.first().size, updatedAt = 0,
        )
        database.places().put(row)
        return places.all.first().single { it.name == name }
    }

    /** Does what the app does after every check. Returns what was heard, as in "Rain Red Bastia". */
    protected suspend fun post(): Set<String> {
        phone.keepOnly(database.alerts().alerts().map { it.id }.toSet())
        for (item in alerts.pending()) {
            phone.show(item)
            alerts.confirm(item, isShown = item.alert.id in phone.shown)
        }
        return phone.takeSounds().map { it.words() }.toSet()
    }

    protected fun shown(): Set<String> = phone.shown.values.map { it.words() }.toSet()

    private fun PendingNotification.words() = "${alert.key.phenomenon} ${alert.level} ${places.joinToString("+") { it.name }}"
}
