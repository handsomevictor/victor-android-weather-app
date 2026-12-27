package io.github.handsomevictor.weather.ui.update

import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.data.repo.UpdateFile
import io.github.handsomevictor.weather.domain.update.AppVersion
import io.github.handsomevictor.weather.domain.update.Release
import io.github.handsomevictor.weather.domain.update.ReleaseFile
import io.github.handsomevictor.weather.domain.update.UpdateProblem
import io.github.handsomevictor.weather.ui.assertPageFits
import io.github.handsomevictor.weather.ui.assertTextsAreReadable
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.update.InstallProblem
import io.github.handsomevictor.weather.update.InstallState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h800dp")
class UpdateScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val notes = """
        ### 中文

        - 新增“检查更新”：APP 可以自己下载、校验并安装新版本。

        ### English

        - Check for updates: the app loads, checks and installs a new version.
    """.trimIndent()
    private val file = ReleaseFile("weather-v0.10.0.apk", "https://example.org/weather-v0.10.0.apk", 12_300_000)
    private val release = Release(AppVersion(0, 10, 0), notes, file, "https://example.org/weather-v0.10.0.apk.sha256")
    private val checked = UpdateState(isAutomatic = true, checkedAt = Instant.parse("2026-12-23T12:05:00Z"))
    private val found = checked.copy(release = release)
    private val page = Intent("page")

    private val steps = listOf(UpdateStep.Offer, UpdateStep.Loading(4_100_000, 12_300_000), UpdateStep.Verifying, UpdateStep.Permission) +
        UpdateProblem.entries.map { UpdateStep.LoadingFailed(it) } + listOf(UpdateStep.Ready, UpdateStep.Installing) +
        InstallProblem.entries.map { UpdateStep.InstallingFailed(it, page) }
    private val states = listOf(checked.copy(checkedAt = null), checked.copy(isChecking = true), checked) +
        UpdateProblem.entries.map { checked.copy(problem = it) } + steps.map { found.copy(step = it) }

    private var state by mutableStateOf<UpdateState?>(null)
    private var fontScale by mutableStateOf(1f)
    private var dark by mutableStateOf(true)
    private val taps = mutableListOf<String>()
    private val actions = UpdateActions(
        onAutomatic = { taps += "automatic $it" }, onCheck = { taps += "check" }, onInstall = { taps += "install" },
        onCancel = { taps += "cancel" }, onOpenSetting = { taps += "setting" }, onExplain = { taps += it.action!! },
    )

    private fun show(first: UpdateState?) {
        state = first
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AppTheme(dark) { UpdateScreen(state, installed = "0.9.0", onBack = { taps += "back" }, actions) }
            }
        }
    }

    private fun tap(label: String): String {
        compose.onNodeWithText(label).performClick()
        return taps.removeLast()
    }

    @Test
    fun `every step has its sentence and its buttons`() {
        show(found)
        fun check(step: UpdateStep, sentence: String, vararg buttons: Pair<String, String>) {
            state = found.copy(step = step)
            compose.onNodeWithText(sentence).assertExists()
            for ((label, result) in buttons) assertEquals(result, tap(label))
            // Always there: the arrow, the switch and the check.
            assertEquals("$step", 3 + buttons.size, compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size)
        }
        check(UpdateStep.Offer, "Size of the download: 12 MB", "Download and install" to "install")
        check(UpdateStep.Loading(4_100_000, 12_300_000), "4.1 MB of 12 MB", "Cancel" to "cancel")
        check(UpdateStep.Verifying, "Checking the file…", "Cancel" to "cancel")
        val interrupted = "The connection broke. The part that is already there is kept."
        check(UpdateStep.LoadingFailed(UpdateProblem.Interrupted), interrupted, "Continue" to "install")
        val wrongApp = "The downloaded file is not version 0.10.0 of this app. It was deleted."
        check(UpdateStep.LoadingFailed(UpdateProblem.WrongApp), wrongApp, "Try again" to "install")
        val permission = "Android must allow this app to install its own updates. Open the setting, allow it there and come back."
        check(UpdateStep.Permission, permission, "Open the setting" to "setting")
        check(UpdateStep.Ready, "Downloaded and checked.", "Install" to "install")
        val installing = "Android asks you now, and then installs the update. It closes this app for that. Open the app again afterwards."
        check(UpdateStep.Installing, installing, "Cancel" to "cancel")
        val refused = "Android refused the update, because it could not verify the developer of this app."
        check(UpdateStep.InstallingFailed(InstallProblem.DeveloperRefused, page), refused, "Try again" to "install", "What Android says" to "page")
        check(UpdateStep.InstallingFailed(InstallProblem.NoSpace), "There is not enough free space on the phone.", "Try again" to "install")
    }

    @Test
    fun `the check always says how it ended`() {
        show(checked.copy(checkedAt = null))
        compose.onNodeWithText("Installed version: 0.9.0").assertExists()
        compose.onNodeWithText("Not checked yet.").assertExists()
        assertEquals("check", tap("Check now"))
        assertEquals("automatic false", tap("Check automatically"))
        state = checked.copy(isChecking = true)
        compose.onNodeWithText("Checking…").assertExists()
        state = checked
        compose.onNodeWithText("This is the newest version.").assertExists()
        state = checked.copy(problem = UpdateProblem.Paused)
        compose.onNodeWithText("GitHub got too many requests from your network. Please try again later.").assertExists()
        // The same status means something else for the list and for the file.
        state = checked.copy(problem = UpdateProblem.NotFound)
        compose.onNodeWithText("The releases of this app were not found on GitHub.").assertExists()
        state = found
        compose.onNodeWithText("There is a new version: 0.10.0.").assertExists()
        compose.onNodeWithText("Check for updates: the app loads, checks and installs a new version.").assertExists()
    }

    @Test
    fun `nothing moves away under the finger`() {
        show(null)
        val places = states.map {
            state = it
            compose.waitForIdle()
            listOf("Check now", "Check automatically").map { label -> compose.onNodeWithText(label).fetchSemanticsNode().positionInRoot }
        }
        assertEquals(1, places.toSet().size)
    }

    @Test
    fun `without animations everything is in its place in one frame`() {
        removeAnimations()
        compose.mainClock.autoAdvance = false
        show(checked)
        compose.mainClock.advanceTimeBy(200)
        fun texts() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.Text] to it.boundsInRoot }
        for (next in listOf(found, found.copy(step = UpdateStep.Permission), found.copy(step = UpdateStep.Ready), checked)) {
            val before = texts()
            state = next
            compose.mainClock.advanceTimeUntil { texts() != before }
            val first = texts()
            compose.mainClock.advanceTimeBy(2_000)
            assertEquals(texts(), first)
        }
    }

    private fun removeAnimations() {
        val resolver = ApplicationProvider.getApplicationContext<WeatherApp>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    /** In every state and with the largest fonts too. The tests give the size of the screen and the language. */
    private fun checkTexts() {
        // Only the end of every change matters here.
        removeAnimations()
        show(null)
        for (scale in listOf(1f, 1.3f, 2f)) {
            fontScale = scale
            for (next in states) {
                state = next
                compose.assertPageFits("$next at $scale")
            }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp")
    fun `every text can be read in both themes`() {
        removeAnimations()
        show(null)
        for (theme in listOf(true, false)) for (next in states) {
            state = next
            dark = theme
            compose.assertTextsAreReadable("$next, dark: $theme")
        }
    }

    @Test
    fun `no text is cut on a normal phone`() = checkTexts()

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun `no text is cut on the smallest phone`() = checkTexts()

    @Test
    @Config(qualifiers = "zh-w320dp-h640dp")
    fun `no text is cut on the smallest phone in Chinese`() {
        checkTexts()
        compose.onNodeWithText("新增“检查更新”：APP 可以自己下载、校验并安装新版本。").assertExists()
    }

    @Test
    fun `the step follows from the file, the installer and the permission`() {
        val ready = UpdateFile.Ready(File("a"))
        val failed = InstallState.Failed(InstallProblem.Blocked, page)
        assertEquals(UpdateStep.Offer, updateStep(UpdateFile.None, InstallState.Idle, isAllowed = false))
        // The user can prepare everything before Android has to allow anything.
        assertEquals(UpdateStep.Loading(1, 2), updateStep(UpdateFile.Loading(1, 2), InstallState.Idle, isAllowed = false))
        assertEquals(UpdateStep.Verifying, updateStep(UpdateFile.Checking, InstallState.Idle, isAllowed = false))
        assertEquals(UpdateStep.Permission, updateStep(ready, InstallState.Idle, isAllowed = false))
        assertEquals(UpdateStep.Ready, updateStep(ready, InstallState.Idle, isAllowed = true))
        assertEquals(UpdateStep.Installing, updateStep(ready, InstallState.Asking(page), isAllowed = true))
        assertEquals(UpdateStep.Installing, updateStep(ready, InstallState.Working, isAllowed = true))
        assertEquals(UpdateStep.InstallingFailed(InstallProblem.Blocked, page), updateStep(ready, failed, isAllowed = true))
        // The user has taken the permission back.
        assertEquals(UpdateStep.Permission, updateStep(ready, failed, isAllowed = false))
        // An old failure of the installer says nothing about a new file.
        assertEquals(UpdateStep.Offer, updateStep(UpdateFile.None, failed, isAllowed = true))
    }
}
