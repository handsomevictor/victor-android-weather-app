package io.github.handsomevictor.weather.ui.settings

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.local.EncryptionKeys
import io.github.handsomevictor.weather.data.local.SavedSecret
import io.github.handsomevictor.weather.data.local.SecretStore
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.repo.KeyAnswer
import io.github.handsomevictor.weather.data.repo.MeteoFranceApi
import io.github.handsomevictor.weather.data.repo.MeteoFranceKeyCheck
import io.github.handsomevictor.weather.data.repo.RepositoryTestBase
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.assertTextsAreReadable
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.widget.Widgets
import io.github.handsomevictor.weather.work.WidgetRefresher
import io.github.handsomevictor.weather.work.WidgetSchedule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.time.Instant
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Add, test and delete the key, from the page to a local web server and back. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h2000dp")
class MeteoFranceKeyPageTest : RepositoryTestBase() {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val keys = object : EncryptionKeys {
        var key: SecretKey? = null
        override fun existing() = key
        override fun create(): SecretKey = KeyGenerator.getInstance("AES").generateKey().also { key = it }
    }
    private val secrets by lazy {
        val file = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "secret.preferences_pb") }
        SecretStore(file, keys, Dispatchers.Default)
    }
    private val model by lazy {
        val settings = Settings(context.settings)
        val widgets = Widgets(context, places, weather, database.refreshLog(), settings, clock)
        val schedule = WidgetSchedule(WorkManager.getInstance(context), clock, settings)
        val refresher = WidgetRefresher(context, places, weather, database.refreshLog(), widgets, schedule, clock)
        MeteoFranceKeyViewModel(secrets, access, MeteoFranceKeyCheck(http, server.url("/"), access), refresher, clock, scope)
    }

    @Before
    fun startWork() = WorkManagerTestInitHelper.initializeTestWorkManager(context)

    /** Waits for the end: the refresh after a new key still reads the database, and that is closed next. */
    @After
    fun stop() = end(scope, model)

    private fun answer(vigilance: MockResponse, observations: MockResponse = vigilance) {
        answers["/DPVigilance/v1/cartevigilance/encours"] = vigilance
        answers["/DPObs/v2/station/infrahoraire-6m"] = observations
    }

    private fun show() = compose.setContent { AppTheme(dark = true) { MeteoFranceKeyScreen(onBack = {}, model) } }
    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun has(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** Until then the button says "Testing…". The results are remembered together, after the last one is on the page. */
    private fun waitForTheEndOfTheTest() =
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Test").fetchSemanticsNodes().isNotEmpty() }

    private fun enter(text: String) {
        compose.onNode(hasSetTextAction()).performTextInput(text)
        compose.onNodeWithText("Save and test").performClick()
    }

    @Test
    fun `without a key the page says that none is needed`() {
        show()
        waitFor("The app works completely without a key")
        waitFor("Paste the key here")
        compose.onNodeWithText("Save and test").assertIsNotEnabled()
        assertEquals(false, has("What the key opens"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a valid key is saved, tested and deleted`() {
        answer(MockResponse(code = 200))
        show()
        waitFor("Paste the key here")
        enter(" k\n")
        waitFor("A key is saved")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Valid").fetchSemanticsNodes().size == 2 }
        assertEquals("k", runBlocking { secrets.get() })
        // The field is empty again, the keyboard does not cover the results, and the key is nowhere on the page.
        val field = compose.onNode(hasSetTextAction()).assertIsNotFocused().fetchSemanticsNode().config
        assertEquals("", field[SemanticsProperties.InputText].text)

        compose.onNodeWithText("Delete").performClick()
        waitFor("Delete the key?")
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(10_000) { !has("A key is saved") && !has("What the key opens") }
        assertNull(runBlocking { secrets.get() })
    }

    @Test
    fun `deleting has to be confirmed`() {
        runBlocking { secrets.set("k") }
        show()
        waitFor("A key is saved")
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Keep").performClick()
        compose.waitForIdle()
        assertEquals("k", runBlocking { secrets.get() })
    }

    @Test
    fun `the page tells the four results apart`() {
        runBlocking { secrets.set("k") }
        show()
        waitFor("Not tested yet")
        val results = listOf(
            MockResponse(code = 401) to "The key is wrong or has expired.",
            MockResponse(code = 403) to "The key does not include this API.",
            MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build() to "Météo-France could not be reached.",
            MockResponse(code = 200) to "Valid",
        )
        for ((response, text) in results) {
            answer(response)
            waitForTheEndOfTheTest()
            compose.onNodeWithText("Test").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size == 2 }
        }
    }

    @Test
    fun `each part has its own result`() {
        answer(vigilance = MockResponse(code = 200), observations = MockResponse(code = 403))
        show()
        waitFor("Paste the key here")
        enter("k")
        waitFor("The key does not include this API.")
        assertEquals(1, compose.onAllNodesWithText("Valid").fetchSemanticsNodes().size)
        waitForTheEndOfTheTest()
        // The other work does not ask with it again.
        assertEquals(false, runBlocking { access.mayAsk(MeteoFranceApi.Observations) })
        assertEquals(true, runBlocking { access.mayAsk(MeteoFranceApi.Vigilance) })
    }

    @Test
    fun `what the background work has learned about the key is on the page`() {
        runBlocking { secrets.set("k"); access.refused(MeteoFranceApi.Vigilance, 401) }
        show()
        waitFor("The key is wrong or has expired.")
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a text that is no key is not saved`() {
        show()
        waitFor("Paste the key here")
        enter("clé")
        waitFor("This is not a key.")
        assertNull(runBlocking { secrets.get() })
        assertEquals(0, server.requestCount)
        // The text stays, so that the user sees what was pasted.
        compose.onNodeWithText("Save and test").performClick()
        waitFor("This is not a key.")
    }

    private val states by lazy {
        val answers = MeteoFranceApi.entries.zip(listOf(KeyAnswer.Invalid, KeyAnswer.NotSubscribed)).toMap()
        listOf(
            KeyPageState(SavedSecret.None),
            KeyPageState(SavedSecret.None, problem = KeyProblem.NotAKey),
            KeyPageState(SavedSecret.Readable, expiry = clock.time + Duration.ofDays(300)),
            KeyPageState(SavedSecret.Readable, expiry = Instant.EPOCH, isExpired = true, answers = answers),
            KeyPageState(SavedSecret.Readable, isTesting = true),
            KeyPageState(
                SavedSecret.Readable,
                answers = mapOf(MeteoFranceApi.Vigilance to KeyAnswer.SourceError, MeteoFranceApi.Observations to KeyAnswer.Paused),
            ),
            KeyPageState(SavedSecret.Unreadable, problem = KeyProblem.NotSaved),
        )
    }

    /** Opens the question before a key is deleted, and answers it with no. */
    private fun inDeleteDialog(check: () -> Unit) {
        fun button(text: Int) = compose.onNodeWithText(context.getString(text)).performSemanticsAction(SemanticsActions.OnClick)
        button(R.string.key_delete)
        compose.onNode(isDialog()).assertExists()
        check()
        button(R.string.key_keep)
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    /** Also the button that waits for a key, and the one that waits for the end of the test. */
    @Test
    fun `every text can be read in both themes`() {
        var state by mutableStateOf(states.first())
        var dark by mutableStateOf(true)
        compose.setContent { AppTheme(dark) { MeteoFranceKeyScreen(state, {}, { _, _ -> }, {}, {}) } }
        for (theme in listOf(true, false)) for (next in states) {
            state = next
            dark = theme
            compose.assertTextsAreReadable("$next, dark: $theme")
            if (next.saved != SavedSecret.None) inDeleteDialog { compose.assertTextsAreReadable("delete the key, dark: $theme") }
        }
    }

    private fun checkEverything() {
        var state by mutableStateOf(states.first())
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark = true) { MeteoFranceKeyScreen(state, {}, { _, _ -> }, {}, {}) }
            }
        }
        for (next in states) {
            for (scale in listOf(1f, 1.3f, 2f)) {
                state = next
                fontScale = scale
                compose.assertPageFits("$next at $scale")
                if (next.saved != SavedSecret.None) inDeleteDialog { compose.assertPageFits("delete the key at $scale") }
            }
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h4000dp")
    fun `the page is readable on the smallest phone`() = checkEverything()

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h4000dp")
    fun `the page is readable on the smallest phone in Chinese`() = checkEverything()
}
