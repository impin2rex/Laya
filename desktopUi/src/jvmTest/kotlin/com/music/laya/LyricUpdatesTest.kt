package com.music.laya

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import com.music.laya.playback.PlaybackPosition
import com.music.laya.ui.player.LyricClock
import com.music.laya.ui.player.LyricPlayhead
import com.music.laya.ui.player.LyricUpdates
import com.music.laya.ui.player.followLyrics
import com.music.laya.ui.player.lyricUpdates
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

class LyricUpdatesTest {
    @Test fun onlyFocusedMovingWordsRequestFrames() {
        for (bits in 0..63) {
            val visible = bits and 1 != 0
            val timed = bits and 2 != 0
            val words = bits and 4 != 0
            val playing = bits and 8 != 0
            val reduced = bits and 16 != 0
            val focused = bits and 32 != 0
            val expected = when {
                !visible || !timed -> LyricUpdates.NONE
                !playing -> LyricUpdates.READINGS
                words && focused && !reduced -> LyricUpdates.SWEEP
                else -> LyricUpdates.LINES
            }
            assertEquals(expected, lyricUpdates(visible, timed, words, playing, reduced, focused), "flags $bits")
        }
    }

    @Test fun aPausedReadingIsNotExtrapolatedAcrossThePause() = runBlocking {
        for (mode in listOf(LyricUpdates.NONE, LyricUpdates.READINGS)) {
            val engine = LyricClock(1_000)
            val position = PlaybackPosition()
            val sampled = System.nanoTime()
            position.report(1_000, sampled)
            val playhead = LyricPlayhead(position, mutableStateOf(0))
            val display = mutableLongStateOf(0L)
            val paused = launch(start = CoroutineStart.UNDISPATCHED) {
                engine.followLyrics(playhead, display, mode, isPlaying = false)
            }
            paused.cancelAndJoin()
            assertEquals(if (mode == LyricUpdates.NONE) 0L else 1_000L, display.longValue)
            engine.restart()
            val at = sampled / 1_000_000.0
            assertEquals(1_000L, engine.frame(at + 60_000, 1_000L, at, 0L))
        }
    }

    @Test fun wholeLinesKeepMovingBetweenReadings() = runBlocking {
        val position = PlaybackPosition()
        position.report(1_000, System.nanoTime())
        val display = mutableLongStateOf(1_000L)
        val follow = launch {
            LyricClock(1_000).followLyrics(
                LyricPlayhead(position, mutableStateOf(0)), display, LyricUpdates.LINES, isPlaying = true,
            )
        }
        // No second reading arrives, so only the clock itself can carry the line forward.
        withTimeout(10_000) { while (display.longValue < 1_100) delay(10) }
        follow.cancelAndJoin()
    }
}
