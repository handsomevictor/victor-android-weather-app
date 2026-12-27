package io.github.handsomevictor.weather.core

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The application context stays in the first language here, as it does on a phone when the process runs already. */
@RunWith(RobolectricTestRunner::class)
class AppLanguageTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val locales = context.getSystemService(LocaleManager::class.java)

    @Test
    fun `texts outside of the window follow the language of the app`() {
        locales.applicationLocales = LocaleList.forLanguageTags("zh-CN")
        assertEquals("the application itself is behind", "en", context.getString(R.string.widget_language))
        assertEquals("zh", context.inAppLanguage().getString(R.string.widget_language))
        assertFalse(context.inAppLanguage().speaksLikePhone())

        locales.applicationLocales = LocaleList.forLanguageTags("en-US")
        assertEquals("en", context.inAppLanguage().getString(R.string.widget_language))
    }

    @Test
    fun `without a choice nothing changes`() {
        assertSame(context, context.inAppLanguage())
        assertTrue(context.inAppLanguage().speaksLikePhone())
    }
}
