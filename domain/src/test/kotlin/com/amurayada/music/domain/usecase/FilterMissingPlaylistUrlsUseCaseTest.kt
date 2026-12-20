package com.amurayada.music.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Test

class FilterMissingPlaylistUrlsUseCaseTest {

    private val useCase = FilterMissingPlaylistUrlsUseCase(
        normalizeUrl = { it.trim().lowercase().removeSuffix("/") }
    )

    @Test
    fun `filters downloaded, active, and duplicate urls`() {
        val result = useCase(
            candidateUrls = listOf(
                "https://youtube.com/watch?v=1",
                "https://youtube.com/watch?v=2",
                "https://youtube.com/watch?v=3",
                "https://youtube.com/watch?v=3",
                "   "
            ),
            alreadyDownloadedNormalized = setOf("https://youtube.com/watch?v=1"),
            currentlyActiveNormalized = setOf("https://youtube.com/watch?v=2"),
            skipDuplicates = true
        )

        assertEquals(listOf("https://youtube.com/watch?v=3"), result.urlsToEnqueue)
        assertEquals(2, result.skippedCount)
    }

    @Test
    fun `keeps all unique urls when skipDuplicates is false`() {
        val result = useCase(
            candidateUrls = listOf(
                "https://youtube.com/watch?v=1",
                "https://youtube.com/watch?v=2"
            ),
            alreadyDownloadedNormalized = setOf("https://youtube.com/watch?v=1"),
            currentlyActiveNormalized = emptySet(),
            skipDuplicates = false
        )

        assertEquals(2, result.urlsToEnqueue.size)
        assertEquals(0, result.skippedCount)
    }
}
