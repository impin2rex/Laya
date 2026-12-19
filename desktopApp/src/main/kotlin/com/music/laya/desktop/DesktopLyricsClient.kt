package com.music.laya.desktop

import com.music.laya.data.lyrics.LyricLine
import com.music.laya.data.lyrics.LyricsPicks
import com.music.laya.data.lyrics.LyricsRepository
import com.music.laya.data.lyrics.LyricsSource
import com.music.laya.data.lyrics.SavedLyrics
import com.music.laya.data.lyrics.withBackgroundVocals
import com.music.laya.data.model.Song
import com.music.laya.data.model.durationMillis
import java.util.concurrent.ConcurrentHashMap

/** A track's lyrics and which provider they came from, by its label. */
data class DesktopLyrics(val source: String, val lines: List<LyricLine>) {
    val plainText: String get() = lines.joinToString("\n") { it.text }
    val wordSynced: Boolean get() = lines.any(LyricLine::isWordSynced)
}

/**
 * The desktop's lyrics lookup.
 *
 * The providers, the race between them and the parsing are the phone's own
 * [LyricsRepository], shared from `:shared`. What stays here is the desktop's
 * settings — which providers are ticked, in what order, stored by label — and
 * the one source only a desktop has: the words inside a local file.
 */
object DesktopLyricsClient {
    private const val CACHE_TTL_MS = 12L * 60L * 60L * 1_000L

    /** Keys the settings screen writes and this reads. */
    internal const val KEY_SYNCED_LYRICS = "synced_lyrics"
    internal const val KEY_PRIORITIZE_SYLLABLES = "prioritize_syllable_lyrics"
    internal const val KEY_LYRICS_BLUR = "lyrics_blur"
    internal const val KEY_LYRICS_SOURCES = "lyrics_sources"

    /**
     * Which sources have ever been put in front of the listener; see
     * [DesktopPersistence.lyricsEnabledSources].
     */
    internal const val KEY_LYRICS_SOURCES_SEEN = "lyrics_sources_seen"
    internal const val KEY_LYRICS_ORDER = "lyrics_source_order"

    /** One lyric database, as the settings screen needs to describe it. */
    internal data class Source(val name: String, val detail: String, val wordSynced: Boolean)

    /** Every provider the phone has, in the order it asks them out of the box. */
    internal val sources: List<Source> = LyricsSource.offered.map { Source(it.label, it.detail, it.wordSynced) }

    /** The sources that will actually be asked, in the order they are asked. */
    internal fun enabledSources(order: List<String>, enabled: Set<String>): List<String> =
        order.filter { it in enabled }

    private class Cached(val createdAt: Long, val result: Result<DesktopLyrics>)

    private val cache = ConcurrentHashMap<String, Cached>()

    /**
     * The track's lyrics from the configured providers — or, with [only], from that one provider,
     * which is how the player's provider picker asks for a specific source's answer.
     *
     * [onSourceStarted] and [onSourceResult] report each provider's race as it runs, so the song
     * menu's provider drawer can show what each one turned up rather than only the winner. They
     * fire off the IO dispatcher and only for a lookup that actually reaches the network — a cache
     * hit or a local file's embedded words return at once and report nothing.
     */
    suspend fun lookup(
        song: Song,
        durationMs: Long = song.durationMillis(),
        only: String? = null,
        onSourceStarted: ((LyricsSource) -> Unit)? = null,
        onSourceResult: ((LyricsSource, Boolean) -> Unit)? = null,
    ): Result<DesktopLyrics> {
        val persistence = DesktopPersistence()
        // Off in Settings means no lookup at all rather than a lookup nobody sees.
        if (!persistence.boolean(KEY_SYNCED_LYRICS, true)) {
            return Result.failure(IllegalStateException("Synced lyrics are switched off"))
        }
        val configured = enabledSources(persistence.lyricsSourceOrder(), persistence.lyricsEnabledSources())
            .mapNotNull(::lyricsSourceNamed)
        val asked = only?.let(::lyricsSourceNamed)?.let(::listOf) ?: configured
        // Every source unticked is a state the listener can reach, and it means the same thing as
        // the feature being off.
        if (asked.isEmpty()) return Result.failure(IllegalStateException("No lyrics sources are enabled"))

        // The title and artist are part of the key, not just the video id: the
        // player's manual search asks the same track's providers under a typed
        // query, and a cache keyed only on the id would hand back the earlier
        // automatic answer and look as though the search had done nothing.
        // Picked earlier for this download (or found for it), and kept: shown before anything else.
        if (only == null && kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { DesktopDownloadManager.isDownloaded(song) }) {
            SavedLyrics.read(song.videoId)?.let { return Result.success(DesktopLyrics(DOWNLOADED, it)) }
        }
        val cacheKey = "${song.videoId}|$durationMs|${song.title}|${song.artist}|${only.orEmpty()}"
        cache[cacheKey]?.takeIf { System.currentTimeMillis() - it.createdAt < CACHE_TTL_MS }?.let { return it.result }

        // A downloaded or local file carries its own words; asking servers for a string already
        // on disk is a round trip, and it is why a download showed nothing offline.
        val embedded = if (only == null) embedded(song) else null
        val result = if (embedded != null) {
            Result.success(DesktopLyrics(DOWNLOADED, embedded))
        } else {
            val found = LyricsRepository.lyrics(
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                durationMs = durationMs,
                album = song.albumName,
                sources = asked.toSet(),
                order = asked,
                prioritizeSyllableSync = persistence.boolean(KEY_PRIORITIZE_SYLLABLES, false),
                onSourceStarted = onSourceStarted,
                onSourceResult = { source, result -> onSourceResult?.invoke(source, result != null) },
            )
            // A remembered pick asks its provider again on every play; offline, or with nothing there, a
            // download still has the lyrics it kept.
            val kept = if (found == null && only != null) SavedLyrics.read(song.videoId) else null
            if (kept != null) {
                Result.success(DesktopLyrics(DOWNLOADED, kept))
            } else if (found == null) {
                Result.failure(IllegalStateException("Lyrics unavailable"))
            } else {
                Result.success(DesktopLyrics(found.source.label, found.lines))
            }
        }
        cache[cacheKey] = Cached(System.currentTimeMillis(), result)
        return result
    }

    /** The label lyrics read from a download carry, in place of a provider's. */
    const val DOWNLOADED = "Downloaded"

    /**
     * [song]'s lyrics as the player would find them, for a download being written; null when there are none. The
     * provider picked in the player for it (or for [askedAs], a music video saved as its song) goes first, so the
     * download keeps the lyrics that were on screen; the usual race only when it has nothing.
     */
    suspend fun lookupForDownload(song: Song, askedAs: String? = null): List<LyricLine>? {
        val remote = song.copy(localPath = null, localUri = null)
        val pick = (LyricsPicks[song.videoId] ?: askedAs?.let { LyricsPicks[it] })?.label
        return pick?.let { lookup(remote, only = it).getOrNull()?.lines } ?: lookup(remote).getOrNull()?.lines
    }

    /** The words inside the file this track plays from, when it plays from one. */
    private fun embedded(song: Song): List<LyricLine>? {
        val path = song.localPath?.let { runCatching { java.nio.file.Paths.get(it) }.getOrNull() }
            ?: song.localUri?.let { runCatching { java.nio.file.Paths.get(java.net.URI(it)) }.getOrNull() }
            ?: return null
        val raw = DesktopEmbeddedLyrics.read(path) ?: return null
        // Read as the phone reads it (TTML, LRC, or plain words), then the same last pass the network sources get.
        return com.music.laya.data.lyrics.TagLyrics.linesOf(raw)?.withBackgroundVocals()
    }
}
