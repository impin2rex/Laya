package com.music.laya.data.lyrics

import com.music.laya.download.FileTags
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SavedLyricsTest {
    @Test
    fun aPickReplacesWhatWasSavedAndDeleteForgetsIt() = runBlocking {
        SavedLyrics.install(FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "saved-lyrics-test-${System.nanoTime()}")
        val id = "abc/123"
        assertNull(SavedLyrics.read(id))
        SavedLyrics.save(id, listOf(LyricLine(1_000, "first")))
        SavedLyrics.save(id, listOf(LyricLine(2_000, "picked"), LyricLine(4_000, "source")))
        assertEquals(listOf(2_000L to "picked", 4_000L to "source"), SavedLyrics.read(id)!!.map { it.timeMs to it.text })
        SavedLyrics.save(id, listOf(LyricLine(0, " "))) // blank: kept as it was
        assertEquals("picked", SavedLyrics.read(id)!!.first().text)
        SavedLyrics.delete(id)
        assertNull(SavedLyrics.read(id))
    }

    @Test
    fun aSwapWaitsForTheSongToStopPlayingThenGoesIntoItsFile() = runBlocking {
        val dir = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "saved-lyrics-flush-${System.nanoTime()}"
        SavedLyrics.install(dir)
        val frames = ByteArray(32) { (it + 1).toByte() }
        // fLaC + a last STREAMINFO block + frames
        val song = dir / "song.flac"
        FileSystem.SYSTEM.createDirectories(dir)
        FileSystem.SYSTEM.write(song) { write("fLaC".encodeToByteArray() + byteArrayOf(0x80.toByte(), 0, 0, 34) + ByteArray(34) + frames) }
        assertTrue(FileTags.write(song, "T", "A", null, "[00:01.00]old words", null, byteArrayOf(1, 2, 3)))
        val written = mutableListOf<String>()
        SavedLyrics.fileWriter = { id, lines ->
            written += id
            val (plain, words) = SavedLyrics.tagText(lines)!!
            FileTags.write(song, "T", "A", null, plain, words, cover = null)
        }
        SavedLyrics.replace("id1", listOf(LyricLine(2_000, "new words")))
        SavedLyrics.flush(playing = "id1")
        assertEquals(emptyList(), written)
        SavedLyrics.flush(playing = "other")
        assertEquals(listOf("id1"), written)
        val text = FileSystem.SYSTEM.read(song) { readByteArray() }.decodeToString()
        assertTrue("new words" in text && "old words" !in text)
        val bytes = FileSystem.SYSTEM.read(song) { readByteArray() }
        assertTrue(bytes.copyOfRange(bytes.size - frames.size, bytes.size).contentEquals(frames))
        assertTrue((0..bytes.size - 3).any { bytes[it] == 1.toByte() && bytes[it + 1] == 2.toByte() && bytes[it + 2] == 3.toByte() })
        SavedLyrics.flush(playing = null)
        assertEquals(listOf("id1"), written) // done once
        SavedLyrics.fileWriter = null
    }
}
