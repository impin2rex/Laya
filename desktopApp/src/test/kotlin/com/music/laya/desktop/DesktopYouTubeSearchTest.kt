package com.music.laya.desktop

import com.music.laya.data.model.EntityType
import com.music.laya.data.model.SearchFilter
import com.music.laya.data.model.SearchHistoryEntity
import com.music.laya.data.model.toSong
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopYouTubeSearchTest {
    private val watch = "https://www.youtube.com/watch?list=one&v=song__ID-01"

    private fun video(url: String = watch, type: StreamType = StreamType.VIDEO_STREAM) =
        StreamInfoItem(0, url, "소리", type).apply {
            uploaderName = "봄"
            duration = 125
        }

    @Test
    fun regularYouTubeOnlyHandlesTheOptedInVideoAndMixedSearches() {
        SearchFilter.entries.forEach { filter ->
            assertFalse(DesktopYouTubeSearch.applies(false, filter))
            assertEquals(filter == SearchFilter.ALL || filter == SearchFilter.VIDEOS,
                DesktopYouTubeSearch.applies(true, filter))
        }
    }

    @Test
    fun videoKeepsItsUploaderAndExactRecording() {
        val song = assertNotNull(DesktopYouTubeSearch.song(video()))
        assertEquals("song__ID-01", song.videoId)
        assertEquals("소리", song.title)
        assertEquals("봄", song.artist)
        assertEquals("2:05", song.durationText)
        assertTrue(song.isVideo)
        assertTrue(song.fromYouTubeSearch)
    }

    @Test
    fun invalidOrNonSeekableResultsAreSkipped() {
        assertNull(DesktopYouTubeSearch.song(video(type = StreamType.LIVE_STREAM)))
        assertNull(DesktopYouTubeSearch.song(video(watch.replace("youtube.com", "youtube.com.example"))))
        assertNull(DesktopYouTubeSearch.song(video(watch.replace("watch", "redirect"))))
        assertNull(DesktopYouTubeSearch.song(video(watch.dropLast(1))))
        assertNull(DesktopYouTubeSearch.song(video("bad url")))
    }

    @Test
    fun aHistoryEntryRemembersWhichSearchSuppliedTheUpload() {
        val old = SearchHistoryEntity("song__ID-01", "소리", "봄", null, EntityType.TRACK, timestamp = 1)
        assertFalse(assertNotNull(old.toSong()).isVideo)
        val upload = assertNotNull(old.copy(fromYouTubeSearch = true).toSong())
        assertTrue(upload.isVideo)
        assertTrue(upload.fromYouTubeSearch)
    }
}
