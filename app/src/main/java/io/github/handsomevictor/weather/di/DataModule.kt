package io.github.handsomevictor.weather.di

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.work.WorkManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.handsomevictor.weather.BuildConfig
import io.github.handsomevictor.weather.core.hasNetwork
import io.github.handsomevictor.weather.data.local.DataStoreLimiterStore
import io.github.handsomevictor.weather.data.local.RefreshLogDao
import io.github.handsomevictor.weather.data.local.SecretStore
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.local.LOOK_FOR_NAME_AGAIN
import io.github.handsomevictor.weather.data.local.WeatherDatabase
import io.github.handsomevictor.weather.data.local.limits
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.data.repo.ForecastRepository
import io.github.handsomevictor.weather.data.repo.MeteoFranceAccess
import io.github.handsomevictor.weather.data.repo.MeteoFranceKey
import io.github.handsomevictor.weather.data.repo.ObservationRepository
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.data.repo.WeatherRepository
import io.github.handsomevictor.weather.location.LocationSource
import io.github.handsomevictor.weather.location.PlaceNames
import io.github.handsomevictor.weather.location.SystemLocationSource
import io.github.handsomevictor.weather.location.SystemPlaceNames
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.time.Clock
import java.time.Duration
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
annotation class OpenMeteo

@Qualifier
annotation class MeteoFrance

/** For work that has to go on when a screen is closed. */
@Qualifier
annotation class AppScope

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    fun clock(): Clock = Clock.systemUTC()

    @Provides
    @Singleton
    @AppScope
    fun scope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    fun workManager(@ApplicationContext context: Context): WorkManager = WorkManager.getInstance(context)

    @Provides
    @Singleton
    fun settings(@ApplicationContext context: Context) = Settings(context.settings)

    @Provides
    @Singleton
    fun json(): Json = Json { ignoreUnknownKeys = true }

    @Provides
    @Singleton
    fun httpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(Duration.ofSeconds(10))
        .readTimeout(Duration.ofSeconds(20))
        .addInterceptor { chain ->
            val request = chain.request().newBuilder().header("User-Agent", "VictorWeather/${BuildConfig.VERSION_NAME}").build()
            // The address only, never a header: the key of the user is in one of them.
            if (BuildConfig.DEBUG) Log.d("Http", "GET ${request.url}")
            chain.proceed(request)
        }
        .build()

    @Provides
    @Singleton
    @OpenMeteo
    fun openMeteo(@ApplicationContext context: Context, client: OkHttpClient) = limitedHttp(context, client.quick(), "openMeteo", perDay = 2_000)

    @Provides
    @Singleton
    @MeteoFrance
    fun meteoFrance(@ApplicationContext context: Context, client: OkHttpClient) = limitedHttp(context, client.quick(), "meteoFrance", perDay = 2_000)

    /**
     * One limit from the connection to the last byte. The weather is small, so a network that needs longer is as good as none.
     * Not for the alerts: some messages are large, and a slow alert is better than none.
     */
    private fun OkHttpClient.quick(): OkHttpClient = newBuilder()
        .connectTimeout(Duration.ZERO).readTimeout(Duration.ZERO).writeTimeout(Duration.ZERO).callTimeout(Duration.ofSeconds(15)).build()

    internal fun limitedHttp(context: Context, client: OkHttpClient, source: String, perDay: Int, perMinute: Int = 30, atOnce: Int = 1): LimitedHttp {
        val now = System::currentTimeMillis
        val uptime = SystemClock::elapsedRealtime
        val limiter = RequestLimiter(DataStoreLimiterStore(context.limits, source), perMinute, perDay, now = now, uptime = uptime, atOnce = atOnce)
        return LimitedHttp(client, limiter, now, uptime, hasNetwork = context::hasNetwork)
    }

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): WeatherDatabase =
        Room.databaseBuilder<WeatherDatabase>(context, "weather.db").setDriver(AndroidSQLiteDriver()).addMigrations(LOOK_FOR_NAME_AGAIN).build()

    @Provides
    fun refreshLog(database: WeatherDatabase): RefreshLogDao = database.refreshLog()

    @Provides
    fun locationSource(@ApplicationContext context: Context): LocationSource = SystemLocationSource(context)

    @Provides
    fun placeNames(@ApplicationContext context: Context): PlaceNames = SystemPlaceNames(context)

    /** Optional. The user enters it on its own page of the settings. */
    @Provides
    fun meteoFranceKey(secrets: SecretStore): MeteoFranceKey = MeteoFranceKey { secrets.get() }

    @Provides
    @Singleton
    fun forecasts(database: WeatherDatabase, @OpenMeteo http: LimitedHttp, json: Json, clock: Clock) =
        ForecastRepository(database.forecasts(), http, "https://api.open-meteo.com/".toHttpUrl(), json, clock, Dispatchers.Default)

    @Provides
    @Singleton
    fun observations(
        database: WeatherDatabase, @MeteoFrance http: LimitedHttp, json: Json, clock: Clock, access: MeteoFranceAccess, key: MeteoFranceKey,
    ) = ObservationRepository(database.observations(), http, "https://public-api.meteofrance.fr/public/".toHttpUrl(), json, clock, access, key)

    @Provides
    @Singleton
    fun weather(forecasts: ForecastRepository, observations: ObservationRepository, places: PlaceRepository, clock: Clock) =
        WeatherRepository(forecasts, observations, places, clock)
}
