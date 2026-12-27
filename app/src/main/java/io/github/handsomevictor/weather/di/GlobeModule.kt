package io.github.handsomevictor.weather.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.handsomevictor.weather.BuildConfig
import io.github.handsomevictor.weather.data.local.GlobeSettings
import io.github.handsomevictor.weather.data.local.WeatherDatabase
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.repo.GlobePictureFiles
import io.github.handsomevictor.weather.data.repo.GlobeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object GlobeModule {
    @Provides
    @Singleton
    fun globeSettings(@ApplicationContext context: Context) = GlobeSettings(context.settings)

    @Provides
    @Singleton
    fun globe(
        @ApplicationContext context: Context,
        database: WeatherDatabase,
        client: OkHttpClient,
        settings: GlobeSettings,
        json: Json,
        clock: Clock,
    ): GlobeRepository {
        return GlobeRepository(
            manifests = database.globeManifest(),
            // A forecast is one list and 33 pictures. There are four a day.
            http = DataModule.limitedHttp(context, client, "globe", perDay = 500, perMinute = 60),
            address = {
                val other = if (BuildConfig.DEBUG) settings.debugAddress.first()?.toHttpUrlOrNull() else null
                other ?: BuildConfig.GLOBE_BASE_URL.toHttpUrl()
            },
            files = GlobePictureFiles(context.cacheDir.resolve("globe"), limit = 50_000_000, clock, Dispatchers.IO),
            json = json,
            clock = clock,
            computation = Dispatchers.Default,
        )
    }
}
