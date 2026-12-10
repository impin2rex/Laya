package com.music.laya.data.spotify

import com.music.laya.data.model.HomeShelf
import com.music.laya.data.model.ShelfItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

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
