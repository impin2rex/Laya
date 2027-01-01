package com.music.laya.desktop

import com.music.laya.data.innertube.youtubeVideoResults
import com.music.laya.data.model.SearchFilter
import com.music.laya.data.model.SearchResult
import com.music.laya.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runInterruptible
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.net.URI
import java.util.Locale

/** Only user searches use the wider catalogue. Source matching still queries YouTube Music. */
internal object DesktopYouTubeSearch {
    private const val KEY_ENABLED = "general_youtube_search"
    private val persistence = DesktopPersistence()
    private val _enabled = MutableStateFlow(persistence.boolean(KEY_ENABLED, false))
    val enabled = _enabled.asStateFlow()
    private val youtubeHosts = setOf("www.youtube.com", "youtube.com", "m.youtube.com")

    fun setEnabled(value: Boolean) {
        persistence.saveBoolean(KEY_ENABLED, value)
        _enabled.value = value
    }

    fun applies(enabled: Boolean, filter: SearchFilter): Boolean =
        enabled && (filter == SearchFilter.ALL || filter == SearchFilter.VIDEOS)

    suspend fun search(query: String): Result<List<SearchResult>> = try {
        val rows = runInterruptible(Dispatchers.IO) {
            youtubeVideoResults(query.trim()).mapNotNull(::song).distinctBy { it.videoId }.map { SearchResult.Track(it) }
        }
        Result.success(rows)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        Result.failure(IllegalStateException(DesktopStrings["youtube_search_failed", "YouTube search failed. Try again."]))
    }

    /** Live channels and premieres have no finished recording for Laya's seekable player. */
    internal fun song(item: StreamInfoItem): Song? {
        if (item.streamType != StreamType.VIDEO_STREAM || item.name.isNullOrBlank()) return null
        val uri = runCatching { URI(item.url) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host !in youtubeHosts || uri.rawUserInfo != null || uri.path != "/watch") return null
        val id = uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
            ?.takeIf(DesktopSearchClient::isVideoId) ?: return null
        val duration = item.duration.takeIf { it > 0 }?.let {
            String.format(Locale.ROOT, "%d:%02d", it / 60, it % 60)
        }
        return Song(
            videoId = id,
            title = item.name,
            artist = item.uploaderName.orEmpty(),
            thumbnailUrl = item.thumbnails.orEmpty().maxByOrNull { it.height }?.url,
            durationText = duration,
            isVideo = true,
            fromYouTubeSearch = true,
        )
    }
}
