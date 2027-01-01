package com.music.laya.desktop

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which macOS media command does what: the native side hands back only a number. */
class DesktopMacMediaTest {

    private val pressed = mutableListOf<String>()

    private fun install() = DesktopMacMedia.start(
        DesktopWindowsMedia.Controller(
            onPlay = { pressed += "play" },
            onPause = { pressed += "pause" },
            onNext = { pressed += "next" },
            onPrevious = { pressed += "previous" },
            onStop = { pressed += "stop" },
            onSeek = { pressed += "seek $it" },
        ),
        onPlayPause = { pressed += "toggle" },
    )

    @AfterTest
    fun tearDown() = DesktopMacMedia.stop()

    @Test
    fun everyCommandReachesItsOwnControl() {
        install()
        (0..6).forEach { DesktopMacMedia.onCommand(it, 42.5) }
        assertEquals(listOf("play", "pause", "next", "previous", "stop", "toggle", "seek 42500"), pressed)
    }

    @Test
    fun unknownCommandsAndCommandsAfterStopDoNothing() {
        install()
        DesktopMacMedia.onCommand(99, 0.0)
        DesktopMacMedia.stop()
        DesktopMacMedia.onCommand(0, 0.0)
        assertEquals(emptyList(), pressed)
    }
}
