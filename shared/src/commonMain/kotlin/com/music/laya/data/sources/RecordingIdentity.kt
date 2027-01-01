package com.music.laya.data.sources

import com.music.laya.data.foldAccents
import com.music.laya.data.model.Song
import com.music.laya.data.normalizeMusicText
import kotlin.math.abs

/** Matches station candidates against recordings already in the queue. */
internal class RecordingIdentity(val song: Song) {
    val title = titleKey(song.title, song.artist)
    private val ids = buildSet<String> {
        song.artistId?.takeIf { it.isNotBlank() }?.let { add(it) }
        song.artists.mapNotNullTo(this) { it.browseId?.takeIf(String::isNotBlank) }
    }
    // A large queue rarely shares more than a few titles with a batch.
    private val names by lazy(LazyThreadSafetyMode.NONE) {
        buildSet<String> {
            addAll(artistNames(song.artist))
            song.artists.forEach { addAll(artistNames(it.name)) }
        }
    }

    /** What [title] left out. When each side names something the other lacks, they are two tracks. */
    private val droppedWords by lazy(LazyThreadSafetyMode.NONE) {
        val raw = keyText(song.title)
        val words = TrackMatcher.identityWords(raw) -
            TrackMatcher.parseTitle(raw, song.artist).words.map(::foldAccents).toSet()
        // The year of a remaster says nothing about the recording.
        if (remaster.containsMatchIn(raw)) words.filterNotTo(mutableSetOf()) { year.matches(it) } else words
    }
    private val creditWords by lazy(LazyThreadSafetyMode.NONE) {
        TrackMatcher.identityWords((listOf(song.artist) + song.artists.map { it.name }).joinToString(" "))
    }

    /** Charge each contributor, including a channel credited in two different scripts. */
    val artistKeys by lazy(LazyThreadSafetyMode.NONE) { names + ids.map { "id:$it" } }

    private fun sharesArtist(other: RecordingIdentity): Boolean {
        if (ids.any { it in other.ids }) return true
        // Two fully linked credits are authoritative. A partial byline can omit the
        // shared artist's link, so fall back to names when either side is incomplete.
        if (ids.isNotEmpty() && ids.size >= names.size &&
            other.ids.isNotEmpty() && other.ids.size >= other.names.size
        ) return false
        return names.any { it in other.names }
    }

    fun sameRecording(other: RecordingIdentity): Boolean {
        if (song.videoId.isNotBlank() && song.videoId == other.song.videoId) return true
        if (title.isEmpty() || title != other.title) return false
        // "Live at Wembley" is not "Live in Paris", nor "Queen - Song A" the same upload as "Queen - Song B".
        val credits = creditWords + other.creditWords
        val dropped = droppedWords - credits
        val otherDropped = other.droppedWords - credits
        if (!dropped.containsAll(otherDropped) && !otherDropped.containsAll(dropped)) return false
        val duration = TrackMatcher.secondsOf(song.durationText)
        val otherDuration = TrackMatcher.secondsOf(other.song.durationText)
        val drift = if (duration != null && otherDuration != null) abs(duration - otherDuration) else null
        val limit = if (song.isVideo || other.song.isVideo) TrackMatcher.VIDEO_DURATION_LIMIT_SEC
            else TrackMatcher.DURATION_LIMIT_SEC
        if (drift != null && drift > limit) return false
        if (sharesArtist(other)) return true
        // Without a credit require independent evidence, so two unrelated songs
        // called "Home" cannot cancel each other just because a row lost its byline.
        return (ids.isEmpty() && names.isEmpty() || other.ids.isEmpty() && other.names.isEmpty()) &&
            drift != null && drift <= 2
    }

    companion object {
        private val topic = Regex("""\s*-\s*topic\b""", RegexOption.IGNORE_CASE)
        private val videoLabel = Regex("""\b(?:official (?:music )?video|official audio|lyrical video|full video|4k video|official m/?v)\b""", RegexOption.IGNORE_CASE)

        private val featuring = Regex("""[(\[]\s*(?:feat|ft|featuring)\b[^()\[\]]*[)\]]""", RegexOption.IGNORE_CASE)
        private val remaster = Regex("""\bremaster(?:ed)?\b""", RegexOption.IGNORE_CASE)
        private val year = Regex("""(?:19|20)\d\d""")
        private val instrumental = Regex("""\binst\b\.?""", RegexOption.IGNORE_CASE)
        private val version = Regex("""\bver\b\.?""", RegexOption.IGNORE_CASE)

        /** Without upload labels and guest credits, and with the usual abbreviations of a take spelled out. */
        private fun keyText(raw: String): String = raw.replace(videoLabel, " ").replace(featuring, " ")
            .replace(instrumental, "instrumental").replace(version, "version")

        fun titleKey(raw: String, artist: String = ""): String {
            val text = keyText(raw)
            val parts = TrackMatcher.parseTitle(text, artist)
            // "With You" and "(OK)" are nothing but a guest credit or an aside to the parser. Keep them whole.
            if (parts.core.isEmpty()) return TrackMatcher.identityWords(text).joinToString(" ")
            return (listOf(foldAccents(parts.core)) + parts.versions).joinToString(" ")
        }

        fun artistNames(raw: String): Set<String> {
            val credit = normalizeMusicText(raw).replace(topic, " ").replace('•', ',').trim()
            if (credit.isBlank() || credit == "unknown" || credit == "unknown artist" || credit == "unknown artist(s)") {
                return emptySet()
            }
            return TrackMatcher.artistNames(credit).mapTo(mutableSetOf()) { it.joinToString(" ") }
        }
    }
}
