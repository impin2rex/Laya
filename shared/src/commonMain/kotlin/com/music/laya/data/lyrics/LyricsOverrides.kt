package com.music.laya.data.lyrics

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * A title and artist typed by hand in the lyrics drawer, per track, for as long as the app runs: for the song whose
 * tags don't match how the catalogues name it (a romanised title, a featuring credit, a Korean song filed under its
 * Korean name). Every source is then asked with these instead of the track's own, and the lookup is redone.
 */
object LyricsOverrides {
    data class Query(val title: String, val artist: String)

    private val lock = SynchronizedObject()
    private val queries = mutableMapOf<String, Query>()

    /** Bumped on every change, so a player that keys its lookup on this one redoes it. */
    val version = MutableStateFlow(0)

    operator fun get(videoId: String): Query? = synchronized(lock) { queries[videoId] }

    /** A blank [query] title clears the override and goes back to the track's own tags. */
    operator fun set(videoId: String, query: Query?) {
        synchronized(lock) {
            if (query == null || query.title.isBlank()) queries.remove(videoId) else queries[videoId] = query
        }
        version.update { it + 1 }
    }
}
