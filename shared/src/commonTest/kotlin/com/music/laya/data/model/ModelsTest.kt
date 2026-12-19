package com.music.laya.data.model

import kotlin.test.Test
import kotlin.test.assertEquals

class ModelsTest {

    @Test
    fun feedShelvesGoAheadOfSupplementsWhicheverArrivedFirst() {
        fun shelf(title: String) = HomeShelf(title, emptyList())
        val page = listOf(shelf("Recents"), shelf("Albums & singles"), shelf("Trending"))
        val supplements = setOf("albums & singles", "trending")
        assertEquals(
            listOf("Recents", "Listen again", "Albums & singles", "Trending"),
            page.withFeedAhead(listOf(shelf("Listen again")), supplements).map { it.title },
        )
        // No supplement on the page yet: the feed is simply appended.
        assertEquals(
            listOf("Recents", "Listen again"),
            listOf(shelf("Recents")).withFeedAhead(listOf(shelf("Listen again")), supplements).map { it.title },
        )
    }
    @Test
    fun durationIsSharedAcrossTargets() {
        assertEquals(225_000L, "3:45".durationMillis())
        assertEquals(3_723_000L, "1:02:03".durationMillis())
        assertEquals(0L, "not-a-duration".durationMillis())
        assertEquals(0L, null.durationMillis())
    }

    @Test
    fun videoThumbnailsBecomeBarFreeFramesWithAFallback() {
        val thumb = "https://i.ytimg.com/vi/abc_DEF-123/hqdefault.jpg?sqp=xyz&rs=AOn"
        assertEquals("https://i.ytimg.com/vi/abc_DEF-123/hq720.jpg", thumb.artworkAt(1200))
        assertEquals("https://i.ytimg.com/vi/abc_DEF-123/mqdefault.jpg", thumb.artworkAt(160))
        assertEquals("https://i.ytimg.com/vi/abc_DEF-123/hqdefault.jpg", thumb.artworkAt(1200).artworkFallback())
        assertEquals(null, thumb.artworkAt(160).artworkFallback())
        assertEquals("https://i9.ytimg.com/vi_webp/x/hq720.webp", "https://i9.ytimg.com/vi_webp/x/sddefault.webp".artworkAt(900))
        // Covers are not video frames.
        assertEquals(null, "https://lh3.googleusercontent.com/abc=w120-h120".artworkFallback())
    }

    @Test
    fun artworkSizeHintIsSharedAcrossTargets() {
        assertEquals(
            "https://example.test/w720-h720.jpg",
            "https://example.test/w120-h120.jpg".artworkAt(720),
        )
        assertEquals("https://example.test/cover.jpg", "https://example.test/cover.jpg".artworkAt(720))
        assertEquals(
            "https://yt3.ggpht.com/ytc/AIdro_x123=s512-c-k-c0x00ffffff-no-rj",
            "https://yt3.ggpht.com/ytc/AIdro_x123=s88-c-k-c0x00ffffff-no-rj".artworkAt(512),
        )
        assertEquals(
            "https://lh3.googleusercontent.com/a/ACg8oc=s512-c",
            "https://lh3.googleusercontent.com/a/ACg8oc=s96-c".artworkAt(512),
        )
        assertEquals(
            "https://example.test/cover=s88.jpg",
            "https://example.test/cover=s88.jpg".artworkAt(512),
        )
        assertEquals(
            "https://notggpht.com/avatar=s88.jpg",
            "https://notggpht.com/avatar=s88.jpg".artworkAt(512),
        )
    }

    private fun album(id: String) = ShelfItem(id, "", null, null, id)
    private fun song(id: String) = ShelfItem(id, "", null, id, null)

    @Test
    fun aReorderedReleaseShelfUnderAnotherTitleIsARepeat() {
        val albums = HomeShelf("Albums & singles", (1..10).map { album("a$it") })
        val reordered = HomeShelf("New albums & singles", (10 downTo 2).map { album("a$it") } + album("b"))
        val other = HomeShelf("Charts", (1..10).map { album("c$it") } + album("a1"))
        assertEquals(listOf(other), listOf(reordered, other).withoutRepeatsOf(listOf(albums)))
        assertEquals(listOf(albums), listOf(albums, reordered).withoutRepeatsOf(emptyList()))
    }

    @Test
    fun songShelvesAndAFewSharedAlbumsAreKept() {
        val recents = HomeShelf("Recents", (1..10).map { song("s$it") })
        val listenAgain = HomeShelf("Listen again", (1..10).map { song("s$it") } + album("a1") + album("a2"))
        val albums = HomeShelf("Albums & singles", (1..10).map { album("a$it") })
        assertEquals(listOf(listenAgain), listOf(listenAgain).withoutRepeatsOf(listOf(recents, albums)))
    }
}
