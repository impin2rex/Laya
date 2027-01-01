package com.music.laya.data.lyrics

import kotlinx.coroutines.runBlocking
import okio.FileSystem
import kotlin.test.Test
import kotlin.test.assertEquals

class LyricsPicksTest {
    @Test
    fun picksAreReadBackFromTheFileAfterARestart() = runBlocking {
        val file = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "lyrics-picks-${System.nanoTime()}.tsv"
        try {
            LyricsPicks.install(file)
            val source = LyricsSource.entries.first()
            val other = LyricsSource.entries.last()
            LyricsPicks["song-a"] = source
            LyricsPicks["song-b"] = other
            LyricsPicks.save("song-a", other, this).join()
            val text = FileSystem.SYSTEM.read(file) { readUtf8() }
            assertEquals(setOf("song-b\t${other.name}", "song-a\t${other.name}"), text.lines().toSet())

            // The child cannot run until join yields this thread. Reload the same path first.
            val pending = LyricsPicks.save("song-b", source, this)
            val restored = "song-c\t${source.name}\nbroken line\nsong-d\tNOT_A_SOURCE"
            FileSystem.SYSTEM.write(file) { writeUtf8(restored) }
            LyricsPicks.install(file)
            pending.join()
            assertEquals(restored, FileSystem.SYSTEM.read(file) { readUtf8() })
            assertEquals(source, LyricsPicks["song-c"])
            assertEquals(null, LyricsPicks["song-d"])
        } finally {
            FileSystem.SYSTEM.delete(file)
        }
    }
}
