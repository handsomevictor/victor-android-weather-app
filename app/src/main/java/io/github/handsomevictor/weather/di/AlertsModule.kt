package io.github.handsomevictor.weather.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.handsomevictor.weather.core.hasNetwork
import io.github.handsomevictor.weather.data.local.WeatherDatabase
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.cap.CapAlerts
import io.github.handsomevictor.weather.data.remote.cap.PublicAlertServer
import io.github.handsomevictor.weather.data.remote.vigilance.VigilanceApi
import io.github.handsomevictor.weather.data.remote.vigilance.VigilanceArchive
import io.github.handsomevictor.weather.data.repo.AlertRepository
import io.github.handsomevictor.weather.data.repo.AlertSettings
import io.github.handsomevictor.weather.data.repo.CollectedAlerts
import io.github.handsomevictor.weather.data.repo.FrenchBulletins
import io.github.handsomevictor.weather.data.repo.MeteoFranceAccess
import io.github.handsomevictor.weather.data.repo.MeteoFranceKey
import io.github.handsomevictor.weather.data.repo.OfficialAlerts
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.domain.alerts.FrenchZones
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.time.Clock
import java.time.Duration
import javax.inject.Singleton

/** Everything about official alerts except the notifications themselves. */
@Module
@InstallIn(SingletonComponent::class)
object AlertsModule {
    @Provides
    @Singleton
    fun alertSettings(@ApplicationContext context: Context) = AlertSettings(context.settings)

    @Provides
    @Singleton
    fun meteoFranceAccess(@ApplicationContext context: Context) = MeteoFranceAccess(context.settings)

    @Provides
    @Singleton
    fun frenchZones(@ApplicationContext context: Context) =
        FrenchZones { context.assets.open("alert-zones-france.txt").bufferedReader().use { it.readText() } }

    /**
     * An answer that comes drop by drop would never end otherwise, and keep everything after it from being asked. It is long, because
     * some messages are large, and a slow alert is better than none.
     */
    private fun OkHttpClient.endingAfter(limit: Duration): OkHttpClient = newBuilder().callTimeout(limit).build()

    @Provides
    @Singleton
    fun vigilanceArchive(@ApplicationContext context: Context, client: OkHttpClient, json: Json, clock: Clock) = VigilanceArchive(
        http = DataModule.limitedHttp(context, client.endingAfter(Duration.ofMinutes(1)), "vigilanceArchive", perDay = 2_000),
        storeUrl = "https://meteofrance.s3.sbg.io.cloud.ovh.net/".toHttpUrl(),
        pageUrl = "https://files.data.gouv.fr/".toHttpUrl(),
        json, clock,
    )

    @Provides
    @Singleton
    fun frenchBulletins(
        archive: VigilanceArchive, @MeteoFrance http: LimitedHttp, key: MeteoFranceKey, access: MeteoFranceAccess,
        database: WeatherDatabase, json: Json, clock: Clock,
    ): FrenchBulletins {
        val api = VigilanceApi(http, "https://public-api.meteofrance.fr/public/".toHttpUrl(), json)
        return FrenchBulletins(archive, api, key, access, database.alerts(), json, clock)
    }

    @Provides
    @Singleton
    fun collectedAlerts(
        @ApplicationContext context: Context, client: OkHttpClient, zones: FrenchZones, database: WeatherDatabase, json: Json, clock: Clock,
    ): CollectedAlerts {
        // On a stormy day there can be 50 messages about one place, and the first look at it needs all of them.
        val patient = client.endingAfter(Duration.ofMinutes(2))
        val http = DataModule.limitedHttp(context, patient, "publicAlertServer", perDay = 2_000, perMinute = 60)
        val server = PublicAlertServer(http, "https://alerts.kde.org/".toHttpUrl(), json)
        return CollectedAlerts(server, CapAlerts(zones), database.alerts(), json, clock, context::hasNetwork)
    }

    @Provides
    @Singleton
    fun alerts(
        database: WeatherDatabase, places: PlaceRepository, settings: AlertSettings, bulletins: FrenchBulletins, collected: CollectedAlerts,
        zones: FrenchZones, json: Json, clock: Clock,
    ): AlertRepository =
        OfficialAlerts(database.alerts(), places.all, settings, bulletins, collected, zones, json, clock, Dispatchers.Default)
}
