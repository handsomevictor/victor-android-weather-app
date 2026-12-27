package io.github.handsomevictor.weather.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.handsomevictor.weather.data.local.SecretStore
import io.github.handsomevictor.weather.data.remote.LimitedHttp
import io.github.handsomevictor.weather.data.repo.MeteoFranceAccess
import io.github.handsomevictor.weather.data.repo.MeteoFranceKeyCheck
import kotlinx.coroutines.Dispatchers
import okhttp3.HttpUrl.Companion.toHttpUrl
import javax.inject.Singleton

/** The optional key of the user for Météo-France: where it is kept, and how it is tried. */
@Module
@InstallIn(SingletonComponent::class)
object MeteoFranceKeyModule {
    @Provides
    @Singleton
    fun secrets(@ApplicationContext context: Context): SecretStore = SecretStore.open(context, Dispatchers.IO)

    @Provides
    fun keyCheck(@MeteoFrance http: LimitedHttp, access: MeteoFranceAccess) =
        MeteoFranceKeyCheck(http, "https://public-api.meteofrance.fr/public/".toHttpUrl(), access)
}
