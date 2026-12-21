package com.amurayada.music.data.repository

/**
 * Caché en memoria sincronizada con TTL y límite máximo de entradas
 * para resultados de búsqueda y detalles de artistas/álbumes.
 */
internal class SearchMemoryCache<T>(
    private val ttlMs: Long = 30 * 60 * 1000L,
    private val maxSize: Int = 50,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private data class Entry<T>(
        val data: T,
        val timestamp: Long
    )

    private val map = mutableMapOf<String, Entry<T>>()

    fun get(key: String): T? = synchronized(map) {
        val entry = map[key] ?: return null
        if ((clock() - entry.timestamp) < ttlMs) {
            entry.data
        } else {
            map.remove(key)
            null
        }
    }

    fun put(key: String, value: T) = synchronized(map) {
        map[key] = Entry(value, clock())
        if (map.size > maxSize) {
            val oldestKey = map.entries.minByOrNull { it.value.timestamp }?.key
            oldestKey?.let { map.remove(it) }
        }
    }

    fun clear() = synchronized(map) {
        map.clear()
    }
}
