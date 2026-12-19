package com.music.laya.data

import com.music.laya.data.model.Song
import com.music.laya.data.settings.SongSort
import kotlin.test.Test
import kotlin.test.assertEquals

class SongOrderingTest {
    private fun song(id: String, added: Long? = null) = Song(id, id, "Artist", null, localDateAddedSeconds = added)

    private fun List<Song>.ids(sort: SongSort) = sortedForDetail(sort).map { it.videoId }

    @Test
    fun datedRowsSortByDate() {
        // A Spotify playlist moved around by hand: dates, not positions, decide.
        val rows = listOf(song("b", 200), song("a", 100), song("c", 300))
        assertEquals(listOf("c", "b", "a"), rows.ids(SongSort.DATE_ADDED_DESC))
        assertEquals(listOf("a", "b", "c"), rows.ids(SongSort.DATE_ADDED_ASC))
    }

    @Test
    fun aRowAddedThisSessionIsTheNewest() {
        val rows = listOf(song("old", 100), song("mid", 200), song("new"))
        assertEquals(listOf("new", "mid", "old"), rows.ids(SongSort.DATE_ADDED_DESC))
        assertEquals(listOf("old", "mid", "new"), rows.ids(SongSort.DATE_ADDED_ASC))
    }

    @Test
    fun undatedRowsKeepPositionOrder() {
        val rows = listOf(song("1"), song("2"), song("3"))
        assertEquals(listOf("3", "2", "1"), rows.ids(SongSort.DATE_ADDED_DESC))
        assertEquals(listOf("1", "2", "3"), rows.ids(SongSort.DATE_ADDED_ASC))
    }

    @Test
    fun sameDateKeepsPositionOrder() {
        val rows = listOf(song("1", 50), song("2", 50), song("3", 50))
        assertEquals(listOf("3", "2", "1"), rows.ids(SongSort.DATE_ADDED_DESC))
    }
}
