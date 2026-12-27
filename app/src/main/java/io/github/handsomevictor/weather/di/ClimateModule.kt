package io.github.handsomevictor.weather.di

import android.content.Context
import android.os.SystemClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.handsomevictor.weather.data.local.DataStoreLimiterStore
import io.github.handsomevictor.weather.data.local.WeatherDatabase
import io.github.handsomevictor.weather.data.local.limits
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.data.repo.ClimatePlaces
import io.github.handsomevictor.weather.data.repo.ClimateRepository
import io.github.handsomevictor.weather.data.repo.PlaceFinder
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ClimateModule {
    @Provides
    @Singleton
    fun climate(
        @ApplicationContext context: Context, database: WeatherDatabase, @OpenMeteo http: LimitedHttp, client: OkHttpClient, json: Json,
        clock: Clock, @AppScope scope: CoroutineScope,
    ): ClimateRepository {
        // Open-Meteo counts one year as 26 requests and allows 600 in a minute and 10,000 in a day.
        val years = RequestLimiter(
            DataStoreLimiterStore(context.limits, "openMeteoYears"), perMinute = 20, perDay = 300,
            now = System::currentTimeMillis, uptime = SystemClock::elapsedRealtime,
        )
        val archive = "https://archive-api.open-meteo.com/".toHttpUrl()
        val forecast = "https://api.open-meteo.com/".toHttpUrl()
        // A year is much larger than a forecast, so it may take longer.
        return ClimateRepository(database.climate(), http.with(client), years, archive, forecast, json, clock, scope, Dispatchers.Default)
    }

    @Provides
    @Singleton
    fun climatePlaces(database: WeatherDatabase, places: PlaceRepository, finder: PlaceFinder, clock: Clock): ClimatePlaces =
        ClimatePlaces(database.climate(), places.all, finder, clock, places::translateNames, places::nameOf)
}
