package io.github.handsomevictor.weather.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.handsomevictor.weather.data.local.WeatherDatabase
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.repo.TrendRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object TrendModule {
    @Provides
    @Singleton
    fun trends(database: WeatherDatabase, @OpenMeteo http: LimitedHttp, json: Json, clock: Clock) =
        TrendRepository(database.seasonal(), http, "https://seasonal-api.open-meteo.com/".toHttpUrl(), json, clock, Dispatchers.Default)
}
