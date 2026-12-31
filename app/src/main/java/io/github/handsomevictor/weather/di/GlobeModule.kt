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
import io.github.handsomevictor.weather.data.remote.ecmwf.EcmwfGlobe
import io.github.handsomevictor.weather.data.remote.globe.PublishedGlobe
import io.github.handsomevictor.weather.data.repo.GlobePictureFiles
import io.github.handsomevictor.weather.data.repo.GlobeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.time.Clock
import java.time.Duration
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
        suspend fun debugAddress() = if (BuildConfig.DEBUG) settings.debugAddress.first()?.toHttpUrlOrNull() else null
        // When one takes too long, the other source is faster. And when nobody answers, the page says so soon.
        val quick = client.newBuilder().connectTimeout(Duration.ofSeconds(6)).readTimeout(Duration.ofSeconds(8)).callTimeout(Duration.ofSeconds(30)).build()
        // A forecast has 17 steps with a list and two fields each. There are four a day.
        val ecmwf = EcmwfGlobe(
            DataModule.limitedHttp(context, quick, "ecmwf", perDay = 500, perMinute = 100), "https://data.ecmwf.int/forecasts/".toHttpUrl(), json,
            Dispatchers.Default,
        )
        // One list and 33 pictures.
        val published = PublishedGlobe(
            DataModule.limitedHttp(context, quick, "globe", perDay = 500, perMinute = 60), { debugAddress() ?: BuildConfig.GLOBE_BASE_URL.toHttpUrl() }, json,
            Dispatchers.Default,
        )
        return GlobeRepository(
            manifests = database.globeManifest(),
            sources = { if (debugAddress() == null) listOf(ecmwf, published) else listOf(published) },
            files = GlobePictureFiles(context.cacheDir.resolve("globe"), limit = 50_000_000, clock, Dispatchers.IO),
            settings = settings,
            json = json,
            clock = clock,
            computation = Dispatchers.Default,
        )
    }
}
