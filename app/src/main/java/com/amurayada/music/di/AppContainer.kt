package com.amurayada.music.di

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.amurayada.music.BuildConfig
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
import com.amurayada.music.data.auth.YouTubeAuthManager
import com.amurayada.music.domain.repository.PlaylistStoreRepository
import com.amurayada.music.domain.repository.YouTubeAuthRepository
import com.amurayada.music.domain.usecase.FilterMissingPlaylistUrlsUseCase
import com.amurayada.music.domain.usecase.FilterVisibleSongsUseCase
import com.amurayada.music.domain.usecase.ManagePlaylistsUseCase
import com.amurayada.music.domain.usecase.ManageYouTubeSessionUseCase
import com.omnivault.media.utils.UrlUtils
import com.amurayada.music.ui.viewmodel.DownloadViewModel
import com.amurayada.music.ui.viewmodel.LibraryViewModel
import com.amurayada.music.ui.viewmodel.PlaybackViewModel
import com.amurayada.music.ui.viewmodel.PlaylistViewModel
import com.amurayada.music.ui.viewmodel.SearchViewModel
import com.amurayada.music.ui.viewmodel.SettingsViewModel
import com.amurayada.music.ui.viewmodel.VideosViewModel
import dagger.hilt.android.EntryPointAccessors

/**
 * Contenedor puente respaldado por el grafo único de Hilt ([AppModule] / [AppEntryPoint]).
 */
class AppContainer(application: Application) {

    private val app = application
    private val entryPoint: AppEntryPoint by lazy {
        EntryPointAccessors.fromApplication(app, AppEntryPoint::class.java)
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

    val settingsViewModelFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
                return SettingsViewModel(
                    preferencesRepository = preferencesRepository,
                    mediaCleanupRepository = mediaCleanupRepository,
                    updateRepository = updateRepository,
                    appCacheDir = app.cacheDir,
                    appFilesDir = app.filesDir,
                    currentVersion = BuildConfig.VERSION_NAME
                ) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }

    val downloadViewModelFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(DownloadViewModel::class.java)) {
                return DownloadViewModel(
                    application = app,
                    preferencesRepository = preferencesRepository,
                    manageYouTubeSessionUseCase = manageYouTubeSessionUseCase,
                    filterMissingPlaylistUrlsUseCase = filterMissingPlaylistUrlsUseCase
                ) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }

    val videosViewModelFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(VideosViewModel::class.java)) {
                return VideosViewModel(app, preferencesRepository, mediaCleanupRepository) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }

    val playbackViewModelFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(PlaybackViewModel::class.java)) {
                return PlaybackViewModel(app, preferencesRepository) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }

    val libraryViewModelFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(LibraryViewModel::class.java)) {
                return LibraryViewModel(
                    application = app,
                    preferencesRepository = preferencesRepository,
                    repository = mediaRepository,
                    searchRepository = searchRepository,
                    mediaCleanupRepository = mediaCleanupRepository,
                    filterVisibleSongsUseCase = filterVisibleSongsUseCase
                ) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }

    val playlistViewModelFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(PlaylistViewModel::class.java)) {
                return PlaylistViewModel(managePlaylistsUseCase) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }

    val searchViewModelFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(SearchViewModel::class.java)) {
                return SearchViewModel(searchRepository) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
