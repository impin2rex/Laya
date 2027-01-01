package com.music.laya.data.innertube

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class PodcastEpisodesTest {
    /** The shape a show's page answers with, trimmed. */
    @Test fun showPageListsItsEpisodes() {
        val page = Json.parseToJsonElement(
            """{"header":{"musicResponsiveHeaderRenderer":{"straplineTextOne":{"runs":[{"text":"Some Show"}]}}},
            "contents":{"musicShelfRenderer":{"contents":[
              {"musicMultiRowListItemRenderer":{"title":{"runs":[{"text":"Episode 1"}]},
                "onTap":{"watchEndpoint":{"videoId":"abcdefghijk"}},
                "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://i/1.jpg","width":320,"height":180}]}}}}},
              {"musicMultiRowListItemRenderer":{"title":{"runs":[{"text":"No video"}]}}}]}}}""",
        )
        val episode = InnertubeParser.collectSongsDeep(page).single()
        assertEquals("abcdefghijk", episode.videoId)
        assertEquals("Episode 1", episode.title)
        assertEquals("Some Show", episode.artist)
        assertEquals("https://i/1.jpg", episode.thumbnailUrl)
    }
}
