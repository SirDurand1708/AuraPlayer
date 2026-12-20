package com.amurayada.music.domain.usecase

import com.amurayada.music.data.model.Song

/**
 * Pure domain rules for manipulating a playback queue safely without duplicates or out-of-bounds moves.
 */
class ManagePlaybackQueueUseCase {

    fun playNext(queue: List<Song>, currentIndex: Int, song: Song): List<Song> {
        if (queue.isEmpty()) return listOf(song)
        val filtered = queue.toMutableList()
        val existingIdx = filtered.indexOfFirst { it.id == song.id }
        val safeCurrentIdx = currentIndex.coerceIn(0, filtered.lastIndex)
        if (existingIdx == safeCurrentIdx) return queue
        if (existingIdx >= 0) {
            filtered.removeAt(existingIdx)
        }
        val adjustedCurrent = if (existingIdx in 0 until safeCurrentIdx) safeCurrentIdx - 1 else safeCurrentIdx
        val insertAt = (adjustedCurrent + 1).coerceIn(0, filtered.size)
        filtered.add(insertAt, song)
        return filtered
    }

    fun addToQueue(queue: List<Song>, song: Song): List<Song> {
        if (queue.any { it.id == song.id }) return queue
        return queue + song
    }

    fun removeAt(queue: List<Song>, index: Int): List<Song> {
        if (index !in queue.indices) return queue
        return queue.toMutableList().apply { removeAt(index) }
    }

    fun move(queue: List<Song>, fromIndex: Int, toIndex: Int): List<Song> {
        if (fromIndex !in queue.indices || toIndex !in queue.indices || fromIndex == toIndex) return queue
        return queue.toMutableList().apply {
            val item = removeAt(fromIndex)
            add(toIndex, item)
        }
    }
}
