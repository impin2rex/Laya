package com.music.laya.data.spotify

import com.music.laya.data.model.HomeShelf
import com.music.laya.data.model.ShelfItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpotifyHomeFeedTest {
    private fun parse(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test fun homeKeepsTitledSectionsOfPlaylistsOnly() {
        val root = parse(
            """{"data":{"home":{"sectionContainer":{"sections":{"items":[
              {"data":{"title":{"transformedLabel":"Made For You"}},"sectionItems":{"items":[
                {"content":{"data":{"uri":"spotify:playlist:aaa","name":"Daily Mix 1","ownerV2":{"data":{"name":"Spotify"}},
                  "images":{"items":[{"sources":[{"url":"s","width":60},{"url":"L","width":640}]}]}}}},
                {"content":{"data":{"uri":"spotify:album:bbb","name":"An album"}}}]}},
              {"data":{"title":{"transformedLabel":"Albums"}},"sectionItems":{"items":[
                {"content":{"data":{"uri":"spotify:album:ccc","name":"Another"}}}]}}
            ]}}}}}""",
        )
        assertEquals(
            listOf("Made For You" to listOf(SpotifyPlaylist("aaa", "Daily Mix 1", "Spotify", "L"))),
            parseHome(root),
        )
    }

    @Test fun homeLeavesOutSpotifysOwnRecents() {
        fun section(type: String, title: String) =
            """{"data":{"__typename":"$type","title":{"transformedLabel":"$title"}},"sectionItems":{"items":[
              {"content":{"data":{"uri":"spotify:playlist:p","name":"Happy Hits!"}}}]}}"""
        val root = parse(
            """{"data":{"home":{"sectionContainer":{"sections":{"items":[${section("HomeRecentlyPlayedSectionData", "Zuletzt")},
              ${section("HomeGenericSectionData", "Recents")},${section("HomeGenericSectionData", "Made For You")}]}}}}}""",
        )
        assertEquals(listOf("Made For You"), parseHome(root).map { it.first })
    }

    @Test fun variedKeepsTheDailyMixesFirstAndGivesEveryRowATurn() {
        fun row(name: String) = HomeShelf(name, (1..5).map { ShelfItem("$name $it", "Spotify", null, null, "$name$it") })
        val mixes = row("Daily Mix")
        val rows = (1..9).map { row("Row $it") } + mixes
        val deals = (1..40).map { rows.varied(Random(it)) }
        assertTrue(deals.all { it.first() == mixes && it.size == 6 })
        assertEquals(rows.map { it.title }.toSet(), deals.flatten().map { it.title }.toSet())
        assertTrue(deals.distinct().size > 1)
    }

    @Test fun layaSectionsGoAfterTheLeadShelf() {
        val feed = listOf(HomeShelf("Lead", emptyList()), HomeShelf("Next", emptyList()))
        val chart = ShelfItem(title = "Top 50", subtitle = "Spotify", thumbnailUrl = null, videoId = null, browseId = "spotify:playlist:x")
        val titles = feed.withLayaSections(emptyList(), emptyList(), listOf(chart), emptyList(), "Your playlists", "Charts")
            .map { it.title }
        assertEquals(listOf("Lead", "Charts", "Next"), titles)
    }

    @Test fun libraryKeepsPlaylistsWhateverTheWrapperIsCalled() {
        val root = parse(
            """{"data":{"me":{"libraryV3":{"totalCount":3,"items":[
              {"item":{"__typename":"SomeNewWrapper","_uri":"spotify:playlist:p1","data":{"name":"Mine","ownerV2":{"data":{"name":"me","uri":"spotify:user:me"}}}}},
              {"item":{"data":{"uri":"spotify:playlist:p2","name":"Uri inside data"}}},
              {"item":{"_uri":"spotify:album:a1","data":{"name":"An album"}}}]}}}}""",
        )
        val (items, total, raw) = parsePlaylistPage(root)
        assertEquals(listOf("p1", "p2"), items.map { it.id })
        assertEquals("me", items.first().ownerId)
        assertEquals(3, total)
        assertEquals(3, raw)
    }
}
