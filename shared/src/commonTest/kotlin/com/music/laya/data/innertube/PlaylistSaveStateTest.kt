package com.music.laya.data.innertube

import com.music.laya.data.model.LibraryState
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Reading a playlist header's save control when it isn't drawn as the bookmark button. */
class PlaylistSaveStateTest {
    private fun header(button: String) = Json.parseToJsonElement(
        """{"header":{"musicResponsiveHeaderRenderer":{"buttons":[$button]}}}""",
    )

    private fun menuLike(status: String) = header(
        """{"menuRenderer":{"items":[{"toggleMenuServiceItemRenderer":{"defaultServiceEndpoint":
           {"likeEndpoint":{"status":"$status","target":{"playlistId":"PL1"}}}}}]}}""",
    )

    @Test
    fun readsALikeOnThePlaylistWhateverItsIcon() {
        val button = header(
            """{"toggleButtonRenderer":{"isToggled":true,"defaultIcon":{"iconType":"OTHER"},"defaultServiceEndpoint":
               {"likeEndpoint":{"status":"LIKE","target":{"playlistId":"PL1"}}}}}""",
        )
        assertEquals(LibraryState("PL1", saved = true), InnertubeParser.parseLibraryState(button))
        assertEquals(false, InnertubeParser.parsePlaylistOwned(button))
        assertEquals(LibraryState("PL1", saved = false), InnertubeParser.parseLibraryState(menuLike("LIKE")))
        assertEquals(LibraryState("PL1", saved = true), InnertubeParser.parseLibraryState(menuLike("INDIFFERENT")))
    }

    @Test
    fun onlyASilentHeaderIsUnstated() {
        val silent = header("""{"musicPlayButtonRenderer":{}}""")
        assertTrue(InnertubeParser.playlistUnstated("VLPL1", silent))
        assertFalse(InnertubeParser.playlistUnstated("VLRD1", silent))
        assertFalse(InnertubeParser.playlistUnstated("MPREb1", silent))
        assertFalse(InnertubeParser.playlistUnstated("VLPL1", menuLike("LIKE")))
        val own = header("""{"menuRenderer":{"items":[{"menuNavigationItemRenderer":{"icon":{"iconType":"DELETE"}}}]}}""")
        assertFalse(InnertubeParser.playlistUnstated("VLPL1", own))
        val bookmark = header("""{"toggleButtonRenderer":{"defaultIcon":{"iconType":"BOOKMARK_BORDER"}}}""")
        assertFalse(InnertubeParser.playlistUnstated("VLPL1", bookmark))
    }
}
