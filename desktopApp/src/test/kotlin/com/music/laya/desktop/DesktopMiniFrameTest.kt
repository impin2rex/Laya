package com.music.laya.desktop

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopMiniFrameTest {
    @Test fun onlyDisplayChangesInvalidateTheMiniPlayer() {
        val state = DesktopPlaybackState(isPlaying = true, durationMs = 1000)
        assertTrue(sameMiniPlayerFrame(state, state.copy(volume = .2f, positionSampledAtNanos = 22)))
        assertFalse(sameMiniPlayerFrame(state, state.copy(isPlaying = false)))
        assertFalse(sameMiniPlayerFrame(state, state.copy(positionMs = 250)))
        assertFalse(sameMiniPlayerFrame(state, state.copy(durationMs = 2000)))
    }
}
