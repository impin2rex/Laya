package com.music.laya.data.discord

import com.music.laya.data.model.Song
import com.music.laya.data.model.artworkAt
import java.util.Locale

/**
 * One Rich Presence card, as [SocialSdkPresence] sends it.
 *
 * ```
 *   Listening to Laya          <- Discord fills in the application's name
 *   ┌────┐  Song title             <- details
 *   │art │  Artist                 <- state
 *   └────┘  Hi-Res Lossless · FLAC · 4608 kbps · 24-bit · 96 kHz
 *           ▁▁▁▁▁▁ 1:04 / 3:47     <- from the timestamps
 *   [ Listen on YouTube Music ]    <- button 1
 *   [ Visit Laya           ]   <- button 2
 * ```
 */
data class DiscordPresenceCard(
    val details: String,
    val state: String,
    val detailsUrl: String,
    val largeImage: String?,
    val largeText: String?,
    val buttons: List<Pair<String, String>>,
    val activityType: String,
    val useDetails: Boolean,
    val startMs: Long,
    val endMs: Long,
) {
    companion object {
        const val PROJECT_URL = "https://github.com/impin2rex/Laya"

        const val DEFAULT_BUTTON_1 = "Listen on YouTube Music"
        const val DEFAULT_BUTTON_2 = "Visit Laya"

        /** Discord draws the sleeve at roughly 96dp; 480px covers it on any density. */
        private const val ART_PX = 480

        /**
         * The presence for [song].
         *
         * [currentPlaybackTimeMillis] and [durationMillis] are turned into a
         * start/end timestamp pair rather than a progress value, because Discord
         * counts the bar down on its own clock from those two instants. So a
         * presence set once stays correct for the rest of the track, and the only
         * reason to send another is that something about the track *changed* —
         * which is also why [playbackSpeed] has to be divided out of both: at 1.5x
         * the wall-clock time left is not the media time left, and a presence that
         * ignored it would finish its countdown while the song was still playing.
         */
        fun of(
            song: Song,
            currentPlaybackTimeMillis: Long,
            durationMillis: Long,
            playbackSpeed: Float = 1.0f,
            useDetails: Boolean = false,
            button1Text: String = "",
            button1Visible: Boolean = true,
            button2Text: String = "",
            button2Visible: Boolean = true,
            activityType: String = "listening",
            audioQuality: String? = null,
        ): DiscordPresenceCard {
            val currentTime = System.currentTimeMillis()
            val adjustedPlaybackTime = (currentPlaybackTimeMillis / playbackSpeed).toLong()
            val remainingDuration = durationMillis - currentPlaybackTimeMillis
            val adjustedRemainingDuration = (remainingDuration / playbackSpeed).toLong()

            val title = if (playbackSpeed != 1.0f) {
                "${song.title} [${String.format(Locale.ROOT, "%.2fx", playbackSpeed)}]"
            } else {
                song.title
            }

            val buttons = buildList {
                if (button1Visible) {
                    add(resolveVariables(button1Text.ifEmpty { DEFAULT_BUTTON_1 }, song) to watchUrl(song))
                }
                if (button2Visible) {
                    add(resolveVariables(button2Text.ifEmpty { DEFAULT_BUTTON_2 }, song) to PROJECT_URL)
                }
            }

            return DiscordPresenceCard(
                details = title,
                state = song.artist,
                detailsUrl = watchUrl(song),
                // Asked for at a size Discord's own card actually draws — the
                // row thumbnail our lists use is 160px and reads soft blown up
                // to the 96dp sleeve in a presence card.
                //
                // A track with no artwork — or with artwork Discord can't reach,
                // which is anything that isn't an http URL — sends none, and
                // Discord draws the Laya application's own icon in its place.
                largeImage = song.artworkAt(ART_PX)?.takeIf { it.startsWith("http") },
                // The card's optional third information line. Kept absent for
                // ordinary lossy streams so Discord only calls attention to a
                // measured premium format.
                largeText = audioQuality,
                buttons = buttons,
                activityType = activityType,
                useDetails = useDetails,
                startMs = currentTime - adjustedPlaybackTime,
                endMs = currentTime + adjustedRemainingDuration,
            )
        }

        fun watchUrl(song: Song): String =
            "https://music.youtube.com/watch?v=${song.videoId}"

        /**
         * Resolves template variables in text.
         * Supported: {song_name}, {artist_name}, {album_name}
         */
        fun resolveVariables(text: String, song: Song): String {
            return text
                .replace("{song_name}", song.title)
                .replace("{artist_name}", song.artist)
                .replace("{album_name}", song.albumName ?: "")
        }
    }
}
