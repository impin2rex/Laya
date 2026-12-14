package com.music.laya.ui.screens

import com.music.laya.data.model.HomeShelf
import com.music.laya.data.model.ShelfItem
import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewSongsTest {
    @Test
    fun `an Apple clip is taken only for the same song by the same artist`() {
        val m = com.music.laya.data.preview.ItunesPreviews::matches
        assertEquals(true, m("Kesariya (From \"Brahmastra\")", "Arijit Singh & Pritam", "Kesariya", "Pritam, Arijit Singh & Amitabh Bhattacharya"))
        assertEquals(true, m("Tum Hi Ho", "Mithoon, Arijit Singh", "Tum Hi Ho (From \"Aashiqui 2\")", "Arijit Singh"))
        assertEquals(false, m("Kesariya", "Arijit Singh", "Kesariya", "Some Cover Band"))
        assertEquals(false, m("Tum", "Arijit Singh", "Tum Hi Ho", "Arijit Singh"))
    }

    @Test
    fun `preview takes each track once and skips Recents and collections`() {
        fun track(id: String) = ShelfItem(id, "Song • A", null, videoId = id, browseId = null)
        val album = ShelfItem("Album", "Album • A", null, videoId = null, browseId = "MPRE1")
        val songs = previewSongs(
            listOf(
                HomeShelf("Recents", listOf(track("r"))),
                HomeShelf("Quick picks", listOf(track("a"), album, track("b"))),
                HomeShelf("Mixed", listOf(track("b"), track("c"))),
            ),
        )
        assertEquals(listOf("a", "b", "c"), songs.map { it.videoId })
        assertEquals("A", songs.first().artist)
    }

    @Test
    fun `re-cuts are left out and ordinary titles kept`() {
        fun song(title: String) = com.music.laya.data.model.Song("x", title, "A", null)
        assertEquals(true, isVariant(song("Kesariya (Slowed + Reverb)")))
        assertEquals(true, isVariant(song("Tum Hi Ho - Sped Up")))
        assertEquals(true, isVariant(song("Lofi Flip")))
        assertEquals(false, isVariant(song("Kesariya")))
        assertEquals(false, isVariant(song("Reverberation")))
    }

    @Test
    fun `bars cut into a video are zoomed off, a dark scene is not`() {
        fun frame(top: Int, bottom: Int) = Pair(top, bottom)
        fun letterboxZoom(f: Pair<Int, Int>) = letterboxZoom(10, 100) { _, y -> if (y < f.first || y >= 100 - f.second) 0f else 1f }
        assertEquals(1f, letterboxZoom(frame(0, 0))!!, 0.001f)
        assertEquals(100f / 60f, letterboxZoom(frame(20, 20))!!, 0.02f)
        // Dark only above: a scene, not bars.
        assertEquals(1f, letterboxZoom(frame(40, 0))!!, 0.001f)
        assertEquals(null, letterboxZoom(frame(50, 50)))
    }
}
