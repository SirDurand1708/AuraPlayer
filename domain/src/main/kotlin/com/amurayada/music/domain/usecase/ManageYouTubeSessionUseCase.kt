package com.amurayada.music.domain.usecase

import com.amurayada.music.domain.repository.YouTubeAuthRepository
import kotlinx.coroutines.flow.StateFlow

/**
 * Use case encapsulating all YouTube Music session rules.
 */
class ManageYouTubeSessionUseCase(
    private val authRepository: YouTubeAuthRepository
) {
    val isLoggedInFlow: StateFlow<Boolean>
        get() = authRepository.isLoggedInFlow

    fun isLoggedIn(): Boolean = authRepository.isLoggedIn()

    fun hasValidCookies(cookieString: String?): Boolean =
        authRepository.hasValidCookies(cookieString)

    fun saveSession(cookieString: String): Result<Unit> = runCatching {
        check(authRepository.hasValidCookies(cookieString)) {
            "Las cookies de sesión no son válidas o están incompletas"
        }
        check(authRepository.saveCookies(cookieString)) {
            "No se pudo guardar la sesión de forma segura"
        }
    }

    fun logout() {
        authRepository.logout()
    }
}
