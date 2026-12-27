package io.github.handsomevictor.weather.work

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.handsomevictor.weather.core.RefreshInterval
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.ui.widgets.WidgetSettingsViewModel
import io.github.handsomevictor.weather.widget.WidgetKind
import io.github.handsomevictor.weather.widget.Widgets
import io.github.handsomevictor.weather.widget.bindWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.util.TimeZone

/** What WorkManager plans after a tap on an option of the widget page. */
@RunWith(RobolectricTestRunner::class)
class RefreshIntervalTest : RepositoryTestBase() {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zone = TimeZone.getDefault()
    private val work by lazy { WorkManager.getInstance(context) }
    private val settings = Settings(context.settings)
    private val widgets by lazy { Widgets(context, places, weather, database.refreshLog(), settings, clock) }
    private val schedule by lazy { WidgetSchedule(work, clock, settings) }
    private val refresher by lazy { WidgetRefresher(context, places, weather, database.refreshLog(), widgets, schedule, clock) }
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val model by lazy {
        WidgetSettingsViewModel(context, database.refreshLog(), settings, widgets, refresher, scope)
    }

    @Before
    fun startWork() = test {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Paris"))
        context.settings.edit { it.clear() }
        val configuration = Configuration.Builder().setExecutor(SynchronousExecutor()).setClock { clock.time.toEpochMilli() }
        WorkManagerTestInitHelper.initializeTestWorkManager(context, configuration.build())
    }

    @After
    fun stopModel() = end(scope, model)

    @After
    fun restoreZone() = TimeZone.setDefault(zone)

    private fun at(time: String) = Instant.parse("2026-12-23T$time:00Z")
    private fun planned(): WorkInfo? = work.getWorkInfosForUniqueWork(WidgetSchedule.HOURLY).get().singleOrNull { !it.state.isFinished }
    private fun assertPlanned(interval: RefreshInterval, time: String) {
        val plan = planned()!!
        assertEquals(interval.duration, Duration.ofMillis(plan.periodicityInfo!!.repeatIntervalMillis))
        val spread = Duration.between(at(time), Instant.ofEpochMilli(plan.nextScheduleTimeMillis))
        assertTrue("$spread after $time", spread in Duration.ofSeconds(30)..Duration.ofMinutes(4))
    }

    private suspend fun choose(interval: RefreshInterval) {
        model.setInterval(interval)
        scope.coroutineContext.job.children.toList().joinAll()
    }

    @Test
    fun `a new interval is planned at once, and it stays`() = test {
        context.bindWidget(WidgetKind.Clock, id = 7)
        clock.time = at("12:02")
        schedule.start()
        assertPlanned(RefreshInterval.HalfHour, "12:30")

        choose(RefreshInterval.Hour)
        assertPlanned(RefreshInterval.Hour, "13:00")
        choose(RefreshInterval.HalfHour)
        assertPlanned(RefreshInterval.HalfHour, "12:30")
        // When the app is opened again.
        schedule.start()
        assertPlanned(RefreshInterval.HalfHour, "12:30")
        // After that refresh.
        clock.time = at("12:33")
        schedule.alignNextHour()
        assertPlanned(RefreshInterval.HalfHour, "13:00")

        choose(RefreshInterval.TwoHours)
        assertPlanned(RefreshInterval.TwoHours, "14:00")
    }

    /** The first refresh as late as possible, and the second one as early as possible. */
    @Test
    fun `every refresh of the shortest interval brings new weather`() = test {
        clock.time = at("12:04")
        assertEquals(RefreshOutcome.Updated, refresher.refresh(RefreshTrigger.Hourly))
        clock.time = at("12:30").plusSeconds(30)
        assertEquals(RefreshOutcome.Updated, refresher.refresh(RefreshTrigger.Hourly))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `without a widget nothing is planned`() = test {
        choose(RefreshInterval.HalfHour)
        assertNull(planned())
    }
}
