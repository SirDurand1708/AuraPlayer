package com.amurayada.music.ui.viewmodel

import com.amurayada.music.data.repository.FakePreferencesRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackStateStoreTest {

    @Test
    fun `savePlaybackPosition persists index and positionMs in preferences repository`() {
        val fakePrefs = FakePreferencesRepository()
        val store = PlaybackStateStore(fakePrefs)

        store.savePlaybackPosition(index = 4, positionMs = 95_000L)

        assertEquals(4, fakePrefs.storedQueueIndex)
        assertEquals(95_000L, fakePrefs.storedQueuePositionMs)
    }
}
