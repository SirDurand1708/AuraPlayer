package com.amurayada.music.di

import android.app.Application
import com.amurayada.music.data.repository.MediaCleanupRepository
import com.amurayada.music.data.repository.MediaRepository
import com.amurayada.music.data.repository.PlaylistRepository
import com.amurayada.music.data.repository.PreferencesRepository
import com.amurayada.music.data.repository.SearchRepository
import com.amurayada.music.data.repository.UpdateRepository
import com.amurayada.music.domain.repository.PlaylistStoreRepository
import com.amurayada.music.domain.repository.YouTubeAuthRepository
import com.amurayada.music.domain.usecase.FilterMissingPlaylistUrlsUseCase
import com.amurayada.music.domain.usecase.FilterVisibleSongsUseCase
import com.amurayada.music.domain.usecase.ManagePlaylistsUseCase
import com.amurayada.music.domain.usecase.ManageYouTubeSessionUseCase
import dagger.hilt.android.EntryPointAccessors

/**
 * Contenedor ligero respaldado por el grafo único de Hilt ([AppModule] / [AppEntryPoint]).
 * Todos los ViewModels ahora se inyectan directamente con `@HiltViewModel`.
 */
class AppContainer(application: Application) {

    private val entryPoint: AppEntryPoint by lazy {
        EntryPointAccessors.fromApplication(application, AppEntryPoint::class.java)
    }

    val preferencesRepository: PreferencesRepository
        get() = entryPoint.preferencesRepository()

    val mediaCleanupRepository: MediaCleanupRepository
        get() = entryPoint.mediaCleanupRepository()

    val mediaRepository: MediaRepository
        get() = entryPoint.mediaRepository()

    val playlistRepository: PlaylistRepository
        get() = entryPoint.playlistRepository()

    val playlistStoreRepository: PlaylistStoreRepository
        get() = entryPoint.playlistStoreRepository()

    val managePlaylistsUseCase: ManagePlaylistsUseCase
        get() = entryPoint.managePlaylistsUseCase()

    val filterVisibleSongsUseCase: FilterVisibleSongsUseCase
        get() = entryPoint.filterVisibleSongsUseCase()

    val searchRepository: SearchRepository
        get() = entryPoint.searchRepository()

    val updateRepository: UpdateRepository
        get() = entryPoint.updateRepository()

    val youTubeAuthRepository: YouTubeAuthRepository
        get() = entryPoint.youTubeAuthRepository()

    val manageYouTubeSessionUseCase: ManageYouTubeSessionUseCase
        get() = entryPoint.manageYouTubeSessionUseCase()

    val filterMissingPlaylistUrlsUseCase: FilterMissingPlaylistUrlsUseCase
        get() = entryPoint.filterMissingPlaylistUrlsUseCase()
}
