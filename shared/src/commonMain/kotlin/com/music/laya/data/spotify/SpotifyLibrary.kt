package com.music.laya.data.spotify

import com.music.laya.platform.HttpRequest
import com.music.laya.platform.NetHttp
import com.music.laya.platform.ioDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.concurrent.Volatile

/** A Spotify playlist's page id in the detail stack: this plus the playlist id (or [SpotifyLibrary.LIKED_ID]). */
const val SPOTIFY_PAGE_PREFIX = "spotify:playlist:"

/**
 * The link Share sends for an album or playlist page: Spotify's own for a Spotify playlist, YouTube Music's
 * otherwise. Null for Spotify's Liked Songs, which has no public link.
 */
fun releaseShareUrl(browseId: String, playlist: Boolean): String? = when {
    browseId.startsWith(SPOTIFY_PAGE_PREFIX) -> browseId.removePrefix(SPOTIFY_PAGE_PREFIX)
        .takeIf { it != SpotifyLibrary.LIKED_ID }?.let { "https://open.spotify.com/playlist/$it" }
    playlist -> "https://music.youtube.com/playlist?list=${browseId.removePrefix("VL")}"
    else -> "https://music.youtube.com/browse/$browseId"
}

data class SpotifyPlaylist(
    val id: String,
    val name: String,
    val owner: String?,
    val imageUrl: String?,
    /** The owner's user id (from `spotify:user:<id>`), to tell the account's own playlists from followed ones. */
    val ownerId: String? = null,
)

data class SpotifyTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Int,
    val imageUrl: String?,
    /** When it was added to the playlist (or liked), so the Date added sort means the date and not the position. */
    val addedAtSeconds: Long? = null,
)

object SpotifyLibrary {
    /** The web player's bearer, and its client token when there is one. */
    class Tokens(val bearer: String, val clientToken: String?)

    /**
     * Where the tokens come from: the phone mints them in a WebView, the desktop in JavaFX's.
     * Null tokens mean signed out or expired.
     */
    fun interface Auth {
        suspend fun tokens(): Tokens?
    }

    /** Installed by each application at start-up; until then every call fails as signed out. */
    @Volatile
    var auth: Auth? = null

    private const val GQL = "https://api-partner.spotify.com/pathfinder/v2/query"


    /**
     * A web-player query: its name and the hash it had when last checked (December 2026). The live hash is read
     * off the web player first (see [WebPlayerHashes]); Spotify rebuilds it often and a stale hash fails.
     */
    internal class Op(val name: String, val fallback: String)
    private val LIBRARY = Op("libraryV3", "83c39c86ce0bd2f045ba068154ef1bf7a75483951fa1c7f1bf28a77b9540f38c")
    private val PLAYLIST = Op("fetchPlaylist", "9d10e82a075b6d371a5a8161fc8b1b802ca55971d52bb79d127a0251a432c57e")
    private val HOME = Op("home", "e8cedfc1aa7cc8bad7a83a3f39456164fbca7eb92dd626640a5910991ec898c0")
    /** The pseudo-playlist id for the Liked Songs collection, which has no playlist uri. */
    const val LIKED_ID = "liked"
    /** Spotify's own Liked Songs artwork, the purple heart; the collection has no cover of its own. */
    private const val LIKED_COVER = "https://misc.scdn.co/liked-songs/liked-songs-640.png"
    private val LIKED = Op("fetchLibraryTracks", "087278b20b743578a6262c2b0b4bcd20d879c503cc359a2285baf083ef944240")
    /** The phone's canvas client sent this one; kept so its requests look unchanged. */
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/122.0.0.0 Safari/537.36"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Every playlist in the library, however many pages it takes. */
    suspend fun playlists(): List<SpotifyPlaylist> = withContext(ioDispatcher) {
        val headers = authHeaders()
        val collected = mutableListOf<SpotifyPlaylist>()
        var offset = 0
        while (true) {
            val (items, total, raw) = playlistPage(headers, offset)
            collected += items
            offset += raw
            if (raw == 0 || offset >= total) break
        }
        // Liked Songs is not a playlist to Spotify's library query, so it is
        // always offered first rather than depending on it turning up there.
        listOf(SpotifyPlaylist(id = LIKED_ID, name = "Liked Songs", owner = null, imageUrl = LIKED_COVER)) + collected
    }

    /**
     * Every track of a playlist, however long. [onPage] gets the running list
     * after each page, so a thousand-song playlist fills in as it loads
     * rather than appearing all at once at the end.
     */
    suspend fun tracks(
        playlistId: String,
        /** Stop after this many pages: Preview reads a playlist's first page and no more. */
        maxPages: Int = Int.MAX_VALUE,
        onPage: (List<SpotifyTrack>) -> Unit = {},
    ): List<SpotifyTrack> = withContext(ioDispatcher) {
        val headers = authHeaders()
        val collected = mutableListOf<SpotifyTrack>()
        var offset = 0
        var pagesLeft = maxPages
        while (true) {
            val (items, total, raw) = if (playlistId == LIKED_ID) {
                likedPage(headers, offset)
            } else {
                trackPage(headers, playlistId, offset)
            }
            collected += items
            offset += raw
            onPage(collected.toList())
            if (raw == 0 || offset >= total) break
            if (--pagesLeft <= 0) break
        }
        collected
    }

    private fun playlistPage(headers: Map<String, String>, offset: Int): Triple<List<SpotifyPlaylist>, Int, Int> {
        val variables = buildJsonObject {
            putJsonArray("filters") { add("Playlists") }
            put("order", null as String?)
            put("textFilter", "")
            putJsonArray("features") {
                add("LIKED_SONGS")
                add("YOUR_EPISODES_V2")
                add("PRERELEASES")
                add("PRERELEASES_V2")
                add("EVENTS")
            }
            put("limit", 50)
            put("offset", offset)
            put("flatten", true)
            put("folderUri", null as String?)
            put("includeFoldersWhenFlattening", true)
        }
        return parsePlaylistPage(gql(LIBRARY, variables, headers))
    }

    private fun trackPage(
        headers: Map<String, String>,
        playlistId: String,
        offset: Int,
    ): Triple<List<SpotifyTrack>, Int, Int> {
        val variables = buildJsonObject {
            put("uri", "spotify:playlist:$playlistId")
            put("offset", offset)
            put("limit", 100)
            put("enableWatchFeedEntrypoint", false)
            put("includeEpisodeContentRatingsV2", false)
            put("includeEpisodeContentRatingsV2", false)
        }
        return parseTrackPage(gql(PLAYLIST, variables, headers))
    }

    /**
     * The playlist's cover at its largest. The library list only carries a
     * thumbnail, which looks soft once it fills a playlist page's header, so
     * the page asks for the real image after it opens.
     */
    suspend fun cover(playlistId: String): String? =
        if (playlistId == LIKED_ID) LIKED_COVER else header(playlistId).second

    /** A playlist's name and full-size cover, from one track's worth of `fetchPlaylist` with the account's token. */
    suspend fun header(playlistId: String): Pair<String?, String?> = withContext(ioDispatcher) {
        val variables = buildJsonObject {
            put("uri", "spotify:playlist:$playlistId")
            put("offset", 0)
            put("limit", 1)
            put("enableWatchFeedEntrypoint", false)
            put("includeEpisodeContentRatingsV2", false)
            put("includeEpisodeContentRatingsV2", false)
        }
        val playlist = gql(PLAYLIST, variables, authHeaders()).obj("data")?.obj("playlistV2")
        playlist?.str("name") to largestSource(playlist?.obj("images"))
    }

    private fun likedPage(headers: Map<String, String>, offset: Int): Triple<List<SpotifyTrack>, Int, Int> {
        val variables = buildJsonObject {
            put("offset", offset)
            put("limit", 100)
        }
        return parseLikedPage(gql(LIKED, variables, headers))
    }

    /**
     * Spotify's own Home for the signed-in account (the web player's `home` query), as titled rows of playlists:
     * Made For You, the daily mixes, Discover Weekly and the like. Albums and artists are left out — Laya opens
     * Spotify playlists only. [hash] is the query's current hash, read off the web player (see SpotifyHomeFeed).
     */
    suspend fun home(timeZone: String): List<Pair<String, List<SpotifyPlaylist>>> = withContext(ioDispatcher) {
        val variables = buildJsonObject {
            put("timeZone", timeZone)
            put("sp_t", "")
            put("facet", "")
            put("sectionItemsLimit", 12)
            put("homeEndUserIntegration", "INTEGRATION_WEB_PLAYER")
            put("includeHomeChapterVideoCards", false)
            put("includeEpisodeContentRatingsV2", false)
        }
        parseHome(gql(HOME, variables, authHeaders()))
    }

    internal suspend fun authHeaders(): Map<String, String> {
        val tokens = auth?.tokens()
            ?: throw IllegalStateException("Spotify sign-in expired")
        return buildMap {
            put("Authorization", "Bearer ${tokens.bearer}")
            put("Accept", "application/json")
            put("app-platform", "WebPlayer")
            put("Origin", "https://open.spotify.com")
            put("Referer", "https://open.spotify.com/")
            put("User-Agent", USER_AGENT)
            tokens.clientToken?.let { put("Client-Token", it) }
        }
    }

    /** Any web-player query or mutation, with the signed-in account's token. */
    internal suspend fun query(op: Op, variables: JsonObject): JsonObject = withContext(ioDispatcher) {
        gql(op, variables, authHeaders())
    }

    /** [op] with its live hash; a failure retries once if the web player has since moved to another hash. */
    private fun gql(op: Op, variables: JsonObject, headers: Map<String, String>): JsonObject {
        val hash = WebPlayerHashes.of(op.name, op.fallback)
        return runCatching { gql(op.name, hash, variables, headers) }.getOrElse { error ->
            val fresh = WebPlayerHashes.of(op.name, op.fallback, refresh = true)
            if (fresh == hash) throw error
            gql(op.name, fresh, variables, headers)
        }
    }

    private fun gql(operation: String, hash: String, variables: JsonObject, headers: Map<String, String>): JsonObject {
        val body = buildJsonObject {
            put("variables", variables)
            put("operationName", operation)
            putJsonObject("extensions") {
                putJsonObject("persistedQuery") {
                    put("version", 1)
                    put("sha256Hash", hash)
                }
            }
        }
        val response = NetHttp.execute(
            HttpRequest(
                url = GQL,
                method = "POST",
                headers = headers,
                body = body.toString().encodeToByteArray(),
                contentType = "application/json; charset=utf-8",
            ),
        )
        val text = response.text()
        if (!response.isSuccessful) {
            throw IllegalStateException("Spotify $operation failed (${response.code})")
        }
        val root = json.parseToJsonElement(text).jsonObject
        val error = root.arr("errors")?.firstOrNull()?.jsonObject?.str("message")
        if (!error.isNullOrBlank()) throw IllegalStateException(error)
        return root
    }
}

/** The playlists kept, the library's total, and how many entries the page held before filtering. */
internal fun parsePlaylistPage(root: JsonObject): Triple<List<SpotifyPlaylist>, Int, Int> {
    val library = root.obj("data")?.obj("me")?.obj("libraryV3")
        ?: throw IllegalStateException("Spotify library response was empty")
    val rawItems = library.arr("items").orEmpty()
    val items = rawItems.mapNotNull { element ->
        // Keyed on the playlist uri rather than the wrapper's type names, which Spotify renames between builds.
        val wrapper = element.jsonObject.obj("item") ?: return@mapNotNull null
        val data = wrapper.obj("data") ?: return@mapNotNull null
        val uri = (wrapper.str("_uri") ?: data.str("uri"))?.takeIf { it.startsWith("spotify:playlist:") }
            ?: return@mapNotNull null
        val name = data.str("name").orEmpty()
        if (name.isBlank()) return@mapNotNull null
        SpotifyPlaylist(
            id = uri.substringAfterLast(":"),
            name = name,
            owner = data.obj("ownerV2")?.obj("data")?.str("name"),
            imageUrl = coverUrl(data.obj("images")),
            ownerId = data.obj("ownerV2")?.obj("data")?.str("uri")?.substringAfterLast(':'),
        )
    }
    return Triple(items, library.int("totalCount") ?: rawItems.size, rawItems.size)
}

/** The tracks kept, the playlist's total, and how many entries the page held before filtering. */
internal fun parseTrackPage(root: JsonObject): Triple<List<SpotifyTrack>, Int, Int> {
    val content = root.obj("data")?.obj("playlistV2")?.obj("content")
        ?: throw IllegalStateException("Spotify playlist response was empty")
    val rawItems = content.arr("items").orEmpty()
    val items = rawItems.mapNotNull { element ->
        val data = element.jsonObject.obj("itemV2")?.obj("data") ?: return@mapNotNull null
        val title = data.str("name").orEmpty()
        if (title.isBlank()) return@mapNotNull null
        val uri = data.str("uri") ?: data.str("_uri") ?: return@mapNotNull null
        val artist = data.obj("artists")?.arr("items").orEmpty().mapNotNull { artist ->
            artist.jsonObject.obj("profile")?.str("name")?.takeIf { it.isNotBlank() }
        }.joinToString(", ")
        val album = data.obj("albumOfTrack")
        SpotifyTrack(
            addedAtSeconds = element.jsonObject.addedAtSeconds(),
            id = uri.substringAfterLast(":"),
            title = title,
            artist = artist,
            album = album?.str("name"),
            durationMs = data.obj("duration")?.int("totalMilliseconds") ?: 0,
            imageUrl = album?.obj("coverArt")?.arr("sources")?.lastUrl(),
        )
    }
    return Triple(items, content.int("totalCount") ?: rawItems.size, rawItems.size)
}

/**
 * The `home` query's sections, each its title and the playlists in it, but for Recents: that is what was played
 * in Spotify's own apps, which stands still for someone who listens in Laya. Read loosely — every playlist found
 * anywhere under a section counts — since only the persisted hash pins the shape, and Spotify rebuilds often.
 */
internal fun parseHome(root: JsonObject): List<Pair<String, List<SpotifyPlaylist>>> {
    val sections = root.obj("data")?.obj("home")?.obj("sectionContainer")?.obj("sections")?.arr("items").orEmpty()
    return sections.mapNotNull { element ->
        val section = element.jsonObject
        val heading = section.obj("data")?.obj("title")
        val title = (heading?.str("transformedLabel") ?: heading?.str("text"))?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        // By type, since the title is in the account's language; by title too, should the type be renamed.
        if (section.obj("data")?.str("__typename").orEmpty().contains("RecentlyPlayed") || title in RECENTS_TITLES) return@mapNotNull null
        val playlists = mutableListOf<SpotifyPlaylist>()
        fun walk(node: kotlinx.serialization.json.JsonElement) {
            when (node) {
                is JsonObject -> {
                    val uri = node.str("uri")
                    val name = node.str("name")
                    if (uri != null && uri.startsWith("spotify:playlist:") && !name.isNullOrBlank()) {
                        playlists += SpotifyPlaylist(
                            id = uri.substringAfterLast(":"),
                            name = name,
                            owner = node.obj("ownerV2")?.obj("data")?.str("name"),
                            imageUrl = largestSource(node.obj("images")),
                        )
                    } else {
                        node.values.forEach(::walk)
                    }
                }
                is JsonArray -> node.forEach(::walk)
                else -> Unit
            }
        }
        section.obj("sectionItems")?.let(::walk)
        playlists.distinctBy { it.id }.takeIf { it.isNotEmpty() }?.let { title to it }
    }
}

private val RECENTS_TITLES = setOf("Recents", "Recently played")

/** The Liked Songs page: `me.library.tracks`, each entry wrapping the track under `track`. */
internal fun parseLikedPage(root: JsonObject): Triple<List<SpotifyTrack>, Int, Int> {
    val tracks = root.obj("data")?.obj("me")?.obj("library")?.obj("tracks")
        ?: throw IllegalStateException("Spotify liked songs response was empty")
    val rawItems = tracks.arr("items").orEmpty()
    val items = rawItems.mapNotNull { element ->
        val wrapper = element.jsonObject.obj("track") ?: return@mapNotNull null
        val data = wrapper.obj("data") ?: return@mapNotNull null
        val title = data.str("name").orEmpty()
        if (title.isBlank()) return@mapNotNull null
        val uri = wrapper.str("_uri") ?: data.str("uri") ?: return@mapNotNull null
        val album = data.obj("albumOfTrack")
        SpotifyTrack(
            addedAtSeconds = element.jsonObject.addedAtSeconds(),
            id = uri.substringAfterLast(":"),
            title = title,
            artist = data.obj("artists")?.arr("items").orEmpty().mapNotNull { artist ->
                artist.jsonObject.obj("profile")?.str("name")?.takeIf { it.isNotBlank() }
            }.joinToString(", "),
            album = album?.str("name"),
            durationMs = (data.obj("trackDuration") ?: data.obj("duration"))?.int("totalMilliseconds") ?: 0,
            imageUrl = album?.obj("coverArt")?.arr("sources")?.lastUrl(),
        )
    }
    return Triple(items, tracks.int("totalCount") ?: rawItems.size, rawItems.size)
}

/**
 * The widest source of an image's first entry. Spotify lists a playlist's
 * sizes in no fixed order — a 60px thumbnail can come last — so the list is
 * read by width rather than by position.
 */
private fun largestSource(images: JsonObject?): String? =
    images?.arr("items")?.firstOrNull()?.jsonObject?.arr("sources")
        ?.mapNotNull { source ->
            val url = source.jsonObject.str("url") ?: return@mapNotNull null
            url to (source.jsonObject.int("width") ?: 0)
        }
        ?.maxByOrNull { it.second }
        ?.first

private fun coverUrl(images: JsonObject?): String? = largestSource(images)

/** An item's `addedAt.isoString`, as epoch seconds. */
private fun JsonObject.addedAtSeconds(): Long? = obj("addedAt")?.str("isoString")
    ?.let { runCatching { kotlin.time.Instant.parse(it).epochSeconds }.getOrNull() }

private fun JsonArray.lastUrl(): String? =
    mapNotNull { it.jsonObject.str("url") }.lastOrNull()

private fun JsonObject.obj(key: String): JsonObject? =
    this[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonObject }.getOrNull() }

private fun JsonObject.arr(key: String): JsonArray? =
    this[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonArray }.getOrNull() }

private fun JsonObject.str(key: String): String? =
    this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull

private fun JsonObject.int(key: String): Int? =
    this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.intOrNull
