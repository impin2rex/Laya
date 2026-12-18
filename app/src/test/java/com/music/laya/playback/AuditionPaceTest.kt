package com.music.laya.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuditionPaceTest {

    /** ~4 Mbps 24-bit FLAC: 500 bytes per millisecond of media. */
    private val bytesPerMediaMs = 500L

    private fun run(ratio: Double, untilMs: Long): AuditionPace.Verdict {
        val pace = AuditionPace()
        var verdict: AuditionPace.Verdict = AuditionPace.Verdict.Measuring
        var t = 0L
        while (t <= untilMs) {
            val buffered = (t * ratio).toLong()
            verdict = pace.sample(t, buffered, buffered * bytesPerMediaMs)
            if (verdict !is AuditionPace.Verdict.Measuring) return verdict
            t += 200
        }
        return verdict
    }

    @Test
    fun `a 1_5x server keeps up within the window, where the 12s lead took 24s`() {
        assertEquals(AuditionPace.Verdict.KeepsUp, run(1.5, untilMs = 3_000))
    }

    @Test
    fun `a server slower than playback is dropped at the verdict, not the ceiling`() {
        val verdict = run(0.8, untilMs = 25_000)
        assertTrue(verdict is AuditionPace.Verdict.TooSlow)
    }

    @Test
    fun `a borderline server is still measured rather than judged`() {
        assertEquals(AuditionPace.Verdict.Measuring, run(1.1, untilMs = 25_000))
    }

    @Test
    fun `buffered media with no bytes behind it proves nothing`() {
        val pace = AuditionPace()
        pace.sample(0, 0, 0)
        assertEquals(AuditionPace.Verdict.Measuring, pace.sample(3_000, 20_000, 2_700))
    }
}
