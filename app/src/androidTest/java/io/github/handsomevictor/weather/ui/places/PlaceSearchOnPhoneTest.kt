package io.github.handsomevictor.weather.ui.places

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.handsomevictor.weather.MainActivity
import io.github.handsomevictor.weather.core.AppLanguage
import io.github.handsomevictor.weather.di.simplified
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Every version of Android has its own tables of Chinese letters. PlaceFinderTest looks for all cities. */
@RunWith(AndroidJUnit4::class)
class PlaceSearchOnPhoneTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @After
    fun resetLanguage() = AppLanguage.System.apply(compose.activity)

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    /** What is typed with a Chinese keyboard: "大阪" was not found, because Android makes "大坂" of it. */
    @Test
    fun aCityIsFoundByItsChineseName() = finds("大阪" to "Osaka", "臺北" to "Taipei", "奥克兰" to "Auckland", "氹卑湾" to "Tumby Bay")

    @Test
    fun aCityIsFoundByTheNameThatThePeopleThereUse() =
        finds("München" to "Munich", "Москва" to "Moscow", "Αθήνα" to "Athens", "東京" to "Tokyo", "서울" to "Seoul", "القاهرة" to "Cairo")

    private fun finds(vararg cities: Pair<String, String>) {
        AppLanguage.English.apply(compose.activity)
        waitFor("Trip Climate")
        val button = hasContentDescription("Add a place")
        compose.waitUntil(10_000) { compose.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(button).onFirst().performClick()
        for ((typed, name) in cities) {
            compose.onNode(hasSetTextAction()).performTextReplacement(typed)
            waitFor(name)
        }
    }

    @Test
    fun noChineseNameOfTheListIsChanged() {
        val context = compose.activity
        val names = context.assets.open("cities.tsv").bufferedReader().useLines { lines -> lines.map { it.split('\t')[3] }.toSet() }
        assertEquals(emptyMap<String, String>(), names.associateWith(::simplified).filter { (name, simplified) -> name != simplified })
    }
}
