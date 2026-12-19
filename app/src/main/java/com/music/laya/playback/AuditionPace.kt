package com.music.laya.playback

/**
 * Whether an upgrade audition's download is outrunning playback — the test a
 * mid-song swap actually needs, rather than a fixed lead.
 *
 * A fixed lead ([PlaybackService.UPGRADE_PREBUFFER_MS]) has to be reached
 * against a playhead that keeps moving, so it only gains at the rate the
 * download beats playback: a hi-res FLAC server at 1.5× real time needs ~24s
 * to get twelve seconds ahead, and was dropped at the 25s ceiling — while the
 * same file started from 0:00 plays without a stall. What decides whether the
 * real player will stall after the swap is the pace, not the lead: at
 * [KEEP_UP] or better it keeps pulling ahead on its own, so a small cushion is
 * enough; below [FALLS_BEHIND] it stalls mid-song however long it buffered
 * first, and saying so after [VERDICT_MS] beats waiting out the ceiling.
 *
 * Pace is media-seconds buffered per wall-second, from the first sample. A
 * sample whose buffered media isn't backed by bytes (under [MIN_KBPS]) proves
 * nothing — DASH can report a buffered position far past what was fetched.
 */
internal class AuditionPace {

    sealed interface Verdict {
        data object Measuring : Verdict
        data object KeepsUp : Verdict
        class TooSlow(val ratio: Double) : Verdict
    }

    private var startedAt = -1L
    private var bufferedAtStart = 0L
    private var bytesAtStart = 0L

    fun sample(nowMs: Long, bufferedMs: Long, bytes: Long): Verdict {
        if (startedAt < 0) {
            startedAt = nowMs
            bufferedAtStart = bufferedMs
            bytesAtStart = bytes
            return Verdict.Measuring
        }
        val wall = nowMs - startedAt
        if (wall < WINDOW_MS) return Verdict.Measuring
        val media = bufferedMs - bufferedAtStart
        if (media <= 0) return if (wall >= VERDICT_MS) Verdict.TooSlow(0.0) else Verdict.Measuring
        // bits per millisecond of media is kbps.
        if ((bytes - bytesAtStart) * 8 / media < MIN_KBPS) return Verdict.Measuring
        val ratio = media.toDouble() / wall
        return when {
            ratio >= KEEP_UP -> Verdict.KeepsUp
            wall >= VERDICT_MS && ratio < FALLS_BEHIND -> Verdict.TooSlow(ratio)
            else -> Verdict.Measuring
        }
    }

    companion object {
        /** Shortest measurement trusted: one ranged read can land as a burst. */
        const val WINDOW_MS = 2_000L
        /** When a pace below [FALLS_BEHIND] is called final. */
        const val VERDICT_MS = 8_000L
        /** Buffering this much faster than playback keeps the swapped stream ahead. */
        const val KEEP_UP = 1.2
        /** Slower than playback: the swapped stream would stall mid-song. */
        const val FALLS_BEHIND = 1.0
        /** Below any lossless stream: buffered media this thin isn't really on disk. */
        const val MIN_KBPS = 200L
    }
}
