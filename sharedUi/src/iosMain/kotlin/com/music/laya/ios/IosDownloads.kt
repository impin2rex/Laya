package com.music.laya.ios

import com.music.laya.data.TrackLog
import io.ktor.http.isSuccess
import com.music.laya.data.model.artworkFallback
import com.music.laya.data.model.artworkAt
import com.music.laya.data.YtMusicRepository
import com.music.laya.data.innertube.PlayerClient
import com.music.laya.data.innertube.StreamResolver
import com.music.laya.data.innertube.WebmOpus
import com.music.laya.data.innertube.YouTubePremium
import com.music.laya.data.model.DetailPage
import com.music.laya.data.model.Song
import com.music.laya.data.model.UiState
import com.music.laya.data.downloadFileName
import com.music.laya.data.settings.AppSettings
import com.music.laya.data.settings.DownloadQuality
import com.music.laya.data.sources.SourceResolver
import com.music.laya.data.sources.SourceStream
import com.music.laya.data.sources.TrackMatcher
import com.music.laya.platform.ioDispatcher
import com.music.laya.platform.ktorClient
import com.music.laya.playback.youtubeSeedFor
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.Url
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import com.music.laya.data.lyrics.SavedLyrics
import com.music.laya.download.FileTags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.CoreFoundation.CFURLRef
import platform.AudioToolbox.kAudioFilePropertyEstimatedDuration
import platform.AudioToolbox.kAudioFileReadPermission
import platform.AudioToolbox.AudioFileClose
import platform.AudioToolbox.AudioFileGetProperty
import platform.AudioToolbox.AudioFileOpenURL
import platform.AudioToolbox.AudioFileIDVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import kotlinx.cinterop.ptr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.alloc
import kotlin.math.roundToLong
import platform.CoreMedia.CMTimeGetSeconds
import platform.AVFoundation.AVURLAsset
import com.music.laya.download.FlacFromMp4
import okio.BufferedSink
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask
import platform.Foundation.timeIntervalSince1970
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.download_failed_generic
import com.music.laya.sharedui.resources.download_http_failed
import com.music.laya.sharedui.resources.download_no_length
import com.music.laya.sharedui.resources.download_no_youtube_match
import com.music.laya.sharedui.resources.download_stalled
import com.music.laya.sharedui.resources.download_stopped
import com.music.laya.sharedui.resources.download_stopped_of
import com.music.laya.sharedui.resources.download_waiting_wifi
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import com.music.laya.sharedui.resources.downloads
import com.music.laya.sharedui.resources.song_count_plural

/** Where a track is between "not on this device" and "on it" (Android's DownloadState). */
internal sealed interface IosDownloadState {
    data object Queued : IosDownloadState
    /** 0f until the length is known. */
    data class Running(val fraction: Float) : IosDownloadState
    data class Failed(val reason: String) : IosDownloadState
}

/** Browse id of the Library's Downloads page, the same one Android uses. */
internal const val DOWNLOADS_BROWSE_ID = "local:downloads"

/**
 * Song downloads, the iOS twin of Android's `Downloads`: same quality setting, same source-first
 * route (an addon's bit-exact file when the setting keeps lossless, else YouTube's AAC), saved in
 * Application Support/Downloads (excluded from backup) with an index and the artwork beside it.
 * Under "Export compatible downloads", as on Android, a new song is saved instead as
 * "Artist - Title.ext" in Documents, which the Files app shows under On My iPhone > Laya
 * (UIFileSharingEnabled); its index entry and artwork stay here. Saved songs stay where they are.
 * [IosPlayer] prefers [fileUrl] over any network stream.
 *
 * ponytail: runs in the app's own process, so a transfer survives a short backgrounding (a track is
 * a few MB) but not the app being killed; a background URLSession is the upgrade if that matters.
 */
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
internal object IosDownloads {
    private const val SOURCE_LOOKUP_MS = 20_000L
    private const val CHUNK_BYTES = 2L * 1024 * 1024

    @Serializable
    private data class Entry(
        val id: String, val title: String, val artist: String, val file: String,
        val artwork: String? = null, val thumb: String? = null, val duration: String? = null,
        val album: String? = null, val albumId: String? = null, val artistId: String? = null,
        val explicit: Boolean? = null, val video: Boolean = false, val badge: String? = null, val added: Double = 0.0,
        /** Saved into [docs], for the Files app, rather than [dir]. */
        val exported: Boolean = false,
    )

    private class Route(
        val ext: String, val badge: String?,
        /** The length the stream states, where it states one (googlevideo's `dur=`): saved as is, no file read. */
        val seconds: Double? = null,
        val fetch: suspend (BufferedSink, (Long, Long) -> Unit) -> Unit,
    )

    private val fs = FileSystem.SYSTEM
    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy { ktorClient { } }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val gate = Mutex() // one transfer at a time, the rest read "Queued"
    private val jobs = mutableMapOf<String, Job>()

    private val dir: Path by lazy {
        val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
        (base.toPath() / "Downloads").also {
            fs.createDirectories(it)
            // A transfer cut off by the app being killed leaves its .part behind.
            fs.list(it).filter { f -> f.name.endsWith(".part") }.forEach { f -> fs.delete(f) }
            // A file the index no longer names: a song saved again in another format (m4a, then flac) left
            // the old one behind, kept for good. Skipped when the index can't be read, so nothing saved is lost.
            val index = it / "index.json"
            runCatching { json.decodeFromString(ListSerializer(Entry.serializer()), fs.read(index) { readUtf8() }) }.getOrNull()?.let { entries ->
                val named = entries.flatMapTo(hashSetOf("index.json")) { e -> listOfNotNull(e.file, e.artwork) }
                fs.list(it).filter { f -> f.name !in named && !f.name.startsWith("index.json") }.forEach { f -> fs.delete(f) }
            }
            NSURL.fileURLWithPath(it.toString()).setResourceValue(true, NSURLIsExcludedFromBackupKey, null)
        }
    }
    private val indexFile get() = dir / "index.json"

    /** Exported songs: the app's Documents, the folder the Files app shows. */
    private val docs: Path by lazy {
        (NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first() as String).toPath()
            .also { fs.createDirectories(it) }
    }

    /**
     * [name] in [docs], or "Name (1).ext" and up when another song has it, as Android's media store
     * numbers a clash. [mine] is the file this song already has there, which it may write over.
     */
    private fun freeExportName(name: String, mine: String?): String {
        val stem = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.')
        return generateSequence(0) { it + 1 }
            .map { n -> if (n == 0) name else "$stem ($n).$ext" }
            .first { it == mine || !fs.exists(docs / it) }
    }

    /** A file URL the player's URL(string:) reads back: an exported name's spaces and the like percent-encoded. */
    private fun urlOf(path: Path): String = NSURL.fileURLWithPath(path.toString()).absoluteString ?: "file://$path"

    private val _active = MutableStateFlow<Map<String, IosDownloadState>>(emptyMap())
    val active: StateFlow<Map<String, IosDownloadState>> = _active.asStateFlow()

    /** videoId to what was saved for it. Entries are checked against the disk before anything plays them. */
    private val saved = MutableStateFlow(readIndex())
    /** For the mark on rows and the menu row; a change here is also the cue to rebuild [page]. */
    val savedIds: StateFlow<Set<String>> get() = savedIdsFlow
    private val savedIdsFlow = MutableStateFlow(saved.value.keys)

    private fun readIndex(): Map<String, Entry> = runCatching {
        json.decodeFromString(ListSerializer(Entry.serializer()), fs.read(indexFile) { readUtf8() }).associateBy { it.id }
    }.getOrDefault(emptyMap())

    private fun writeIndex(entries: Map<String, Entry>) {
        saved.value = entries
        savedIdsFlow.value = entries.keys
        val tmp = dir / "index.json.tmp"
        fs.write(tmp) { writeUtf8(json.encodeToString(ListSerializer(Entry.serializer()), entries.values.toList())) }
        fs.atomicMove(tmp, indexFile)
    }

    // ---- Reading ------------------------------------------------------------

    private fun fileOf(e: Entry) = (if (e.exported) docs else dir) / e.file

    private fun onDisk(e: Entry) = fs.metadataOrNull(fileOf(e))?.size?.let { it > 0 } == true

    /** Names of the songs exported into Documents, which [IosLocalMusic] leaves out of Local Music. */
    fun exportedFiles(): Set<String> = saved.value.values.filter { it.exported }.mapTo(HashSet()) { it.file }

    /** file:// URL of the saved copy of [videoId], or null (and the stale record dropped) when it is gone. */
    fun fileUrl(videoId: String): String? {
        val e = saved.value[videoId] ?: return null
        if (!onDisk(e)) { writeIndex(saved.value - videoId); return null }
        return urlOf(fileOf(e))
    }

    private fun localSong(e: Entry) = Song(
        videoId = e.id, title = e.title, artist = e.artist,
        thumbnailUrl = e.artwork?.takeIf { fs.exists(dir / it) }?.let { "file://${dir / it}" } ?: e.thumb,
        durationText = e.duration, artistId = e.artistId, albumId = e.albumId, albumName = e.album,
        isExplicit = e.explicit, isVideo = e.video,
        localUri = urlOf(fileOf(e)), localPath = fileOf(e).toString(), downloadFormat = e.badge,
    )

    /** The Downloads page, newest first. */
    fun page(): DetailPage {
        fillDurations()
        val songs = saved.value.values.filter(::onDisk).sortedByDescending { it.added }.map(::localSong)
        return DetailPage(DOWNLOADS_BROWSE_ID, blocking { getString(Res.string.downloads) }, blocking { getPluralString(Res.plurals.song_count_plural, songs.size, songs.size) }, songs.firstOrNull()?.thumbnailUrl, UiState.Success(songs))
    }

    /** Ids whose length has been checked already this session, so each file is opened for it once. */
    private val durationTried = mutableSetOf<String>()

    /**
     * A song saved from a row that carried no length (the player, the queue, some search rows) was stored
     * without one, and Downloads showed its row bare: filled in from the file and kept in the index. Also
     * repairs what an earlier build stored for YouTube's AAC, AVFoundation's doubled reading (see [fileDuration]).
     */
    private fun fillDurations() {
        val filled = saved.value.values
            .filter { e ->
                durationTried.add(e.id) && onDisk(e) &&
                    (e.duration == null || (e.file.endsWith(".m4a") && e.duration == format(avFoundationSeconds(fileOf(e)))))
            }
            .mapNotNull { e -> fileDuration(fileOf(e))?.takeIf { it != e.duration }?.let { e.copy(duration = it) } }
        if (filled.isNotEmpty()) writeIndex(saved.value + filled.associateBy { it.id })
    }

    /**
     * The length of the audio file at [path] as "m:ss" (or "h:mm:ss"), or null when nothing can tell. Offline.
     *
     * AudioToolbox first, as the player does for a downloaded file (AudioEngine.swift, fileLength): AVFoundation
     * reads YouTube's fragmented MP4 as about twice the track (GitHub #77). AVFoundation only for what
     * AudioToolbox can't open, a Dolby Atmos .m4a say, which it reads correctly.
     */
    internal fun fileDuration(path: Path): String? =
        format(audioToolboxSeconds(path)) ?: format(avFoundationSeconds(path))

    private fun avFoundationSeconds(path: Path): Double =
        CMTimeGetSeconds(AVURLAsset.URLAssetWithURL(NSURL.fileURLWithPath(path.toString()), null).duration)

    private fun audioToolboxSeconds(path: Path): Double = memScoped {
        val url = CFBridgingRetain(NSURL.fileURLWithPath(path.toString())) as CFURLRef? ?: return 0.0
        try {
            val file = alloc<AudioFileIDVar>()
            if (AudioFileOpenURL(url, kAudioFileReadPermission.toByte(), 0u, file.ptr) != 0) return 0.0
            try {
                val seconds = alloc<DoubleVar>()
                val size = alloc<UIntVar>().apply { value = sizeOf<DoubleVar>().toUInt() }
                if (AudioFileGetProperty(file.value, kAudioFilePropertyEstimatedDuration, size.ptr, seconds.ptr) != 0) 0.0
                else seconds.value
            } finally {
                AudioFileClose(file.value)
            }
        } finally {
            CFBridgingRelease(url)
        }
    }

    private fun format(seconds: Double): String? {
        if (!seconds.isFinite() || seconds <= 0.0) return null
        val total = seconds.roundToLong()
        fun two(n: Long) = n.toString().padStart(2, '0')
        return if (total >= 3600) "${total / 3600}:${two(total % 3600 / 60)}:${two(total % 60)}" else "${total / 60}:${two(total % 60)}"
    }

    // ponytail: page() is called from composition and click handlers alike, so it reads its two labels synchronously.
    private fun <T> blocking(block: suspend () -> T): T = kotlinx.coroutines.runBlocking { block() }

    // ---- Asking -------------------------------------------------------------

    fun enqueue(song: Song) {
        val id = song.videoId
        if (id in jobs || fileUrl(id) != null) return
        _asked.update { asked -> asked.filterNot { it.videoId == id } + song }
        _unseen.value = true
        if (!AppSettings.downloadsAllowedNow) { scope.launch { fail(id, getString(Res.string.download_waiting_wifi)) }; return }
        set(id, IosDownloadState.Queued)
        jobs[id] = scope.launch {
            try {
                gate.withLock { withContext(ioDispatcher) { run(song) } }
                clear(id)
            } catch (e: CancellationException) {
                clear(id)
                throw e
            } catch (e: Throwable) {
                TrackLog.w("Laya", "download of $id failed: ${e.message}", about = id)
                fail(id, e.message?.takeIf { it.length < 80 } ?: getString(Res.string.download_failed_generic))
            } finally {
                jobs.remove(id)
            }
        }
    }

    fun cancel(videoId: String) {
        jobs[videoId]?.cancel()
        _asked.update { asked -> asked.filterNot { it.videoId == videoId } } // Android's forget: called off, not failed
    }

    // ---- This sitting's batch (Android's DownloadSession) -------------------

    private val _asked = MutableStateFlow<List<Song>>(emptyList())
    /** Every track asked for since launch, oldest first; not persisted, as Android's. */
    val asked: StateFlow<List<Song>> = _asked.asStateFlow()
    private val _unseen = MutableStateFlow(false)
    /** The indicator stays up until the finished batch has been looked at, as Android's DownloadSession.State.visible. */
    val unseen: StateFlow<Boolean> = _unseen.asStateFlow()

    /** Closing the list signs off on the outcome; a look while tracks are still going doesn't. */
    fun markSeen() { if (jobs.isEmpty()) _unseen.value = false }

    /** Android's Clear: drops the finished batch, failures included. */
    fun clearSession() {
        _asked.value = emptyList()
        _unseen.value = false
        _active.update { it.filterValues { s -> s !is IosDownloadState.Failed } }
    }

    fun dismissFailure(videoId: String) { if (_active.value[videoId] is IosDownloadState.Failed) clear(videoId) }

    /** Writes [lines] into [videoId]'s saved file in place of its lyrics, keeping its cover. Never the playing song's. */
    suspend fun rewriteLyrics(videoId: String, lines: List<com.music.laya.data.lyrics.LyricLine>) {
        val e = saved.value[videoId]?.takeIf(::onDisk) ?: return
        val text = SavedLyrics.tagText(lines) ?: return
        withContext(ioDispatcher) { FileTags.write(fileOf(e), e.title, e.artist, e.album, text.first, text.second, cover = null) }
    }

    fun delete(videoId: String) {
        val e = saved.value[videoId] ?: return
        writeIndex(saved.value - videoId)
        fs.delete(fileOf(e), mustExist = false)
        SavedLyrics.delete(videoId)
        e.artwork?.let { fs.delete(dir / it, mustExist = false) }
    }

    private fun set(id: String, state: IosDownloadState) = _active.update { it + (id to state) }
    private fun clear(id: String) = _active.update { it - id }
    private fun fail(id: String, reason: String) = set(id, IosDownloadState.Failed(reason))

    // ---- Doing --------------------------------------------------------------

    private suspend fun run(song: Song) {
        val id = song.videoId
        set(id, IosDownloadState.Running(0f))
        val quality = AppSettings.downloadQuality.value // pinned for this file
        // Under "Prefer music-only version" a music video is saved as its catalogue song, as it would
        // have played, under that song's own id — so playing it later offers the video again. With no
        // song to find, or the preference off, the video's own audio.
        val track = if (song.isVideo && song.localUri == null && AppSettings.preferMusicOnly.value) {
            runCatching { YtMusicRepository.resolveAudio(song) }.getOrNull()?.takeIf { it.videoId != id } ?: song
        } else {
            song
        }
        val savedId = track.videoId
        val route = routeFor(track, quality)
        val name = savedId.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("") + "-" + savedId.hashCode().toUInt().toString(16)
        // Pinned for this file, as the quality is. Saved again, its earlier file goes once this one is in.
        val exported = AppSettings.exportDownloads.value
        val earlier = saved.value[savedId]?.let(::fileOf)
        val target = if (exported) {
            docs / freeExportName(downloadFileName(track, route.ext), earlier?.takeIf { it.parent == docs }?.name)
        } else {
            dir / "$name.${route.ext}"
        }
        val tmp = dir / "$name.part"
        // Started with the transfer, as Android's, so the lookup overlaps the bytes moving.
        val words = scope.async { runCatching { SavedLyrics.fetchAndSave(track, askedAs = id) }.getOrNull() }
        val artwork: Path?
        try {
            var shown = -1
            fs.sink(tmp).buffer().use { sink ->
                route.fetch(sink) { done, total ->
                    val pct = if (total > 0) (done * 100 / total).toInt() else 0
                    if (pct != shown) { shown = pct; set(id, IosDownloadState.Running(pct / 100f)) }
                }
            }
            check(fs.metadataOrNull(tmp)?.size?.let { it > 0 } == true) { "Nothing was downloaded" }
            artwork = track.thumbnailUrl?.takeIf { it.startsWith("http") }?.let { saveArtwork(it, dir / "$name.jpg") }
            // Tagged before it is published, as Android's: title, artist, album, cover and lyrics in the file, so
            // the Files app and other players see them too. A container with no tagger is saved as it came.
            val lyrics = words.await()?.let(SavedLyrics::tagText)
            FileTags.write(
                tmp, track.title, track.artist, track.albumName ?: song.albumName, lyrics?.first, lyrics?.second,
                artwork?.let { runCatching { fs.read(it) { readByteArray() } }.getOrNull() },
            )
            fs.atomicMove(tmp, target)
            if (exported) NSURL.fileURLWithPath(target.toString()).setResourceValue(true, NSURLIsExcludedFromBackupKey, null)
            earlier?.takeIf { it != target }?.let { fs.delete(it, mustExist = false) }
        } catch (e: Throwable) {
            words.cancel()
            throw e
        } finally {
            fs.delete(tmp, mustExist = false)
        }
        // The track's own, then the stream's stated length; reading the file is the last resort.
        val duration = track.durationText ?: route.seconds?.let(::format) ?: fileDuration(target)
        writeIndex(
            saved.value + (savedId to Entry(
                savedId, track.title, track.artist, target.name, artwork?.name, track.thumbnailUrl, duration,
                track.albumName ?: song.albumName, track.albumId ?: song.albumId, track.artistId ?: song.artistId,
                track.isExplicit, track.isVideo, route.badge, NSDate().timeIntervalSince1970, exported,
            )),
        )
        TrackLog.d("Laya", "downloaded $id as $savedId, ${target.name} (${route.badge ?: route.ext})", about = id)
    }

    private suspend fun saveArtwork(url: String, to: Path): Path? = runCatching {
        // Rows carry a 120px thumbnail; the saved copy also fills the player and the lock screen. A
        // music video's is its bar-free frame, its 4:3 thumbnail on an old upload with none, cut to
        // the middle square so it sits as an album cover does.
        val sized = url.artworkAt(COVER_PX) ?: url
        val bytes = fetchImage(sized) ?: sized.artworkFallback()?.let { fetchImage(it) } ?: return@runCatching null
        fs.write(to) { write(squareCover(bytes)) }
        to
    }.getOrNull()

    private suspend fun fetchImage(url: String): ByteArray? = runCatching {
        client.get(url).takeIf { it.status.isSuccess() }?.bodyAsBytes()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** The stream to keep: a source's file when one is storable, else YouTube's AAC under the quality's ceiling. */
    private suspend fun routeFor(song: Song, quality: DownloadQuality): Route {
        fromSources(song, quality)?.let { (stream, ext) ->
            val format = stream.format
            val playlist = isLocalPlaylist(stream.url)
            return Route(
                ext, if (format.isDolbyAtmos) "DOLBY" else if (ext == "flac") "FLAC" else null,
            ) { sink, progress ->
                if (playlist) fetchSegments(stream.url, sink, progress)
                else fetchDirect(stream.url, stream.headers, sink, progress)
            }
        }
        val ytId = youtubeSeedFor(song) ?: error(getString(Res.string.download_no_youtube_match))
        // A Premium account keeps Premium's audio: its Opus rewrapped whole as MP4 (WebmOpus), or its AAC 256 as it is.
        if (quality.maxKbps > 64 && YouTubePremium.on) StreamResolver.premiumStream(ytId)?.let { premium ->
            val opus = premium.mimeType.startsWith("audio/webm")
            return Route("m4a", "${if (opus) "Opus" else "AAC"} · ${premium.kbps} kbps") { sink, progress ->
                if (!opus) return@Route fetchRanged(premium.url, sink, progress)
                val webm = okio.Buffer()
                fetchRanged(premium.url, webm, progress)
                sink.write(WebmOpus.toMp4(webm.readByteArray()))
            }
        }
        // Otherwise m4a only: AVPlayer can't play the WebM/Opus rungs.
        val stream = StreamResolver.resolveForDownload(ytId, quality.maxKbps, requireM4a = true)
        val stated = Regex("[?&]dur=([0-9.]+)").find(stream.url)?.groupValues?.get(1)?.toDoubleOrNull()
        return Route("m4a", if (stream.kbps > 0) "AAC · ${stream.kbps} kbps" else null, stated) { sink, progress -> fetchRanged(stream.url, sink, progress) }
    }

    /**
     * Android's fromSources: bounded, and null is not a failure, just YouTube's turn. A remote manifest
     * is still nobody's job here; the local playlist [DashToHls] writes for Tidal is assembled instead.
     */
    private suspend fun fromSources(song: Song, quality: DownloadQuality): Pair<SourceStream, String>? {
        val stream = withTimeoutOrNull(SOURCE_LOOKUP_MS) {
            try {
                SourceResolver.forDownload(TrackMatcher.targetOf(song), SourceResolver.requestForDownload(quality))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w("Laya", "source lookup failed for ${song.videoId}: ${e.message}", about = song.videoId)
                null
            }
        } ?: return null
        // Its segments hold FLAC frames, which [FlacFromMp4] writes out as a native FLAC file.
        if (isLocalPlaylist(stream.url)) return stream to "flac"
        val path = stream.url.substringBefore('?').lowercase()
        if (path.endsWith(".m3u8") || path.endsWith(".mpd")) return null
        val ext = when (stream.format.codec?.lowercase()?.trim()) {
            "flac", "x-flac" -> "flac"
            "wav", "x-wav", "wave" -> "wav"
            "aiff" -> "aiff"
            "mp3" -> "mp3"
            "aac" -> if (path.endsWith(".aac")) "aac" else "m4a"
            "alac", "m4a", "mp4", "eac3-joc", "ec3-joc", "dolby-atmos" -> "m4a"
            else -> return null
        }
        return stream to ext
    }

    // ---- Fetching -----------------------------------------------------------

    /** googlevideo paces one long GET to playback speed but serves bounded ranges at line rate, hence ranges (as Android's Downloader.fetch). */
    private suspend fun fetchRanged(url: String, sink: BufferedSink, progress: (Long, Long) -> Unit) {
        val headers = StreamResolver.mediaHeadersFor(url)
        val total = Url(url).parameters["clen"]?.toLongOrNull()?.takeIf { it > 0 } ?: client.get(url) {
            headers.forEach { (k, v) -> header(k, v) }
            header("Range", "bytes=0-0")
        }.headers["Content-Range"]?.substringAfter('/', "")?.toLongOrNull() ?: error(getString(Res.string.download_no_length))
        var pos = 0L
        while (pos < total) {
            val len = minOf(CHUNK_BYTES, PlayerClient.rangeBytesFor(url), total - pos)
            val r = client.get(url) {
                headers.forEach { (k, v) -> header(k, v) }
                header("Range", "bytes=$pos-${pos + len - 1}")
            }
            if (r.status.value !in 200..299) error(getString(Res.string.download_http_failed, r.status.value))
            val bytes = r.bodyAsBytes()
            if (bytes.isEmpty() || bytes.size > len) error(getString(Res.string.download_stalled, pos))
            sink.write(bytes)
            pos += bytes.size
            progress(pos, total)
        }
    }

    /** The playlist [DashToHls] wrote for a Tidal stream, saved where only this device can see it. */
    private fun isLocalPlaylist(url: String) =
        url.startsWith("file://") && url.substringBefore('?').lowercase().endsWith(".m3u8")

    /**
     * An HLS playlist's segments written out as the native FLAC they hold, by the same [FlacFromMp4]
     * Android files its manifest downloads with: the frames are kept bit for bit and only the container
     * changes, so what lands on disk is a `.flac` any player opens rather than an MP4 wearing the name.
     *
     * A window at a time, in playlist order, so a track arrives in a few seconds while only a window of
     * it is ever held in memory. The frames spill to a file first because STREAMINFO goes in front of
     * them and stated the total sample count, which is only known once the last segment is in. Progress
     * counts segments: their lengths are stated nowhere up front, and the bar only wanted a fraction.
     */
    private suspend fun fetchSegments(playlist: String, sink: BufferedSink, progress: (Long, Long) -> Unit) {
        val text = fs.read(playlist.removePrefix("file://").toPath()) { readUtf8() }
        // Without the init segment the media segments describe no track at all.
        val initial = INIT_SEGMENT.find(text)?.groupValues?.get(1) ?: error(getString(Res.string.download_failed_generic))
        val media = text.lineSequence().map { it.trim() }.filter { it.startsWith("http") }.toList()
        if (media.isEmpty()) error(getString(Res.string.download_failed_generic))
        val total = media.size + 1L
        val stream = FlacFromMp4.open(fetchPart(initial))
        progress(1, total)

        val spill = dir / "${playlist.substringAfterLast('/')}.frames"
        try {
            var ticks = 0L
            var done = 1L
            fs.sink(spill).buffer().use { frames ->
                media.chunked(SEGMENT_WINDOW).forEach { window ->
                    coroutineScope { window.map { async { fetchPart(it) } }.awaitAll() }.forEach { bytes ->
                        ticks += stream.frames(bytes, frames)
                        progress(++done, total)
                    }
                }
            }
            fs.source(spill).buffer().use { frames -> stream.finish(ticks, frames, sink) }
        } finally {
            fs.delete(spill, mustExist = false)
        }
    }

    private suspend fun fetchPart(url: String): ByteArray {
        val r = client.get(url)
        if (r.status.value !in 200..299) error(getString(Res.string.download_http_failed, r.status.value))
        return r.bodyAsBytes().also { if (it.isEmpty()) error(getString(Res.string.download_stopped, 0L)) }
    }

    /**
     * One plain GET, for a source's file (nothing paces it). A connection dropped part way (a lossless
     * file is tens of MB) resumes with Range up to [RESUMES] times, but only when the server answers 206.
     */
    private suspend fun fetchDirect(url: String, headers: Map<String, String>, sink: BufferedSink, progress: (Long, Long) -> Unit) {
        var written = 0L
        var total: Long? = null
        var attempt = 0
        while (true) {
            try {
                client.prepareGet(url) {
                    headers.forEach { (k, v) -> header(k, v) }
                    if (written > 0) header("Range", "bytes=$written-")
                }.execute { r ->
                    if (written > 0 && r.status.value != 206) error(getString(Res.string.download_stopped, written))
                    if (r.status.value !in 200..299) error(getString(Res.string.download_http_failed, r.status.value))
                    if (written == 0L) total = r.contentLength()?.takeIf { it > 0 }
                    val channel = r.bodyAsChannel()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = channel.readAvailable(buffer, 0, buffer.size)
                        if (n < 0) break
                        sink.write(buffer, 0, n)
                        written += n
                        total?.let { progress(written, it) }
                    }
                }
                if (total != null && written < total!!) error(getString(Res.string.download_stopped_of, written, total.toString()))
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (written == 0L || ++attempt > RESUMES) throw e
                TrackLog.w("Laya", "download dropped at ${written}B (${e.message}); resuming")
            }
        }
    }

    private const val RESUMES = 3

    /** Segments in the air at once while a playlist is assembled (see fetchSegments). */
    private const val SEGMENT_WINDOW = 8
    private val INIT_SEGMENT = Regex("""#EXT-X-MAP:URI="([^"]+)"""")
}

private const val COVER_PX = 544

/** The middle square of a cover that isn't one — a music video's frame — re-encoded; a square one as it came. */
internal fun squareCover(bytes: ByteArray): ByteArray = runCatching {
    val image = org.jetbrains.skia.Image.makeFromEncoded(bytes)
    val side = minOf(image.width, image.height)
    if (maxOf(image.width, image.height) - side <= side / 50) return bytes
    val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(side, side)
    surface.canvas.drawImageRect(
        image,
        org.jetbrains.skia.Rect.makeXYWH(((image.width - side) / 2).toFloat(), ((image.height - side) / 2).toFloat(), side.toFloat(), side.toFloat()),
        org.jetbrains.skia.Rect.makeWH(side.toFloat(), side.toFloat()),
    )
    surface.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 90)?.bytes ?: bytes
}.getOrDefault(bytes)
