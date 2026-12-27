package com.music.laya.data

import com.music.laya.data.model.HomeShelf
import com.music.laya.data.model.ShelfItem
import com.music.laya.data.model.playAllTracks
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeLayoutTest {
    private fun shelves(vararg titles: String) = titles.map { HomeShelf(it, emptyList()) }
    private fun List<HomeShelf>.titles() = map { it.title }

    @Test fun untouchedFeedKeepsItsOrder() =
        assertEquals(listOf("A", "B", "C"), shelves("A", "B", "C").arrangedForHome(emptyList(), emptySet()).titles())

    @Test fun savedOrderFirstHiddenDroppedNewOnesAfter() = assertEquals(
        listOf("C", "A", "D", "E"),
        shelves("A", "B", "C", "D", "E").arrangedForHome(listOf("C", "A", "B"), setOf("B")).titles(),
    )

    @Test fun spotifyRowsShareOneKeyAndStayTogether() {
        val feed = shelves("A") + listOf(
            HomeShelf("Made For You", emptyList(), sectionKey = SPOTIFY_HOME_SECTION),
            HomeShelf("Daily mixes", emptyList(), sectionKey = SPOTIFY_HOME_SECTION),
        ) + shelves("B")
        assertEquals(
            listOf("B", "Made For You", "Daily mixes", "A"),
            feed.arrangedForHome(listOf("B", SPOTIFY_HOME_SECTION, "A"), emptySet()).titles(),
        )
        assertEquals(listOf("A", "B"), feed.arrangedForHome(emptyList(), setOf(SPOTIFY_HOME_SECTION)).titles())
    }

    @Test fun layaRowsAreListedEvenWhenHomeLacksThem() = assertEquals(
        listOf("A") + LAYA_SECTIONS + "B",
        shelves("A", "B").homeSectionKeys(emptyList()),
    )

    @Test fun playAllTakesTracksOnceInOrderAndNeedsTwo() {
        fun item(video: String?) = ShelfItem("t", "s", null, video, if (video == null) "MPRE1" else null)
        assertEquals(
            listOf<String?>("b", "a"),
            HomeShelf("A", listOf(item("b"), item(null), item("a"), item("b"))).playAllTracks().map { it.videoId },
        )
        assertEquals(emptyList(), HomeShelf("A", listOf(item("a"), item(null))).playAllTracks())
    }

    @Test fun mergeKeepsSectionsTheFeedIsNotOffering() =
        assertEquals(listOf("B", "A", "X"), mergedHomeOrder(listOf("B", "A"), listOf("A", "X", "B")))
}
