package com.amurayada.music.di

import android.app.Application
import android.content.Context
import com.amurayada.music.BuildConfig
import com.amurayada.music.data.auth.YouTubeAuthManager
import com.amurayada.music.data.database.DownloadDao
import com.amurayada.music.data.database.DownloadDatabase
import com.amurayada.music.data.repository.DownloadRepository
import com.amurayada.music.data.repository.DownloadRepositoryImpl
import com.amurayada.music.data.repository.AndroidMediaCleanupRepository
import com.amurayada.music.data.repository.MediaCleanupRepository
import com.amurayada.music.data.repository.MediaRepository
import com.amurayada.music.data.repository.PlaylistRepository
import com.amurayada.music.data.repository.PreferencesRepository
import com.amurayada.music.data.repository.SearchRepository
import com.amurayada.music.data.repository.SearchRepositoryImpl
import com.amurayada.music.data.repository.SharedPreferencesRepositoryImpl
import com.amurayada.music.data.repository.UpdateRepository
import com.amurayada.music.data.repository.UpdateRepositoryImpl
import com.amurayada.music.domain.repository.PlaylistStoreRepository
import com.amurayada.music.domain.repository.YouTubeAuthRepository
import com.amurayada.music.domain.usecase.FilterMissingPlaylistUrlsUseCase
import com.amurayada.music.domain.usecase.FilterVisibleSongsUseCase
import com.amurayada.music.domain.usecase.ManagePlaylistsUseCase
import com.amurayada.music.domain.usecase.ManageYouTubeSessionUseCase
import com.amurayada.music.utils.UrlUtils
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Named
import javax.inject.Singleton

/**
 * EntryPoint Hilt para puentear el contenedor heredado y Compose mientras
 * el grafo de dependencias único vive en [SingletonComponent].
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AppEntryPoint {
    fun preferencesRepository(): PreferencesRepository
    fun mediaCleanupRepository(): MediaCleanupRepository
    fun mediaRepository(): MediaRepository
    fun playlistRepository(): PlaylistRepository
    fun playlistStoreRepository(): PlaylistStoreRepository
    fun searchRepository(): SearchRepository
    fun updateRepository(): UpdateRepository
    fun youTubeAuthRepository(): YouTubeAuthRepository
    fun managePlaylistsUseCase(): ManagePlaylistsUseCase
    fun filterVisibleSongsUseCase(): FilterVisibleSongsUseCase
    fun manageYouTubeSessionUseCase(): ManageYouTubeSessionUseCase
    fun filterMissingPlaylistUrlsUseCase(): FilterMissingPlaylistUrlsUseCase
}

/**
 * Módulo Hilt central (SingletonComponent) que estandariza el ciclo de vida
 * de repositorios, clientes HTTP y casos de uso en toda la aplicación.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient()

    @Provides
    @Singleton
    fun providePreferencesRepository(
        @ApplicationContext context: Context
    ): PreferencesRepository = SharedPreferencesRepositoryImpl(context as Application)

    @Provides
    @Singleton
    fun provideMediaCleanupRepository(
        @ApplicationContext context: Context
    ): MediaCleanupRepository = AndroidMediaCleanupRepository(context as Application)

    @Provides
    @Singleton
    fun provideMediaRepository(
        @ApplicationContext context: Context
    ): MediaRepository = MediaRepository(context as Application)

    @Provides
    @Singleton
    fun providePlaylistRepository(
        @ApplicationContext context: Context
    ): PlaylistRepository = PlaylistRepository(context as Application)

    @Provides
    @Singleton
    fun providePlaylistStoreRepository(
        playlistRepository: PlaylistRepository
    ): PlaylistStoreRepository = playlistRepository

    @Provides
    @Singleton
    fun provideSearchRepository(
        @ApplicationContext context: Context
    ): SearchRepository = SearchRepositoryImpl(context as Application)

    @Provides
    @Singleton
    fun provideUpdateRepository(
        okHttpClient: OkHttpClient
    ): UpdateRepository = UpdateRepositoryImpl(okHttpClient)

    @Provides
    @Singleton
    fun provideYouTubeAuthRepository(
        @ApplicationContext context: Context
    ): YouTubeAuthRepository = YouTubeAuthManager.getInstance(context)

    @Provides
    @Singleton
    fun provideManagePlaylistsUseCase(
        playlistStoreRepository: PlaylistStoreRepository
    ): ManagePlaylistsUseCase = ManagePlaylistsUseCase(playlistStoreRepository)

    @Provides
    @Singleton
    fun provideFilterVisibleSongsUseCase(): FilterVisibleSongsUseCase = FilterVisibleSongsUseCase()

    @Provides
    @Singleton
    fun provideManageYouTubeSessionUseCase(
        youTubeAuthRepository: YouTubeAuthRepository
    ): ManageYouTubeSessionUseCase = ManageYouTubeSessionUseCase(youTubeAuthRepository)

    @Provides
    @Singleton
    fun provideFilterMissingPlaylistUrlsUseCase(): FilterMissingPlaylistUrlsUseCase =
        FilterMissingPlaylistUrlsUseCase(normalizeUrl = { UrlUtils.normalizeMediaUrl(it) })

    @Provides
    @Singleton
    fun provideDownloadDatabase(
        @ApplicationContext context: Context
    ): DownloadDatabase = DownloadDatabase.getDatabase(context)

    @Provides
    @Singleton
    fun provideDownloadDao(
        database: DownloadDatabase
    ): DownloadDao = database.downloadDao()

    @Provides
    @Singleton
    fun provideDownloadRepository(
        @ApplicationContext context: Context,
        downloadDao: DownloadDao
    ): DownloadRepository = DownloadRepositoryImpl(context, downloadDao)

    @Provides
    @Named("appCacheDir")
    fun provideAppCacheDir(
        @ApplicationContext context: Context
    ): File = context.cacheDir

    @Provides
    @Named("appFilesDir")
    fun provideAppFilesDir(
        @ApplicationContext context: Context
    ): File = context.filesDir

    @Provides
    @Named("appVersion")
    fun provideAppVersion(): String = BuildConfig.VERSION_NAME
}
