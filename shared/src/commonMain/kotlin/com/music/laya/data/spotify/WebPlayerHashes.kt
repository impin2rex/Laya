package com.music.laya.data.spotify

import com.music.laya.data.canvas.CANVAS_UA
import com.music.laya.data.canvas.SpotifyCanvasQuery
import com.music.laya.data.canvas.canvasGet
import com.music.laya.platform.currentTimeMillis
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * The persisted-query hashes Spotify's web player declares, read off its scripts in one pass and kept for half a
 * day: Spotify rebuilds the player often, and a stale hash fails. A query not found there (one in a script loaded
 * on demand) uses the hash the caller knew.
 */
internal object WebPlayerHashes {
    private val lock = SynchronizedObject()
    private var found: Map<String, String> = emptyMap()
    private var checkedAt = 0L

    /** [operation]'s live hash, else [fallback]. [refresh] reads the player again (at most once a minute). */
    fun of(operation: String, fallback: String, refresh: Boolean = false): String = synchronized(lock) {
        val age = currentTimeMillis() - checkedAt
        if (checkedAt == 0L || age > TTL_MS || (refresh && age > REFRESH_GAP_MS)) {
            checkedAt = currentTimeMillis()
            scan()?.takeIf { it.isNotEmpty() }?.let { found = it }
        }
        found[operation] ?: fallback
    }

    private fun scan(): Map<String, String>? {
        val get = { url: String -> canvasGet(url, mapOf("User-Agent" to CANVAS_UA)) }
        val html = get("https://open.spotify.com/") ?: return null
        return SpotifyCanvasQuery.webPlayerScripts(html).take(8).mapNotNull(get)
            .flatMap { script -> parse(script).toList() }
            .toMap()
    }

    /** Every `"name","query"|"mutation","<sha256>"` declaration in [script]. */
    internal fun parse(script: String): Map<String, String> =
        DECLARATION.findAll(script).associate { it.groupValues[1] to it.groupValues[2] }

    private val DECLARATION = Regex("""["'](\w+)["']\s*,\s*["'](?:query|mutation)["']\s*,\s*["']([0-9a-f]{64})["']""")
    private const val TTL_MS = 12L * 60 * 60 * 1000
    private const val REFRESH_GAP_MS = 60_000L
}
