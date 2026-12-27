@file:UseSerializers(EpochSeconds::class, AlertPeriodJson::class, OfficialTextJson::class, AlertJson::class)

package io.github.handsomevictor.weather.data.local

import io.github.handsomevictor.weather.core.EpochSeconds
import io.github.handsomevictor.weather.domain.alerts.Alert
import io.github.handsomevictor.weather.domain.alerts.AlertKey
import io.github.handsomevictor.weather.domain.alerts.AlertLevel
import io.github.handsomevictor.weather.domain.alerts.AlertPeriod
import io.github.handsomevictor.weather.domain.alerts.AlertState
import io.github.handsomevictor.weather.domain.alerts.OfficialText
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * Writes a class of the domain into the tables in the form of another one, so that it is free to change.
 *
 * The names in the classes for saving are on the phones of the users. So a new field needs a default value, and none is ever renamed.
 */
internal abstract class SavedAs<T, S>(private val form: KSerializer<S>) : KSerializer<T> {
    override val descriptor: SerialDescriptor get() = form.descriptor

    protected abstract fun save(value: T): S
    protected abstract fun load(saved: S): T

    override fun serialize(encoder: Encoder, value: T) = encoder.encodeSerializableValue(form, save(value))
    override fun deserialize(decoder: Decoder): T = load(decoder.decodeSerializableValue(form))
}

@Serializable
internal class SavedPeriod(val start: Instant, val end: Instant, val level: AlertLevel)

internal object AlertPeriodJson : SavedAs<AlertPeriod, SavedPeriod>(SavedPeriod.serializer()) {
    override fun save(value: AlertPeriod) = SavedPeriod(value.start, value.end, value.level)
    override fun load(saved: SavedPeriod) = AlertPeriod(saved.start, saved.end, saved.level)
}

@Serializable
internal class SavedText(
    val language: String,
    val event: String? = null,
    val headline: String? = null,
    val description: String? = null,
    val instruction: String? = null,
)

internal object OfficialTextJson : SavedAs<OfficialText, SavedText>(SavedText.serializer()) {
    override fun save(value: OfficialText) = with(value) { SavedText(language, event, headline, description, instruction) }
    override fun load(saved: SavedText) = with(saved) { OfficialText(language, event, headline, description, instruction) }
}

@Serializable
internal class SavedAlert(
    val issuer: String,
    val area: String,
    val phenomenon: Phenomenon,
    val event: String = "",
    val level: AlertLevel,
    val areaName: String,
    val start: Instant,
    val end: Instant,
    val sourceTime: Instant,
    val issuerName: String,
    val periods: List<AlertPeriod>,
    val texts: List<OfficialText> = emptyList(),
    val link: String? = null,
    val isBestEffort: Boolean = false,
    val isEndKnown: Boolean = true,
)

internal object AlertJson : SavedAs<Alert, SavedAlert>(SavedAlert.serializer()) {
    override fun save(value: Alert) = with(value) {
        SavedAlert(
            key.issuer, key.area, key.phenomenon, key.event, level, areaName, start, end, sourceTime, issuerName, periods, texts, link,
            isBestEffort, isEndKnown,
        )
    }

    override fun load(saved: SavedAlert) = with(saved) {
        Alert(
            AlertKey(issuer, area, phenomenon, event), level, areaName, start, end, sourceTime, issuerName, periods, texts, link,
            isBestEffort, isEndKnown,
        )
    }
}

@Serializable
internal class SavedState(
    val alert: Alert,
    val told: Alert? = null,
    val shownLevel: AlertLevel? = null,
    val isWanted: Boolean = false,
    val endedAt: Instant? = null,
    val knownLevel: AlertLevel? = null,
    val isQuiet: Boolean = false,
)

internal object AlertStateJson : SavedAs<AlertState, SavedState>(SavedState.serializer()) {
    override fun save(value: AlertState) = with(value) { SavedState(alert, told, shownLevel, isWanted, endedAt, knownLevel, isQuiet) }
    override fun load(saved: SavedState) =
        with(saved) { AlertState(alert, told, shownLevel, isWanted, endedAt, knownLevel ?: told?.level, isQuiet) }
}

/** Null when another version of the app has written it in a way that this one cannot read. */
internal fun <T> Json.readOrNull(form: KSerializer<T>, text: String): T? = try {
    decodeFromString(form, text)
} catch (_: IllegalArgumentException) {
    null
}
