package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.local.SeasonalDao
import io.github.handsomevictor.weather.data.local.SeasonalRow
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.openmeteo.parseSeasonal
import io.github.handsomevictor.weather.data.remote.openmeteo.seasonalUrl
import io.github.handsomevictor.weather.domain.Trend
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** The trend of the next weeks. The source computes it once a day, so the app asks for it once a day at most. */
class TrendRepository(
    private val dao: SeasonalDao,
    private val http: LimitedHttp,
    private val baseUrl: HttpUrl,
    private val json: Json,
    private val clock: Clock,
    private val parsing: CoroutineDispatcher,
) {
    /** Null as long as nothing was ever loaded for this place. */
    fun trend(point: GridPoint): Flow<Trend?> = dao.observe(point.id)
        .distinctUntilChanged()
        .map { row -> row?.let { parseSeasonal(json, it.json, Instant.ofEpochSecond(it.fetchedAt)) } }
        .flowOn(parsing)

    suspend fun refresh(point: GridPoint): RefreshResult = refreshing {
        val saved = dao.fetchedAt(point.id)?.let(Instant::ofEpochSecond)
        if (saved != null && CacheLifetime.Seasonal.isFresh(saved, clock.instant())) return@refreshing RefreshResult.StillFresh
        val response = http.get(seasonalUrl(baseUrl, point))
        // Read it before saving it, so that a broken answer never replaces good data.
        withContext(parsing) { parseSeasonal(json, response.text, response.fetchedAt) }
        dao.putIfUsed(SeasonalRow(point.id, response.fetchedAt.epochSecond, response.text))
        dao.deleteUnused(before = (clock.instant() - UNUSED_FOR).epochSecond)
        RefreshResult.Updated
    }

    private companion object {
        val UNUSED_FOR: Duration = Duration.ofDays(7)
    }
}
