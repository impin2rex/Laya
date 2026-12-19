package com.music.laya.data

import com.music.laya.data.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SongInfoLocalTest {
    @Test
    fun findsTheUploadADownloaderTagged() {
        assertEquals("dQw4w9WgXcQ", youtubeIdIn(listOf("Album", "https://www.youtube.com/watch?v=dQw4w9WgXcQ")))
        assertEquals("dQw4w9WgXcQ", youtubeIdIn(listOf("src: https://music.youtube.com/watch?list=x&v=dQw4w9WgXcQ&si=1")))
        assertEquals("dQw4w9WgXcQ", youtubeIdIn(listOf("youtu.be/dQw4w9WgXcQ")))
        assertNull(youtubeIdIn(listOf("no link here", "https://example.com/watch?v=dQw4w9WgXcQ")))
        assertNull(youtubeIdIn(listOf("youtu.be/dQw4w9WgXcQextra")), "an id must end where the link does")
    }

    @Test
    fun fileLineListsWhatIsKnown() {
        val line = LocalFileInfo(codec = "FLAC", bitsPerSample = 24, sampleRateHz = 96_000, bitrateKbps = 2304, sizeBytes = 40_055_603).fileLine()!!
        assertTrue(line.startsWith("FLAC · 24-bit · 96 kHz · 2304 kbps · 38"), line)
        assertNull(LocalFileInfo().fileLine())
    }

    @Test
    fun aLocalFileWithoutAnUploadHidesTheCounts() {
        val song = Song("local:a", "A", "B", null)
        val fields = SongInfo(genre = "Pop", file = "MP3", online = false).rows(song).map { it.first }
        assertEquals(listOf(SongInfoField.ALBUM, SongInfoField.RELEASE_DATE, SongInfoField.GENRE, SongInfoField.FILE), fields)
        val streamed = SongInfo().rows(song).map { it.first }
        assertEquals(listOf(SongInfoField.ALBUM, SongInfoField.RELEASE_DATE, SongInfoField.VIEWS, SongInfoField.LIKES, SongInfoField.COMMENTS), streamed)
    }
}
