package io.github.handsomevictor.weather.data.remote.cap

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.vigilance.METEO_FRANCE
import io.github.handsomevictor.weather.data.remote.vigilance.parseBulletin
import io.github.handsomevictor.weather.data.remote.vigilance.report
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertAction
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Orange
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Red
import io.github.handsomevictor.weather.domain.alerts.AlertLevel.Yellow
import io.github.handsomevictor.weather.domain.alerts.AlertPeriod
import io.github.handsomevictor.weather.domain.alerts.AlertPhone
import io.github.handsomevictor.weather.domain.alerts.AlertReport
import io.github.handsomevictor.weather.domain.alerts.FrenchZones
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import io.github.handsomevictor.weather.fixture
import io.github.handsomevictor.weather.testJson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.File
import java.time.Instant
import java.time.Year

class CapAlertsTest {
    private val zones = FrenchZones { File("src/main/assets/alert-zones-france.txt").readText() }
    private val alerts = CapAlerts(zones)
    private val niagara = place(1, "Niagara Falls", 43.08, -79.07, "US")

    private fun place(id: Long, name: String, latitude: Double, longitude: Double, country: String?) =
        Place(id, isCurrentLocation = false, name, null, null, country, "UTC", GridPoint.of(latitude, longitude))

    private fun alertsAt(place: Place, vararg texts: String): List<Alert> {
        val messages = texts.mapNotNull { parseCapMessage(it, Cell.of(place.point).box) }
        return alerts.at(place, zones.at(place.point, place.countryCode), messages)
    }

    private fun alertAt(place: Place, vararg texts: String) = alertsAt(place, *texts).single()

    // France: the same alerts by two ways.

    private val realFrenchMessages =
        listOf("avalanches_today", "avalanches_tomorrow", "waves_tomorrow", "floods_today", "floods_tomorrow")
            .map { fixture("cap/france_$it.xml") }.toTypedArray()

    @Test
    fun `real messages have the same keys as the real bulletin of the same minute`() {
        val bulletin = parseBulletin(testJson, fixture("vigilance/map_2026-12-23_1500.json"))
        val places = listOf(
            place(1, "Biarritz", 43.48, -1.56, "FR"),
            place(2, "Bordeaux", 44.84, -0.58, "FR"),
            place(3, "Lourdes", 43.09, -0.05, "FR"),
            place(4, "Briançon", 44.90, 6.63, "FR"),
            place(5, "Brest", 48.39, -4.49, "FR"),
            place(6, "Paris", 48.86, 2.35, "FR"),
            place(7, "Pau", 43.30, -0.37, "FR"),
        )
        val expected = listOf(
            setOf("meteofrance|64|Avalanche", "meteofrance|6410|Waves"),
            setOf("meteofrance|33|Flood"),
            setOf("meteofrance|65|Avalanche"),
            setOf("meteofrance|05|Avalanche"),
            setOf("meteofrance|2910|Waves"),
            emptySet(),
            setOf("meteofrance|64|Avalanche"), // The waves are only at the coast of this department.
        )
        for ((place, keys) in places.zip(expected)) {
            val direct = bulletin.report(zones.at(place.point, "FR"), emptyList(), zones).alerts
            val other = alertsAt(place, *realFrenchMessages)
            assertEquals(keys, direct.map { it.id }.toSet(), place.name)
            assertEquals(keys, other.map { it.id }.toSet(), place.name)
            assertEquals(direct.map { it.key to it.level }.toSet(), other.map { it.key to it.level }.toSet())
        }
    }

    @Test
    fun `changing between the two ways makes no sound and ends nothing`() {
        val bulletin = parseBulletin(testJson, fixture("vigilance/map_2026-12-23_1500.json"))
        val biarritz = place(1, "Biarritz", 43.48, -1.56, "FR")
        val direct = bulletin.report(listOf("64", "6410"), emptyList(), zones)
        val other = AlertReport(alertsAt(biarritz, *realFrenchMessages))
        for (order in listOf(listOf(direct, other, direct), listOf(other, direct, other))) {
            val phone = AlertPhone().apply {
                minimum = Yellow
                now = Instant.parse("2026-12-23T15:20:00Z")
            }
            phone.receives(order.first())
            assertEquals(listOf(AlertAction.New, AlertAction.New), phone.takeActions())
            order.drop(1).forEach { phone.receives(it) }
            assertEquals(emptyList<AlertAction>(), phone.takeActions().filter { it.sounds || it == AlertAction.Over })
            // The direct way knows the hours. The other one only has whole days.
            val waves = phone.state(AlertKey(METEO_FRANCE, "6410", Phenomenon.Waves)).alert
            assertEquals(Instant.parse("2026-12-24T13:00:00Z") to Instant.parse("2026-12-24T19:00:00Z"), waves.start to waves.end)
        }
    }

    @Test
    fun `everything about a real message`() {
        val alert = alertsAt(place(1, "Briançon", 44.90, 6.63, "FR"), realFrenchMessages.first()).single()
        assertEquals("Hautes-Alpes", alert.areaName) // The message has no hyphen.
        assertEquals("Météo-France", alert.issuerName)
        assertEquals("https://vigilance.meteofrance.fr/fr/hautes-alpes", alert.link)
        assertEquals(Instant.parse("2026-12-23T15:00:07Z") to Instant.parse("2026-12-23T23:00:00Z"), alert.start to alert.end)
        assertEquals(Instant.parse("2026-12-23T15:00:19Z"), alert.sourceTime)
        assertEquals(Yellow, alert.level)
        assertTrue(alert.isBestEffort)
        assertEquals("Moderate avalanches warning", alert.textIn("zh")?.headline)
        assertEquals("Moderate avalanches warning", alert.textIn("en")?.headline)
    }

    @Test
    fun `a place in France only has alerts of Météo-France, matched by the name`() {
        val strasbourg = place(1, "Strasbourg", 48.58, 7.75, "FR")
        val outline = "48.0,7.0 49.0,7.0 49.0,8.0 48.0,8.0 48.0,7.0"
        val neighbour = messageText(infoText(areas = listOf(areaText("Ortenaukreis", outline))))
        assertEquals(emptyList<Alert>(), alertsAt(strasbourg, neighbour))

        fun french(area: String) =
            messageText(infoText(more = "<senderName>Meteo France</senderName>", areas = listOf(areaText(area, outline))))
        assertEquals("meteofrance|67|Wind", alertAt(strasbourg, french("Bas-Rhin")).id)
        assertEquals("meteofrance|67|Wind", alertAt(strasbourg, french("BAS RHIN")).id)
        assertEquals(emptyList<Alert>(), alertsAt(strasbourg, french("Haut-Rhin")))
        // An unknown name: then the outline has to do.
        assertEquals("meteofrance|67|Wind", alertAt(strasbourg, french("Alsace du Nord")).id)
    }

    @Test
    fun `a place in another country can have an alert of Météo-France, with the same key as in France`() {
        val monaco = place(1, "Monaco", 43.74, 7.42, "MC")
        val outline = "43.4,6.6 44.4,6.6 44.4,7.8 43.4,7.8 43.4,6.6"
        val info = infoText(more = "<senderName>METEO-FRANCE</senderName>", areas = listOf(areaText("Alpes-Maritimes", outline)))
        assertEquals("meteofrance|06|Wind", alertAt(monaco, messageText(info)).id)
    }

    // The habits of other weather services.

    @Test
    fun `the USA have the real end in a parameter, and no code for the area`() {
        val text = messageText(
            infoText(
                event = "Lake Effect Snow Warning",
                severity = "Extreme",
                onset = "2026-12-24T19:00:00-05:00",
                expires = "2026-12-23T18:00:00-05:00",
                parameters = mapOf("eventEndingTime" to "2026-12-26T07:00:00-05:00"),
                more = "<senderName>NWS Buffalo NY</senderName><headline>Until Saturday</headline><web>http://www.weather.gov</web>",
                areas = listOf(areaText("Northern Erie; Genesee", codes = listOf("SAME" to "036029", "SAME" to "036037"))),
            ),
        )
        val alert = alertAt(niagara, text)
        assertEquals("weather-service|place:1|SnowIce", alert.id)
        assertEquals(Red, alert.level)
        assertEquals(Instant.parse("2026-12-25T00:00:00Z") to Instant.parse("2026-12-26T12:00:00Z"), alert.start to alert.end)
        assertEquals("Northern Erie; Genesee", alert.areaName)
        assertEquals("NWS Buffalo NY", alert.issuerName)
        assertEquals("http://www.weather.gov", alert.link)
        assertEquals("Lake Effect Snow Warning", alert.textIn("zh")?.event)
    }

    /** Real times of December 24, 2026 at the harbour of New York. */
    @Test
    fun `two events of the USA keep their own ends and their own texts`() {
        fun message(id: String, event: String, number: String, end: String, text: String) = messageText(
            infoText(
                event = event,
                onset = "2026-12-24T02:00:00-05:00",
                expires = "2026-12-24T17:00:00-05:00",
                parameters = mapOf("VTEC" to "/O.EXT.KOKX.$number.000000T0000Z-261225T0000Z/", "eventEndingTime" to end),
                more = "<headline>$text</headline>",
            ),
            id = id, sender = "noaa.gov", sent = "2026-12-24T02:14:00-05:00",
        )
        val phone = AlertPhone().apply {
            minimum = Yellow
            now = Instant.parse("2026-12-24T13:00:00Z")
        }
        val advisory = message("m1", "Wind Advisory", "WI.Y.0007", "2026-12-24T19:00:00-05:00", "until 7 PM")
        val gale = message("m2", "Gale Warning", "GL.W.0028", "2026-12-24T22:00:00-05:00", "until 10 PM")
        phone.receives(AlertReport(alertsAt(niagara, advisory, gale)))
        assertEquals("noaa.gov|place:1|Wind|KOKX.WI.Y.0007", phone.states.first().alert.id)
        assertEquals(
            mapOf("until 7 PM" to Instant.parse("2026-12-25T00:00:00Z"), "until 10 PM" to Instant.parse("2026-12-25T03:00:00Z")),
            phone.states.associate { it.alert.textIn("en")?.headline to it.alert.end },
        )

        // The next message about the same event is the same alert.
        phone.takeActions()
        phone.receives(AlertReport(alertsAt(niagara, advisory.replace("O.EXT", "O.CON").replace("T19:00", "T18:00"))))
        assertEquals(listOf(AlertAction.Changed), phone.takeActions())
    }

    @Test
    fun `an alert next to the place counts only when it is worse than the one around it`() {
        val sea = areaText("harbour", "42.6,-79.06 43.6,-79.06 43.6,-78.6 42.6,-78.6 42.6,-79.06", codes = listOf("ZONE" to "sea"))
        val city = messageText(infoText(expires = "2026-12-24T19:00:00-05:00"), id = "city")
        fun harbour(severity: String, event: String = "Gale Warning") =
            messageText(infoText(event = event, severity = severity, areas = listOf(sea)), id = "sea")
        assertEquals(listOf("Niagara"), alertsAt(niagara, city, harbour("Moderate")).map { it.areaName })
        assertEquals(listOf("Niagara", "harbour"), alertsAt(niagara, city, harbour("Severe")).map { it.areaName })
        assertEquals(listOf("Niagara", "harbour"), alertsAt(niagara, city, harbour("Moderate", "Dense Fog Advisory")).map { it.areaName })
        assertEquals(listOf("harbour"), alertsAt(niagara, harbour("Moderate")).map { it.areaName })
    }

    /** Also real: a flood at the coast until 10:00 in a message that is valid until 11:00. */
    @Test
    fun `the end is the one of the event, also when the message is valid for longer`() {
        val info = infoText(
            onset = "2026-12-24T05:00:00-05:00", expires = "2026-12-24T11:00:00-05:00",
            parameters = mapOf("eventEndingTime" to "2026-12-24T10:00:00-05:00"),
        )
        assertEquals(Instant.parse("2026-12-24T15:00:00Z"), alertAt(niagara, messageText(info, sender = "noaa.gov")).end)
    }

    @Test
    fun `an alert whose end nobody has said is not lost`() {
        val china = messageText(infoText(expires = null), sender = "City_Meteorological_Observatory")
        assertEquals(Instant.parse("2026-12-23T18:00:00Z") to false, alertAt(niagara, china).run { start to isEndKnown })
        // One day after the message, on the second. The text says something else.
        val copied = messageText(infoText(expires = "2026-12-24T12:00:00-00:00"), sender = "City_Meteorological_Observatory")
        assertFalse(alertAt(niagara, copied).isEndKnown)
        // A flood "until further notice" that begins after the message itself is over.
        val flood = infoText(event = "Flood Warning", onset = "2026-12-25T01:00:00-05:00", expires = "2026-12-24T16:15:00-05:00")
        val open = alertAt(niagara, messageText(flood, sender = "noaa.gov"))
        assertEquals(Instant.parse("2026-12-25T06:00:00Z") to false, open.start to open.isEndKnown)
        // Everybody else means the end of the event.
        val address = listOf("somebody_a", "weather.example").joinToString("@")
        assertTrue(alertAt(niagara, messageText(infoText(), sender = address)).isEndKnown)
    }

    /** As Russia does it: each language is a message of its own. */
    @Test
    fun `the same message in two languages is one alert`() {
        fun message(language: String, event: String, area: String) =
            messageText(infoText(event = event, language = language, areas = listOf(areaText(area))), id = "m1.${language.uppercase()}")

        val wind = alertAt(niagara, message("ru", "Ветер", "юг"), message("en", "Wind", "South"))
        assertEquals("weather-service|place:1|Wind", wind.id)
        assertEquals(listOf("en", "ru"), wind.texts.map { it.language })
        assertEquals("South", wind.areaName)
        val others = arrayOf(message("ru", "Прочие опасности", "юг"), message("en", "Other dangers", "South"))
        val other = alertAt(niagara, *others)
        assertEquals("Other dangers", other.textIn("en")?.event)
        assertEquals("Other dangers", other.textIn("zh")?.event)
        // Also while the server does not list one of them.
        val (russian, english) = others.map { checkNotNull(parseCapMessage(it, Cell.of(niagara.point).box)) }
        assertEquals(listOf(other), alerts.at(niagara, emptyList(), listOf(russian), missing = listOf(english)))

        // Without the English one, the app knows the word, and the text stays as it is.
        val alone = alertAt(niagara, message("ru", "Ветер", "юг"))
        assertEquals(wind.id, alone.id)
        assertEquals("Ветер", alone.textIn("en")?.event)

        // Two messages of the same minute stay two.
        val snow = message("en", "Snow", "South").replace("m1", "m2")
        val both = alertsAt(niagara, message("ru", "Ветер", "юг"), snow)
        assertEquals(setOf(Phenomenon.Wind, Phenomenon.SnowIce), both.map { it.key.phenomenon }.toSet())
    }

    @Test
    fun `Canada has the name in a parameter, two languages, and parts that are over`() {
        fun info(language: String, name: String, onset: String?, expires: String) = infoText(
            event = "weather",
            language = language,
            severity = "Minor",
            onset = onset,
            expires = expires,
            parameters = mapOf(
                "layer:EC-MSC-SMC:1.0:Alert_Name" to name,
                "layer:EC-MSC-SMC:1.1:Event_End_Time" to "2026-12-25T00:00:00.000Z",
            ).filterKeys { onset != null || "Name" in it },
        )
        val text = messageText(
            info("en-CA", "special weather statement", "2026-12-23T12:00:00-00:00", "2026-12-24T00:59:19-00:00"),
            info("fr-CA", "bulletin spécial", "2026-12-23T12:00:00-00:00", "2026-12-24T00:59:19-00:00"),
            // "Changed" in another part of the country: it ends when it begins.
            info("en-CA", "special weather statement", null, "2026-12-23T12:00:00-00:00"),
            info("fr-CA", "bulletin spécial", null, "2026-12-23T12:00:00-00:00"),
        )
        val alert = alertAt(niagara, text)
        assertEquals("weather-service|place:1|Other|special weather statement", alert.id)
        assertEquals(listOf("special weather statement", "bulletin spécial"), alert.texts.map { it.event })
        assertEquals(Instant.parse("2026-12-25T00:00:00Z"), alert.end)
    }

    @Test
    fun `China has the office as the sender, a person as its name, and blue alerts`() {
        val beijing = place(1, "北京", 39.90, 116.40, "CN")
        val outline = "39.5,116.0 40.5,116.0 40.5,117.0 39.5,117.0 39.5,116.0"
        fun info(language: String, event: String, area: String) = infoText(
            event = event,
            language = language,
            severity = "Minor",
            more = "<senderName>a person</senderName>",
            areas = listOf(areaText(area, outline, codes = listOf("CPEAS Geographic Code" to "110000000000"))),
        )
        val infos = arrayOf(info("en-US", "cold wave", "Beijing"), info("zh-CN", "寒潮", "北京市"))
        val alert = alertAt(beijing, messageText(*infos, sender = "City_Meteorological_Observatory"))
        assertEquals("City_Meteorological_Observatory|CPEAS Geographic Code:110000000000|Cold", alert.id)
        assertEquals("City Meteorological Observatory", alert.issuerName)
        assertEquals(Yellow, alert.level)
        assertEquals("寒潮", alert.textIn("zh")?.event)
        assertEquals("cold wave", alert.textIn("en")?.event)
    }

    @Test
    fun `Italy has numbers for everything, and two places in one area share the alert`() {
        val turin = place(1, "Torino", 45.07, 7.69, "IT")
        val other = place(2, "Moncalieri", 45.00, 7.68, "IT")
        val outline = "44.0,7.0 46.0,7.0 46.0,9.0 44.0,9.0 44.0,7.0"
        val parameters = mapOf("awareness_level" to "3; orange; Severe", "awareness_type" to "4; Fog")
        fun info(language: String, event: String) = infoText(
            event = event,
            language = language,
            onset = "2026-12-24T01:00:00+01:00",
            expires = "2026-12-24T06:59:00+01:00",
            parameters = parameters,
            areas = listOf(areaText("Piemonte", outline, codes = listOf("EMMA_ID" to "IT005"))),
        )
        val text = messageText(info("en-GB", "Orange Fog Warning"), info("it-IT", "Arancione Nebbia Allerta"))
        val alert = alertAt(turin, text)
        assertEquals("weather-service|EMMA_ID:IT005|Fog", alert.id)
        assertEquals(alert, alertAt(other, text))
        assertEquals(Orange, alert.level)
        assertEquals(Instant.parse("2026-12-24T06:00:00Z"), alert.end) // The full hour.
        assertEquals("Orange Fog Warning", alert.textIn("zh")?.event)
        assertEquals("Arancione Nebbia Allerta", alert.textIn("it")?.event)
        assertEquals("Orange Fog Warning", alert.textIn("en")?.event)

        val green = text.replace("3; orange; Severe", "1; green; Minor")
        assertEquals(emptyList<Alert>(), alertsAt(turin, green))
    }

    @Test
    fun `Spain sends one message for every part of the time, and they become one alert`() {
        fun part(id: String, onset: String, expires: String) = messageText(
            infoText(event = "Moderate fog warning", onset = onset, expires = expires),
            id = id,
            sent = "2026-12-23T10:03:32-00:00",
        )
        val phone = AlertPhone().apply {
            minimum = Yellow
            now = Instant.parse("2026-12-23T11:00:00Z")
        }
        val parts = alertsAt(
            niagara,
            part("m1", "2026-12-23T22:00:00+01:00", "2026-12-24T11:59:59+01:00"),
            part("m2", "2026-12-24T22:00:00+01:00", "2026-12-24T23:59:59+01:00"),
            part("m3", "2026-12-25T00:00:00+01:00", "2026-12-25T11:59:59+01:00"),
        )
        assertEquals(3, parts.size)
        phone.receives(AlertReport(parts))
        assertEquals(listOf(AlertAction.New), phone.takeActions())
        assertEquals(
            listOf(
                AlertPeriod(Instant.parse("2026-12-23T21:00:00Z"), Instant.parse("2026-12-24T11:00:00Z"), Yellow),
                AlertPeriod(Instant.parse("2026-12-24T21:00:00Z"), Instant.parse("2026-12-25T11:00:00Z"), Yellow),
            ),
            phone.states.single().alert.periods,
        )
    }

    @Test
    fun `Germany has holes in its areas, heights, and one name for all of them`() {
        val hole = "EXCLUDE_POLYGON" to "43.0,-79.2 43.2,-79.2 43.2,-79.0 43.0,-79.0 43.0,-79.2"
        val outside = place(2, "Elsewhere", 43.30, -79.07, "US")
        val text = messageText(infoText(areas = listOf(areaText("polygonal event area", codes = listOf(hole)))))
        assertEquals(emptyList<Alert>(), alertsAt(niagara, text))
        assertEquals("Elsewhere", alertAt(outside, text).areaName)
        assertEquals("polygonal event area", alertAt(outside.copy(name = ""), text).areaName)

        val high = messageText(infoText(areas = listOf(areaText("polygonal event area", more = "<altitude>3280.8399</altitude>"))))
        assertEquals("Niagara Falls, ≥ 1000 m", alertAt(niagara, high).areaName)
    }

    // What counts, and what does not.

    @Test
    fun `a message that is over before it begins is no alert`() {
        assertEquals(emptyList<Alert>(), alertsAt(niagara, messageText(infoText(expires = "2026-12-23T18:00:00-00:00"))))
        // Canada says so that a part of an event is over.
        val over = infoText(onset = null, expires = "2026-12-23T12:00:00-00:00")
        assertEquals(emptyList<Alert>(), alertsAt(niagara, messageText(over, sender = "canada.ca")))
        assertEquals(Instant.parse("2026-12-23T12:00:00Z"), alertAt(niagara, messageText(infoText(onset = null))).start)
    }

    // Names of places are no dangers.

    private val sydney = place(1, "Sydney", -33.87, 151.21, "AU")

    /** In summer, and not a word about snow except the name of the mountains. */
    @Test
    fun `a severe weather warning for the Snowy Mountains is not about snow`() {
        val alert = alertAt(sydney, fixture("cap/australia_severe_weather.xml"))
        assertEquals(Phenomenon.Other to "severe weather warning", alert.key.phenomenon to alert.key.event)
        assertEquals("Severe Weather Warning", alert.texts.single().event)
        assertTrue(alert.texts.single().description.orEmpty().startsWith("DAMAGING SOUTHERLY WINDS"))
        val sheep = alertAt(sydney, fixture("cap/australia_sheep_graziers.xml"))
        assertEquals(Phenomenon.Other to "Sheep Grazier Warning", sheep.key.phenomenon to sheep.texts.single().event)
    }

    @Test
    fun `the headline says what it is about when the name does not`() {
        val alert = alertAt(sydney, fixture("cap/australia_coastal_hazard.xml"))
        assertEquals(Phenomenon.Waves to "Coastal Hazard Warning", alert.key.phenomenon to alert.texts.single().event)

        fun kindOf(headline: String, category: String = "Met", area: String = "area"): List<Phenomenon> {
            val info = infoText("Something", category = category, more = "<headline>$headline</headline>", areas = listOf(areaText(area)))
            return alertsAt(niagara, messageText(info)).map { it.key.phenomenon }
        }
        assertEquals(listOf(Phenomenon.AirQuality), kindOf("Air Quality Alert for NW Coastal LA"))
        assertEquals(listOf(Phenomenon.ForestFire), kindOf("Wildfire - West Melson", category = "Fire"))
        assertEquals(listOf(Phenomenon.Other), kindOf("Storm Bay weather warning", area = "Tasmania: Storm Bay and Channel"))
        // A test and an accident, both real.
        assertEquals(emptyList<Phenomenon>(), kindOf("REQUIRED WEEKLY TEST OF THE SOUTHERN NEVADA OPERATIONAL AREA", category = "Other"))
        assertEquals(emptyList<Phenomenon>(), kindOf("HAZMAT FIRE IN MOUNT BARKER", category = "CBRNE"))
    }

    @Test
    fun `in China the headline begins with the name of the office`() {
        val text = messageText(
            infoText(event = "地质灾害气象风险", language = "zh-CN", more = "<headline>长沙市气象台发布地质灾害气象风险蓝色预警</headline>"),
            sender = "Changsha_Meteorological_Observatory",
        )
        assertEquals(Phenomenon.Other, alertAt(niagara, text).key.phenomenon)
    }

    @Test
    fun `ice on ships is ice, and high tides in England are a flood`() {
        val ship = place(1, "Bjørnøya", 73.0, 18.0, null)
        assertEquals(Phenomenon.SnowIce, alertAt(ship, fixture("cap/norway_icing.xml")).key.phenomenon)
        val warrington = place(1, "Warrington", 53.35, -2.6, "GB")
        assertEquals(Phenomenon.Flood, alertAt(warrington, fixture("cap/england_high_tides.xml")).key.phenomenon)
    }

    @Test
    fun `an end that nobody can read is not known`() {
        for (end in listOf("", "until further notice", "2026-12-24T18:00", "+${Year.MAX_VALUE}-12-31T23:59:59Z")) {
            val alert = alertAt(niagara, messageText(infoText(expires = null, parameters = mapOf("eventEndingTime" to end))))
            assertFalse(alert.isEndKnown, end)
        }
    }

    @Test
    fun `an all-clear is no alert`() {
        assertEquals(emptyList<Alert>(), alertsAt(niagara, messageText(infoText(more = "<urgency>Past</urgency>"))))
        assertEquals(emptyList<Alert>(), alertsAt(niagara, messageText(infoText(more = "<responseType>AllClear</responseType>"))))
    }

    /** One message: strong wind in the east, and no more in the bay of Melbourne. */
    @Test
    fun `a part of a warning that Australia cancels is no alert`() {
        val text = fixture("cap/australia_wind_cancelled.xml")
        assertEquals(emptyList<Alert>(), alertsAt(place(1, "Melbourne", -37.81, 144.96, "AU"), text))
        val east = alertsAt(place(1, "Mallacoota", -37.7, 149.7, "AU"), text)
        assertEquals(List(2) { Phenomenon.Wind }, east.map { it.key.phenomenon }, "today and tomorrow")
    }

    @Test
    fun `earthquakes and the police are not for a weather app, but a flood always is`() {
        fun of(category: String, event: String) = alertsAt(niagara, messageText(infoText(event = event, category = category)))
        assertEquals(emptyList<Alert>(), of("Geo", "Earthquake"))
        assertEquals(emptyList<Alert>(), of("Safety", "Missing person"))
        assertEquals(Phenomenon.Flood, of("Safety", "Hochwasser").single().key.phenomenon)
        assertEquals("tsunami warning", of("Met", "Tsunami Warning").single().key.event)
    }

    @Test
    fun `an update replaces the messages before it, and a cancellation ends them`() {
        val first = messageText(infoText(severity = "Moderate"), id = "m1")
        val second = messageText(infoText(severity = "Severe"), id = "m2", type = "Update", references = "weather-service,m1,time")
        val cancel = messageText(infoText(), id = "m3", type = "Cancel", references = "weather-service,m1,time weather-service,m2,time")
        assertEquals(listOf(Yellow), alertsAt(niagara, first).map { it.level })
        assertEquals(listOf(Orange), alertsAt(niagara, first, second).map { it.level })
        assertEquals(listOf(Orange), alertsAt(niagara, second, first).map { it.level })
        assertEquals(emptyList<Alert>(), alertsAt(niagara, first, second, cancel))
        assertEquals(emptyList<Alert>(), alertsAt(niagara, cancel))
    }

    @Test
    fun `two events in one message keep their texts apart`() {
        val text = messageText(
            infoText(event = "Wind Advisory", language = "en-CA"),
            infoText(event = "Flood Watch", language = "en-CA"),
            infoText(event = "avis de vent", language = "fr-CA"),
            infoText(event = "veille d'inondation", language = "fr-CA"),
        )
        assertEquals(
            mapOf(
                Phenomenon.Wind to listOf("Wind Advisory", "avis de vent"),
                Phenomenon.Flood to listOf("Flood Watch", "veille d'inondation"),
            ),
            alertsAt(niagara, text).associate { alert -> alert.key.phenomenon to alert.texts.map { it.event } },
        )
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        "inside, -78.61, true",
        "0.8 km outside, -78.59, true",
        "1.6 km outside, -78.58, false",
    )
    fun `a place just outside of an area belongs to it`(name: String, longitude: Double, isConcerned: Boolean) {
        assertEquals(isConcerned, alertsAt(place(1, name, 43.08, longitude, "US"), messageText(infoText())).isNotEmpty())
    }

    @Test
    fun `the area around the place is better than one close to it`() {
        val east = areaText("east", "42.6,-79.06 43.6,-79.06 43.6,-78.6 42.6,-78.6 42.6,-79.06")
        val west = areaText("west", "42.6,-79.6 43.6,-79.6 43.6,-79.06 42.6,-79.06 42.6,-79.6")
        assertEquals("west", alertAt(niagara, messageText(infoText(areas = listOf(east, west)))).areaName)
        assertEquals("east", alertAt(niagara, messageText(infoText(areas = listOf(east)))).areaName)
    }

    @Test
    fun `a circle is an area too`() {
        fun circle(kilometres: Int) =
            messageText(infoText(areas = listOf(areaText(outline = null, more = "<circle>43.17,-79.07 $kilometres</circle>"))))
        assertFalse(alertsAt(niagara, circle(20)).isEmpty())
        assertEquals(emptyList<Alert>(), alertsAt(niagara, circle(5)))
    }

    @Test
    fun `only the address of a page becomes a link`() {
        fun linkOf(web: String) = alertAt(niagara, messageText(infoText(more = "<web>$web</web>"))).link
        assertEquals("https://example.org/a", linkOf("https://example.org/a"))
        assertEquals(null, linkOf("javascript:alert(1)"))
        assertEquals(null, linkOf("www.example.org"))
    }
}
