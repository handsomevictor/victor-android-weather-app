package io.github.handsomevictor.weather.location

import android.content.Context
import android.location.Geocoder
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.Town
import io.github.handsomevictor.weather.data.local.Towns
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

/** With the real service of this phone, or without one. scripts/test-extensive.sh runs it on both kinds. */
@RunWith(AndroidJUnit4::class)
class PlaceNamesOnAndroidTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val eiffelTower = GridPoint.of(48.8584, 2.2945)

    /** Which service this phone must have. Without a word, it can have one or not. */
    private val expected = InstrumentationRegistry.getArguments().getString("placeService")

    @Test
    fun theServiceOfThePhoneGivesTheTownOrQuicklyNothing() = runBlocking {
        val names = SystemPlaceNames(context)
        var (name, time) = measureTimedValue { names.nameOf(eiffelTower) }
        Log.i(TAG, "service: ${Geocoder.isPresent()}, name: $name, after $time")
        assertTrue("$time", time < 6.seconds)
        if (!Geocoder.isPresent()) assertNull(name)
        if (expected == null) return@runBlocking
        assertTrue("there is no service", Geocoder.isPresent())
        // It needs the internet, which can be slow for a moment.
        repeat(3) {
            if (name == null) {
                delay(5.seconds)
                name = names.nameOf(eiffelTower)
            }
        }
        assertEquals("Paris" to "FR", name?.run { this.name to countryCode })
    }

    @Test
    fun theListOfTheAppKnowsTheTownWithoutAnyService() = runBlocking {
        val towns = Towns { context.assets.open("towns.tsv") }
        val (last, time) = measureTimedValue { towns.nearest(GridPoint.of(78.22, 15.65)) }
        Log.i(TAG, "the list after $time")
        assertEquals("Longyearbyen", last?.name)
        assertTrue("$time", time < 5.seconds)
        assertEquals(Town("Paris", "巴黎"), towns.nearest(eiffelTower))
        assertNull(towns.nearest(GridPoint.of(-48.88, -123.39)))
    }

    private companion object {
        const val TAG = "PlaceNamesOnAndroid"
    }
}
