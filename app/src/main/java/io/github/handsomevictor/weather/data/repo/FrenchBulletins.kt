@file:UseSerializers(EpochSeconds::class)

package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.EpochSeconds
import io.github.handsomevictor.weather.data.local.AlertDao
import io.github.handsomevictor.weather.data.local.AlertSourceRow
import io.github.handsomevictor.weather.data.local.readOrNull
import io.github.handsomevictor.weather.data.remote.HttpStatusException
import io.github.handsomevictor.weather.data.remote.NoNetworkException
import io.github.handsomevictor.weather.data.remote.vigilance.Bulletin
import io.github.handsomevictor.weather.data.remote.vigilance.BulletinTexts
import io.github.handsomevictor.weather.data.remote.vigilance.VigilanceApi
import io.github.handsomevictor.weather.data.remote.vigilance.VigilanceArchive
import io.github.handsomevictor.weather.data.remote.vigilance.isTooOld
import io.github.handsomevictor.weather.data.remote.vigilance.with
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.UnknownHostException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The bulletins directly from Météo-France: from the public archive, and when that does not work, from the API with the key of the
 * user. The last one of each is saved. So a check without news costs one tiny request, and a new place has its alerts at once.
 */
class FrenchBulletins(
    private val archive: VigilanceArchive,
    private val api: VigilanceApi,
    private val key: MeteoFranceKey,
    private val access: MeteoFranceAccess,
    private val dao: AlertDao,
    private val json: Json,
    private val clock: Clock,
) {
    /**
     * @property bulletin the newest one that the app has, also when nobody has answered.
     * @property provider who has given an up-to-date one. Null when nobody has.
     */
    class Answer(val bulletin: Bulletin?, val provider: AlertProvider?, val failures: Map<AlertProvider, AlertFailure>)

    @Serializable
    private data class Saved(
        val bulletin: Bulletin? = null,
        /** Only for the archive. */
        val memory: VigilanceArchive.Memory = VigilanceArchive.Memory(),
        /** Only for the archive: when it was found to be down. Null when its last answer was a good one. */
        val downSince: Instant? = null,
        /** Only for the API. */
        val etag: String? = null,
    )

    /** @param zones where the user has places. The texts are only loaded when one of them has a serious alert. */
    suspend fun ask(zones: Set<String>): Answer {
        val failures = mutableMapOf<AlertProvider, AlertFailure>()
        failures[AlertProvider.VigilanceArchive] = failureOf { askArchive(zones) } ?: tooOld(AlertProvider.VigilanceArchive)
            ?: return Answer(newest(), AlertProvider.VigilanceArchive, failures)
        val key = key.get() ?: return Answer(newest(), null, failures)
        failures[AlertProvider.VigilanceApi] = askApi(key, zones) ?: tooOld(AlertProvider.VigilanceApi)
            ?: return Answer(newest(), AlertProvider.VigilanceApi, failures)
        return Answer(newest(), null, failures)
    }

    private suspend fun askArchive(zones: Set<String>) {
        val old = saved(AlertProvider.VigilanceArchive)
        val now = clock.instant().truncatedTo(ChronoUnit.SECONDS)
        // For a while it only gets a short look at every check, so that the next source is asked almost at once. A slow connection
        // needs more patience than that, so it gets a whole one again after that time.
        val isKnownToBeDown = old.downSince?.let { now < it + STAYS_DOWN && now >= it } == true
        val answer = try {
            archive.bulletin(old.memory, isInHurry = isKnownToBeDown)
        } catch (e: IOException) {
            // Without a connection, or when no address is found at all, that says nothing about the archive.
            val isDown = !isKnownToBeDown && e !is UnknownHostException && e !is NoNetworkException
            if (isDown) save(AlertProvider.VigilanceArchive, old, old.copy(downSince = now))
            throw e
        }
        val new = Saved(answer.news ?: old.bulletin, answer.memory)
        save(AlertProvider.VigilanceArchive, old, new)
        val bulletin = new.bulletin?.takeIf { it.isSeriousIn(zones) } ?: return
        // An alert without its text is still an alert, so a failure is none of the check. The next one tries it again.
        failureOf {
            val texts = archive.texts(new.memory)
            save(AlertProvider.VigilanceArchive, new, Saved(texts.news?.let(bulletin::with) ?: bulletin, texts.memory))
        }
    }

    private suspend fun askApi(key: String, zones: Set<String>): AlertFailure? {
        if (!access.mayAsk(MeteoFranceApi.Vigilance)) return AlertFailure.KeyRefused
        var isRefused = false
        val failure = failureOf {
            val old = saved(AlertProvider.VigilanceApi)
            val answer = try {
                api.bulletin(key, old.etag.takeIf { old.bulletin != null })
            } catch (e: HttpStatusException) {
                // The user may have saved another key while this one was asked for.
                isRefused = this.key.get() == key && access.refused(MeteoFranceApi.Vigilance, e.status)
                throw e
            }
            val bulletin = requireNotNull(answer.bulletin ?: old.bulletin) { "Not changed, but there is nothing saved" }
            var texts: BulletinTexts? = null
            if (bulletin.isSeriousIn(zones)) failureOf { texts = api.texts(key) }
            save(AlertProvider.VigilanceApi, old, Saved(texts?.let(bulletin::with) ?: bulletin, etag = answer.etag))
        }
        return if (isRefused) AlertFailure.KeyRefused else failure
    }

    private suspend fun tooOld(provider: AlertProvider): AlertFailure? =
        AlertFailure.TooOld.takeIf { saved(provider).bulletin?.isTooOld(clock.instant()) ?: true }

    private suspend fun newest(): Bulletin? = AlertProvider.entries.mapNotNull { saved(it).bulletin }.maxByOrNull { it.updatedAt }

    private suspend fun saved(provider: AlertProvider): Saved =
        dao.source(provider.name)?.let { json.readOrNull(Saved.serializer(), it.content) } ?: Saved()

    private suspend fun save(provider: AlertProvider, old: Saved, new: Saved) {
        if (new != old) dao.put(AlertSourceRow(provider.name, clock.instant().epochSecond, json.encodeToString(Saved.serializer(), new)))
    }

    private companion object {
        val STAYS_DOWN: Duration = Duration.ofHours(1)
    }
}

private fun Bulletin.isSeriousIn(places: Set<String>): Boolean =
    places.any { zone -> zones[zone]?.phenomena.orEmpty().values.any { it.isSerious } }
