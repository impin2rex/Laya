package com.music.laya.data.spotify

import com.music.laya.data.lyrics.param
import com.music.laya.data.model.Song
import com.music.laya.data.sources.TrackMatcher
import com.music.laya.platform.HttpRequest
import com.music.laya.platform.HttpResponse
import com.music.laya.platform.NetHttp
import com.music.laya.platform.ioDispatcher
import io.ktor.http.URLBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import io.ktor.http.encodeURLPathPart
import com.music.laya.platform.currentTimeMillis

/** The signed-in Spotify user, for the account button and for telling which playlists are theirs. */
/** [country] is the account's region (ISO code, e.g. "IN"), when Spotify says. */
@kotlinx.serialization.Serializable
data class SpotifyProfile(val id: String, val displayName: String, val imageUrl: String?, val country: String? = null)

/**
 * The URI a Spotify playlist page stores on each row (in [Song.setVideoId], the per-entry id a playlist removal
 * names), so a row whose YouTube match replaced it can still be taken out of the Spotify playlist.
 */
fun spotifyTrackUri(trackId: String) = "spotify:track:$trackId"

/** A Spotify page's row before its YouTube match arrives — every platform's loader builds the same one. */
fun SpotifyTrack.asPendingSong() = Song(
    videoId = com.music.laya.data.model.SPOTIFY_PENDING_PREFIX + id,
    title = title,
    artist = artist,
    thumbnailUrl = imageUrl,
    durationText = durationMs.takeIf { it > 0 }?.let { "${it / 60000}:${(it / 1000 % 60).toString().padStart(2, '0')}" },
    albumName = album,
    setVideoId = spotifyTrackUri(id),
    localDateAddedSeconds = addedAtSeconds,
)

/**
 * Finds every Spotify row's YouTube Music match, [parallelism] at a time, always taking next whichever unmatched row
 * comes first in [order] — the indices of [tracks] the page shows now, sorted and narrowed by its filter box (see
 * [com.music.laya.data.visibleOrder]). Re-read before each pick, so a page sorted or searched while matching resolves
 * what is on screen first, and only that: rows the filter hides wait until it is cleared. [onMatch] gets each
 * finished row (matched, or marked missing) and returns false once the page has closed; [active] says the same while
 * everything shown is done and the rest are waiting.
 */
/** [this] as a playlist page row: its YouTube Music version to play, or a row saying there is none. */
suspend fun SpotifyTrack.matchedRow(): Song {
    val match = runCatching { SpotifyImporter.matchTrack(this) }.getOrNull()
    // Both keep the uri (so the row can be removed from the playlist) and the added date (so it sorts).
    return match?.copy(
        thumbnailUrl = match.thumbnailUrl ?: imageUrl,
        setVideoId = spotifyTrackUri(id),
        localDateAddedSeconds = addedAtSeconds,
    ) ?: asPendingSong().copy(videoId = com.music.laya.data.model.SPOTIFY_MISSING_PREFIX + id)
}

suspend fun matchSpotifyRows(
    tracks: List<SpotifyTrack>,
    parallelism: Int,
    order: () -> List<Int>,
    active: () -> Boolean = { true },
    onMatch: (SpotifyTrack, Song) -> Boolean,
) = kotlinx.coroutines.coroutineScope {
    val claimed = BooleanArray(tracks.size)
    var claimedCount = 0
    val lock = kotlinx.coroutines.sync.Mutex()
    var current: List<Int>? = null
    var cursor = 0
    // The next index to match; DONE once every row is claimed, WAIT while the rest are hidden by the filter.
    suspend fun pick(): Int = lock.withLock {
        if (claimedCount == tracks.size) return@withLock DONE
        val o = order()
        if (o !== current) { current = o; cursor = 0 }
        while (cursor < o.size && claimed[o[cursor]]) cursor++
        o.getOrNull(cursor)?.also { claimed[it] = true; claimedCount++ } ?: WAIT
    }
    suspend fun next(): Int? {
        while (true) {
            when (val i = pick()) {
                DONE -> return null
                WAIT -> if (active()) kotlinx.coroutines.delay(300) else return null
                else -> return i
            }
        }
    }
    repeat(parallelism) {
        launch {
            while (true) {
                val track = tracks[next() ?: break]
                val row = track.matchedRow()
                if (!onMatch(track, row)) break
            }
        }
    }
}

/**
 * The Spotify account as the rest of the app sees it: who is signed in, their playlists (cached for the Library and
 * the Add to playlist picker), and the edits Melo offers — add, remove, rename, delete, create. Reads use the same
 * web-player token as [SpotifyLibrary]; writes go to the Web API (api.spotify.com/v1) with that token.
 *
 * Laya's tracks are YouTube's, so adding one to a Spotify playlist first finds its Spotify counterpart with
 * [TrackMatcher], the matcher Laya already uses the other way round.
 */
object SpotifyAccount {
    private val _profile = MutableStateFlow<SpotifyProfile?>(null)
    val profile: StateFlow<SpotifyProfile?> = _profile.asStateFlow()
    private val _playlists = MutableStateFlow<List<SpotifyPlaylist>>(emptyList())
    /** Liked Songs first, then the library's playlists; empty while signed out. */
    val playlists: StateFlow<List<SpotifyPlaylist>> = _playlists.asStateFlow()
    private val _connected = MutableStateFlow(false)
    /** Signed in (a Spotify session is held), whether or not the profile call has succeeded yet. */
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private const val API = "https://api.spotify.com/v1"
    private const val PLAYLIST_SERVICE = "https://spclient.wg.spotify.com/playlist/v2"
    private const val IMAGE_UPLOAD = "https://image-upload.spotify.com/v4/playlist"
    /** playlist4 `Op.Kind` values. */
    private const val ADD = 2
    private const val REM = 3
    /** Rows of a list read to find the ones to delete; ponytail: one read, page it if anyone has more. */
    private const val LIST_READ = 5000
    private const val UPDATE_LIST_ATTRIBUTES = 6
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * Reloads profile and playlists; called by each app when its Spotify sign-in changes. Signed out clears.
     * The last profile seen shows at once from settings; the fresh one replaces it (and the saved copy) when it
     * lands, so a renamed account or new photo still comes through.
     */
    suspend fun refresh(connected: Boolean) {
        if (!connected) return clear()
        _connected.value = true
        if (_profile.value == null) _profile.value = cachedProfile()
        runCatching { me() }.onSuccess { fresh ->
            if (fresh != _profile.value) {
                _profile.value = fresh
                com.music.laya.data.settings.AppSettings.spotifyProfileCache = json.encodeToString(SpotifyProfile.serializer(), fresh)
            }
        }
        runCatching { SpotifyLibrary.playlists() }.onSuccess { _playlists.value = it }
    }

    fun clear() {
        // A sign-out, not a launch that finds nobody signed in: only then does Preview forget.
        if (_connected.value) com.music.laya.data.preview.PreviewReset.signedOut()
        _connected.value = false
        // Signed out, the Spotify rows leave Home; signing back in doesn't bring them back until added again.
        val settings = com.music.laya.data.settings.AppSettings
        val hidden = settings.homeHiddenSections.value
        if (!hidden.containsAll(com.music.laya.data.SPOTIFY_SECTIONS)) {
            settings.setHomeSections(settings.homeSectionOrder.value, hidden + com.music.laya.data.SPOTIFY_SECTIONS)
        }
        _profile.value = null
        settings.spotifyProfileCache = ""
        _playlists.value = emptyList()
        _likedOnSpotify.value = emptySet()
    }

    private fun cachedProfile(): SpotifyProfile? =
        com.music.laya.data.settings.AppSettings.spotifyProfileCache.takeIf { it.isNotBlank() }
            ?.let { runCatching { json.decodeFromString(SpotifyProfile.serializer(), it) }.getOrNull() }

    /** Whether the account may edit [playlist]: its own playlists and Liked Songs. */
    fun owns(playlist: SpotifyPlaylist): Boolean {
        if (playlist.id == SpotifyLibrary.LIKED_ID) return true
        val me = _profile.value ?: return false
        return playlist.ownedBy(me)
    }

    /** [owns] for a page id (`spotify:playlist:…`). */
    fun ownsPage(browseId: String): Boolean =
        browseId.startsWith(SPOTIFY_PAGE_PREFIX) &&
            _playlists.value.firstOrNull { SPOTIFY_PAGE_PREFIX + it.id == browseId }?.let(::owns) == true

    // ── Writes ──────────────────────────────────────────────────────────────

    /**
     * What an add did: how many went in, the titles no Spotify counterpart was found for, and the track uri each
     * matched song went in as (by video id), which is a Spotify page row's per-entry id.
     */
    data class AddResult(val added: Int, val unmatched: List<String>, val uris: Map<String, String> = emptyMap())

    /** Adds [songs] to [playlistId] (or Liked Songs), matching each YouTube track to Spotify's first. */
    suspend fun add(playlistId: String, songs: List<Song>): AddResult = withContext(ioDispatcher) {
        val matched = songs.map { it to spotifyIdOf(it) }
        val ids = matched.mapNotNull { it.second }
        if (playlistId == SpotifyLibrary.LIKED_ID) {
            ids.chunked(50).forEach { setSaved(it, saved = true) }
        } else {
            ids.chunked(100).forEach { chunk ->
                playlistChange(playlistId, op(ADD) {
                    putJsonObject("add") {
                        put("addLast", true)
                        putJsonArray("items") { chunk.forEach { id -> addJsonObject { put("uri", spotifyTrackUri(id)) } } }
                    }
                })
            }
        }
        AddResult(
            ids.size,
            matched.filter { it.second == null }.map { it.first.title },
            matched.mapNotNull { (song, id) -> id?.let { song.videoId to spotifyTrackUri(it) } }.toMap(),
        )
    }

    /** Takes the rows carrying [trackUris] (see [spotifyTrackUri]) out of [playlistId] or Liked Songs. */
    suspend fun remove(playlistId: String, trackUris: List<String>) = withContext(ioDispatcher) {
        if (playlistId == SpotifyLibrary.LIKED_ID) {
            trackUris.map { it.substringAfterLast(':') }.chunked(50).forEach { setSaved(it, saved = false) }
        } else {
            // The web player's way, as every other edit here: the Web API is rate-limited for this token, see [create].
            removeRows("/playlist/${playlistId.encodeURLPathPart()}", trackUris.toSet(), _profile.value?.id)
        }
    }

    suspend fun rename(playlistId: String, name: String) = withContext(ioDispatcher) {
        playlistChange(playlistId, nameOp(name))
        _playlists.value = _playlists.value.map { if (it.id == playlistId) it.copy(name = name) else it }
    }

    /**
     * Spotify has no delete: a playlist is taken out of the library (the rootlist), as the web player does, which for
     * its owner is deleting it. The Web API's unfollow is rate-limited for this token, see [create].
     */
    suspend fun delete(playlistId: String) = withContext(ioDispatcher) {
        val me = _profile.value ?: me().also { _profile.value = it }
        val uri = "spotify:playlist:$playlistId"
        val path = "/user/${me.id.encodeURLPathPart()}/rootlist"
        removeRows(path, setOf(uri), me.id)
        _playlists.value = _playlists.value.filterNot { it.id == playlistId }
    }

    /**
     * Adds someone else's [playlist] to the account's library, or takes it out, as the web player's plus does.
     * [playlists] changes at once and is put back if Spotify refuses.
     */
    suspend fun setFollowed(playlist: SpotifyPlaylist, followed: Boolean): Result<Unit> = withContext(ioDispatcher) {
        // After Liked Songs, as the library lists the newest first.
        fun show(held: Boolean) = _playlists.update { all ->
            val others = all.filterNot { it.id == playlist.id }
            if (held) others.take(1) + playlist + others.drop(1) else others
        }
        show(followed)
        runCatching {
            if (followed) {
                val me = _profile.value ?: me().also { _profile.value = it }
                addToRootlist(me, SPOTIFY_PAGE_PREFIX + playlist.id, public = false)
            } else {
                delete(playlist.id)
            }
        }.onFailure { show(!followed) }
    }

    /** Puts the playlist [uri] at the top of the account's library. */
    private suspend fun addToRootlist(me: SpotifyProfile, uri: String, public: Boolean) =
        listChange("/user/${me.id.encodeURLPathPart()}/rootlist", op(ADD) {
            putJsonObject("add") {
                put("fromIndex", 0)
                putJsonArray("items") {
                    addJsonObject {
                        put("uri", uri)
                        putJsonObject("attributes") { put("timestamp", currentTimeMillis().toString()); put("public", public) }
                    }
                }
            }
        }, me.id)

    /**
     * A new playlist named [name], public or private, with [songs] matched and added and [coverJpeg] (see
     * [setCover]) as its picture. Returns it. A cover Spotify refuses fails the call after the playlist exists, so
     * the caller can say the playlist was made without it.
     */
    suspend fun create(
        name: String,
        public: Boolean = false,
        songs: List<Song> = emptyList(),
        coverJpeg: ByteArray? = null,
    ): SpotifyPlaylist = withContext(ioDispatcher) {
        val me = _profile.value ?: me().also { _profile.value = it }
        // The web player's own way: the public Web API rate-limits the web player's token into uselessness (429).
        val uri = playlistService("POST", "/playlist", buildJsonObject { putJsonArray("ops") { add(nameOp(name)) } })
            .str("uri") ?: error("Spotify did not return the new playlist")
        val id = uri.substringAfterLast(':')
        // The service has been seen to ignore a name sent with the create; setting it again is harmless if it didn't.
        runCatching { playlistChange(id, nameOp(name)) }
        // A playlist belongs to the account once it's in the rootlist (the library), which is also where public lives.
        addToRootlist(me, uri, public)
        val playlist = SpotifyPlaylist(
            id = id,
            name = name,
            owner = me.displayName,
            imageUrl = null,
            ownerId = me.id,
        )
        // After Liked Songs, as the library lists the newest first.
        _playlists.value = _playlists.value.let { it.take(1) + playlist + it.drop(1) }
        if (songs.isNotEmpty()) add(playlist.id, songs)
        coverJpeg?.let { setCover(playlist.id, it) }
        playlist
    }

    /** Spotify's ceiling on a cover upload: the base64 text, not the JPEG, may be at most this many bytes. */
    const val MAX_COVER_BASE64 = 256 * 1024

    /**
     * Sets [playlistId]'s picture to [jpeg] the web player's way (the Web API's upload is rate-limited, see [create]):
     * the bytes go to the image service for an upload token, the playlist registers it for a picture id, and a
     * list-attributes change sets that id. [jpeg] is kept under [MAX_COVER_BASE64], the Web API's limit, to be safe.
     */
    suspend fun setCover(playlistId: String, jpeg: ByteArray) = withContext(ioDispatcher) {
        val token = json.parseToJsonElement(call("POST", IMAGE_UPLOAD, jpeg, "image/jpeg").text()).jsonObject
            .str("uploadToken") ?: error("Spotify gave no upload token")
        // Proto3 JSON's base64 for the image id's bytes: passed through as it came.
        val picture = playlistService(
            "POST",
            "/playlist/${playlistId.encodeURLPathPart()}/register-image",
            buildJsonObject { put("uploadToken", token) },
        ).str("picture") ?: error("Spotify did not register the picture")
        playlistChange(playlistId, op(UPDATE_LIST_ATTRIBUTES) {
            putJsonObject("updateListAttributes") { putJsonObject("newAttributes") { putJsonObject("values") { put("picture", picture) } } }
        })
    }

    // ── Liked Songs sync (AppSettings.spotifyLikeSync) ───────────────────────

    /** What mirroring a heart to Spotify came to: off, done, no Spotify version found, or refused. */
    enum class LikeSync { OFF, SYNCED, NO_MATCH, FAILED }

    /** Spotify ids found per YouTube video id this session; null where nothing matched. */
    private val matched = MutableStateFlow<Map<String, String?>>(emptyMap())
    /** Songs seen by [checkLiked], so a heart tapped later has the title and artist to match on. */
    private val seen = MutableStateFlow<Map<String, Song>>(emptyMap())
    private val _likedOnSpotify = MutableStateFlow<Set<String>>(emptySet())
    /** Video ids Spotify's Liked Songs is known to hold — the desktop's heart reads this; the phones read LikeState. */
    val likedOnSpotify: StateFlow<Set<String>> = _likedOnSpotify.asStateFlow()

    /** Whether a heart goes to Spotify's Liked Songs: like sync on and Spotify connected. */
    val likeSyncOn: Boolean
        get() = com.music.laya.data.settings.AppSettings.spotifyLikeSync.value && _connected.value

    private suspend fun matchedId(song: Song): String? {
        matched.value.let { if (song.videoId in it) return it[song.videoId] }
        return spotifyIdOf(song).also { id -> matched.update { it + (song.videoId to id) } }
    }

    /**
     * Asks whether Spotify's Liked Songs has [song] (the one now playing), and if so shows it liked: the heart is
     * filled when either service has it. A rating already set this session is left alone.
     */
    suspend fun checkLiked(song: Song) = withContext(ioDispatcher) {
        if (!likeSyncOn || song.videoId.isBlank()) return@withContext
        seen.update { it + (song.videoId to song) }
        val id = runCatching { matchedId(song) }.getOrNull() ?: return@withContext
        val liked = runCatching { isSaved(id) }.getOrNull() ?: return@withContext
        _likedOnSpotify.update { if (liked) it + song.videoId else it - song.videoId }
        if (liked) com.music.laya.data.LikeState.rememberStated(song.videoId, com.music.laya.data.model.LikeStatus.LIKE)
    }

    /**
     * Does to Spotify's Liked Songs what the heart just did on YouTube Music. [song] gives the title and artist to
     * match on; without it, one seen by [checkLiked] or YouTube's own entry for [videoId] is used.
     */
    suspend fun syncLike(videoId: String, liked: Boolean, song: Song? = null): LikeSync = withContext(ioDispatcher) {
        if (!likeSyncOn) return@withContext LikeSync.OFF
        val track = song?.takeIf { it.title.isNotBlank() } ?: seen.value[videoId]
            ?: com.music.laya.data.YtMusicRepository.trackLinks(videoId).getOrNull()
            ?: return@withContext LikeSync.FAILED
        val id = runCatching { matchedId(track) }.getOrElse { return@withContext LikeSync.FAILED }
            ?: return@withContext if (liked) LikeSync.NO_MATCH else LikeSync.SYNCED
        runCatching { setSaved(listOf(id), saved = liked) }.fold(
            onSuccess = {
                _likedOnSpotify.update { if (liked) it + videoId else it - videoId }
                LikeSync.SYNCED
            },
            onFailure = { LikeSync.FAILED },
        )
    }

    // ── Reading ─────────────────────────────────────────────────────────────

    // The web player's own queries come first: the public Web API (api.spotify.com) often refuses the web
    // player's token, which left the profile, its photo and country, and the Liked Songs sync all missing.
    private val PROFILE = SpotifyLibrary.Op("profileAttributes", "08ffb4730af3746e04a8301396f20875dbbce10c75243803091a9274eacc8ac0")
    private val ACCOUNT = SpotifyLibrary.Op("accountAttributes", "be4ce359daee01463ddb8e77536220e108e3d28105e12199f244d7a5954e9d14")
    private val SAVE = SpotifyLibrary.Op("addToLibrary", "896ebcb47815681340860d121cb5d494e157e2a78d3950385cd54e0393c67148")
    private val UNSAVE = SpotifyLibrary.Op("removeFromLibrary", "896ebcb47815681340860d121cb5d494e157e2a78d3950385cd54e0393c67148")
    private val IN_LIBRARY = SpotifyLibrary.Op("areEntitiesInLibrary", "134337999233cc6fdd6b1e6dbf94841409f04a946c5c7b744b09ba0dfe5a85ed")
    private val SEARCH = SpotifyLibrary.Op("searchTracks", "b02683192a98dde7966b5e6655a79eeb62713eab703eda9902c932818dd52751")

    private suspend fun me(): SpotifyProfile = withContext(ioDispatcher) {
        runCatching {
            val profile = parseProfile(SpotifyLibrary.query(PROFILE, buildJsonObject {}))
                ?: error("Spotify profile was empty")
            val country = runCatching { parseCountry(SpotifyLibrary.query(ACCOUNT, buildJsonObject {})) }.getOrNull()
            profile.copy(country = country)
        }.getOrElse { webApiMe() }
    }

    private suspend fun webApiMe(): SpotifyProfile {
        val root = json.parseToJsonElement(call("GET", "$API/me", null).text()).jsonObject
        return SpotifyProfile(
            id = root.str("id") ?: error("Spotify profile had no id"),
            displayName = root.str("display_name")?.takeIf { it.isNotBlank() } ?: root.str("id").orEmpty(),
            imageUrl = root["images"]?.jsonArray?.map { it.jsonObject }?.maxByOrNull { it.int("width") ?: 0 }?.str("url"),
            country = root.str("country")?.takeIf { it.length == 2 }?.uppercase(),
        )
    }

    /** Saves [ids] to, or takes them out of, Liked Songs. */
    private suspend fun setSaved(ids: List<String>, saved: Boolean) {
        runCatching {
            SpotifyLibrary.query(
                if (saved) SAVE else UNSAVE,
                buildJsonObject { putJsonArray("libraryItemUris") { ids.forEach { add(spotifyTrackUri(it)) } } },
            )
        }.getOrElse {
            call(if (saved) "PUT" else "DELETE", "$API/me/tracks", buildJsonObject { putJsonArray("ids") { ids.forEach(::add) } })
        }
    }

    /** Whether Liked Songs holds track [id]. */
    private suspend fun isSaved(id: String): Boolean =
        runCatching {
            parseSaved(SpotifyLibrary.query(IN_LIBRARY, buildJsonObject { putJsonArray("uris") { add(spotifyTrackUri(id)) } }))
                ?: error("no answer")
        }.getOrElse {
            json.parseToJsonElement(call("GET", "$API/me/tracks/contains?ids=$id", null).text())
                .jsonArray.firstOrNull()?.jsonPrimitive?.contentOrNull == "true"
        }

    /**
     * The Spotify id of [song]: the one a Spotify page row already carries, else the best of a Spotify search
     * by [TrackMatcher] — null when nothing there is genuinely the same recording.
     */
    private suspend fun spotifyIdOf(song: Song): String? {
        song.setVideoId?.takeIf { it.startsWith("spotify:track:") }?.let { return it.substringAfterLast(':') }
        val target = TrackMatcher.targetOf(song)
        var failure: Throwable? = null
        for (query in TrackMatcher.queries(target)) {
            val candidates = runCatching { searchTracks(query) }.onFailure { failure = it }.getOrNull().orEmpty()
            TrackMatcher.best(candidates, target)?.let { return it.videoId }
        }
        // A search that failed (offline, 429, an expired token) isn't Spotify lacking the song: it throws, so the
        // caller says it failed and [matchedId] doesn't remember "no match" for the rest of the session.
        failure?.let { throw it }
        return null
    }

    /** Spotify's own tracks for [query], to pick from for a Spotify playlist. */
    suspend fun search(query: String): List<SpotifyTrack> = withContext(ioDispatcher) {
        searchTracks(query).map {
            val ms = it.durationText?.split(':')?.mapNotNull(String::toIntOrNull)
                ?.takeIf { p -> p.size == 2 }?.let { (m, sec) -> (m * 60 + sec) * 1000 } ?: 0
            SpotifyTrack(it.videoId, it.title, it.artist, it.albumName, ms, it.thumbnailUrl)
        }
    }

    /** Spotify tracks for [query], each as a Song whose videoId is the Spotify track id; empty only when Spotify answered. */
    private suspend fun searchTracks(query: String): List<Song> {
        val graph = runCatching { graphSearch(query) }
        graph.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        return runCatching { webApiSearch(query) }.getOrElse { if (graph.isSuccess) emptyList() else throw it }
    }

    private suspend fun graphSearch(query: String): List<Song> =
        parseSearchTracks(
            SpotifyLibrary.query(SEARCH, buildJsonObject {
                put("searchTerm", query)
                put("offset", 0)
                put("limit", 10)
                put("numberOfTopResults", 20)
                put("includeAudiobooks", false)
                put("includePreReleases", false)
                put("includeAlbumPreReleases", false)
                put("includeAuthors", false)
                put("includeEpisodeContentRatingsV2", false)
            }),
        )

    private suspend fun webApiSearch(query: String): List<Song> {
        val url = URLBuilder("$API/search").apply {
            param("q", query)
            param("type", "track")
            param("limit", "10")
        }.buildString()
        return json.parseToJsonElement(call("GET", url, null).text()).jsonObject["tracks"]?.jsonObject?.get("items")?.jsonArray
            .orEmpty().mapNotNull { element ->
                val t = element.jsonObject
                val id = t.str("id") ?: return@mapNotNull null
                spotifySong(id, t.str("name").orEmpty(), t["artists"]?.jsonArray?.mapNotNull { it.jsonObject.str("name") }.orEmpty(), t.int("duration_ms") ?: 0, t["album"]?.jsonObject?.str("name"),
                    t["album"]?.jsonObject?.get("images")?.jsonArray?.firstOrNull()?.jsonObject?.str("url"))
            }
    }

    // ── The web player's playlist service (spclient) ─────────────────────────
    // JSON forms of Spotify's playlist4 protobufs, as open.spotify.com sends them. Undocumented: Spotify may change it.

    private suspend fun playlistService(method: String, path: String, body: JsonObject?): JsonObject {
        val text = call(method, PLAYLIST_SERVICE + path, body).text()
        return if (text.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(text).jsonObject
    }

    /** Applies [op] to the list at [path] on top of its current revision; a clash with another edit is retried once. */
    private suspend fun listChange(path: String, op: JsonObject, user: String? = null) {
        repeat(2) { attempt ->
            val revision = playlistService("GET", "$path?decorate=revision&length=0", null).str("revision")
            val sent = runCatching {
                playlistService("POST", "$path/changes", buildJsonObject {
                    revision?.let { put("baseRevision", it) }
                    putJsonArray("deltas") {
                        addJsonObject {
                            putJsonArray("ops") { add(op) }
                            putJsonObject("info") {
                                user?.let { put("user", it) }
                                put("timestamp", currentTimeMillis().toString())
                            }
                        }
                    }
                    put("wantResultingRevisions", false)
                    put("wantSyncResult", false)
                })
            }
            if (sent.isSuccess) return
            val conflict = sent.exceptionOrNull()?.message?.contains("(409)") == true
            if (!conflict || attempt == 1) throw sent.exceptionOrNull()!!
        }
    }

    /** Takes every row carrying one of [uris] out of the list at [path]. */
    private suspend fun removeRows(path: String, uris: Set<String>, user: String?) {
        // A REM names its row by position, so the positions and the revision come from the same read.
        val page = playlistService("GET", "$path?decorate=revision&from=0&length=$LIST_READ", null)
        val rows = page["contents"]?.jsonObject?.get("items")?.jsonArray?.map { it.jsonObject.str("uri") }.orEmpty()
        val gone = rowsToRemove(rows, uris).ifEmpty { error("That isn't in the Spotify list any more") }
        playlistService("POST", "$path/changes", buildJsonObject {
            page.str("revision")?.let { put("baseRevision", it) }
            putJsonArray("deltas") {
                addJsonObject {
                    putJsonArray("ops") {
                        gone.forEach { at ->
                            add(op(REM) {
                                putJsonObject("rem") {
                                    put("fromIndex", at)
                                    put("length", 1)
                                    putJsonArray("items") { addJsonObject { put("uri", rows[at]) } }
                                }
                            })
                        }
                    }
                    putJsonObject("info") {
                        user?.let { put("user", it) }
                        put("timestamp", currentTimeMillis().toString())
                    }
                }
            }
            put("wantResultingRevisions", false)
            put("wantSyncResult", false)
        })
    }

    private suspend fun playlistChange(playlistId: String, op: JsonObject) =
        listChange("/playlist/${playlistId.encodeURLPathPart()}", op, _profile.value?.id)

    private fun op(kind: Int, body: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        buildJsonObject { put("kind", kind); body() }

    private fun nameOp(name: String) = op(UPDATE_LIST_ATTRIBUTES) {
        putJsonObject("updateListAttributes") { putJsonObject("newAttributes") { putJsonObject("values") { put("name", name) } } }
    }

    private suspend fun call(method: String, url: String, body: JsonObject?): HttpResponse =
        call(method, url, body?.toString()?.encodeToByteArray(), body?.let { "application/json" })

    private suspend fun call(method: String, url: String, body: ByteArray?, contentType: String?): HttpResponse {
        // The web player's full header set: with the bearer alone (no Client-Token) Spotify answers every call 429.
        val response = NetHttp.execute(
            HttpRequest(url = url, method = method, headers = SpotifyLibrary.authHeaders(), body = body, contentType = contentType),
        )
        if (!response.isSuccessful) {
            throw IllegalStateException("Spotify refused the change (${response.code}): ${response.text().take(300)}")
        }
        return response
    }
}

/**
 * Whether the Spotify playlist page [browseId] is in the library's [playlists], or null where that isn't the listener's
 * to change with one tap: not a Spotify playlist, Liked Songs, the library not loaded (or signed out), or [me]'s own
 * playlist, which taking out of the library would delete.
 */
fun spotifyFollowed(browseId: String, playlists: List<SpotifyPlaylist>, me: SpotifyProfile?): Boolean? {
    if (!browseId.startsWith(SPOTIFY_PAGE_PREFIX) || playlists.isEmpty() || me == null) return null
    val id = browseId.removePrefix(SPOTIFY_PAGE_PREFIX)
    if (id == SpotifyLibrary.LIKED_ID) return null
    val held = playlists.firstOrNull { it.id == id } ?: return false
    return if (held.ownedBy(me)) null else true
}

private fun SpotifyPlaylist.ownedBy(me: SpotifyProfile): Boolean =
    ownerId?.let { it == me.id } ?: (owner == me.displayName)

/** A Spotify playlist page as its library entry; the owner is filled in by the next [SpotifyAccount.refresh]. */
fun com.music.laya.data.model.DetailPage.asSpotifyPlaylist() =
    SpotifyPlaylist(browseId.removePrefix(SPOTIFY_PAGE_PREFIX), title, owner = null, imageUrl = thumbnailUrl)

/** Where [uris] sit in [rows], last first: rows go one at a time, and each removal shifts the ones after it. */
internal fun rowsToRemove(rows: List<String?>, uris: Set<String>): List<Int> =
    rows.indices.filter { rows[it] in uris }.reversed()

private fun JsonObject.str(key: String): String? =
    this[key]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonPrimitive?.contentOrNull

private fun JsonObject.int(key: String): Int? =
    this[key]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonPrimitive?.intOrNull

private const val DONE = -1
private const val WAIT = -2

private fun spotifySong(id: String, title: String, artists: List<String>, ms: Int, album: String?, image: String? = null) = Song(
    videoId = id,
    title = title,
    artist = artists.joinToString(", "),
    thumbnailUrl = image,
    durationText = ms.takeIf { it > 0 }?.let { "${it / 60000}:${(it / 1000 % 60).toString().padStart(2, '0')}" },
    albumName = album,
)

private fun JsonObject.child(key: String): JsonObject? = this[key] as? JsonObject

/** `profileAttributes`: the account's id (from its uri), name and largest avatar. */
internal fun parseProfile(root: JsonObject): SpotifyProfile? {
    val profile = root.child("data")?.child("me")?.child("profile") ?: return null
    val id = profile.str("uri")?.substringAfterLast(':') ?: profile.str("username") ?: return null
    val avatar = (profile.child("avatar")?.get("sources") as? kotlinx.serialization.json.JsonArray)
        ?.mapNotNull { it as? JsonObject }?.maxByOrNull { it.int("width") ?: 0 }?.str("url")
    return SpotifyProfile(id = id, displayName = profile.str("name")?.takeIf { it.isNotBlank() } ?: id, imageUrl = avatar)
}

/** `accountAttributes`: the account's country. */
internal fun parseCountry(root: JsonObject): String? =
    root.child("data")?.child("me")?.child("account")?.str("country")?.takeIf { it.length == 2 }?.uppercase()

/** `areEntitiesInLibrary` for one uri: its `saved` flag, wherever the answer nests it. */
internal fun parseSaved(root: JsonObject): Boolean? {
    fun find(node: kotlinx.serialization.json.JsonElement): Boolean? = when (node) {
        is JsonObject -> (node["saved"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
            ?: node.values.firstNotNullOfOrNull(::find)
        is kotlinx.serialization.json.JsonArray -> node.firstNotNullOfOrNull(::find)
        else -> null
    }
    return root["data"]?.let(::find)
}

/** `searchTracks`: `searchV2.tracksV2.items[].item.data`, each a track. */
internal fun parseSearchTracks(root: JsonObject): List<Song> {
    val items = root.child("data")?.child("searchV2")?.child("tracksV2")?.get("items") as? kotlinx.serialization.json.JsonArray
    return items.orEmpty().mapNotNull { element ->
        val wrapper = (element as? JsonObject)?.child("item") ?: element as? JsonObject ?: return@mapNotNull null
        val t = wrapper.child("data") ?: wrapper
        val id = t.str("uri")?.takeIf { it.startsWith("spotify:track:") }?.substringAfterLast(':') ?: return@mapNotNull null
        val artists = (t.child("artists")?.get("items") as? kotlinx.serialization.json.JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.child("profile")?.str("name") }
        spotifySong(
            id,
            t.str("name").orEmpty(),
            artists,
            t.child("duration")?.int("totalMilliseconds") ?: 0,
            t.child("albumOfTrack")?.str("name"),
            ((t.child("albumOfTrack")?.child("coverArt")?.get("sources") as? kotlinx.serialization.json.JsonArray)
                ?.firstOrNull() as? JsonObject)?.str("url"),
        )
    }
}
