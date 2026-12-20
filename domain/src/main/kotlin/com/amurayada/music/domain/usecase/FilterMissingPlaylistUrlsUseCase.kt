package com.amurayada.music.domain.usecase

/**
 * Pure domain rule that deduplicates candidate download URLs and excludes
 * any already-downloaded or currently queued/active URLs.
 */
class FilterMissingPlaylistUrlsUseCase(
    private val normalizeUrl: (String) -> String = { it.trim().lowercase() }
) {
    data class BatchFilterResult(
        val urlsToEnqueue: List<String>,
        val skippedCount: Int
    )

    operator fun invoke(
        candidateUrls: List<String>,
        alreadyDownloadedNormalized: Set<String>,
        currentlyActiveNormalized: Set<String>,
        skipDuplicates: Boolean = true
    ): BatchFilterResult {
        val unique = candidateUrls
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

        if (!skipDuplicates) {
            return BatchFilterResult(urlsToEnqueue = unique, skippedCount = 0)
        }

        val seenNormalized = HashSet<String>(alreadyDownloadedNormalized.size + currentlyActiveNormalized.size)
        seenNormalized.addAll(alreadyDownloadedNormalized)
        seenNormalized.addAll(currentlyActiveNormalized)

        val toEnqueue = mutableListOf<String>()
        var skipped = 0
        for (url in unique) {
            val norm = normalizeUrl(url)
            if (seenNormalized.contains(norm)) {
                skipped++
            } else {
                seenNormalized.add(norm)
                toEnqueue.add(url)
            }
        }
        return BatchFilterResult(urlsToEnqueue = toEnqueue, skippedCount = skipped)
    }
}
