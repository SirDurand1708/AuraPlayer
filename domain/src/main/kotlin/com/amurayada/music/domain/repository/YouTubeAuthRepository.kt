package com.amurayada.music.domain.repository

import kotlinx.coroutines.flow.StateFlow

/**
 * Pure domain contract for managing YouTube Music session state.
 * Decouples Presentation and Domain layers from Android WebView / EncryptedSharedPreferences details.
 */
interface YouTubeAuthRepository {
    val isLoggedInFlow: StateFlow<Boolean>
    fun isLoggedIn(): Boolean
    fun hasValidCookies(cookieString: String?): Boolean
    fun saveCookies(cookieString: String): Boolean
    fun getCookies(): String?
    fun logout()
}
