package io.github.handsomevictor.weather.di

import android.content.Context
import android.icu.text.Transliterator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.inAppLanguage
import io.github.handsomevictor.weather.core.textLanguage
import io.github.handsomevictor.weather.data.local.Cities
import io.github.handsomevictor.weather.data.local.Towns
import io.github.handsomevictor.weather.data.local.WeatherDatabase
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.repo.PlaceFinder
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.domain.alerts.FrenchZones
import io.github.handsomevictor.weather.location.LocationSource
import io.github.handsomevictor.weather.location.PlaceNames
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.Clock
import javax.inject.Singleton

/** "千葉縣" becomes "千叶县". */
internal fun simplified(chinese: String): String = traditionalToSimplified.transliterate(chinese)

/**
 * Four letters stay as they are. Android would write 坂, 凼, 干 and 于, but simplified names have them, too: "大阪", "氹仔", "乾县", "於潜".
 */
private val traditionalToSimplified by lazy { Transliterator.getInstance("[^阪氹乾於] Traditional-Simplified") }

@Module
@InstallIn(SingletonComponent::class)
object PlacesModule {
    @Provides
    @Singleton
    fun cities(@ApplicationContext context: Context) = Cities { context.assets.open("cities.tsv") }

    @Provides
    @Singleton
    fun towns(@ApplicationContext context: Context) = Towns { context.assets.open("towns.tsv") }

    @Provides
    @Singleton
    fun finder(cities: Cities, towns: Towns, database: WeatherDatabase, @OpenMeteo http: LimitedHttp, json: Json, clock: Clock) =
        PlaceFinder(cities, towns, database.geocodes(), http, "https://geocoding-api.open-meteo.com/".toHttpUrl(), json, clock, ::simplified)

    @Provides
    @Singleton
    fun places(
        @ApplicationContext context: Context, database: WeatherDatabase, finder: PlaceFinder, clock: Clock, location: LocationSource, names: PlaceNames,
        zones: FrenchZones,
    ) = PlaceRepository(
        database, finder, clock, location, names, zones, language = context::textLanguage,
        nearby = { context.inAppLanguage().resources.getString(R.string.place_near, it) },
    )
}
