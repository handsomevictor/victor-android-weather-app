package io.github.handsomevictor.weather.ui.update

import androidx.compose.ui.test.onNodeWithText
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.github.handsomevictor.weather.BuildConfig
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.ui.settings.SettingsTestBase
import io.github.handsomevictor.weather.work.UpdateSchedule
import org.junit.Test
import org.robolectric.annotation.Config

/** The page and the daily check as parts of the whole app. Nothing is replaced, and nothing is asked before the user or the plan wants it. */
class UpdateInAppTest : SettingsTestBase() {
    private fun plan() = WorkManager.getInstance(context).getWorkInfosForUniqueWork(UpdateSchedule.NAME).get()

    @Test
    fun `the settings lead to the page, and the app plans the daily check by itself`() {
        open(R.string.updates_title).use {
            compose.onNodeWithText("Installed version: ${BuildConfig.VERSION_NAME}").assertExists()
            compose.onNodeWithText("Not checked yet.").assertExists()
            compose.waitUntil(5_000) { plan().singleOrNull()?.state == WorkInfo.State.ENQUEUED }
        }
    }

    @Test
    @Config(qualifiers = "zh-w320dp-h568dp-night")
    fun `every text is complete on the smallest phone in Chinese`() = checkTexts(R.string.updates_title)
}
