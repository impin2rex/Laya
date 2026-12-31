package com.music.laya.data.spotify

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class SpotifyAccountParseTest {
    private fun parse(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test fun profileTakesIdFromUriAndLargestAvatar() {
        val p = parseProfile(parse("""{"data":{"me":{"profile":{"uri":"spotify:user:abc","name":"Rex","username":"abc",
            "avatar":{"sources":[{"url":"s","width":64},{"url":"L","width":300}]}}}}}"""))!!
        assertEquals("abc", p.id); assertEquals("Rex", p.displayName); assertEquals("L", p.imageUrl)
        assertEquals(null, parseProfile(parse("""{"data":{"me":{"profile":{"uri":"spotify:user:x","name":"","avatar":null}}}}"""))!!.imageUrl)
    }

    @Test fun removalTakesEveryMatchingRowLastFirst() {
        val rows = listOf("a", "b", null, "a", "c")
        assertEquals(listOf(3, 0), rowsToRemove(rows, setOf("a")))
        assertEquals(emptyList(), rowsToRemove(rows, setOf("x")))
    }

    @Test fun countryAndSaved() {
        assertEquals("IN", parseCountry(parse("""{"data":{"me":{"account":{"country":"in"}}}}""")))
        assertEquals(true, parseSaved(parse("""{"data":{"lookup":[{"__typename":"Track","data":{"saved":true}}]}}""")))
        assertEquals(null, parseSaved(parse("""{"data":{}}""")))
    }

    @Test fun searchReadsTracks() {
        val songs = parseSearchTracks(parse("""{"data":{"searchV2":{"tracksV2":{"items":[{"item":{"data":{
            "uri":"spotify:track:t1","name":"Song","artists":{"items":[{"profile":{"name":"A"}},{"profile":{"name":"B"}}]},
            "albumOfTrack":{"name":"Al","coverArt":{"sources":[{"url":"https://i/c.jpg"}]}},"duration":{"totalMilliseconds":185000}}}}]}}}}"""))
        assertEquals("t1", songs.single().videoId); assertEquals("A, B", songs.single().artist); assertEquals("3:05", songs.single().durationText)
        assertEquals("https://i/c.jpg", songs.single().thumbnailUrl)
    }

    @Test fun hashesReadQueriesAndMutations() {
        val h = "a".repeat(64); val m = "b".repeat(64)
        assertEquals(mapOf("home" to h, "addToLibrary" to m),
            WebPlayerHashes.parse("""x=new P.l("home","query","$h",null),y=new P.l("addToLibrary","mutation","$m",null)"""))
    }

    @Test
    fun onlySomeoneElsesPlaylistCanBeFollowed() {
        val me = SpotifyProfile(id = "me", displayName = "Me", imageUrl = null)
        val held = listOf(
            SpotifyPlaylist(SpotifyLibrary.LIKED_ID, "Liked Songs", null, null),
            SpotifyPlaylist("mine", "Mine", "Me", null, ownerId = "me"),
            SpotifyPlaylist("theirs", "Theirs", "Them", null, ownerId = "them"),
        )
        fun state(id: String) = spotifyFollowed(SPOTIFY_PAGE_PREFIX + id, held, me)
        assertEquals(false, state("new"))
        assertEquals(true, state("theirs"))
        assertEquals(null, state("mine"))
        assertEquals(null, state(SpotifyLibrary.LIKED_ID))
        assertEquals(null, spotifyFollowed("VLPL1", held, me))
        assertEquals(null, spotifyFollowed(SPOTIFY_PAGE_PREFIX + "new", emptyList(), me))
        assertEquals(null, spotifyFollowed(SPOTIFY_PAGE_PREFIX + "mine", held, null))
    }
}
