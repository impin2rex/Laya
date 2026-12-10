package com.music.laya.data

import com.music.laya.data.model.HomeShelf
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

    @Test fun mergeKeepsSectionsTheFeedIsNotOffering() =
        assertEquals(listOf("B", "A", "X"), mergedHomeOrder(listOf("B", "A"), listOf("A", "X", "B")))
}
