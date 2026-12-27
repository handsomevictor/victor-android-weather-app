package io.github.handsomevictor.weather.di

import android.content.Context
import android.os.SystemClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.handsomevictor.weather.BuildConfig
import io.github.handsomevictor.weather.core.hasNetwork
import io.github.handsomevictor.weather.data.local.DataStoreLimiterStore
import io.github.handsomevictor.weather.data.local.UpdateSettings
import io.github.handsomevictor.weather.data.local.limits
import io.github.handsomevictor.weather.data.local.settings
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.remote.RequestLimiter
import io.github.handsomevictor.weather.data.remote.github.GitHubReleases
import io.github.handsomevictor.weather.data.remote.github.ReleaseFiles
import io.github.handsomevictor.weather.data.repo.UpdateRepository
import io.github.handsomevictor.weather.domain.update.AppVersion
import io.github.handsomevictor.weather.update.SystemApkReader
import io.github.handsomevictor.weather.update.UpdateInstaller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.File
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object UpdateModule {
    @Provides
    @Singleton
    fun updateSettings(@ApplicationContext context: Context, json: Json) = UpdateSettings(context.settings, json)

    @Provides
    @Singleton
    fun updateInstaller(@ApplicationContext context: Context) = UpdateInstaller(context, Dispatchers.IO)

    @Provides
    @Singleton
    fun gitHubReleases(@ApplicationContext context: Context, client: OkHttpClient, json: Json) =
        GitHubReleases(limitedHttp(context, client, "github"), "https://api.github.com/".toHttpUrl(), BuildConfig.UPDATE_REPOSITORY, json)

    @Provides
    @Singleton
    fun releaseFiles(@ApplicationContext context: Context, client: OkHttpClient) = ReleaseFiles(limitedHttp(context, client, "githubFiles"))

    @Provides
    @Singleton
    fun updates(
        @ApplicationContext context: Context, releases: GitHubReleases, files: ReleaseFiles, settings: UpdateSettings, clock: Clock,
        @AppScope scope: CoroutineScope,
    ) = UpdateRepository(
        releases = releases,
        files = files,
        settings = settings,
        apks = SystemApkReader(context),
        installed = checkNotNull(AppVersion.of(BuildConfig.VERSION_NAME)),
        folder = File(context.cacheDir, "updates"),
        clock = clock,
        scope = scope,
        io = Dispatchers.IO,
    )

    /** For a user who taps often. An automatic check needs one request per day. */
    private fun limitedHttp(context: Context, client: OkHttpClient, source: String): LimitedHttp {
        val now = System::currentTimeMillis
        val uptime = SystemClock::elapsedRealtime
        val store = DataStoreLimiterStore(context.limits, source)
        val limiter = RequestLimiter(store, perMinute = 10, perDay = 100, now = now, uptime = uptime)
        return LimitedHttp(client, limiter, now, uptime, pauseOn = GitHubReleases.PAUSE_STATUSES, hasNetwork = context::hasNetwork)
    }
}
