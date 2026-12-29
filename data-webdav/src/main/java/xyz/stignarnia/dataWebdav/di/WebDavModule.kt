package xyz.stignarnia.dataWebdav.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import xyz.stignarnia.dataWebdav.AndroidLocalNetworkAccess
import xyz.stignarnia.dataWebdav.OkHttpWebDavClient
import xyz.stignarnia.dataWebdav.PrivateCleartextInterceptor
import xyz.stignarnia.dataWebdav.WebDavClient
import java.util.concurrent.TimeUnit
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal object WebDavModule {
  @Provides
  @Singleton
  @Named("webdavOkHttpClient")
  fun providesWebDavOkHttpClient(): OkHttpClient =
    OkHttpClient
      .Builder()
      .addNetworkInterceptor(PrivateCleartextInterceptor())
      // Backups are small, but a home server on the far end of a slow link is the normal case rather than the exception.
      .connectTimeout(30, TimeUnit.SECONDS)
      .readTimeout(60, TimeUnit.SECONDS)
      .writeTimeout(60, TimeUnit.SECONDS)
      .build()

  @Provides
  @Singleton
  fun providesWebDavClient(
    @Named("webdavOkHttpClient") okHttpClient: OkHttpClient,
    @ApplicationContext context: Context,
  ): WebDavClient = OkHttpWebDavClient(okHttpClient, AndroidLocalNetworkAccess(context), Dispatchers.IO)
}
