package com.music.laya.data.preview

import com.music.laya.data.DebugLog as Log
import com.music.laya.data.canvas.AppleClip
import com.music.laya.data.canvas.CanvasArtwork
import com.music.laya.data.lyrics.LyricsTranslation
import com.music.laya.platform.HttpRequest
import com.music.laya.platform.NetHttp
import com.music.laya.platform.ioDispatcher
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path

/**
 * Preview's next videos fetched ahead into small files on disk, so the reel opens on a picture
 * already there instead of on a stream still starting. Only the network and the disk are used:
 * nothing is decoded until the page is shown.
 *
 * A Canvas is one MP4 and is kept as it is. A music video is a YouTube HLS stream: only the
 * segments covering the preview, of its best H.264 rendition no taller than [MAX_HEIGHT], are
 * fetched, and their video rewritten as one MP4 ([TsToMp4]) that both platforms play from disk.
 */
object PreviewClips {
    private const val TAG = "PreviewClips"

    /** A preview's 30 s, and a little over for the loop's seam. */
    private const val WINDOW_MS = 32_000L

    /** 720p: sharp enough cropped to a phone's height, a few MB a song. */
    private const val MAX_HEIGHT = 720

    /** Fifteen or so songs; the least recently shown go first. */
    private const val LIMIT_BYTES = 60L * 1024 * 1024

    private val fs = FileSystem.SYSTEM
    private val dir: Path? get() = LyricsTranslation.cacheDir?.div("preview")

    /**
     * [video] (the picture for the song [key]) read from a file on disk, fetched now if it isn't
     * there yet; null when it can't be, and the stream is played as before. Never throws.
     */
    suspend fun prepare(key: String, video: CanvasArtwork): CanvasArtwork? = withContext(ioDispatcher) {
        val root = dir ?: return@withContext null
        val file = root / "$key.mp4"
        runCatching {
            if (!fs.exists(file)) {
                val bytes = (if (AppleClip.isManifest(video.url)) assemble(video.url, video.startMs) else get(video.url)) ?: return@runCatching null
                fs.createDirectories(root)
                val part = root / "$key.mp4.part"
                fs.write(part) { write(bytes) }
                fs.atomicMove(part, file)
                trim(root)
            }
            // The file starts at the segment holding the best part, so from its top; the stream
            // stays as the fallback should the file fail.
            video.copy(url = "file://$file", fallbackUrl = video.url, startMs = 0)
        }.onFailure { Log.w(TAG, "couldn't fetch ahead $key: ${it.message}") }.getOrNull()
    }

    /** Apple's 30-second clip at [url], for the song [key], as a file URL on disk; null to stream it. Never throws. */
    suspend fun prepareAudio(key: String, url: String): String? = withContext(ioDispatcher) {
        val root = dir ?: return@withContext null
        val file = root / "$key.m4a"
        runCatching {
            if (!fs.exists(file)) {
                val bytes = get(url) ?: return@runCatching null
                fs.createDirectories(root)
                val part = root / "$key.m4a.part"
                fs.write(part) { write(bytes) }
                fs.atomicMove(part, file)
                trim(root)
            }
            "file://$file"
        }.getOrNull()
    }

    private fun get(url: String): ByteArray? =
        NetHttp.execute(HttpRequest(url)).takeIf { it.isSuccessful && it.body.isNotEmpty() }?.body

    private fun assemble(master: String, startMs: Long): ByteArray? {
        val variant = pickVariant(get(master)?.decodeToString() ?: return null, master) ?: return null
        val segments = parseMedia(get(variant.url)?.decodeToString() ?: return null, variant.url)
        val picked = window(segments, startMs, WINDOW_MS)
        if (picked.isEmpty()) return null
        val ts = TsToMp4.join(picked.map { get(it.url) ?: return null })
        return TsToMp4.convert(ts, variant.width, variant.height)
    }

    internal class Variant(val url: String, val width: Int, val height: Int)

    /** The tallest H.264 rendition no taller than [MAX_HEIGHT] (an iPhone plays no VP9 here), the best of those. */
    internal fun pickVariant(master: String, base: String): Variant? {
        val lines = master.lines().map { it.trim() }
        return lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF") }.mapNotNull { i ->
            val info = lines[i]
            val uri = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return@mapNotNull null
            val size = Regex("""RESOLUTION=(\d+)x(\d+)""").find(info)?.groupValues ?: return@mapNotNull null
            val height = size[2].toInt()
            val bandwidth = Regex("""(?<![-_A-Z])BANDWIDTH=(\d+)""").find(info)?.groupValues?.get(1)?.toLong() ?: 0L
            if (height > MAX_HEIGHT || !info.contains("avc1")) return@mapNotNull null
            Triple(height, bandwidth, Variant(resolve(uri, base), size[1].toInt(), height))
        }.maxWithOrNull(compareBy({ it.first }, { it.second }))?.third
    }

    internal class Segment(val durationMs: Long, val url: String)

    internal fun parseMedia(playlist: String, base: String): List<Segment> {
        val segments = mutableListOf<Segment>()
        var duration: Long? = null
        for (raw in playlist.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF:") -> duration = (line.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull()?.times(1000))?.toLong()
                line.isNotEmpty() && !line.startsWith("#") -> duration?.let { segments += Segment(it, resolve(line, base)) }.also { duration = null }
            }
        }
        return segments
    }

    /** From the segment holding [startMs], enough segments to cover [lengthMs]. */
    internal fun window(segments: List<Segment>, startMs: Long, lengthMs: Long): List<Segment> {
        var t = 0L
        val first = segments.indexOfFirst { s -> (t + s.durationMs > startMs).also { t += s.durationMs } }
            .takeIf { it >= 0 } ?: 0
        val picked = mutableListOf<Segment>()
        var covered = 0L
        for (s in segments.drop(first)) {
            if (covered >= lengthMs) break
            picked += s
            covered += s.durationMs
        }
        return picked
    }

    private fun resolve(uri: String, base: String): String =
        if (uri.startsWith("http://") || uri.startsWith("https://")) uri
        else base.substringBefore('?').substringBeforeLast('/') + "/" + uri

    /** Every file fetched for Preview deleted: it was taken off the bar. Never throws. */
    fun clear() {
        dir?.let { runCatching { fs.deleteRecursively(it) } }
    }

    private fun trim(root: Path) {
        val files = fs.list(root).filter { it.name.endsWith(".mp4") || it.name.endsWith(".m4a") }
            .mapNotNull { f -> fs.metadataOrNull(f)?.let { f to it } }
            .sortedByDescending { it.second.lastModifiedAtMillis ?: 0L }
        var kept = 0L
        files.forEach { (file, meta) ->
            kept += meta.size ?: 0L
            if (kept > LIMIT_BYTES) runCatching { fs.delete(file) }
        }
    }
}
