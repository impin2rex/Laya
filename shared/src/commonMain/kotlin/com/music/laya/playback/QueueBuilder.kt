package com.music.laya.playback

import com.music.laya.data.model.Song
import com.music.laya.data.sources.RecordingIdentity

/**
 * Builds the station that plays on after a one-off song.
 *
 * Shared: Android and the desktop assemble the same station from the same
 * watch queue, so the de-duplication and the per-artist caps are one
 * implementation rather than two that drift.
 *
 * Two problems this exists to solve:
 *
 *  - YouTube's watch queues routinely carry the same recording twice — the
 *    official audio and the music video are separate videoIds with near
 *    identical titles — so de-duping on id alone lets a track play, then play
 *    again as its video. Songs are matched on a normalised title, take, credits and runtime.
 *
 *  - A radio mix leans hard on the seed's own artist. Capping how many tracks
 *    any one artist contributes keeps a station from turning into a single
 *    artist's discography.
 */
object QueueBuilder {

    /** No more than this many tracks by one artist in a single batch. */
    const val PER_ARTIST_LIMIT = 2

    /** The artist the station was seeded on gets more room, but not the run of it. */
    const val SEED_ARTIST_LIMIT = 4

    /** Fewer videos than this in a mix and a video station plays on with its songs too. */
    const val MIN_VIDEO_STATION = 3

    /**
     * The subset of [candidates] worth appending after [existing]: nothing
     * already queued, nothing repeated, at most [limit] tracks.
     */
    fun extend(
        existing: List<Song>,
        candidates: List<Song>,
        limit: Int,
        preferVideos: Boolean = false,
        seed: Song? = existing.lastOrNull(),
    ): List<Song> {
        if (limit <= 0 || candidates.isEmpty()) return emptyList()
        val perArtist = mutableMapOf<String, Int>()
        val seedArtists = seed?.let { RecordingIdentity(it).artistKeys }.orEmpty()
        val out = mutableListOf<Song>()

        // A mix pairs all but every track with its own music-video upload —
        // the same recording under a different id, titled far enough apart
        // ("Dildaara (Stand By Me)" against "Lyrical Video: Dildara Song")
        // that no title match will catch it. The catalogue cut is the one a
        // music app wants; videos only stand in when there is nothing else.
        // [preferVideos] turns that round for a station playing on from a music
        // video: its videos, where the mix has enough of them to be one.
        val songsOnly = candidates.filterNot { it.isVideo }
        val videosOnly = candidates.filter { it.isVideo }
        val ordered = when {
            preferVideos && videosOnly.size >= MIN_VIDEO_STATION -> videosOnly
            preferVideos -> candidates
            else -> songsOnly.ifEmpty { candidates }
        }
        val station = if (preferVideos || songsOnly.isEmpty()) ordered.sortedByDescending { it.videoType == "OMV" }
            else ordered
        val available = distinctRecordings(existing, station) { candidate ->
            candidate.artistKeys.all { key ->
                val cap = if (key in seedArtists) SEED_ARTIST_LIMIT else PER_ARTIST_LIMIT
                (perArtist[key] ?: 0) < cap
            }
        }
        for (candidate in available) {
            for (key in candidate.artistKeys) perArtist[key] = (perArtist[key] ?: 0) + 1
            out += candidate.song
            if (out.size >= limit) break
        }
        return out
    }

    /** Recheck against the live queue after an asynchronous radio request or party echo. */
    fun fresh(existing: List<Song>, candidates: List<Song>, limit: Int): List<Song> =
        distinctRecordings(existing, candidates).take(limit.coerceAtLeast(0)).map { it.song }.toList()

    /** Index the current queue once, keeping each candidate's original queue entry and metadata. */
    private fun distinctRecordings(
        existing: List<Song>,
        candidates: List<Song>,
        eligible: (RecordingIdentity) -> Boolean = { true },
    ): Sequence<RecordingIdentity> = sequence {
        val ids = mutableSetOf<String>()
        val byTitle = mutableMapOf<String, MutableList<RecordingIdentity>>()
        for (song in existing) {
            if (song.videoId.isNotBlank() && !ids.add(song.videoId)) continue
            val entry = RecordingIdentity(song)
            byTitle.getOrPut(entry.title) { mutableListOf() }.add(entry)
        }
        for (song in candidates) {
            if (song.videoId in ids) continue
            val entry = RecordingIdentity(song)
            val matches = byTitle.getOrPut(entry.title) { mutableListOf() }
            // A rejected collaboration must not hide a later eligible credit for the same title.
            if (matches.any { it.sameRecording(entry) } || !eligible(entry)) continue
            if (song.videoId.isNotBlank()) ids.add(song.videoId)
            matches += entry
            yield(entry)
        }
    }

    fun isSameRecording(a: Song, b: Song): Boolean =
        RecordingIdentity(a).sameRecording(RecordingIdentity(b))

    fun normalisedTitle(raw: String): String = RecordingIdentity.titleKey(raw)

    fun artistSet(raw: String): Set<String> = RecordingIdentity.artistNames(raw)
}
