package com.music.laya.data.preview

import com.music.laya.data.DebugLog as Log
import com.music.laya.data.canvas.canvasGet
import com.music.laya.data.canvas.canvasUrl
import com.music.laya.data.canvas.deviceCountry
import com.music.laya.data.model.Song
import com.music.laya.platform.ioDispatcher
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Apple's free 30-second clip of a song, and Apple's cover for it. */
data class ItunesPreview(val clipUrl: String, val artworkUrl: String?)

/**
 * Song previews from the public iTunes Search API — where Muzo's Preview takes
 * its reel from. A song is looked up by title and artist, and only a result whose
 * title and artist both match is taken: a clip of somebody else's song is worse
 * than none, and a song with none is simply left out of the feed.
 */
object ItunesPreviews {
    private const val TAG = "ItunesPreviews"
    private const val SEARCH = "https://itunes.apple.com/search"

    private val lock = SynchronizedObject()
    /** Answers for the session, misses included, so a scroll back costs nothing. */
    private val cache = HashMap<String, ItunesPreview?>()

    suspend fun find(song: Song): ItunesPreview? {
        synchronized(lock) { if (song.videoId in cache) return cache[song.videoId] }
        // A failed request (Apple allows few a minute) is not remembered as a miss.
        val found = withContext(ioDispatcher) { runCatching { lookup(song) } }
        found.onSuccess { synchronized(lock) { cache[song.videoId] = it } }
            .onFailure { Log.w(TAG, "lookup failed for ${song.title}: ${it.message}") }
        return found.getOrNull()
    }

    private fun lookup(song: Song): ItunesPreview? {
        val term = "${titleKey(song.title, spaced = true)} ${credits(song.artist).firstOrNull().orEmpty()}".trim()
        if (term.isEmpty()) return null
        val body = canvasGet(
            canvasUrl(
                SEARCH,
                "term" to term,
                "entity" to "song",
                "limit" to "5",
                "country" to (deviceCountry() ?: "US"),
            ),
        ) ?: error("iTunes search failed")
        val results = (Json.parseToJsonElement(body) as? JsonObject)?.get("results") as? JsonArray ?: return null
        val hit = results.filterIsInstance<JsonObject>().firstOrNull {
            matches(song.title, song.artist, it.string("trackName"), it.string("artistName"))
        } ?: return null.also { Log.d(TAG, "no match for ${song.title} / ${song.artist}") }
        val clip = hit.string("previewUrl").takeIf { it.startsWith("https://") } ?: return null
        // Apple's thumbnail names its size in the path; the same image comes at any size asked.
        val art = hit.string("artworkUrl100").takeIf { it.isNotBlank() }?.replace("100x100bb", "1000x1000bb")
        return ItunesPreview(clip, art)
    }

    /**
     * Whether Apple's [trackName] by [artistName] is the song titled [title] by [artist].
     * Titles are compared without what versions add ("(From "Udta Teer")", " - Remix"),
     * and one may be the other with more on the end; any credited artist on either side
     * may be the one the other names.
     */
    fun matches(title: String, artist: String, trackName: String, artistName: String): Boolean {
        val a = titleKey(title)
        val b = titleKey(trackName)
        if (a.isEmpty() || b.isEmpty()) return false
        val titleOk = a == b || (minOf(a.length, b.length) >= 4 && (a.startsWith(b) || b.startsWith(a)))
        if (!titleOk) return false
        val ours = credits(artist).map(::key).filter { it.isNotEmpty() }
        val theirs = credits(artistName).map(::key).filter { it.isNotEmpty() }
        return ours.any { o -> theirs.any { t -> o == t || o.contains(t) || t.contains(o) } }
    }

    private val BRACKETS = Regex("[(\\[{].*?[)\\]}]")
    private val CREDIT_SPLIT = Regex("\\s*(?:,|&| and | x | feat\\.? | ft\\.? )\\s*", RegexOption.IGNORE_CASE)

    private fun titleKey(title: String, spaced: Boolean = false): String {
        val bare = title.replace(BRACKETS, " ").substringBefore(" - ").trim()
        return if (spaced) bare else key(bare)
    }

    private fun credits(artist: String): List<String> = artist.split(CREDIT_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }

    private fun key(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }

    private fun JsonObject.string(name: String): String = (get(name) as? JsonPrimitive)?.contentOrNull.orEmpty()
}
