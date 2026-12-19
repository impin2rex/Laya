package com.music.laya.desktop

import com.music.laya.data.YtMusicRepository
import com.music.laya.data.lyrics.LyricLine
import com.music.laya.data.lyrics.SavedLyrics
import com.music.laya.data.model.Song
import com.music.laya.data.model.artworkAt
import com.music.laya.download.FileTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import java.util.concurrent.ConcurrentHashMap
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/** Downloads resolved audio into the user's own Laya folder. */
object DesktopDownloadManager {
    private val activeJobs = ConcurrentHashMap<String, Job>()

    /** Keeps an interrupted transfer in place and resumes it when the user tries again. */
    suspend fun download(
        song: Song,
        quality: String = DesktopPersistence().string("download_quality", "LOSSLESS"),
        onProgress: (downloaded: Long, total: Long?) -> Unit = { _, _ -> },
    ): Result<Song> {
        val job = currentCoroutineContext()[Job]
        if (job != null) activeJobs[song.videoId] = job
        return try {
            require(song.localPath == null) { "This track is already local" }
            // Under "Prefer music-only version" a music video is saved as its catalogue song, as it
            // would have played, under that song's own id — so playing it later offers the video
            // again. With no song to find, or the preference off, the video's own audio.
            val track = if (song.isVideo && DesktopAppearanceSettings.preferMusicOnly.value) {
                runCatching { YtMusicRepository.resolveAudio(song) }.getOrNull()
                    ?.takeIf { it.videoId != song.videoId } ?: song
            } else {
                song
            }
            fun saved(file: Path) = track.copy(localUri = file.toUri().toString(), localPath = file.toString())
            // Tagged before it is published, as the phone's are: title, artist, album, cover and lyrics in the
            // file, so other players see them too. A container with no tagger (mp3, ogg, wav) is saved as it came.
            suspend fun tag(file: Path) = runCatching {
                val lyrics = DesktopLyricsClient.lookupForDownload(track, askedAs = song.videoId)?.let(SavedLyrics::tagText)
                FileTags.write(file.toOkioPath(), track.title, track.artist, track.albumName, lyrics?.first, lyrics?.second, cover(track))
            }
            val stream = DesktopMusicSources.resolve(track, quality, forDownload = true).getOrThrow()
            val directory = Path.of(System.getProperty("user.home"), "Music", "Laya")
            Files.createDirectories(directory)
            val safeName = buildString {
                append(track.artist)
                append(" - ")
                append(track.title)
            }.replace(ILLEGAL_FILENAME, "_").trim().take(180).ifBlank { song.videoId }
            // A manifest is an index of the audio, not the audio: fetched as a file it saved a few
            // KB of XML as `.flac`. Its segments are fMP4, so it can only become FLAC or M4A.
            val manifest = DesktopManifestDownload.isManifest(stream)
            val extension = stream.format.fileExtension().let { if (manifest && it != "flac") "m4a" else it }
            val target = directory.resolve("$safeName.$extension")
            val temporary = directory.resolve(".$safeName.$extension.part")
            if (Files.isRegularFile(target) && Files.size(target) > 0L) {
                return Result.success(saved(target))
            }

            if (manifest) {
                // Segments are fetched and joined whole, so there is no partial file to resume.
                Files.deleteIfExists(temporary)
                Files.newOutputStream(temporary).buffered().use { output ->
                    DesktopManifestDownload.save(
                        stream,
                        extension,
                        output,
                        tempDir = java.io.File(System.getProperty("java.io.tmpdir")),
                        userAgent = DOWNLOAD_USER_AGENT,
                    ) { done, total -> onProgress(done, total) }
                }
                check(Files.size(temporary) > 0L) { "Download failed: nothing was sent" }
                tag(temporary)
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
                return Result.success(saved(target))
            }

            val existing = if (Files.isRegularFile(temporary)) Files.size(temporary) else 0L
            val request = DesktopDownloadHttp.request(
                stream.url,
                DOWNLOAD_USER_AGENT,
                stream.headers,
                rangeFrom = existing.takeIf { it > 0L },
            )
            DesktopDownloadHttp.client.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "Download failed (HTTP ${response.code})" }
                val body = response.body
                val append = existing > 0L && response.code == HTTP_PARTIAL
                val offset = if (append) existing else 0L
                val total = response.header("Content-Range")
                    ?.substringAfterLast('/')
                    ?.toLongOrNull()
                    ?.takeIf { it > 0L }
                    ?: body.contentLength().takeIf { it > 0L }?.let { it + offset }
                if (!append && existing > 0L) Files.deleteIfExists(temporary)
                Files.newOutputStream(
                    temporary,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                    if (append) StandardOpenOption.APPEND else StandardOpenOption.TRUNCATE_EXISTING,
                ).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        var downloaded = offset
                        onProgress(downloaded, total)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            output.write(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, total)
                        }
                    }
                }
            }
            check(Files.size(temporary) > 0L) { "Download failed: nothing was sent" }
            tag(temporary)
            runCatching {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            }.getOrElse {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
            }
            Result.success(saved(target))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            Result.failure(failure)
        } finally {
            if (job != null) activeJobs.remove(song.videoId, job)
        }
    }

    /** The cover for a download's tags: the large rendition of the track's artwork, or null. */
    private fun cover(track: Song): ByteArray? {
        val url = (track.artworkAt(1200) ?: track.thumbnailUrl)?.takeIf { it.startsWith("http") } ?: return null
        return runCatching {
            DesktopDownloadHttp.client.newCall(DesktopDownloadHttp.request(url, DOWNLOAD_USER_AGENT, emptyMap())).execute().use {
                if (it.isSuccessful) it.body.bytes().takeIf { b -> b.isNotEmpty() } else null
            }
        }.getOrNull()
    }

    /**
     * Writes [lines] into [videoId]'s download in place of its lyrics, keeping its cover: a provider picked for it
     * in the player. Only this app's own downloads — a local folder's tags are the listener's. Never the playing
     * song's; see [SavedLyrics.flush].
     */
    suspend fun rewriteLyrics(videoId: String, lines: List<LyricLine>) {
        val song = DesktopPersistence().downloads().firstOrNull { it.videoId == videoId } ?: return
        val file = savedFile(song) ?: return
        val text = SavedLyrics.tagText(lines) ?: return
        withContext(Dispatchers.IO) {
            FileTags.write(file.toOkioPath(), song.title, song.artist, song.albumName, text.first, text.second, cover = null)
        }
    }

    /** Whether [song] plays from a file of this app's: a download, played from it or not. */
    fun isDownloaded(song: Song): Boolean =
        song.localPath != null || DesktopPersistence().downloads().any { it.videoId == song.videoId && isSaved(it) }

    fun cancel(videoId: String) {
        activeJobs[videoId]?.cancel(CancellationException("Download cancelled"))
    }

    /**
     * The file saved for [song], or null when the record has outlived it.
     *
     * A download record is a claim about a folder this app does not own: the listener is expected
     * to manage it with a file manager, so an entry can name a file that has since been moved or
     * deleted. Android checks before it answers for the same reason — without it the player is
     * handed a path that is simply not there and the track refuses to play, saying only "could not
     * open stream".
     */
    fun savedFile(song: Song): Path? {
        val path = song.localPath?.let { runCatching { Path.of(it) }.getOrNull() }
            ?: song.localUri?.takeIf { it.startsWith("file:") }
                ?.let { runCatching { Path.of(URI(it)) }.getOrNull() }
            ?: return null
        return path.takeIf { Files.isRegularFile(it) && runCatching { Files.size(it) > 0 }.getOrDefault(false) }
    }

    /** Whether [song] is really on this computer, rather than merely recorded as being. */
    fun isSaved(song: Song): Boolean = savedFile(song) != null

    /**
     * The records that still name a file, with the rest dropped.
     *
     * A claim that has just been shown to be false is not worth keeping to be shown false again on
     * the next play.
     */
    fun verified(downloads: List<Song>): List<Song> = downloads.filter(::isSaved)

    /** Deletes the file saved for [song]. Returns whether there was one to delete. */
    fun delete(song: Song): Boolean {
        val file = savedFile(song) ?: return false
        return runCatching { Files.deleteIfExists(file) }
            .onFailure { DesktopTrackLog.log("could not delete the download of '${song.title}': ${it.message}") }
            .getOrDefault(false)
    }

    private fun DesktopStreamFormat.fileExtension(): String {
        val codec = codec.orEmpty().substringAfterLast('/').substringBefore(';').lowercase()
        return when (codec) {
            "flac" -> "flac"
            "wav", "wave" -> "wav"
            "alac" -> "m4a"
            "aac" -> "m4a"
            "mp3" -> "mp3"
            "ogg", "opus" -> "ogg"
            "webm" -> "webm"
            else -> "m4a"
        }
    }

    private const val HTTP_PARTIAL = 206
    private const val DOWNLOAD_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"
    private val ILLEGAL_FILENAME = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")
}
