@file:UseSerializers(EpochSeconds::class)

package io.github.handsomevictor.weather.data.remote.cap

import io.github.handsomevictor.weather.core.EpochSeconds
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import java.time.Instant

/**
 * A message in the Common Alerting Protocol, the format in which the weather services of the world publish their alerts. Only what
 * the app needs is kept, and only the areas around one [Cell]. So it is small enough to be saved.
 */
@Serializable
data class CapMessage(
    val id: String,
    /** The same one in all messages of an issuer. Often a mail address, so it is not for the screen. */
    val sender: String,
    val sent: Instant,
    /** "Alert", "Update" or "Cancel". */
    val type: String,
    /** The ids of all earlier messages that it replaces or cancels. */
    val references: Set<String> = emptySet(),
    val infos: List<CapInfo> = emptyList(),
)

/** What a message says about one event, for one time and in one language. */
@Serializable
data class CapInfo(
    val language: String,
    /** As in "Met" for weather and "Geo" for earthquakes. */
    val categories: Set<String> = emptySet(),
    val event: String = "",
    val severity: String? = null,
    val urgency: String? = null,
    val responses: Set<String> = emptySet(),
    val effective: Instant? = null,
    val onset: Instant? = null,
    val expires: Instant? = null,
    val senderName: String? = null,
    val headline: String? = null,
    val description: String? = null,
    val instruction: String? = null,
    val web: String? = null,
    /** Additions that only some issuers use. See [PARAMETERS]. */
    val parameters: Map<String, String> = emptyMap(),
    val areas: List<CapArea> = emptyList(),
) {
    companion object {
        /** The colour of the alert in Europe, as in "2; yellow; Moderate". */
        const val AWARENESS_LEVEL = "awareness_level"

        /** What the alert is about in Europe, as in "9; avalanches". */
        const val AWARENESS_TYPE = "awareness_type"

        /** The end of the event, in the USA and in Norway. In the USA [expires] is only the end of the message. */
        const val EVENT_ENDING_TIME = "eventEndingTime"

        /** The same in Canada. */
        const val EVENT_END_TIME = "Event_End_Time"

        /** The name of the alert in Canada, where [event] is often only "weather". */
        const val ALERT_NAME = "Alert_Name"

        /** What the USA call an event, as in "/O.CON.KBUF.WI.Y.0011.261223T1600Z-261224T1500Z/". */
        const val EVENT_CODE = "VTEC"

        val PARAMETERS = setOf(AWARENESS_LEVEL, AWARENESS_TYPE, EVENT_ENDING_TIME, EVENT_END_TIME, ALERT_NAME, EVENT_CODE)
    }
}

@Serializable
data class CapArea(
    val name: String,
    /** The only code of the area in a system that never changes. Null when it has none, or several. */
    val code: String? = null,
    val borders: List<Ring> = emptyList(),
    /** Parts inside of the borders that do not belong to the area. */
    val holes: List<Ring> = emptyList(),
    val circles: List<Circle> = emptyList(),
    /** It only concerns what lies higher. Null when it concerns everything. */
    val aboveMetres: Int? = null,
)

/** A closed line, in degrees. */
@Serializable
data class Ring(val latitudes: List<Double>, val longitudes: List<Double>)

@Serializable
data class Circle(val latitude: Double, val longitude: Double, val kilometres: Double)
