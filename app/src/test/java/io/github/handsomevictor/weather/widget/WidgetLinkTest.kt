package io.github.handsomevictor.weather.widget

import android.content.Context
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.handsomevictor.weather.MainActivity
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.notify.alertIntent
import io.github.handsomevictor.weather.ui.WholeApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** A tap on a widget, in the real app. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetLinkTest {
    @get:Rule(order = 0)
    val wholeApp = WholeApp()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val icon = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(context, MainActivity::class.java)

    private fun tab(name: Int) = compose.onNode(isSelectable() and hasText(context.getString(name)))
    private fun ActivityScenario<MainActivity>.wanted(): Long? {
        var place: Long? = null
        onActivity { place = it.open.wanted.value }
        return place
    }

    private fun ActivityScenario<MainActivity>.tapWidget(place: Long) {
        onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, context.widgetIntent(place)) }
        compose.waitForIdle()
    }

    @Test
    fun `only a tap on a widget names a place`() {
        assertEquals(7L, context.widgetIntent(7).widgetPlace())
        assertEquals(HERE, context.widgetIntent(HERE).widgetPlace())
        assertEquals(null, icon.widgetPlace())
        assertEquals(null, context.alertIntent("a").widgetPlace())
        assertEquals("from the list of recent apps", null, context.widgetIntent(7).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY).widgetPlace())
        assertTrue("for Android it is the icon of the app", icon.filterEquals(context.widgetIntent(7)))
    }

    /** The database has no place, so the wish for one stays. */
    @Test
    fun `an app that was not running begins with the place of the widget, but only once`() {
        ActivityScenario.launch<MainActivity>(context.widgetIntent(7)).use { app ->
            assertEquals(7L, app.wanted())
            tab(R.string.tab_weather).assertIsSelected()
            app.onActivity { it.open.onOpened(7) }
            tab(R.string.tab_settings).performSemanticsAction(SemanticsActions.OnClick)
            app.recreate()
            compose.waitForIdle()
            assertEquals("the old intent is not a new tap", null, app.wanted())
            tab(R.string.tab_settings).assertIsSelected()
        }
    }

    @Test
    fun `an app that is open somewhere else goes to the place of the widget, every time`() {
        ActivityScenario.launch<MainActivity>(icon).use { app ->
            assertEquals(null, app.wanted())
            for (place in listOf(7L, HERE, HERE)) {
                tab(R.string.tab_settings).performSemanticsAction(SemanticsActions.OnClick)
                tab(R.string.tab_settings).assertIsSelected()
                app.tapWidget(place)
                tab(R.string.tab_weather).assertIsSelected()
            }
        }
    }
}
