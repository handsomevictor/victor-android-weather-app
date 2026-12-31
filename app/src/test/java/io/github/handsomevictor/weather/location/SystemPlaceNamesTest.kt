package io.github.handsomevictor.weather.location

import android.location.Address
import io.github.handsomevictor.weather.core.GridPoint
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

/** Every kind of phone: with Google, with another service, with one that is switched off, and with none. */
@RunWith(RobolectricTestRunner::class)
class SystemPlaceNamesTest {
    private val eiffelTower = GridPoint.of(48.8584, 2.2945)
    private val paris = PlaceName("Paris", "Île-de-France", "France", "FR")

    private fun address(
        town: String? = null, county: String? = null, region: String? = null, country: String? = "France", code: String? = "FR",
        at: Pair<Double, Double>? = 48.858 to 2.294,
    ) = Address(Locale.ENGLISH).apply {
        locality = town
        subAdminArea = county
        adminArea = region
        countryName = country
        countryCode = code
        at?.let { (north, east) -> latitude = north; longitude = east }
    }

    private class Service(val isThere: () -> Boolean = { true }, val answer: ((List<Address>?) -> Unit) -> Unit) : AddressService {
        var asked = 0
        override fun isPresent() = isThere()
        override fun ask(point: GridPoint, onAnswer: (List<Address>?) -> Unit) {
            asked++
            answer(onAnswer)
        }
    }

    private fun nameFrom(service: AddressService) = runBlocking { SystemPlaceNames(service, patience = 300.milliseconds, pause = 20.milliseconds).nameOf(eiffelTower) }
    private fun nameFrom(vararg addresses: Address) = nameFrom(Service { it(addresses.toList()) })

    @Test
    fun `the name is the town, in every way that services say it`() {
        assertEquals("Google", paris, nameFrom(address("Paris", "Paris", "Île-de-France")))
        assertEquals("OpenStreetMap, without a position", paris, nameFrom(address("Paris", null, "Île-de-France", at = null)))
        assertEquals("small letters and spaces", paris, nameFrom(address(" Paris ", null, "Île-de-France", code = "fr")))
        assertEquals("a city that is its own region", PlaceName("Berlin", null, "Germany", "DE"), nameFrom(address("Berlin", null, "Berlin", "Germany", "DE")))
        assertEquals("the first address is a field", paris, nameFrom(address(region = "Île-de-France"), address("Paris", null, "Île-de-France")))
        assertEquals("no town at all", "Yvelines", nameFrom(address(county = "Yvelines", region = "Île-de-France"))!!.name)
        assertEquals("only the region", "Île-de-France", nameFrom(address(region = "Île-de-France"))!!.name)
    }

    @Test
    fun `an answer from another thread is fine, and a second one is not a problem`() {
        assertEquals(paris, nameFrom(Service { onAnswer -> thread { onAnswer(listOf(address("Paris", null, "Île-de-France"))) } }))
        assertEquals(paris, nameFrom(Service { onAnswer -> repeat(3) { onAnswer(listOf(address("Paris", null, "Île-de-France"))) } }))
    }

    @Test
    fun `a phone without a service is not asked`() {
        val service = Service(isThere = { false }) { it(listOf(address("Paris"))) }
        assertNull(nameFrom(service))
        assertEquals(0, service.asked)
    }

    @Test
    fun `a service that is switched off, has no connection or breaks gives no name`() {
        assertNull("switched off, or no connection", nameFrom(Service { it(null) }))
        assertNull("nothing there", nameFrom())
        assertNull("it breaks", nameFrom(Service { throw IllegalStateException("example") }))
        assertNull("it breaks in another way", nameFrom(Service { throw IOException("example") }))
        assertNull("nobody knows whether it is there", nameFrom(Service(isThere = { throw SecurityException("example") }) { }))
    }

    @Test
    fun `a service that is not ready yet is asked once more`() {
        lateinit var service: Service
        service = Service { it(if (service.asked == 1) null else listOf(address("Paris", null, "Île-de-France"))) }
        assertEquals(paris, nameFrom(service))
        val broken = Service { it(null) }
        assertNull(nameFrom(broken))
        assertEquals("only once", 2, broken.asked)
        val empty = Service { it(emptyList()) }
        assertNull(nameFrom(empty))
        assertEquals("it has said that there is nothing", 1, empty.asked)
    }

    @Test
    fun `a slow service is not waited for, and its late answer does no harm`() {
        var late: ((List<Address>?) -> Unit)? = null
        val (name, time) = measureTimedValue { nameFrom(Service { late = it }) }
        assertNull(name)
        assertTrue("$time", time < 3.seconds)
        late!!(listOf(address("Paris")))
    }

    @Test
    fun `an answer that cannot be right is not used`() {
        assertNull("empty", nameFrom(address("", " ", "\n")))
        assertNull("only a number", nameFrom(address("75007")))
        assertNull("another town with this name", nameFrom(address("Paris", null, "Texas", "United States", "US", at = 33.66 to -95.56)))
        assertNull("no position on the Earth", nameFrom(address("Paris", at = 948.0 to 2.0)))
        val strange = nameFrom(address("Paris", null, " ", "", "France"))!!
        assertEquals("only what makes sense", PlaceName("Paris", null, null, null), strange)
        assertFalse(strange.isNearby)
    }
}
