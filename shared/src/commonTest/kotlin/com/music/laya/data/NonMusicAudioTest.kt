package com.music.laya.data

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NonMusicAudioTest {
    @Test
    fun recordingsAndShortClipsAreNotMusic() {
        assertTrue(NonMusicAudio.isNonMusic("/Documents/New Recording 3.m4a", 120_000))
        assertTrue(NonMusicAudio.isNonMusic("/Downloads/PTT-20240101-WA0001.m4a", 120_000))
        assertTrue(NonMusicAudio.isNonMusic("/Downloads/Voice Memos/idea.m4a", 120_000))
        assertTrue(NonMusicAudio.isNonMusic("/Downloads/song.mp3", 12_000))
        assertTrue(NonMusicAudio.isNonMusicGenre("Podcast"))
    }

    @Test
    fun songsStay() {
        assertFalse(NonMusicAudio.isNonMusic("/Downloads/Artist - Recording Session.mp3", 200_000))
        assertFalse(NonMusicAudio.isNonMusic("/Downloads/Voice of the People.mp3", 200_000))
        assertFalse(NonMusicAudio.isNonMusic("/Downloads/song.mp3", 0))
        assertFalse(NonMusicAudio.isNonMusicGenre("Pop"))
    }
}
