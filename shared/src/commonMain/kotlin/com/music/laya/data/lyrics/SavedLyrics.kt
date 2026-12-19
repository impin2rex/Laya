package com.music.laya.data.lyrics

import com.music.laya.data.model.Song
import com.music.laya.data.model.durationMillis
import com.music.laya.data.settings.AppSettings
import com.music.laya.platform.ioDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.FileSystem
import okio.Path

/**
 * Lyrics kept on disk for a downloaded song, one `.lrc` per track id, read before the file's own tags.
 *
 * Picking another provider in the player for a downloaded song lands here at once ([replace]), and is written into
 * the song file itself later, by the platform's [fileWriter], once that song is no longer the one playing
 * ([flush]): rewriting a file a player has open moves the audio under it (an MP4's sample offsets shift).
 *
 * ponytail: not swept when a download is deleted on Android (a few kB a song); deleted with it on iOS.
 */
object SavedLyrics {
    private val fs = FileSystem.SYSTEM
    private var dir: Path? = null
    private const val MAX_CHARS = 128_000

    fun install(directory: Path) { dir = directory }

    /** Writes [lines] into [videoId]'s downloaded file, where it has one. Set by each platform. */
    var fileWriter: (suspend (videoId: String, lines: List<LyricLine>) -> Unit)? = null
    private val flushing = Mutex()

    /** The two forms a tag holds: plain LRC for every player, and the word-timed one, or null when it adds nothing. */
    fun tagText(lines: List<LyricLine>): Pair<String, String?>? {
        if (lines.none { it.text.isNotBlank() }) return null
        val plain = lines.toLrc().takeIf { it.isNotBlank() && it.length <= MAX_CHARS / 2 } ?: return null
        return plain to lines.toEnhancedLrc().takeIf { it.isNotBlank() && it.length <= MAX_CHARS }
    }

    /** Saves [lines] for [videoId] and queues them for its file: what picking a provider for a download does. */
    suspend fun replace(videoId: String, lines: List<LyricLine>) {
        if (!save(videoId, lines)) return
        val marker = markerOf(videoId) ?: return
        withContext(ioDispatcher) {
            runCatching { fs.createDirectories(marker.parent!!); fs.write(marker) { writeUtf8(videoId) } }
        }
    }

    /** Writes every queued swap into its file, except [playing]'s, which waits for the next call. */
    suspend fun flush(playing: String?) = withContext(ioDispatcher) {
        val writer = fileWriter ?: return@withContext
        val queue = dir?.div("pending") ?: return@withContext
        flushing.withLock {
            for (marker in fs.listOrNull(queue).orEmpty()) {
                val id = runCatching { fs.read(marker) { readUtf8() } }.getOrNull()
                if (id == playing) continue
                if (id != null) read(id)?.let { lines -> runCatching { writer(id, lines) } }
                runCatching { fs.delete(marker) }
            }
        }
    }

    private fun markerOf(videoId: String): Path? = fileOf(videoId)?.let { it.parent!! / "pending" / it.name }

    private fun fileOf(videoId: String): Path? =
        dir?.div(videoId.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("") + ".lrc")

    suspend fun read(videoId: String): List<LyricLine>? = withContext(ioDispatcher) {
        val file = fileOf(videoId) ?: return@withContext null
        runCatching { fs.read(file) { readUtf8() } }.getOrNull()
            ?.takeIf { it.isNotBlank() && it.length <= MAX_CHARS }
            ?.let(TagLyrics::linesOf)?.withBackgroundVocals()
    }

    /** Writes [lines] for [videoId]; word timings kept where there are any. False when blank, or already saved. */
    suspend fun save(videoId: String, lines: List<LyricLine>): Boolean = withContext(ioDispatcher) {
        if (lines.none { it.text.isNotBlank() }) return@withContext false
        val file = fileOf(videoId) ?: return@withContext false
        val text = lines.toEnhancedLrc().ifBlank { lines.toLrc() }.takeIf { it.length <= MAX_CHARS } ?: return@withContext false
        // The same sheet again (a provider re-picked on a later play) is not a change, so nothing is rewritten.
        if (runCatching { fs.read(file) { readUtf8() } }.getOrNull() == text) return@withContext false
        runCatching {
            fs.createDirectories(file.parent!!)
            val tmp = file.parent!! / "${file.name}.tmp"
            fs.write(tmp) { writeUtf8(text) }
            fs.atomicMove(tmp, file)
        }.isSuccess
    }

    fun delete(videoId: String) {
        fileOf(videoId)?.let { runCatching { fs.delete(it, mustExist = false) } }
        markerOf(videoId)?.let { runCatching { fs.delete(it, mustExist = false) } }
    }

    /**
     * Looks [song]'s lyrics up the way the player would and saves them; for a download being written. The provider
     * picked in the player for it (or for [askedAs], a music video saved as its song) goes first, so the download
     * keeps the lyrics that were on screen; the usual race only when it has nothing.
     */
    suspend fun fetchAndSave(song: Song, askedAs: String? = null): List<LyricLine>? {
        val sources = if (AppSettings.syncedLyrics.value) AppSettings.lyricsSources.value else emptySet()
        if (sources.isEmpty()) return null
        val found = try {
            withTimeoutOrNull(30_000L) {
                suspend fun ask(from: Set<LyricsSource>, order: List<LyricsSource>, syllables: Boolean) =
                    LyricsRepository.lyrics(song.videoId, song.title, song.artist, song.durationMillis(), song.albumName, from, order, syllables)
                val pick = (LyricsPicks[song.videoId] ?: askedAs?.let { LyricsPicks[it] })?.takeIf { it in sources }
                pick?.let { ask(setOf(it), listOf(it), false) }
                    ?: ask(sources, AppSettings.lyricsSourceOrder.value, AppSettings.prioritizeSyllableSync.value)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return null
        save(song.videoId, found.lines)
        return found.lines
    }
}
