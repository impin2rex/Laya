package com.music.laya.data.lyrics

import okio.FileSystem
import kotlin.test.Test
import kotlin.test.assertEquals

class LyricsPicksTest {
    @Test
    fun picksAreReadBackFromTheFileAfterARestart() {
        val file = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "lyrics-picks-${System.nanoTime()}.tsv"
        LyricsPicks.install(file)
        val source = LyricsSource.entries.first()
        val other = LyricsSource.entries.last()
        LyricsPicks["song-a"] = source
        LyricsPicks["song-b"] = other
        LyricsPicks["song-a"] = other
        // The write runs off the caller's thread; wait for it to land.
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline &&
            runCatching { FileSystem.SYSTEM.read(file) { readUtf8() } }.getOrNull()?.contains("song-a\t${other.name}") != true
        ) Thread.sleep(20)
        val text = FileSystem.SYSTEM.read(file) { readUtf8() }
        assertEquals(setOf("song-b\t${other.name}", "song-a\t${other.name}"), text.lines().toSet())
        // A fresh file: writes still queued from the picks above target the first one, and could
        // land on top of this after the write below (seen on CI's slower runners).
        val restarted = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "lyrics-picks-${System.nanoTime()}.tsv"
        FileSystem.SYSTEM.write(restarted) { writeUtf8("song-c\t${source.name}\nbroken line\nsong-d\tNOT_A_SOURCE") }
        LyricsPicks.install(restarted)
        assertEquals(source, LyricsPicks["song-c"])
        assertEquals(null, LyricsPicks["song-d"])
    }
}
