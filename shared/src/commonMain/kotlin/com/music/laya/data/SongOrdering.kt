package com.music.laya.data

import com.music.laya.data.model.Song
import com.music.laya.data.settings.LocalMusicSort
import com.music.laya.data.settings.SongSort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Whether this track is a hit for a query typed into a page's filter box — or
 * into the Search tab with its Library source picked, which has to find the
 * same tracks a folder would.
 */
fun Song.matchesSearch(query: String): Boolean =
    title.contains(query, ignoreCase = true) ||
        artist.contains(query, ignoreCase = true) ||
        albumName?.contains(query, ignoreCase = true) == true

/** A device folder's running order, per the sort its top bar menu picked. */
fun List<Song>.sortedForLibrary(order: LocalMusicSort): List<Song> = when (order) {
    LocalMusicSort.TITLE_ASC -> sortedByTitle()
    LocalMusicSort.TITLE_DESC -> sortedWith(compareByDescending<Song> { it.title.lowercase() })
    LocalMusicSort.DATE_ADDED -> sortedWith(
        compareByDescending<Song> { it.localDateAddedSeconds ?: Long.MIN_VALUE }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
    )
    LocalMusicSort.DATE_MODIFIED -> sortedWith(
        compareByDescending<Song> { it.localDateModifiedSeconds ?: Long.MIN_VALUE }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
    )
}

fun List<Song>.sortedByTitle(): List<Song> =
    sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })

/**
 * Whether a track list is one album's own tracks rather than an artist's mixed
 * rows: every song names the same album and at least one carries a tag number.
 * Only then does a numbered row show the tag's number rather than its place.
 */
fun List<Song>.useTrackTags(): Boolean {
    if (isEmpty() || none { it.trackNumber != null }) return false
    val album = first().albumName ?: return false
    return all { it.albumName == album }
}

/** The indices of these rows in the order [sortedForDetail] shows them — what a loader resolves first. */
fun List<Song>.detailOrder(sort: SongSort): List<Int> =
    mapIndexed { i, song -> song.copy(videoId = i.toString()) }.sortedForDetail(sort).map { it.videoId.toInt() }

fun List<Song>.sortedForDetail(sort: SongSort): List<Song> = when (sort) {
    SongSort.DEFAULT -> this
    SongSort.TITLE_ASC -> sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    SongSort.TITLE_DESC -> sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.title })
    SongSort.DATE_ADDED_ASC -> byDateAdded().map { it.value }
    SongSort.DATE_ADDED_DESC -> byDateAdded().asReversed().map { it.value }
}

/**
 * Oldest first. A catalogue row carries no added date, so its place in the
 * running order stands in for one: a playlist is appended to as songs are
 * added. A row without a date takes the newest date of the rows above it, so
 * one added this session to a dated Spotify playlist (its date only arrives
 * when the page loads again) sorts as the newest, not below the oldest. A
 * page with no dates at all keeps its position order.
 */
private fun List<Song>.byDateAdded(): List<IndexedValue<Song>> {
    var latest = Long.MIN_VALUE
    val dated = withIndex().map { row ->
        val own = row.value.localDateAddedSeconds
        if (own != null) latest = maxOf(latest, own)
        Triple(own ?: latest, row.index, row)
    }
    return dated.sortedWith(compareBy({ it.first }, { it.second })).map { it.third }
}

/**
 * What each open page's filter box holds, by page id. Written by the page as it is typed into, read by the Spotify
 * matcher so a searched playlist resolves only the rows the search shows.
 */
object DetailFilter {
    private val _queries = MutableStateFlow<Map<String, String>>(emptyMap())
    val queries: StateFlow<Map<String, String>> = _queries.asStateFlow()

    fun set(browseId: String, query: String) = _queries.update {
        if (query.isBlank()) it - browseId else it + (browseId to query.trim())
    }
}

/** [detailOrder] narrowed to the rows [query] matches — the indices a page shows, top first. */
fun List<Song>.visibleOrder(sort: SongSort, query: String?): List<Int> =
    detailOrder(sort).let { order -> if (query.isNullOrBlank()) order else order.filter { this[it].matchesSearch(query) } }
