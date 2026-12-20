package com.amurayada.music.domain.usecase

/**
 * Pure domain classifier for download input text/URLs.
 */
class ClassifyDownloadUrlUseCase {
    sealed interface Classification {
        data object Empty : Classification
        data class SingleUrl(val url: String) : Classification
        data class BatchUrls(val urls: List<String>) : Classification
        data class PlaylistUrl(val url: String) : Classification
        data object Invalid : Classification
    }

    operator fun invoke(
        urls: List<String>,
        isDirectPlaylist: (String) -> Boolean
    ): Classification {
        val cleaned = urls.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        return when {
            cleaned.isEmpty() -> Classification.Empty
            cleaned.size > 1 -> Classification.BatchUrls(cleaned)
            isDirectPlaylist(cleaned.first()) -> Classification.PlaylistUrl(cleaned.first())
            cleaned.first().startsWith("http://", ignoreCase = true) ||
                cleaned.first().startsWith("https://", ignoreCase = true) -> Classification.SingleUrl(cleaned.first())
            else -> Classification.Invalid
        }
    }
}
