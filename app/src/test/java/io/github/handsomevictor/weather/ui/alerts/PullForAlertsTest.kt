package io.github.handsomevictor.weather.ui.alerts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import io.github.handsomevictor.weather.FakeAlerts
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.repo.AlertRepository
import io.github.handsomevictor.weather.data.repo.AlertSettings
import io.github.handsomevictor.weather.data.repo.CheckOutcome
import io.github.handsomevictor.weather.data.repo.CheckReason
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.notify.AlertNotifier
import io.github.handsomevictor.weather.ui.places.OpenPlace
import io.github.handsomevictor.weather.ui.weather.WeatherContent
import io.github.handsomevictor.weather.ui.weather.WeatherViewModel
import io.github.handsomevictor.weather.work.AlertPolling
import io.github.handsomevictor.weather.work.AlertSchedule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The user pulls the page of a place down, and the sources of the alerts do not answer. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class PullForAlertsTest : RepositoryTestBase() {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val asked = CompletableDeferred<CheckReason>()
    private val alerts = object : AlertRepository by FakeAlerts() {
        override suspend fun check(reason: CheckReason, onSaved: suspend () -> Unit): CheckOutcome {
            asked.complete(reason)
            return CompletableDeferred<CheckOutcome>().await()
        }
    }

    private lateinit var model: WeatherViewModel

    @Before
    fun start() = Dispatchers.setMain(Dispatchers.Default)

    @After
    fun stop() {
        end(scope, model)
        Dispatchers.resetMain()
    }

    @Test
    fun `the alerts are checked too, and the weather does not wait for them`() = test {
        val refresher = newRefresher(context)
        val (notifier, plan) = AlertNotifier(context, alerts, clock) to AlertSchedule(context, WorkManager.getInstance(context), clock)
        val polling = AlertPolling(alerts, AlertSettings(context.settings), places, notifier, plan, clock, scope)
        model = WeatherViewModel(context, refresher, polling, clock, scope, OpenPlace(), places, weather, Settings(context.settings))

        model.refresh(HERE)
        assertEquals(CheckReason.Manual, asked.await())
        val shown = model.state(HERE).filterNotNull().first { it.content is WeatherContent.Loaded && !it.isPulled }
        assertEquals(false, shown.hasFailed)
    }
}
