package io.github.handsomevictor.weather.domain.alerts

import java.time.Instant

/** The order counts: the last one is the most serious. */
enum class AlertLevel { Yellow, Orange, Red }

/** What the alert is about. The app has its own names for these, in every language of the app. */
enum class Phenomenon {
    Wind,
    Rain,
    Thunderstorm,
    Flood,
    SnowIce,
    Heat,
    Cold,
    Avalanche,

    /** High waves, and the sea that floods the coast. */
    Waves,
    Fog,
    ForestFire,

    /** Typhoon, hurricane, cyclone. */
    TropicalStorm,
    Tornado,
    Hail,
    Dust,
    AirQuality,
    Drought,

    /** Anything else. Its name is in [OfficialText.event], see [OtherDanger]. */
    Other,
}

/**
 * What makes two messages the same alert. The start time is not part of it, because every bulletin sets a new one while the
 * alert goes on. The way by which the data came is not part of it either, so another source never repeats an alert.
 */
data class AlertKey(
    /** Who has issued it. */
    val issuer: String,
    /** The code that the issuer uses for the area. See [areaAround]. */
    val area: String,
    val phenomenon: Phenomenon,
    /**
     * For [Phenomenon.Other]: what the issuer calls it, so that two different ones do not share a key. In the USA always the official
     * number of the event: a wind advisory for a city and a gale warning for its harbour have other times and other texts.
     */
    val event: String = "",
) {
    /** The key as one text: for the database, for an intent, and as the tag of the notification. It never changes. */
    val id: String
        get() = listOf(issuer, area, phenomenon.name, event).dropLastWhile { it.isEmpty() }.joinToString("|") { it.replace('|', ' ') }

    companion object {
        /** The [area] of an alert for this place alone, when the issuer has no code for its area. */
        fun areaAround(placeId: Long): String = "place:$placeId"

        /** The place of [areaAround], from the [id] of a key. Null when the area has a code. */
        fun placeIn(id: String): Long? = PLACE.find(id)?.run { groupValues[1].toLong() }

        private val PLACE = Regex("\\|place:(\\d{1,18})\\|")
    }
}

/** One part of an alert with the same level from beginning to end. */
data class AlertPeriod(val start: Instant, val end: Instant, val level: AlertLevel)

/** What the issuer has written, unchanged. */
data class OfficialText(
    /** As in "fr-FR". A screen reader needs it for the right voice. */
    val language: String,
    /** What the issuer calls the alert. */
    val event: String? = null,
    /** One sentence for the notification. When only the other texts change, the notification stays as it is. */
    val headline: String? = null,
    val description: String? = null,
    /** What to do. */
    val instruction: String? = null,
)

/**
 * An official alert for one area and one phenomenon, from its beginning until all of it is over.
 * All times are to be shown in the time zone of the place.
 */
data class Alert(
    val key: AlertKey,
    /** The highest level that is in force now or still ahead. */
    val level: AlertLevel,
    /** Written by the issuer, not translated. */
    val areaName: String,
    /** When it began. It stays the same while the alert goes on, also when a new bulletin says something else. */
    val start: Instant,
    /** When all of it is over. See [isEndKnown]. */
    val end: Instant,
    /** When the source published it. */
    val sourceTime: Instant,
    val issuerName: String,
    /**
     * The levels one after the other, for the page of the alert. The first ones can be over already. There can be a gap between two
     * of them.
     */
    val periods: List<AlertPeriod> = listOf(AlertPeriod(start, end, level)),
    /** The same text in several languages, or none. See [textIn]. */
    val texts: List<OfficialText> = emptyList(),
    /** The page of the issuer. */
    val link: String? = null,
    /** It came through a server without any guarantee. Always true outside of France. */
    val isBestEffort: Boolean = false,
    /** False when the issuer has not said when it ends. Then [end] is only the time until which the app shows it, and not for the user. */
    val isEndKnown: Boolean = true,
) {
    val id: String get() = key.id

    /** Made by the user to see whether notifications work. */
    val isTest: Boolean get() = key.issuer == TEST_ISSUER

    /**
     * The official text in the language of the app when there is one, otherwise the English one, because more people can read it than
     * the local one. The app never translates it.
     *
     * @param language "zh" or "en".
     */
    fun textIn(language: String): OfficialText? =
        texts.firstOrNull { it.speaks(language) } ?: texts.firstOrNull { it.speaks("en") } ?: texts.firstOrNull()

    private fun OfficialText.speaks(other: String) = language.substringBefore('-').equals(other, ignoreCase = true)

    companion object {
        const val TEST_ISSUER = "test"
    }
}
