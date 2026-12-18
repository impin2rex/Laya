package com.music.laya.ui.screens

import com.music.laya.data.YtMusicRepository
import com.music.laya.data.innertube.InnertubeParser
import com.music.laya.data.model.MoodGenre
import com.music.laya.data.model.SPOTIFY_PENDING_PREFIX
import com.music.laya.data.model.Song
import com.music.laya.data.spotify.SpotifyAccount
import com.music.laya.data.spotify.SpotifyCharts
import com.music.laya.data.spotify.SpotifyImporter
import com.music.laya.data.spotify.SpotifyLibrary
import com.music.laya.data.spotify.SpotifyTrack
import com.music.laya.data.spotify.asPendingSong
import com.music.laya.platform.systemTimeZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.music.laya.data.preview.PreviewReset
import com.music.laya.platform.currentTimeMillis
import okio.FileSystem
import kotlin.math.ln

/** Where a preview song came from; [PreviewTaste] learns which of them this listener stays for. */
internal enum class PreviewSource {
    RADIO, NEW, FOR_YOU, GENRE, CHART, MIX;

    /** Lanes from outside the listener's own replays, the ones a lane change explores ([PreviewTaste.pace]). */
    val explores get() = this == GENRE || this == CHART || this == MIX
}

/**
 * What Preview draws on besides radio, each read once per session, one page at a time.
 *
 * - [playlistSeeds]: songs sampled from the listener's own playlists and liked songs, on YouTube and
 *   on Spotify, so the preview starts from the whole of their taste (every language and mood they keep)
 *   rather than from what they happened to replay this month.
 * - [newReleases]: YouTube's new releases and, signed in to Spotify, the listener's Release Radar.
 * - [forYou]: Spotify's own picks for the account: Discover Weekly and the Daily Mixes, dealt for
 *   the time of day.
 * - [genre]: one of YouTube's genre and mood categories (Explore's: Punjabi, Tamil, K-Pop, Rock, Chill…)
 *   at a time, a playlist of it: the lanes outside the listener's own taste that keep the reel varied.
 * - [charts]: the Spotify charts Home shows, Top 50 Global and the listener's country's.
 * - [youtubeMixes]: YouTube Music's Discover Mix and New Release Mix for the account: its own picks of
 *   what the listener hasn't heard yet.
 *
 * Spotify songs come back unmatched ([SPOTIFY_PENDING_PREFIX]); [resolve] finds their YouTube
 * song, a search each, only once one is about to be shown.
 */
internal object PreviewSources {
    /** Per service; ponytail: a library past this is read in part, rotate which part if anyone has more. */
    private const val MAX_PLAYLISTS = 60
    private const val SEEDS_PER_PLAYLIST = 10
    private const val ARTISTS_KEPT = 400
    private const val ARTIST_MAX = 2.0
    private const val PROFILE_MAX_AGE = 24 * 60 * 60 * 1000L
    private const val NEW_ALBUMS_OPENED = 6

    private val spotify get() = SpotifyAccount.connected.value

    /**
     * The listener's taste read off every playlist they keep, on YouTube (liked songs, their own and
     * saved playlists) and on Spotify (Liked Songs and the library): which artists they keep and how
     * widely, every song kept (to leave out of the reel: no discovery), and a few songs of each
     * playlist to seed radio from, so every playlist leads the reel to music like it.
     *
     * Read a page per playlist, three at a time, at most once a day ([PROFILE_MAX_AGE]); kept in a
     * file in between, so most opens read nothing. Signed out of both: the last profile, or none.
     */
    internal class Profile(
        val builtAt: Long,
        /** Lead artist → how widely kept, 0 to [ARTIST_MAX]: in many playlists counts more than many times in one. */
        val artists: Map<String, Double>,
        /** [PreviewTaste.songKey]'s hash of every song in every playlist. */
        val known: Set<Int>,
        /** Up to [SEEDS_PER_PLAYLIST] songs of each playlist. */
        val playlists: List<List<Song>>,
    ) {
        /** One song of each playlist in turn, playlists and songs in a new order each session. */
        fun seeds(): List<Song> = interleave(*playlists.shuffled().map { it.shuffled() }.toTypedArray())
    }

    suspend fun profile(): Profile? {
        val cached = runCatching { readProfile() }.getOrNull()
        if (cached != null && currentTimeMillis() - cached.builtAt < PROFILE_MAX_AGE) return cached
        return runCatching { buildProfile() }.getOrNull()?.also { runCatching { writeProfile(it) } } ?: cached
    }

    private suspend fun buildProfile(): Profile = coroutineScope {
        val gate = Semaphore(3)
        val youtube = async {
            val ids = (
                YtMusicRepository.libraryPlaylists().getOrNull().orEmpty().mapNotNull { it.browseId } +
                    YtMusicRepository.userPlaylists().getOrNull().orEmpty().map { "VL" + it.playlistId }
                ).distinct().take(MAX_PLAYLISTS)
            ids.map { id -> async { gate.withPermit { YtMusicRepository.browseSongs(id).getOrNull()?.songs.orEmpty() } } }.awaitAll()
        }
        val fromSpotify = async {
            if (!spotify) return@async emptyList()
            SpotifyAccount.playlists.value.take(MAX_PLAYLISTS).map { p -> async { gate.withPermit { spotifyTracks(p.id) } } }.awaitAll()
        }
        val lists = (youtube.await() + fromSpotify.await()).filter { it.isNotEmpty() }
        check(lists.isNotEmpty()) { "no playlists" }
        val spread = HashMap<String, Double>()
        for (list in lists) {
            list.groupingBy { PreviewTaste.artistKey(it) }.eachCount().forEach { (artist, times) ->
                if (artist.isNotEmpty()) spread[artist] = (spread[artist] ?: 0.0) + 1 + 0.2 * (times - 1)
            }
        }
        Profile(
            builtAt = currentTimeMillis(),
            artists = spread.entries.sortedByDescending { it.value }.take(ARTISTS_KEPT)
                .associate { it.key to minOf(ARTIST_MAX, ln(1 + it.value)) },
            known = lists.flatten().mapTo(HashSet()) { PreviewTaste.songKey(it).hashCode() },
            playlists = lists.map { it.shuffled().take(SEEDS_PER_PLAYLIST) },
        )
    }

    private val profileFile get() = PreviewReset.profileFile

    // Lines: built-at; "A<TAB>artist<TAB>weight×100"; "K<TAB>hash,hash…"; "P" opening each playlist, then its "S<TAB>id<TAB>title<TAB>artist<TAB>art".
    internal fun writeProfile(profile: Profile) {
        val file = profileFile ?: return
        fun clean(text: String?) = text.orEmpty().replace('\t', ' ').replace('\n', ' ')
        FileSystem.SYSTEM.write(file) {
            writeUtf8("${profile.builtAt}\n")
            profile.artists.forEach { (artist, w) -> writeUtf8("A\t${clean(artist)}\t${(w * 100).toInt()}\n") }
            writeUtf8("K\t${profile.known.joinToString(",")}\n")
            profile.playlists.forEach { list ->
                writeUtf8("P\n")
                list.forEach { writeUtf8("S\t${clean(it.videoId)}\t${clean(it.title)}\t${clean(it.artist)}\t${clean(it.thumbnailUrl)}\n") }
            }
        }
    }

    internal fun readProfile(): Profile? {
        val file = profileFile?.takeIf { FileSystem.SYSTEM.exists(it) } ?: return null
        val lines = FileSystem.SYSTEM.read(file) { readUtf8() }.lines()
        val artists = HashMap<String, Double>()
        var known = emptySet<Int>()
        val playlists = ArrayList<MutableList<Song>>()
        for (line in lines.drop(1)) {
            val f = line.split('\t')
            when (f[0]) {
                "A" -> f.getOrNull(2)?.toIntOrNull()?.let { artists[f[1]] = it / 100.0 }
                "K" -> known = f.getOrNull(1).orEmpty().split(',').mapNotNullTo(HashSet()) { it.toIntOrNull() }
                "P" -> playlists.add(ArrayList())
                "S" -> if (f.size >= 4) playlists.lastOrNull()?.add(Song(f[1], f[2], f[3], f.getOrNull(4)?.ifEmpty { null }))
            }
        }
        return Profile(lines.first().toLongOrNull() ?: return null, artists, known, playlists)
    }

    suspend fun newReleases(): List<Song> = coroutineScope {
        val youtube = async {
            val items = YtMusicRepository.homeSupplement("FEmusic_new_releases").getOrNull().orEmpty().flatMap { it.items }
            // New videos are songs already; a new single or album is opened for its first track.
            val videos = items.mapNotNull { item ->
                item.videoId?.let { Song(it, item.title, InnertubeParser.artistFromSubtitle(item.subtitle), item.thumbnailUrl) }
            }
            val releases = items.filter { it.videoId == null && it.browseId?.startsWith("MPRE") == true }
                .shuffled().take(NEW_ALBUMS_OPENED)
                .map { item -> async { YtMusicRepository.browseSongs(item.browseId!!).getOrNull()?.songs?.firstOrNull() } }
                .awaitAll().filterNotNull()
            videos + releases
        }
        val radar = async { spotifyMix { it.contains("release radar", ignoreCase = true) } }
        interleave(radar.await(), youtube.await())
    }

    suspend fun forYou(): List<Song> =
        spotifyMix { name -> FOR_YOU.any { name.contains(it, ignoreCase = true) } }

    /** Home's Spotify charts (Top 50 Global and the country's, [SpotifyCharts.ids]), each a lane of its own. */
    suspend fun charts(): List<Pair<String, List<Song>>> = coroutineScope {
        if (!spotify) return@coroutineScope emptyList()
        SpotifyCharts.ids(SpotifyAccount.profile.value?.country).map { id -> async { "chart:$id" to spotifyTracks(id) } }
            .awaitAll().filter { it.second.isNotEmpty() }
    }

    /** YouTube Music's Discover Mix and New Release Mix, each a lane of its own; none signed out. */
    suspend fun youtubeMixes(): List<Pair<String, List<Song>>> = coroutineScope {
        YtMusicRepository.mixedForYouKeyed().getOrNull().orEmpty()
            .filter { mix -> YOUTUBE_MIXES.any { mix.englishTitle.contains(it, ignoreCase = true) } && mix.item.browseId != null }
            .map { mix -> async { "mix:${mix.englishTitle}" to YtMusicRepository.browseSongs(mix.item.browseId!!).getOrNull()?.songs.orEmpty() } }
            .awaitAll().filter { it.second.isNotEmpty() }
    }

    private val YOUTUBE_MIXES = listOf("discover mix", "new release mix")

    /** Explore's categories, shuffled once, taken in turn and put back at the end. */
    private var categories: ArrayDeque<MoodGenre>? = null

    /** The regional languages the listener's own songs are in ([languagesOf]): their genres come up every other time. */
    @kotlin.concurrent.Volatile
    var languages: Set<String> = emptySet()
    private var genreTurn = 0

    /**
     * One category's title and the songs of one of its playlists, in the playlist's order; null when Explore can't
     * be read. Every other time, a category in one of the listener's [languages] (Bengali, Punjabi…) when there is
     * one; else the next in a shuffled turn. Three categories tried at most, so an empty one costs a little and no more.
     */
    suspend fun genre(): Pair<String, List<Song>>? {
        val queue = categories ?: YtMusicRepository.moodAndGenres().getOrNull().orEmpty()
            .flatMap { it.items }.distinctBy { it.title }.shuffled()
            .takeIf { it.isNotEmpty() }?.let(::ArrayDeque)?.also { categories = it } ?: return null
        repeat(3) {
            val own = if (genreTurn++ % 2 == 0) queue.indexOfFirst { c -> languages.any { c.title.contains(it, ignoreCase = true) } } else -1
            val category = queue.removeAt(own.coerceAtLeast(0)).also(queue::addLast)
            val playlist = YtMusicRepository.moodGenreShelves(category.browseId, category.params).getOrNull().orEmpty()
                .flatMap { it.items }.filter { it.browseId != null && it.videoId == null }.randomOrNull() ?: return@repeat
            val songs = YtMusicRepository.browseSongs(playlist.browseId!!).getOrNull()?.songs.orEmpty()
            if (songs.isNotEmpty()) return category.title to songs
        }
        return null
    }

    /**
     * The regional languages [songs] are written in, by script, as Explore names their genres: a song titled in
     * Bengali script says "bengali". Hindi's Devanagari is left out, as the listener's main lane already; a song
     * titled in Latin letters says nothing, whatever its language.
     */
    fun languagesOf(songs: List<Song>): Set<String> = songs.asSequence()
        .flatMap { (it.title + it.artist).asSequence() }
        .mapNotNull { c -> SCRIPTS.firstOrNull { c.code in it.first }?.second }
        .flatten().toSet()

    private val SCRIPTS = listOf(
        0x0980..0x09FF to listOf("bengali", "bangla"),
        0x0A00..0x0A7F to listOf("punjabi"),
        0x0A80..0x0AFF to listOf("gujarati"),
        0x0B00..0x0B7F to listOf("odia"),
        0x0B80..0x0BFF to listOf("tamil"),
        0x0C00..0x0C7F to listOf("telugu"),
        0x0C80..0x0CFF to listOf("kannada"),
        0x0D00..0x0D7F to listOf("malayalam"),
    )

    /** [song] with a YouTube id: itself, or its Spotify row's match. Null when nothing matches. */
    suspend fun resolve(song: Song): Song? {
        if (!song.videoId.startsWith(SPOTIFY_PENDING_PREFIX)) return song
        val track = SpotifyTrack(song.videoId.removePrefix(SPOTIFY_PENDING_PREFIX), song.title, song.artist, song.albumName, 0, song.thumbnailUrl)
        return runCatching { SpotifyImporter.matchTrack(track) }.getOrNull()
    }

    private val FOR_YOU = listOf("discover weekly", "daily mix", "on repeat", "repeat rewind")

    /** The first page of every playlist on the account's Spotify Home whose name [wanted] picks. */
    private suspend fun spotifyMix(wanted: (String) -> Boolean): List<Song> = coroutineScope {
        if (!spotify) return@coroutineScope emptyList()
        val playlists = runCatching { SpotifyLibrary.home(systemTimeZoneId()) }.getOrNull().orEmpty()
            .flatMap { it.second }.filter { wanted(it.name) }.distinctBy { it.id }
        playlists.map { async { spotifyTracks(it.id) } }.awaitAll()
            .let { lists -> interleave(*lists.map { it.shuffled() }.toTypedArray()) }
    }

    private suspend fun spotifyTracks(id: String): List<Song> =
        runCatching { SpotifyLibrary.tracks(id, maxPages = 1) }.getOrNull().orEmpty().map { it.asPendingSong() }

    /** One from each list in turn: a, x, b, y, c… */
    fun <T> interleave(vararg lists: List<T>): List<T> {
        val out = ArrayList<T>(lists.sumOf { it.size })
        var i = 0
        while (lists.any { i < it.size }) {
            lists.forEach { if (i < it.size) out += it[i] }
            i++
        }
        return out
    }
}
