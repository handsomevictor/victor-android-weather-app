package io.github.handsomevictor.weather.work

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.handsomevictor.weather.data.repo.UpdateBackend
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@RunWith(RobolectricTestRunner::class)
class UpdateWorkerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val work by lazy { WorkManager.getInstance(context) }
    private lateinit var backend: UpdateBackend
    private lateinit var schedule: UpdateSchedule
    private val factory = object : WorkerFactory() {
        override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
            UpdateWorker(appContext, workerParameters, backend.repository())
    }

    @Before
    fun start() {
        backend = UpdateBackend(folder.root)
        val configuration = Configuration.Builder().setExecutor(SynchronousExecutor()).setWorkerFactory(factory)
            .setClock { backend.clock.time.toEpochMilli() }.build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, configuration)
        schedule = UpdateSchedule(work, backend.settings)
    }

    @After
    fun stop() = backend.close()

    private fun planned() = work.getWorkInfosForUniqueWork(UpdateSchedule.NAME).get().filterNot { it.state.isFinished }

    /** As WorkManager does it when the time has come and there is a network. */
    private suspend fun run(id: UUID) {
        val before = backend.gitHub.requests.size
        val driver = WorkManagerTestInitHelper.getTestDriver(context)!!
        driver.setPeriodDelayMet(id)
        driver.setAllConstraintsMet(id)
        withTimeout(20.seconds) {
            while (backend.gitHub.requests.size == before || planned().singleOrNull()?.state != WorkInfo.State.ENQUEUED) delay(10.milliseconds)
        }
    }

    @Test
    fun `it is on from the beginning, once a day and only with a network`() = runBlocking {
        schedule.start()
        val plan = planned().single()
        assertEquals(NetworkType.CONNECTED, plan.constraints.requiredNetworkType)
        assertEquals(Duration.ofDays(1).toMillis(), plan.periodicityInfo!!.repeatIntervalMillis)
        // Every start of the app calls this. The plan stays the same.
        schedule.start()
        assertEquals(plan.id, planned().single().id)
        assertEquals(0, backend.gitHub.requests.size)
    }

    @Test
    fun `it finds a new version, also after a day that did not work`() = runBlocking {
        schedule.start()
        val id = planned().single().id
        backend.gitHub.failures += MockResponse(code = 403)
        run(id)
        assertNull(backend.settings.lastCheck.first())
        backend.clock.time += Duration.ofDays(1)
        run(id)
        assertEquals("0.2.0", backend.settings.lastCheck.first()!!.newest!!.version.toString())
        // Nothing but the list was loaded.
        assertEquals(listOf("releases", "releases"), backend.gitHub.names)
        assertEquals(id, planned().single().id)
    }

    @Test
    fun `it asks nobody when the user has checked in the last 24 hours`() = runBlocking {
        assertNull(backend.repository().check())
        backend.clock.time += Duration.ofHours(23)
        val worker = TestListenableWorkerBuilder<UpdateWorker>(context).setWorkerFactory(factory).build()
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        assertEquals(listOf("releases"), backend.gitHub.names)
        backend.clock.time += Duration.ofHours(1)
        worker.doWork()
        assertEquals(listOf("releases", "releases"), backend.gitHub.names)
    }

    @Test
    fun `it can be switched off and on again`() = runBlocking {
        schedule.start()
        schedule.setAutomatic(false)
        assertEquals(emptyList<WorkInfo>(), planned())
        // Also after a restart of the app.
        schedule.start()
        assertEquals(emptyList<WorkInfo>(), planned())
        schedule.setAutomatic(true)
        assertEquals(1, planned().size)
    }
}
