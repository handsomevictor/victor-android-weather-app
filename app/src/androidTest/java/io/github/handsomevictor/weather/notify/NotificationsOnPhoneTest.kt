package io.github.handsomevictor.weather.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.service.notification.StatusBarNotification
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.WeatherDatabase
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.LimiterState
import io.github.handsomevictor.weather.data.remote.LimiterStore
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.data.remote.cap.CapAlerts
import io.github.handsomevictor.weather.data.remote.cap.PublicAlertServer
import io.github.handsomevictor.weather.data.remote.vigilance.VigilanceApi
import io.github.handsomevictor.weather.data.remote.vigilance.VigilanceArchive
import io.github.handsomevictor.weather.data.repo.AlertFailure
import io.github.handsomevictor.weather.data.repo.AlertRepository
import io.github.handsomevictor.weather.data.repo.AlertSettings
import io.github.handsomevictor.weather.data.repo.CheckOutcome
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.CollectedAlerts
import io.github.handsomevictor.weather.data.repo.FrenchBulletins
import io.github.handsomevictor.weather.data.repo.MeteoFranceAccess
import io.github.handsomevictor.weather.data.repo.OfficialAlerts
import io.github.handsomevictor.weather.data.repo.PendingNotification
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.FrenchZones
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Real bulletins of Météo-France, moved to today, up to the notifications that Android really shows. */
@RunWith(AndroidJUnit4::class)
class NotificationsOnPhoneTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val archive = Bulletins()
    private val clock = TestClock()
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val settingsFile = File(context.cacheDir, "test-alerts.preferences_pb")
    private val database = Room.inMemoryDatabaseBuilder<WeatherDatabase>(context).setDriver(AndroidSQLiteDriver()).build()
    private val store = PreferenceDataStoreFactory.create(scope = scope) { settingsFile }
    private val settings = AlertSettings(store)
    private val bastia = Place(1, false, "Bastia", null, null, "FR", "Europe/Paris", GridPoint.of(42.70, 9.45))
    private val nimes = Place(2, false, "Nîmes", null, null, "FR", "Europe/Paris", GridPoint.of(43.84, 4.36))

    /** The time when the notification with this tag was posted, as of the last [step]. */
    private var posted = emptyMap<String, Long>()

    /** A new one is like the app after a restart: only the tables and the settings are still there. */
    private fun alerts(vararg places: Place): AlertRepository {
        val json = Json { ignoreUnknownKeys = true }
        val limiter = RequestLimiter(KeptInMemory(), perMinute = 1_000, perDay = 10_000, now = clock::millis, uptime = clock::millis)
        val http = LimitedHttp(OkHttpClient.Builder().addInterceptor(archive).build(), limiter, clock::millis, clock::millis)
        val zones = FrenchZones { context.assets.open("alert-zones-france.txt").bufferedReader().use { it.readText() } }
        val dao = database.alerts()
        val url = "https://archive.example/".toHttpUrl()
        val bulletins = FrenchBulletins(
            VigilanceArchive(http, url, url, json, clock), VigilanceApi(http, url, json), key = { null }, MeteoFranceAccess(store),
            dao, json, clock,
        )
        val collected = CollectedAlerts(PublicAlertServer(http, url, json), CapAlerts(zones), dao, json, clock, hasNetwork = { true })
        return OfficialAlerts(dao, flowOf(places.toList()), settings, bulletins, collected, zones, json, clock, Dispatchers.Default)
    }

    @Before
    fun allow() {
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        manager.cancelAll()
        waitFor(0)
        runBlocking { settings.setOn(true) }
    }

    @After
    fun cleanUp() {
        manager.cancelAll()
        database.close()
        scope.cancel()
        settingsFile.delete()
    }

    /** Android shows and removes notifications a moment later. It also adds a summary of its own for alerts of several places. */
    private fun waitFor(count: Int): List<StatusBarNotification> {
        val end = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (true) {
            val shown = manager.activeNotifications.filter { it.notification.group?.startsWith("alerts.place.") == true }
            if (shown.size == count) return shown
            check(System.nanoTime() < end) { "Expected $count: $shown" }
            Thread.sleep(50)
        }
    }

    private val StatusBarNotification.isSummary get() = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
    private val Notification.sounds
        get() = groupAlertBehavior == Notification.GROUP_ALERT_ALL && flags and Notification.FLAG_ONLY_ALERT_ONCE == 0

    /**
     * One check of the app after a restart. Returns the channel of every alert that is shown now, with a "!" when it is
     * posted anew and makes itself heard.
     *
     * @param isKilled right after it has changed the notifications, before it can write that down.
     */
    private fun step(time: String, vararg places: Place, count: Int = places.size, isKilled: Boolean = false): Map<String, String> {
        clock.time = Instant.parse("${archive.today}T$time")
        runBlocking {
            val alerts = alerts(*places).let { if (isKilled) killedBeforeSaving(it) else it }
            assertTrue(alerts.check(CheckReason.Periodic) !is CheckOutcome.Failed)
            alerts.expire()
            AlertNotifier(context, alerts, clock).post()
        }
        // A changed notification has the same key, so there is nothing to wait for.
        Thread.sleep(1_500)
        val shown = waitFor(count).filter { !it.isSummary }
        val before = posted
        posted = shown.associate { it.tag to it.postTime }
        return shown.associate {
            val sounds = it.postTime != before[it.tag] && it.notification.sounds
            it.tag to it.notification.channelId + if (sounds) "!" else ""
        }
    }

    @Test
    fun aWholeStormFromTheFirstBulletinToTheEnd() {
        val (rain, flood) = "meteofrance|2B|Rain" to "meteofrance|30|Flood"
        // Made up: some hours before the first real bulletin the rain is still orange.
        archive.publish("100145", "map_2026-10-20_1401.json") {
            it.replace("color_id\":4", "color_id\":3").replace("T14:01:48Z", "T10:01:48Z")
        }
        assertEquals(mapOf(rain to "alerts.orange!", flood to "alerts.orange!"), step("10:05:00Z", bastia, nimes))
        val keys = waitFor(2).map { it.key }.toSet()
        val firstTimes = posted
        assertEquals(mapOf(rain to "alerts.orange", flood to "alerts.orange"), step("10:35:00Z", bastia, nimes))
        assertEquals("nothing is posted again", firstTimes, posted)

        archive.publish("140145", "map_2026-10-20_1401.json")
        assertEquals(mapOf(rain to "alerts.red!", flood to "alerts.orange"), step("14:05:00Z", bastia, nimes))
        archive.publish("170850", "map_2026-10-20_1708.json")
        assertEquals(mapOf(rain to "alerts.orange", flood to "alerts.orange"), step("17:12:00Z", bastia, nimes))
        archive.publish("200110", "map_2026-10-20_2001.json")
        assertEquals(mapOf(rain to "alerts.yellow", flood to "alerts.orange"), step("20:05:00Z", bastia, nimes))
        assertEquals(keys, waitFor(2).map { it.key }.toSet())

        archive.publish("210110", "map_2026-10-20_2001.json") {
            it.replace(Regex("""color_id":\d"""), "color_id\":1").replace("T20:01:13Z", "T21:01:10Z")
        }
        assertEquals(emptyMap<String, String>(), step("21:05:00Z", bastia, nimes, count = 0))
    }

    /** The yellow part is below the minimum of the user, so it has no notification. */
    @Test
    fun anAlertThatRisesAgainAfterTheEndOfItsOrangePartIsHeard() {
        val rain = "meteofrance|2B|Rain"
        archive.publishRain("10:01", color = 3, until = "14:00")
        assertEquals(mapOf(rain to "alerts.orange!"), step("10:05:00Z", bastia))
        assertEquals(emptyMap<String, String>(), step("14:00:00Z", bastia, count = 0))
        archive.publishRain("14:01", color = 2, until = "20:00")
        assertEquals(emptyMap<String, String>(), step("14:05:00Z", bastia, count = 0))
        archive.publishRain("15:01", color = 3, until = "20:00")
        assertEquals(mapOf(rain to "alerts.orange!"), step("15:05:00Z", bastia))
        assertEquals(mapOf(rain to "alerts.orange"), step("15:35:00Z", bastia))
    }

    @Test
    fun severalAlertsOfOnePlaceHaveOneSummary() {
        runBlocking { settings.setMinimumLevel(AlertLevel.Yellow) }
        archive.publish("140145", "map_2026-10-20_1401.json")
        // Rain, thunderstorms, a flood and, tomorrow, wind.
        assertEquals(4, step("14:05:00Z", bastia, count = 5).size)
        val shown = waitFor(5)
        assertEquals(1, shown.count { it.isSummary })
        assertEquals(1, shown.map { it.groupKey }.toSet().size)
        runBlocking { settings.setOn(false) }
        assertEquals(emptyMap<String, String>(), step("14:35:00Z", bastia, count = 0))
    }

    @Test
    fun anAppThatWasKilledAfterShowingDoesNotShowItAgain() = runBlocking {
        archive.publish("140145", "map_2026-10-20_1401.json")
        clock.time = Instant.parse("${archive.today}T14:05:00Z")
        val killed = killedBeforeSaving(alerts(bastia))
        killed.check(CheckReason.Periodic)
        AlertNotifier(context, killed, clock).post()
        val before = waitFor(1).single().postTime
        Thread.sleep(1_000)
        AlertNotifier(context, alerts(bastia), clock).post()
        Thread.sleep(1_000)
        assertEquals(before, waitFor(1).single().postTime)
        assertEquals(emptyList<PendingNotification>(), alerts(bastia).pending())
    }

    @Test
    fun anAppThatIsKilledAfterEveryChangeStillPutsThePhoneRight() {
        val rain = "meteofrance|2B|Rain"
        archive.publish("140145", "map_2026-10-20_1401.json")
        assertEquals(mapOf(rain to "alerts.red!"), step("14:05:00Z", bastia, isKilled = true))
        archive.publish("150110", "map_2026-10-20_1401.json") {
            it.replace(Regex("color_id\":\\d"), "color_id\":1").replace("T14:01:48Z", "T15:01:10Z")
        }
        assertEquals("nothing stays", emptyMap<String, String>(), step("15:05:00Z", bastia, count = 0, isKilled = true))
        archive.publish("160110", "map_2026-10-20_1401.json") { it.replace("T14:01:48Z", "T16:01:10Z") }
        assertEquals("nothing is lost", mapOf(rain to "alerts.red!"), step("16:05:00Z", bastia, isKilled = true))
        assertEquals("nothing sounds twice", mapOf(rain to "alerts.red"), step("16:35:00Z", bastia))
    }

    @Test
    fun anAlertThatIsWeeksOldIsStillShown() = runBlocking {
        val issued = archive.today.minusDays(20)
        archive.publish("140145", "map_2026-10-20_1401.json") { it.replace("${archive.today}T14:01:48Z", "${issued}T14:01:48Z") }
        clock.time = Instant.parse("${archive.today}T14:05:00Z")
        val alerts = alerts(bastia)
        // The app looks for a newer bulletin, but until then this one counts.
        assertEquals(CheckOutcome.Failed(AlertFailure.TooOld), alerts.check(CheckReason.Periodic))
        AlertNotifier(context, alerts, clock).post()
        assertEquals("meteofrance|2B|Rain", waitFor(1).single().tag)
    }

    @Test
    fun theChannelsHaveTheRightImportance() {
        runBlocking { AlertNotifier(context, alerts(), clock).post() }
        val importance = manager.notificationChannels.associate { it.id to it.importance }
        assertEquals(NotificationManager.IMPORTANCE_HIGH, importance["alerts.red"])
        assertEquals(NotificationManager.IMPORTANCE_HIGH, importance["alerts.orange"])
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, importance["alerts.yellow"])
    }
}

private fun killedBeforeSaving(alerts: AlertRepository) = object : AlertRepository by alerts {
    override suspend fun confirm(notification: PendingNotification, isShown: Boolean) = Unit
}

private class TestClock : Clock() {
    var time: Instant = Instant.now()
    override fun instant() = time
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?) = this
}

private class KeptInMemory : LimiterStore {
    private var state = LimiterState()
    override suspend fun load() = state
    override suspend fun save(state: LimiterState) {
        this.state = state
    }
}

/** Answers like the archive of data.gouv.fr, without a network. */
private class Bulletins : Interceptor {
    val today: LocalDate = LocalDate.now(ZoneOffset.UTC)

    /** By their path. */
    private val files = mutableMapOf<String, String>()

    /** @param time of the folder, as in "140145". */
    fun publish(time: String, name: String, change: (String) -> String = { it }) {
        var text = InstrumentationRegistry.getInstrumentation().context.assets.open(name).bufferedReader().use { it.readText() }
        for (day in 0L..2L) text = text.replace("${LocalDate.of(2026, 10, 20).plusDays(day)}T", "${today.plusDays(day)}T")
        files["$FOLDER${folderOf(today)}/$time/CDP_CARTE_EXTERNE.json"] = change(text)
    }

    /** Made up: only rain in Haute-Corse, from the hour of [time] on. */
    fun publishRain(time: String, color: Int, until: String) {
        val (start, end) = "${today}T${time.take(2)}:00:00Z" to "${today}T$until:00Z"
        val part = """{"begin_time":"$start","end_time":"$end","color_id":$color}"""
        val rain = """{"phenomenon_id":"2","phenomenon_max_color_id":$color,"timelaps_items":[$part]}"""
        val area = """{"domain_id":"2B","max_color_id":$color,"phenomenon_items":[$rain]}"""
        val period = """{"begin_validity_time":"$start","end_validity_time":"$end","timelaps":{"domain_ids":[$area]}}"""
        files["$FOLDER${folderOf(today)}/${time.replace(":", "")}00/CDP_CARTE_EXTERNE.json"] =
            """{"product":{"update_time":"${today}T$time:00Z","periods":[$period]}}"""
    }

    private fun folderOf(day: LocalDate) = day.toString().replace('-', '/')

    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        val prefix = url.queryParameter("prefix")
        val body = when (prefix) {
            null -> files[url.encodedPath.removePrefix("/")]
            else -> files.keys.filter { it.startsWith(prefix) }
                .joinToString("", "<List><Prefix>$prefix</Prefix>", "</List>") { "<Prefix>${it.substringBeforeLast('/')}/</Prefix>" }
        }
        return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_2)
            .code(if (body == null) 404 else 200).message("").body(body.orEmpty().toResponseBody()).build()
    }

    private companion object {
        const val FOLDER = "data/vigilance/metropole/"
    }
}
