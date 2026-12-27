package io.github.handsomevictor.weather.data.remote.vigilance

import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Orange
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Red
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Yellow
import io.github.handsomevictor.weather.domain.alerts.AlertPeriod
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Instant

/** The files are real bulletins of 20 October 2026, cut to some zones, see docs/api-notes.md. */
class BulletinTest {
    private val real = parseBulletin(testJson, fixture("vigilance/map_2026-10-20_1401.json"))
    private val texts = parseBulletinTexts(testJson, fixture("vigilance/texts_2026-10-20_1401.json"))

    private fun time(text: String) = Instant.parse("2026-10-${text}Z")

    @Test
    fun `a real bulletin`() {
        assertEquals(Instant.parse("2026-10-20T14:01:48Z"), real.updatedAt)
        assertEquals(Instant.parse("2026-10-20T14:00:00Z"), real.madeFor)
        assertEquals(setOf("06", "0610", "29", "2910", "2A", "2A10", "2B", "2B10", "30", "75", "83", "8310"), real.zones.keys)
        assertTrue(real.zones.values.all { it.end == Instant.parse("2026-10-21T22:00:00Z") })
        assertEquals(emptyMap<String, Warning>(), real.zones.getValue("75").phenomena)
        assertEquals(emptyMap<String, Warning>(), real.zones.getValue("2B10").phenomena)
        assertEquals(setOf("1", "2", "3", "4"), real.zones.getValue("2B").phenomena.keys)
    }

    @Test
    fun `an alert over midnight is one`() {
        val rain = real.zones.getValue("2B").phenomena.getValue("2").periods
        assertEquals(
            listOf(
                AlertPeriod(time("20T14:00:00"), time("20T18:00:00"), Red),
                AlertPeriod(time("20T18:00:00"), time("20T22:00:00"), Orange),
                AlertPeriod(time("20T22:00:00"), time("21T01:00:00"), Yellow),
            ),
            rain,
        )
        val wind = real.zones.getValue("29").phenomena.getValue("1").periods
        assertEquals(listOf(AlertPeriod(time("21T02:00:00"), time("21T18:00:00"), Yellow)), wind)
    }

    @Test
    fun `a flood has no times and counts for the whole bulletin`() {
        val flood = real.zones.getValue("30").phenomena.getValue("4").periods
        assertEquals(listOf(AlertPeriod(time("20T14:00:00"), time("21T22:00:00"), Orange)), flood)
    }

    @Test
    fun `colours as text, unknown ones, and a highest one without a time`() {
        fun phenomenon(id: String, highest: String, vararg colors: String): String {
            val parts = colors.withIndex().joinToString(",") { (i, color) ->
                """{"begin_time":"2026-10-20T1$i:00:00+00:00","end_time":"2026-10-20T1${i + 1}:00:00Z","color_id":$color}"""
            }
            return """{"phenomenon_id":$id,"phenomenon_max_color_id":$highest,"timelaps_items":[$parts]}"""
        }

        val phenomena = listOf(
            phenomenon("1", "\"3\"", "\"3\"", "1"),
            phenomenon("\"2\"", "4", "2", "3"),
            phenomenon("\"3\"", "5", "5"),
            phenomenon("\"5\"", "null", "null"),
            phenomenon("\"6\"", "0", "0", "1"),
        )
        val zone = parseBulletin(testJson, bulletinWith(phenomena.joinToString(","))).zones.getValue("29")
        fun level(id: String) = zone.phenomena[id]?.periods?.map { it.level }
        assertEquals(listOf(Orange), level("1"))
        assertEquals(listOf(AlertPeriod(time("20T10:00:00"), time("20T20:00:00"), Red)), zone.phenomena["2"]?.periods)
        assertEquals(listOf(Red), level("3"))
        assertEquals(setOf("1", "2", "3"), zone.phenomena.keys)
    }

    private fun bulletinWith(phenomena: String) = """
        {"product":{"update_time":"2026-10-20T10:00:03Z","periods":[{
        "begin_validity_time":"2026-10-20T10:00:00Z","end_validity_time":"2026-10-20T20:00:00Z",
        "timelaps":{"domain_ids":[{"domain_id":"29","phenomenon_items":[$phenomena]}]}}]}}
    """.trimIndent()

    @Test
    fun `an empty bulletin is an error and not a green one`() {
        assertThrows<IllegalArgumentException> {
            parseBulletin(testJson, """{"product":{"update_time":"2026-10-20T14:01:48Z","periods":[]}}""")
        }
        assertThrows<IllegalArgumentException> { parseBulletin(testJson, "<html>") }
    }

    @Test
    fun `texts about the phenomenon come first, then the general ones`() {
        val rain = checkNotNull(texts.about("2B", "2"))
        assertEquals("fr-FR", rain.language)
        assertEquals(
            "Épisode méditerranéen pluvio-orageux très actif nécessitant un suivi particulier, compte-tenu des intensités " +
                "pluvieuses marquées et des cumuls de pluie importants, " +
                "autant sur de courtes durées que sur la durée totale de l'épisode.",
            rain.headline,
        )
        val description = checkNotNull(rain.description)
        val titles = listOf("Qualification", "Observations notables", "Évolution prévue", "Faits nouveaux", "Situation générale")
        assertEquals(titles, description.lines().map { it.removeSuffix(" :") }.filter { it in titles })
        assertTrue(description.startsWith("Qualification :\nÉpisode"))
        assertEquals(rain.copy(description = null), checkNotNull(texts.about("2B10", "2")).copy(description = null))
    }

    @Test
    fun `a flood only has the general texts, and a department without texts has none`() {
        val flood = checkNotNull(texts.about("30", "4"))
        assertNull(flood.headline)
        assertTrue(checkNotNull(flood.description).startsWith("Faits nouveaux :\nMaintien de la vigilance rouge"))
        assertNull(texts.about("29", "1"))
        assertNull(texts.about("75", "2"))
    }

    @Test
    fun `texts belong to serious alerts of the same map or of an older one`() {
        val complete = real.with(texts)
        assertNotNull(complete.zones.getValue("2B").phenomena.getValue("2").text)
        assertNotNull(complete.zones.getValue("30").phenomena.getValue("4").text)
        assertNull(complete.zones.getValue("2B").phenomena.getValue("3").text)

        val next = parseBulletin(testJson, fixture("vigilance/map_2026-10-20_1708.json"))
        assertEquals(next, next.with(texts))
    }

    @ParameterizedTest
    @CsvSource(
        // Winter: 6:00 and 16:00 in Paris are 5:00 and 15:00 UTC.
        "2026-12-22T15:00:17Z, 2026-12-23T05:59:00Z, false",
        "2026-12-22T15:00:17Z, 2026-12-23T06:00:00Z, true",
        "2026-12-23T05:00:58Z, 2026-12-23T15:59:00Z, false",
        "2026-12-23T05:00:58Z, 2026-12-23T16:00:00Z, true",
        // The time in the file can be a little before the hour.
        "2026-12-23T14:51:00Z, 2026-12-24T01:00:00Z, false",
        "2026-12-23T09:00:04Z, 2026-12-24T01:00:00Z, true",
        // Summer: 4:00 and 14:00 UTC.
        "2026-07-14T14:00:09Z, 2026-07-15T04:59:00Z, false",
        "2026-07-14T14:00:09Z, 2026-07-15T05:00:00Z, true",
    )
    fun `a bulletin is too old an hour after the next one should be there`(updatedAt: Instant, now: Instant, isTooOld: Boolean) {
        assertEquals(isTooOld, real.copy(updatedAt = updatedAt).isTooOld(now))
    }
}
