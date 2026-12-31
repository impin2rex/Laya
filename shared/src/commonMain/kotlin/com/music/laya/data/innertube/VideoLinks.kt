package com.music.laya.data.innertube

import com.music.laya.data.DebugLog
import com.music.laya.data.model.ArtistRef
import com.music.laya.data.model.Song
import com.music.laya.platform.currentTimeMillis
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path

/**
 * What the audio/video switch needs, kept across launches: which music video a song has, and the
 * stream that video resolved to. Both are found as a song starts, and both are slow to find — a
 * search or several, then an extraction — so a song played before the app was closed has its
 * switch ready when it is opened again.
 *
 * A stream is only good until the expiry YouTube wrote into its URL, about six hours, and one near
 * it is not handed out: it still has to outlast the video. The match has no such limit, and is
 * kept for [MATCH_TTL_MS] in case the video is taken down or a better one goes up.
 */
class VideoLinks(private val file: Path, private val now: () -> Long = ::currentTimeMillis) {

    @Serializable
    private data class Artist(val name: String, val id: String? = null)

    @Serializable
    private data class Match(
        val videoId: String,
        val title: String,
        val artist: String,
        val thumbnailUrl: String? = null,
        val durationText: String? = null,
        val artistId: String? = null,
        val artists: List<Artist> = emptyList(),
        val isVideo: Boolean = true,
        val videoType: String? = null,
        val isExplicit: Boolean? = null,
        val at: Long,
    )

    @Serializable
    private data class Stream(
        val url: String,
        val width: Int = 0,
        val height: Int = 0,
        val mimeType: String = "",
        val headers: Map<String, String> = emptyMap(),
        val heights: List<Int> = emptyList(),
        val expiresAt: Long,
    )

    @Serializable
    private data class Saved(
        val matches: Map<String, Match> = emptyMap(),
        val streams: Map<String, Stream> = emptyMap(),
    )

    private val lock = SynchronizedObject()
    private val fs get() = FileSystem.SYSTEM

    // Oldest first, so trimming drops what was found longest ago.
    private val matches = LinkedHashMap<String, Match>()
    private val streams = LinkedHashMap<String, Stream>()
    private var loaded = false

    /** The music video [songId] was matched to, or null when none is remembered. */
    fun match(songId: String): Song? = synchronized(lock) {
        load()
        matches[songId]?.takeIf { now() - it.at < MATCH_TTL_MS }?.let {
            Song(
                videoId = it.videoId,
                title = it.title,
                artist = it.artist,
                thumbnailUrl = it.thumbnailUrl,
                durationText = it.durationText,
                artistId = it.artistId,
                artists = it.artists.map { a -> ArtistRef(a.name, a.id) },
                isVideo = it.isVideo,
                videoType = it.videoType,
                isExplicit = it.isExplicit,
            )
        }
    }

    fun rememberMatch(songId: String, video: Song) = synchronized(lock) {
        load()
        matches.remove(songId)
        matches[songId] = Match(
            videoId = video.videoId,
            title = video.title,
            artist = video.artist,
            thumbnailUrl = video.thumbnailUrl,
            durationText = video.durationText,
            artistId = video.artistId,
            artists = video.artists.map { Artist(it.name, it.browseId) },
            isVideo = video.isVideo,
            videoType = video.videoType,
            isExplicit = video.isExplicit,
            at = now(),
        )
        save()
    }

    /** [videoId]'s stream as asked for at [maxHeight], while it has long enough left to play. */
    fun stream(videoId: String, maxHeight: Int): InnerTubeXResolver.VideoStream? = synchronized(lock) {
        load()
        fresh(key(videoId, maxHeight))?.let {
            InnerTubeXResolver.VideoStream(videoId, it.url, it.width, it.height, it.mimeType, it.headers, it.heights)
        }
    }

    fun rememberStream(stream: InnerTubeXResolver.VideoStream, maxHeight: Int) {
        // Headers that sign the listener in are not for a plain file: that one is asked for again.
        if (stream.headers.keys.any { it.lowercase() in SIGNED_IN_HEADERS }) return
        put(
            key(stream.videoId, maxHeight),
            Stream(
                stream.url, stream.width, stream.height, stream.mimeType, stream.headers, stream.heights,
                expiresAt = expiryOf(stream.url) ?: return,
            ),
        )
    }

    /** [videoId]'s HLS playlist — what iOS plays in place of a stream. */
    fun manifest(videoId: String): String? = synchronized(lock) {
        load()
        fresh(key(videoId, null))?.url
    }

    fun rememberManifest(videoId: String, url: String) {
        put(key(videoId, null), Stream(url, expiresAt = expiryOf(url) ?: return))
    }

    /** YouTube refused [url]: it is not handed out again. */
    fun forget(url: String) = synchronized(lock) {
        load()
        val stale = streams.filterValues { it.url == url }.keys
        if (stale.isNotEmpty()) {
            stale.toList().forEach(streams::remove)
            save()
        }
    }

    private fun key(videoId: String, maxHeight: Int?) = "$videoId@${maxHeight ?: "hls"}"

    private fun fresh(key: String): Stream? = streams[key]?.takeIf { it.expiresAt - now() > MIN_LEFT_MS }

    private fun put(key: String, stream: Stream) = synchronized(lock) {
        load()
        streams.remove(key)
        streams[key] = stream
        save()
    }

    private fun load() {
        if (loaded) return
        loaded = true
        if (!fs.exists(file)) return
        runCatching { json.decodeFromString<Saved>(fs.read(file) { readUtf8() }) }
            .onSuccess { matches.putAll(it.matches); streams.putAll(it.streams) }
            .onFailure { DebugLog.w("Laya", "video links unreadable, starting over: ${it.message}") }
    }

    private fun save() {
        val time = now()
        streams.filterValues { it.expiresAt - time <= MIN_LEFT_MS }.keys.toList().forEach(streams::remove)
        matches.filterValues { time - it.at >= MATCH_TTL_MS }.keys.toList().forEach(matches::remove)
        while (streams.size > MAX_STREAMS) streams.remove(streams.keys.first())
        while (matches.size > MAX_MATCHES) matches.remove(matches.keys.first())
        // ponytail: the whole file each time, once or twice a song and under 200 KB.
        runCatching {
            val tmp = file.parent!! / "${file.name}.tmp"
            fs.write(tmp) { writeUtf8(json.encodeToString(Saved(matches, streams))) }
            fs.atomicMove(tmp, file)
        }.onFailure { DebugLog.w("Laya", "video links not saved: ${it.message}") }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val SIGNED_IN_HEADERS = setOf("cookie", "authorization")

        /** Room for the hour a stream is reused in memory, and the video after it. */
        internal const val MIN_LEFT_MS = 90 * 60 * 1000L
        internal const val MATCH_TTL_MS = 14L * 24 * 60 * 60 * 1000
        private const val MAX_STREAMS = 40
        private const val MAX_MATCHES = 300

        private val EXPIRE = Regex("""[?&/]expire[=/](\d{9,11})""")

        /** When a googlevideo URL stops working, from the URL itself; null when it doesn't say. */
        internal fun expiryOf(url: String): Long? = EXPIRE.find(url)?.groupValues?.get(1)?.toLongOrNull()?.times(1000)
    }
}
