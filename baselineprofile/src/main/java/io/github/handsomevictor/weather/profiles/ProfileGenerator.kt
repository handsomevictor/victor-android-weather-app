package io.github.handsomevictor.weather.profiles

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * Uses the app as its owner does, and records the code that runs. Android compiles this code in advance, and does not have to find out by
 * itself during the first days what is used often. scripts/make-profiles.sh runs this. It gives the emulator a position and a network.
 */
@RunWith(AndroidJUnit4::class)
class ProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = InstrumentationRegistry.getArguments().getString("androidx.benchmark.targetPackageName")!!

    /** The texts of the app itself, so that this still works when one of them changes. */
    private val texts = instrumentation.context.packageManager.getResourcesForApplication(app)

    @Before
    fun allowThePosition() = instrumentation.uiAutomation.grantRuntimePermission(app, "android.permission.ACCESS_COARSE_LOCATION")

    /** From the icon to the weather. This is also the Startup Profile: its code comes first in the APK. */
    @Test
    fun start() = rule.collect(app, includeInStartupProfile = true) { start() }

    @Test
    fun use() = rule.collect(app, maxIterations = 6, stableIterations = 2) {
        start()
        openAnotherPlace()
        moveOnTheWeatherPage()
        openClimate()
        openGlobe()
        openSettings()
        tab("tab_weather")
    }

    private fun MacrobenchmarkScope.moveOnTheWeatherPage() {
        // To the place before and back.
        repeat(2) {
            swipe(20, 20, 80, 20)
            swipe(80, 20, 20, 20)
        }
        // The chart, until its end and back.
        repeat(3) { swipe(80, 40, 20, 40) }
        repeat(3) { swipe(20, 40, 80, 40) }
        // The page. The way back is shorter, because pulling at the top would ask for new weather every time.
        repeat(3) { swipe(50, 75, 50, 35) }
        repeat(3) { swipe(50, 40, 50, 65) }
    }

    /** One month, the same month in two places, and the whole year. */
    private fun MacrobenchmarkScope.openClimate() {
        tab("tab_climate")
        waitForTheClimate("climate_strip_note")
        if (!device.hasObject(inApp().desc(text("climate_remove_place", PLACE)))) {
            find(inApp().desc(text("climate_add_place_description"))).click()
            choosePlace()
        }
        waitForTheClimate("climate_compare_month")
        repeat(3) { swipe(50, 75, 50, 35) }
        repeat(3) { swipe(50, 40, 50, 75) }
        find(inApp().desc(text("climate_whole_year_description"))).click()
        device.waitForIdle()
        repeat(2) { swipe(50, 75, 50, 35) }
        repeat(2) { swipe(50, 40, 50, 75) }
        // The next start begins with a month again.
        find(inApp().desc(texts.getStringArray(id("climate_months", "array")).first())).click()
        device.waitForIdle()
    }

    /** The numbers come from a download at the first time. This text is there together with them. */
    private fun MacrobenchmarkScope.waitForTheClimate(name: String) {
        find(inApp().text(text(name)), "There is no climate. Is there a connection?", 90_000)
        device.waitForIdle()
    }

    private fun MacrobenchmarkScope.openGlobe() {
        tab("tab_globe")
        repeat(2) {
            swipe(20, 40, 80, 45)
            swipe(80, 45, 20, 35)
        }
        for (layer in listOf("globe_layer_precipitation", "globe_layer_temperature")) {
            find(inApp().text(text(layer))).click()
            device.waitForIdle()
        }
    }

    private fun MacrobenchmarkScope.openSettings() {
        tab("tab_settings")
        find(inApp().text(text("alerts_official"))).click()
        find(inApp().text(text("alerts_switch")))
        device.pressBack()
        repeat(2) { swipe(50, 75, 50, 35) }
        repeat(2) { swipe(50, 40, 50, 75) }
    }

    private fun MacrobenchmarkScope.tab(name: String) {
        find(inApp().text(text(name)))
        // The title of a page can have the same text. The bar is below everything else.
        device.findObjects(inApp().text(text(name))).maxBy { it.visibleBounds.bottom }.click()
        device.waitForIdle()
    }

    private fun MacrobenchmarkScope.start() {
        pressHome()
        startActivityAndWait()
        waitForTheWeather()
    }

    /** Until there is a temperature. The page has the same titles while it is still empty. */
    private fun MacrobenchmarkScope.waitForTheWeather() {
        find(inApp().text(Pattern.compile("-?[0-9]+°")), "There is no weather. Is there a connection and a position?")
        device.waitForIdle()
    }

    /** Adds a second place, or opens it when it is there already. */
    private fun MacrobenchmarkScope.openAnotherPlace() {
        find(inApp().desc(text("places_add"))).click()
        choosePlace()
        waitForTheWeather()
    }

    private fun MacrobenchmarkScope.choosePlace() {
        find(inApp().clazz("android.widget.EditText")).text = PLACE
        find(inApp().text(PLACE).clazz(TEXT)).click()
        device.waitForIdle()
    }

    /** The keyboard also shows the name of the place. */
    private fun inApp(): BySelector = By.pkg(app)

    private fun MacrobenchmarkScope.find(what: BySelector, problem: String = "Not on the screen: $what", wait: Long = 30_000): UiObject2 =
        checkNotNull(device.wait(Until.findObject(what), wait)) { problem }

    private fun text(name: String, vararg values: Any): String = texts.getString(id(name, "string"), *values)

    private fun id(name: String, type: String) = texts.getIdentifier(name, type, app)

    /** Every position is a part of the screen, in percent. */
    private fun MacrobenchmarkScope.swipe(fromX: Int, fromY: Int, toX: Int, toY: Int) {
        val (width, height) = device.displayWidth to device.displayHeight
        device.swipe(width * fromX / 100, height * fromY / 100, width * toX / 100, height * toY / 100, 10)
        device.waitForIdle()
    }

    private companion object {
        /** One of the large cities that are found without a connection. */
        const val PLACE = "Tokyo"
        const val TEXT = "android.widget.TextView"
    }
}
