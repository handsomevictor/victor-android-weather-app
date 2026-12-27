package io.github.handsomevictor.weather.core

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParser
import java.util.Locale

/** The libraries bring texts of their own, for example for the date picker and for TalkBack. Which ones, only the finished app knows. */
@RunWith(RobolectricTestRunner::class)
class LibraryLanguagesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** The texts of the app itself. Some of them are the same in both languages, such as the units. */
    private val own = R.string::class.java.fields.map { it.name }.toSet()

    private fun textsIn(language: String): Map<String, String> {
        val resources = context.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag(language)) }).resources
        // All texts of the app have a number, one after the other. The class R only knows those that the app itself brings.
        val first = R.string.app_name and 0xffff0000.toInt()
        return generateSequence(first) { it + 1 }.map { id ->
            try {
                resources.getResourceEntryName(id) to resources.getText(id).toString()
            } catch (_: Resources.NotFoundException) {
                null
            }
        }.takeWhile { it != null }.filterNotNull().toMap() - own - NAMES
    }

    /** The app is "zh" when the user has chosen Chinese in it, and has a country when it follows the phone. */
    @Test
    fun `the texts of the libraries are Chinese, too`() {
        val english = textsIn("en")
        for (language in listOf("zh", "zh-CN", "zh-Hans-CN", "zh-SG")) {
            val chinese = textsIn(language)
            assertEquals("拖动手柄", chinese["m3c_bottom_sheet_drag_handle_description"])
            val untranslated = english.filter { (name, text) -> chinese[name] == text && text.any(Char::isLetter) }.keys
            assertEquals(language, emptySet<String>(), untranslated)
        }
        assertTrue("$english", english.size > 100)
    }

    /** Each language with texts would be in the settings of Android, and there "Chinese" twice would only be confusing. */
    @Test
    fun `the settings of Android offer English and Chinese`() {
        val id = context.resources.getIdentifier("_generated_res_locale_config", "xml", context.packageName)
        val xml = context.resources.getXml(id)
        val languages = generateSequence { xml.next() }.takeWhile { it != XmlPullParser.END_DOCUMENT }
            .filter { it == XmlPullParser.START_TAG && xml.name == "locale" }
            .map { xml.getAttributeValue("http://schemas.android.com/apk/res/android", "name") }.toList()
        assertEquals(listOf("en", "zh"), languages)
    }

    private companion object {
        /** Nobody ever sees them. */
        val NAMES = setOf("androidx_startup")
    }
}
