package com.amurayada.music.domain.usecase

import com.amurayada.music.domain.repository.YouTubeAuthRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManageYouTubeSessionUseCaseTest {

    private class FakeAuthRepo(private val allowSave: Boolean = true) : YouTubeAuthRepository {
        private var stored: String? = null
        private val flow = MutableStateFlow(false)

        override val isLoggedInFlow: StateFlow<Boolean> = flow
        override fun isLoggedIn(): Boolean = hasValidCookies(stored)
        override fun hasValidCookies(cookieString: String?): Boolean =
            !cookieString.isNullOrBlank() &&
                cookieString.contains("SID=") &&
                cookieString.contains("SAPISID=")

        override fun saveCookies(cookieString: String): Boolean {
            if (!allowSave) return false
            stored = cookieString
            flow.value = hasValidCookies(cookieString)
            return true
        }

        override fun getCookies(): String? = stored
        override fun logout() {
            stored = null
            flow.value = false
        }
    }

    @Test
    fun `saveSession rejects invalid cookies`() {
        val repo = FakeAuthRepo()
        val useCase = ManageYouTubeSessionUseCase(repo)

        val result = useCase.saveSession("SID=only_one")
        assertTrue(result.isFailure)
        assertFalse(useCase.isLoggedIn())
    }

    @Test
    fun `saveSession succeeds with valid cookies and logout clears session`() {
        val repo = FakeAuthRepo()
        val useCase = ManageYouTubeSessionUseCase(repo)

        val saved = useCase.saveSession("SID=abc; SAPISID=xyz")
        assertTrue(saved.isSuccess)
        assertTrue(useCase.isLoggedIn())
        assertTrue(useCase.isLoggedInFlow.value)

        useCase.logout()
        assertFalse(useCase.isLoggedIn())
        assertFalse(useCase.isLoggedInFlow.value)
    }

    @Test
    fun `saveSession fails safely when encrypted store is unavailable`() {
        val repo = FakeAuthRepo(allowSave = false)
        val useCase = ManageYouTubeSessionUseCase(repo)

        val result = useCase.saveSession("SID=abc; SAPISID=xyz")
        assertTrue(result.isFailure)
        assertFalse(useCase.isLoggedIn())
    }
}
