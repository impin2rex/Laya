package com.music.laya.desktop

import com.music.laya.data.model.Song
import com.music.laya.data.model.durationMillis
import com.music.laya.data.normalizeMusicText
import com.music.laya.data.sources.TrackMatcher
import com.music.laya.data.sources.TrackMatcher.ArtistMatch
import kotlin.math.abs

/** Conservative cross-catalogue matching for source fallback. */
internal object DesktopTrackMatcher {

    fun best(candidates: List<Song>, target: Song): Song? = ranked(candidates, target).firstOrNull()

    /** Every candidate that is the same recording, most confident first. */
    fun ranked(candidates: List<Song>, target: Song): List<Song> = candidates
        .mapNotNull { candidate -> score(candidate, target)?.let { candidate to it } }
        .sortedByDescending { it.second }
        .map { it.first }

    /** Whether two rows agree on runtime to within [seconds]. */
    fun withinSeconds(candidate: Song, target: Song, seconds: Int): Boolean {
        val wanted = target.durationMillis().takeIf { it > 0L } ?: return false
        val got = candidate.durationMillis().takeIf { it > 0L } ?: return false
        return abs(wanted - got) <= seconds * 1_000L
    }

    /** What to ask a catalogue for, in the order to ask it. */
    fun queries(target: Song): List<String> {
        val title = searchableTitle(target.title, target.artist)
        if (title.isBlank()) return emptyList()
        val artist = primaryArtist(target.artist)
        return if (artist.isBlank()) listOf(title) else listOf("$title $artist", title)
    }

    /** The title with the packaging taken off, version markers kept. */
    internal fun searchableTitle(title: String, artist: String = ""): String =
        TrackMatcher.searchableTitle(title, artist)

    internal fun primaryArtist(artist: String): String = TrackMatcher.primaryArtist(artist)

    private fun score(candidate: Song, target: Song): Int? {
        if (!TrackMatcher.sameTitleAndVersion(target, candidate)) return null
        // A conflicting credit always vetoes desktop fallback, even at an identical duration. One in another
        // script only fails to agree, so there the runtimes decide.
        val artistScore = when (TrackMatcher.artistMatch(target.artist.knownArtist(), candidate.artist.knownArtist())) {
            ArtistMatch.UNKNOWN -> 0
            ArtistMatch.EXACT -> 30
            ArtistMatch.SHARED -> 20
            ArtistMatch.DIFFERENT ->
                if (TrackMatcher.creditsInDifferentScripts(target.artist, candidate.artist) &&
                    withinSeconds(candidate, target, OTHER_SCRIPT_TOLERANCE_SEC)
                ) -30 else return null
        }

        val wantedDuration = target.durationMillis().takeIf { it > 0L }
        val candidateDuration = candidate.durationMillis().takeIf { it > 0L }
        if (wantedDuration != null && candidateDuration != null &&
            abs(wantedDuration - candidateDuration) > DURATION_TOLERANCE_MS
        ) return null

        val durationScore = when {
            wantedDuration == null || candidateDuration == null -> 0
            else -> (20 - (abs(wantedDuration - candidateDuration) / 1_000L).toInt()).coerceAtLeast(0)
        }
        return 100 + artistScore + durationScore
    }

    private fun String.knownArtist(): String = when (normalizeMusicText(this).trim()) {
        "unknown", "unknown artist", "unknown artist(s)" -> ""
        else -> this
    }

    private const val DURATION_TOLERANCE_MS = 30_000L
    private const val OTHER_SCRIPT_TOLERANCE_SEC = 2
}
