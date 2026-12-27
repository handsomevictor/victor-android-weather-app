package io.github.handsomevictor.weather

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.cap.CapAlerts
import io.github.handsomevictor.weather.data.remote.cap.CapArea
import io.github.handsomevictor.weather.data.remote.cap.Cell
import io.github.handsomevictor.weather.data.remote.cap.parseCapMessage
import io.github.handsomevictor.weather.data.remote.cap.phenomenonIn
import io.github.handsomevictor.weather.data.remote.cap.withoutPlaces
import io.github.handsomevictor.weather.di.AlertsModule
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The XML reader and the regular expressions of Android are other ones than those of the unit tests, and only here the file with the
 * borders is a real asset.
 */
@RunWith(AndroidJUnit4::class)
class AlertsOnAndroidTest {
    private val zones = AlertsModule.frenchZones(InstrumentationRegistry.getInstrumentation().targetContext)
    private val bordeaux = GridPoint.of(44.84, -0.58)

    private val message = """
        <?xml version='1.0' encoding='utf-8'?>
        <!-- As the public alert server sends it. The text is made up. -->
        <alert xmlns="urn:oasis:names:tc:emergency:cap:1.2">
         <identifier>m1</identifier><sender>someone</sender><sent>2026-12-23T16:00:17+01:00</sent>
         <status>Actual</status><msgType>Alert</msgType>
         <info>
          <language>fr-FR</language><category>Met</category><event>Vigilance jaune inondations</event>
          <severity>Moderate</severity><expires>2026-12-24T00:00:00+01:00</expires><senderName>METEO-FRANCE</senderName>
          <description>Crues &amp; inondations</description>
          <parameter><valueName>awareness_type</valueName><value>12; flooding</value></parameter>
          <area><areaDesc>Gironde</areaDesc><polygon>45.6,-1.2 45.3,-0.7 44.9,0.3 44.2,-0.1 44.5,-1.3 45.6,-1.2</polygon></area>
         </info>
        </alert>
    """.trimIndent()

    @Test
    fun findsTheAlertsOfAPlaceInAMessage() {
        val place = Place(1, isCurrentLocation = false, "Bordeaux", null, null, "FR", "Europe/Paris", bordeaux)
        val messages = listOfNotNull(parseCapMessage(message, Cell.of(bordeaux).box))
        val alert = CapAlerts(zones).at(place, zones.at(bordeaux, "FR"), messages).single()
        assertEquals("meteofrance|33|Flood", alert.id)
        assertEquals("Crues & inondations", alert.texts.single().description)
        assertThrows(IllegalArgumentException::class.java) { parseCapMessage("<alert><info></alert>", Cell.of(bordeaux).box) }
    }

    @Test
    fun knowsTheNamesOfPlacesInAHeadline() {
        val areas = listOf(CapArea("Victoria: Snowy River and Snowy Mountains"), CapArea("Ain"))
        assertEquals("Severe Weather Warning", "Severe Weather Warning for the Snowy Mountains".withoutPlaces(areas))
        assertEquals("severe rain", "Snowy River: severe rain (Storm Bay)".withoutPlaces(areas))
        assertEquals("Метель", "Метель на Ямале".withoutPlaces(emptyList()))
        assertEquals("Снег", "Снег В Ямале".withoutPlaces(emptyList()))
        assertEquals(Phenomenon.Waves, phenomenonIn("風暴潮警告"))
        assertEquals(null, phenomenonIn("地质灾害气象风险"))
    }

    @Test
    fun findsTheZonesOfAPlace() {
        assertEquals(listOf("29", "2910"), zones.at(GridPoint.of(48.39, -4.49), null))
        assertEquals("Finistère", zones.nameOf("2910"))
    }
}
