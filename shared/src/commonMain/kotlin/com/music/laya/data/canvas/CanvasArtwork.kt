package com.music.laya.data.canvas

import com.music.laya.data.foldAccents
import com.music.laya.data.normalizeMusicText

/**
 * Which provider a clip came from — read in one place, by
 * [CanvasArtworkPlayer][com.music.laya.ui.player.CanvasArtworkPlayer]'s
 * caller, to decide whether the backdrop should keep re-tinting itself off
 * the clip as it loops rather than settling on its first frame. See that
 * call site for why Spotify's Canvas gets the periodic re-tint and the other
 * three don't.
 */
enum class CanvasSource { SPOTIFY, OTHER }

/**
 * A looping video that stands in for a track's cover art — what Spotify calls
 * a Canvas and Apple calls motion artwork.
 *
 * [url] is what the player mounts; [fallbackUrl] is tried once if that errors,
 * which is how the Apple provider hands over a second rendition of the same
 * clip when the preferred one won't decode. The three metadata fields are not
 * decoration: providers search by free text and will happily return the wrong
 * album's clip, so [matches] re-checks the answer against what's playing.
 */
data class CanvasArtwork(
    val url: String,
    val fallbackUrl: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val source: CanvasSource = CanvasSource.OTHER,
    /** Where in the clip to start, and loop back to: past a music video's intro, in Preview. */
    val startMs: Long = 0,
    /** Apple's 3:4 rendition of the same motion art: the only shape the iPhone's lock screen takes (#90). */
    val tallUrl: String? = null,
) {
    /**
     * Whether this clip really belongs to the track we asked about.
     *
     * Title and artists must match exactly once punctuation, case and accents
     * are stripped — a near miss here is a different song by the same artist,
     * which is the one failure mode users notice. The album is only held to
     * that standard when both sides know it: Laya resolves a track's album
     * asynchronously after the player opens, and a track queued from search
     * may never get one, so requiring it outright would mean no canvas at all
     * for most of a session.
     */
    fun matches(wantTitle: String, wantArtist: String, wantAlbum: String?): Boolean {
        val titleOk = title == null || wantTitle.isBlank() ||
            title.matchesCanvasName(wantTitle) ||
            title.bareTitle().let { it.isNotEmpty() && it == wantTitle.bareTitle() }

        val titleArtists = splitArtists(wantArtist)
        val ourArtists = splitArtists(artist.orEmpty())
        val artistOk = artist == null || wantArtist.isBlank() ||
            (titleArtists.isNotEmpty() && ourArtists.isNotEmpty() &&
                titleArtists.all { want -> ourArtists.any { it == want } })

        val albumOk = album.isNullOrBlank() || wantAlbum.isNullOrBlank() ||
            album.matchesCanvasName(wantAlbum)

        return titleOk && artistOk && albumOk
    }
}

/**
 * Case, accents and punctuation all differ between YouTube Music, Apple and
 * Tidal for the same release — "Beyoncé - CRAZY IN LOVE (feat. JAY-Z)" against
 * "Beyonce Crazy in Love feat Jay Z". Fold all three away before comparing.
 */
fun String.normalizeForMatch(): String =
    foldAccents(normalizeMusicText(this)).replace(NON_NAME, " ").trim()

// Keep marks such as Devanagari vowel signs, which NFKC cannot compose into letters.
private val NON_NAME = Regex("""[^\p{L}\p{M}\p{N}]+""")

fun String.matchesCanvasName(other: String): Boolean {
    val name = normalizeForMatch()
    if (name != other.normalizeForMatch()) return false
    // An album called "?" or "=" is all punctuation, and is only itself.
    return name.isNotEmpty() ||
        normalizeMusicText(this).trim().let { it.isNotEmpty() && it == normalizeMusicText(other).trim() }
}

/** Spotify and Tidal return an array of artist names, one entry per credit. */
fun canvasMatches(gotName: String, gotArtists: List<String>, wantName: String, wantArtist: String): Boolean {
    if (!gotName.matchesCanvasName(wantName)) return false
    val wanted = splitArtists(wantArtist)
    if (wanted.isEmpty()) return false
    val credited = gotArtists.map { it.normalizeForMatch() }
    if (credited.containsAll(wanted)) return true
    // A provider can credit a single act whose name contains a separator, e.g. Earth, Wind & Fire.
    val wholeCredit = normalizeMusicText(wantArtist).trim()
    return gotArtists.any { normalizeMusicText(it).trim() == wholeCredit }
}

/**
 * A title without its bracketed parts. Services annotate one release differently: YouTube's
 * `Chann (Ranjha Jogiya [From "Udta Teer"])` is Apple's `Chann (From "Udta Teer")`.
 */
fun String.bareTitle(): String =
    replace(Regex("[(\\[][^()\\[\\]]*[)\\]]"), " ")
        .replace(Regex("[(\\[][^()\\[\\]]*[)\\]]"), " ")
        .normalizeForMatch()

/**
 * One credit string into its individual artists. Every service picks its own
 * separator — commas, ampersands, "feat.", a bare "x" between collaborators —
 * so comparing the joined strings would fail on formatting alone.
 */
fun splitArtists(raw: String): List<String> =
    normalizeMusicText(raw).trim().split(ARTIST_SEPARATORS)
        .map { it.normalizeForMatch() }
        .filter { it.isNotBlank() }

private val ARTIST_SEPARATORS = Regex(
    "(?:[,，、&＆]|\\s+×\\s+|\\s+x\\s+|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bfeaturing\\b|\\bwith\\b)",
    RegexOption.IGNORE_CASE,
)
