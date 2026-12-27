package io.github.handsomevictor.weather.ui.weather

import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.WeatherApp
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.openmeteo.parseForecast
import io.github.handsomevictor.weather.data.repo.PlaceWeather
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import io.github.handsomevictor.weather.work.RefreshOutcome
import io.github.handsomevictor.weather.work.RefreshStatus
import io.github.handsomevictor.weather.work.RefreshTrigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class WeatherStateTest {
    private val now = Instant.parse("2026-12-23T07:17:00Z")
    private val paris = Place(1, true, "Paris", "Île-de-France", "France", "FR", "Europe/Paris", GridPoint.of(48.8584, 2.2945))
    private val rio = Place(2, false, "Rio de Janeiro", "Rio de Janeiro", "Brazil", "BR", "America/Sao_Paulo", GridPoint.of(-22.9519, -43.2105))
    private val saved = PlaceWeather(parseForecast(testJson, fixture("openmeteo/forecast_with_yesterday.json"), now), null)

    private fun state(place: Place? = paris, weather: PlaceWeather? = null, running: RefreshTrigger? = null, outcome: RefreshOutcome? = null, location: Boolean = true) =
        weatherState(
            ApplicationProvider.getApplicationContext<WeatherApp>(), place, weather, RefreshStatus(listOfNotNull(running), outcome), now, location,
            phone = ZoneId.of("Europe/Paris"),
        )

    @Test
    fun `saved weather is shown whatever a refresh does`() {
        for (outcome in RefreshOutcome.entries + null) for (running in RefreshTrigger.entries + null) {
            val state = state(weather = saved, running = running, outcome = outcome)
            assertTrue(state.content is WeatherContent.Loaded)
            assertTrue(state.subtitle!!.startsWith("My location · Updated 08:17"))
            assertEquals(running != null && running != RefreshTrigger.Pulled, state.isUpdating)
            assertEquals(running == RefreshTrigger.Pulled, state.isPulled)
        }
    }

    @Test
    fun `an automatic refresh and one of the user show only one sign`() {
        val both = RefreshStatus(listOf(RefreshTrigger.AppOpened, RefreshTrigger.Pulled), null)
        val state = weatherState(ApplicationProvider.getApplicationContext<WeatherApp>(), paris, saved, both, now, hasLocation = true)
        assertTrue(state.isPulled)
        assertFalse(state.isUpdating)
    }

    @Test
    fun `saved weather stays when a refresh fails, and one word says why`() {
        fun subtitle(outcome: RefreshOutcome, running: RefreshTrigger? = null) = state(weather = saved, running = running, outcome = outcome).subtitle
        assertEquals("My location · Updated 08:17 · no connection", subtitle(RefreshOutcome.NoConnection))
        assertEquals("My location · Updated 08:17 · refresh failed", subtitle(RefreshOutcome.SourceError))
        assertEquals("the phone has a network", subtitle(RefreshOutcome.SourceError), subtitle(RefreshOutcome.Unreachable))
        assertEquals("My location · Updated 08:17", subtitle(RefreshOutcome.Updated))
        assertEquals("My location · Updated 08:17", subtitle(RefreshOutcome.NoConnection, running = RefreshTrigger.Pulled))
        assertTrue(state(weather = saved, outcome = RefreshOutcome.NoConnection).content is WeatherContent.Loaded)
    }

    @Test
    fun `without saved weather there is a skeleton, and then the reason why nothing came`() {
        assertEquals(WeatherContent.Loading, state().content)
        assertEquals(WeatherContent.Loading, state(running = RefreshTrigger.AppOpened, outcome = RefreshOutcome.NoConnection).content)
        assertEquals(WeatherContent.Loading, state(outcome = RefreshOutcome.Updated).content)
        assertEquals(WeatherContent.Problem(R.string.problem_no_connection), state(outcome = RefreshOutcome.NoConnection).content)
        assertEquals(WeatherContent.Problem(R.string.problem_unreachable), state(outcome = RefreshOutcome.Unreachable).content)
        assertEquals(WeatherContent.Problem(R.string.problem_source_error), state(outcome = RefreshOutcome.SourceError).content)
        assertEquals(WeatherContent.Problem(R.string.problem_paused), state(outcome = RefreshOutcome.Paused).content)
        assertEquals(WeatherContent.Problem(R.string.problem_unreadable), state(outcome = RefreshOutcome.UnreadableAnswer).content)
        // The skeleton already says that something is coming.
        assertFalse(state(running = RefreshTrigger.Pulled).isPulled)
    }

    @Test
    fun `without a place it asks for the location, once it is allowed it looks for it`() {
        assertEquals(WeatherContent.NeedsLocation, state(place = null, location = false, outcome = RefreshOutcome.NoPlace).content)
        assertEquals("Victor Weather", state(place = null, location = false).title)
        assertEquals(WeatherContent.Loading, state(place = null, running = RefreshTrigger.Pulled).content)
        assertEquals(WeatherContent.Problem(R.string.problem_no_location), state(place = null, outcome = RefreshOutcome.NoPlace).content)
    }

    private fun abroad(zone: String, place: Place = rio) =
        state(place = place, weather = saved.copy(forecast = saved.forecast.copy(zone = ZoneId.of(zone))))

    @Test
    fun `the page says so when the clocks at the place show another time`() {
        assertEquals("Local time 04:17 · Updated 04:17", abroad("America/Sao_Paulo").subtitle)
        assertEquals("the day is not the one of the phone", "Local time yesterday 21:17 · Updated 21:17", abroad("Pacific/Honolulu").subtitle!!.replace(",", ""))
        assertEquals("another zone with the same time", "Updated 08:17", abroad("Europe/Berlin").subtitle)
        assertEquals("My location · Local time 07:17 · Updated 07:17", abroad("Europe/London", paris).subtitle)
    }

    @Test
    fun `every time on a page is in the zone of its place`() {
        fun page(zone: String) = (abroad(zone).content as WeatherContent.Loaded).page
        fun WeatherPage.firstLabels() = hours!!.labels.take(3).map { it.text }
        assertEquals(listOf("Now", "09:00", "10:00"), page("Europe/Paris").firstLabels())
        assertEquals(listOf("Now", "05:00", "06:00"), page("America/Sao_Paulo").firstLabels())
        assertEquals(listOf("Now", "17:00", "18:00"), page("Asia/Tokyo").firstLabels())
        val sun = listOf("Europe/Paris", "America/Sao_Paulo", "Asia/Tokyo").map { zone -> page(zone).metrics.single { it.label == R.string.metric_sun }.value }
        assertEquals("$sun", 3, sun.toSet().size)
    }

    @Test
    fun `a place without a name is the current location`() {
        val state = state(place = paris.copy(name = ""), weather = saved)
        assertEquals("Current location", state.title)
        assertEquals("Updated 08:17", state.subtitle)
    }
}
