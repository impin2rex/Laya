package com.music.laya.data

import com.music.laya.data.innertube.Innertube
import com.music.laya.data.innertube.InnertubeParser
import com.music.laya.data.model.Song
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import com.fleeksoft.ksoup.Ksoup
import com.music.laya.platform.decimalSeparator
import com.music.laya.platform.ioDispatcher
import com.music.laya.platform.ktorClient
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

data class SongInfo(
    val album: String? = null,
    val releaseYear: String? = null,
    val releaseDate: String? = null,
    val views: String? = null,
    val likes: String? = null,
    val comments: String? = null,
    val failed: Boolean = false,
    /** From a file's own tags. */
    val genre: String? = null,
    /** A file's format, as one line: "FLAC · 24-bit · 96 kHz · 2,304 kbps · 38.2 MB". */
    val file: String? = null,
    /** Whether a YouTube upload stands behind this: a file of the listener's own has no counts to show. */
    val online: Boolean = true,
)

/** The rows Song info shows, in order; every platform words the labels itself. */
enum class SongInfoField { ALBUM, RELEASE_DATE, GENRE, FILE, VIEWS, LIKES, COMMENTS }

/**
 * What Song info lists for [song] once [this] has loaded. Genre and File only appear when a file
 * has them; the counts only when there is an upload to count, so a local file isn't a column of
 * "Not available".
 */
fun SongInfo?.rows(song: Song): List<Pair<SongInfoField, String?>> = buildList {
    val info = this@rows
    add(SongInfoField.ALBUM to (info?.album ?: song.albumName))
    add(SongInfoField.RELEASE_DATE to (info?.releaseDate ?: info?.releaseYear))
    info?.genre?.let { add(SongInfoField.GENRE to it) }
    info?.file?.let { add(SongInfoField.FILE to it) }
    if (info?.online != false) {
        add(SongInfoField.VIEWS to info?.views?.let(::compactCount))
        add(SongInfoField.LIKES to info?.likes)
        add(SongInfoField.COMMENTS to info?.comments)
    }
}

/**
 * A local file as its platform reads it, for Song info. [texts] is every free-text tag value (and,
 * where tags can't be listed, the raw tag bytes decoded), searched for the YouTube link a downloader
 * left behind.
 */
class LocalFileInfo(
    val album: String? = null,
    /** "2019" or "2019-05-03", as tagged. */
    val date: String? = null,
    val genre: String? = null,
    val codec: String? = null,
    val bitsPerSample: Int? = null,
    val sampleRateHz: Int? = null,
    val bitrateKbps: Int? = null,
    val sizeBytes: Long? = null,
    val texts: List<String> = emptyList(),
)

/**
 * The upload a downloader saved a file from, named in its tags (yt-dlp's purl and comment, a
 * description, a source URL). Not a search: with no link, nothing is claimed.
 */
fun youtubeIdIn(texts: List<String>): String? = texts.firstNotNullOfOrNull { text ->
    YOUTUBE_LINK.find(text)?.groupValues?.get(1)
}

private val YOUTUBE_LINK =
    Regex("""(?:youtube\.com/(?:watch\?(?:[^\s"]*&)?v=|shorts/|embed/)|youtu\.be/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])""")

/** [LocalFileInfo]'s format line; null when nothing about the file is known. */
internal fun LocalFileInfo.fileLine(): String? = listOfNotNull(
    codec,
    bitsPerSample?.takeIf { it > 0 }?.let { "$it-bit" },
    sampleRateHz?.takeIf { it > 0 }?.let { hz -> if (hz % 1000 == 0) "${hz / 1000} kHz" else "${hz / 100 / 10.0} kHz".replace(".", decimalSeparator().toString()) },
    bitrateKbps?.takeIf { it > 0 }?.let { "$it kbps" },
    sizeBytes?.takeIf { it > 0 }?.let { b -> "${b * 10 / 1_048_576 / 10.0} MB".replace(".", decimalSeparator().toString()) },
).takeIf { it.isNotEmpty() }?.joinToString(" · ")

/**
 * YouTube-style short form of a raw count: 950 → "950", 1234 → "1.2K",
 * 100000 → "100K", 2345678 → "2.3M". Truncated rather than rounded, as YouTube
 * does, so 999999 never shows as "1000K". Text that isn't a plain number is
 * returned unchanged.
 */
fun compactCount(raw: String): String {
    val n = raw.toLongOrNull()?.takeIf { it >= 0 } ?: return raw
    val (unit, suffix) = when {
        n >= 1_000_000_000 -> 1_000_000_000L to "B"
        n >= 1_000_000 -> 1_000_000L to "M"
        n >= 1_000 -> 1_000L to "K"
        else -> return n.toString()
    }
    val whole = n / unit
    if (whole >= 10) return "$whole$suffix"
    val tenth = n % unit * 10 / unit
    val separator = decimalSeparator()
    return if (tenth == 0L) "$whole$suffix" else "$whole$separator$tenth$suffix"
}

/**
 * Counts belong to this exact upload, never a search match. Fetched when Song info opens, or ahead
 * of it for the song that has been playing a while ([playing]); kept for the session, so opening it
 * again is instant. A result with a part missing isn't kept, so Retry asks again.
 */
object SongInfoRepository {
    private val client = ktorClient {
        install(HttpTimeout) { requestTimeoutMillis = 15_000 }
    }

    /**
     * Not prefetched for whole lists: each lookup reads the song's full YouTube watch page (about a
     * megabyte), so only songs someone opened, or actually listened to, are worth it.
     */
    private const val WARM_AFTER_MS = 30_000L
    private const val KEPT = 100

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val guard = SynchronizedObject()
    /** Least recently used first. */
    private val cache = LinkedHashMap<String, SongInfo>()
    private val inFlight = HashMap<String, Deferred<SongInfo>>()
    private var warming: String? = null
    private var warmJob: Job? = null

    /**
     * A YouTube upload, by its id: a download keeps the id of the upload it was saved from, so it
     * is looked up like a streamed song, file path or not. A file of the listener's own has no
     * upload behind it, and shows only what its tags say.
     */
    private fun fetchable(song: Song) = Regex("[A-Za-z0-9_-]{11}").matches(song.videoId)

    /**
     * The song now playing, or null when playback pauses or stops. Once one has played for
     * [WARM_AFTER_MS] its info is fetched, so Song info opens on it at once; a song skipped
     * sooner costs nothing.
     */
    fun playing(song: Song?) {
        val id = song?.takeIf(::fetchable)?.videoId
        synchronized(guard) {
            if (id == warming) return
            warmJob?.cancel()
            warming = id
            warmJob = if (song == null || id == null || id in cache) null else scope.launch {
                delay(WARM_AFTER_MS)
                load(song)
            }
        }
    }

    /** What is known about [song], from the session's cache, a lookup already running, or a new one. */
    /**
     * Reads a local file's tags and format, set by each platform at startup. Null where none is
     * set: such a file shows only what [Song] already carries.
     */
    var localFiles: (suspend (Song) -> LocalFileInfo?)? = null

    suspend fun load(song: Song): SongInfo {
        if (!fetchable(song)) return local(song)
        val id = song.videoId
        val pending = synchronized(guard) {
            cache.remove(id)?.let { info ->
                cache[id] = info // most recently used
                return info
            }
            // Started outside the caller: a sheet closed mid-lookup still keeps what it finds.
            inFlight.getOrPut(id) {
                scope.async {
                    val info = fetch(song)
                    synchronized(guard) {
                        inFlight.remove(id)
                        if (!info.failed) {
                            cache[id] = info
                            if (cache.size > KEPT) cache.remove(cache.keys.first())
                        }
                    }
                    info
                }
            }
        }
        return pending.await()
    }

    /** A file of the listener's own: its tags, and the upload's counts when its tags link one. */
    private suspend fun local(song: Song): SongInfo {
        val file = localFiles?.let { read ->
            try {
                withContext(ioDispatcher) { read(song) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        val upload = file?.let { youtubeIdIn(it.texts) }
            ?.let { id -> load(song.copy(videoId = id, localUri = null, localPath = null)) }
        val date = file?.date?.trim()
        return SongInfo(
            album = file?.album ?: song.albumName ?: upload?.album,
            releaseDate = upload?.releaseDate ?: date?.takeIf { Regex("\\d{4}-\\d{2}-\\d{2}").matches(it) },
            releaseYear = upload?.releaseYear ?: date?.let { Regex("(?:19|20)\\d{2}").find(it)?.value },
            views = upload?.views,
            likes = upload?.likes,
            comments = upload?.comments,
            failed = upload?.failed == true,
            genre = file?.genre,
            file = file?.fileLine(),
            online = upload != null,
        )
    }

    private suspend fun fetch(song: Song): SongInfo = withContext(ioDispatcher) {
        val statistics = async {
            attempt {
                val response = client.get("https://www.youtube.com/watch") {
                    header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                    // Without a consent answer an EU request is redirected to
                    // consent.youtube.com, whose page has no player response.
                    // SOCS=CAI is "reject all": it answers the question and
                    // opts into nothing.
                    header("Cookie", "SOCS=CAI")
                    parameter("v", song.videoId)
                    parameter("hl", Innertube.currentLanguage)
                }
                check(response.status.value == 200)
                SongInfoParser.parse(response.bodyAsText(), song.videoId)
            }
        }
        var album = song.albumName
        var year: String? = null
        val release = attempt {
            val linked = if (song.albumId == null) {
                YtMusicRepository.trackLinks(song.videoId).getOrThrow()
            } else song
            album = album ?: linked.albumName
            linked.albumId?.let { id ->
                val header = InnertubeParser.parseBrowseHeader(Innertube.browse(id))
                album = album ?: header?.title
                year = header?.subtitle?.split('•')?.map { it.trim() }
                    ?.firstOrNull { it.matches(Regex("(?:19|20)[0-9]{2}")) }
            }
        }
        (statistics.await().getOrNull() ?: SongInfo(failed = true)).copy(
            album = album, releaseYear = year,
        ).let { it.copy(failed = it.failed || release.isFailure) }
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

internal object SongInfoParser {
    fun parse(html: String, videoId: String): SongInfo {
        val scripts = Ksoup.parse(html).select("script").map { it.data() }
        val player = scripts.firstNotNullOfOrNull { extract(it, "ytInitialPlayerResponse") }
            ?: error("Missing player metadata")
        val details = player.obj("videoDetails")
        check(details.str("videoId") == videoId) { "Metadata belongs to another track" }
        val data = scripts.firstNotNullOfOrNull { extract(it, "ytInitialData") }
        // Only the current video's primary renderer: recommendations also carry counts.
        val primary = data?.find("videoPrimaryInfoRenderer")?.firstOrNull()
        val oldLike = primary?.find("toggleButtonRenderer")?.firstOrNull {
            it.obj("defaultIcon").str("iconType") == "LIKE"
        }?.get("defaultText")?.text()
        val newLike = primary?.find("likeButtonViewModel")?.firstOrNull()
            ?.find("buttonViewModel")?.firstOrNull()?.str("title")
        val comments = data?.find("commentsHeaderRenderer")?.firstNotNullOfOrNull {
            it["countText"]?.text()?.withCount()
        }
            ?: data?.find("commentsEntryPointHeaderRenderer")?.firstOrNull()
                ?.get("commentCount")?.text()?.withCount()
            ?: data?.find("engagementPanelSectionListRenderer")?.firstOrNull {
                it.str("targetId") == "engagement-panel-comments-section" ||
                    it.str("panelIdentifier") == "engagement-panel-comments-section"
            }?.find("engagementPanelTitleHeaderRenderer")?.firstOrNull()
                ?.get("contextualInfo")?.text()?.withCount()
        return SongInfo(
            releaseDate = releaseDate(details.str("shortDescription")),
            views = details.str("viewCount")?.takeIf { it.toLongOrNull()?.let { n -> n >= 0 } == true },
            likes = (newLike ?: oldLike)?.withCount(),
            comments = comments,
            failed = data == null,
        )
    }

    /** Catalogue uploads explicitly state this in their description. Upload/publish dates
     * describe the video and must never substitute for a recording's release date. */
    private fun releaseDate(description: String?): String? {
        val date = description?.lineSequence()?.firstNotNullOfOrNull { line ->
            Regex("Released on:\\s*(\\d{4}-\\d{2}-\\d{2})", RegexOption.IGNORE_CASE)
                .matchEntire(line.trim())?.groupValues?.get(1)
        } ?: return null
        val (year, month, day) = date.split('-').map { it.toInt() }
        val days = when (month) {
            2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }
        return date.takeIf { month in 1..12 && day in 1..days }
    }

    /** Balanced JSON extraction tolerates braces inside titles and trailing script statements. */
    private fun extract(script: String, name: String): JsonObject? {
        val assignment = Regex("(?:var\\s+)?${name}\\s*=\\s*").find(script) ?: return null
        val start = assignment.range.last + 1
        if (script.getOrNull(start) != '{') return null
        var depth = 0
        var quoted = false
        var escaped = false
        for (i in start until script.length) {
            val c = script[i]
            if (quoted) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '{' -> depth++
                '}' -> if (--depth == 0) return runCatching {
                    Json.parseToJsonElement(script.substring(start, i + 1)) as? JsonObject
                }.getOrNull()
            }
        }
        return null
    }

    private fun JsonObject.obj(key: String) = this[key] as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun String.withCount(): String? = takeIf { it.any(Char::isDigit) }
    private fun JsonElement.text(): String? = (this as? JsonObject)?.let {
        it.str("simpleText") ?: (it["runs"] as? JsonArray)?.joinToString("") { run ->
            (run as? JsonObject)?.str("text").orEmpty()
        }
    }?.takeIf { it.isNotBlank() }
    private fun JsonElement.find(key: String): List<JsonObject> = when (this) {
        is JsonObject -> listOfNotNull(this[key] as? JsonObject) + values.flatMap { it.find(key) }
        is JsonArray -> flatMap { it.find(key) }
        else -> emptyList()
    }
}
