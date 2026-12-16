package com.music.laya.ui.screens

import com.music.laya.data.YtMusicRepository
import com.music.laya.data.preview.PreviewClips
import com.music.laya.data.preview.PreviewReset
import com.music.laya.data.settings.AppSettings
import com.music.laya.data.model.HomeShelf
import com.music.laya.data.model.Song
import com.music.laya.data.stats.ListeningStats
import com.music.laya.data.stats.ReplayPeriod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.pow
import kotlin.random.Random

/**
 * Preview's reel, found ahead of time as Muzo warms its own: [warm] starts filling it once
 * Home has shelves, so a tap on Preview opens on a video already chosen rather than on a
 * spinner. It keeps [AHEAD] songs the listener hasn't been shown ready; a song shown once
 * isn't shown again for the next several hundred.
 *
 * Seeded first from the songs just loved (the session's mood), then in turns from the listener's
 * picks in the reel, their YouTube and Spotify playlists, and their most played, drawn weighted
 * by plays; then the reel's own songs; Home's cards last. Each seed's radio joins one pool with
 * new releases and Spotify's picks ([PreviewSources]), ranked by [PreviewTaste.rank]; songs shown
 * on an earlier launch, or already played, never join it.
 */
internal object PreviewFeed {
    /** Unseen songs kept ready: while the screen is shut, and past the one in view while it is open. */
    private const val AHEAD = 6

    /** Unseen songs whose videos are kept on disk ahead of an open: on Wi-Fi, and on mobile data. */
    private const val ON_DISK = 2
    private const val ON_DISK_METERED = 1

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    private val _found = MutableStateFlow(emptyList<PreviewItem>())
    /** Every song found this session, in the order found. */
    val found: StateFlow<List<PreviewItem>> = _found.asStateFlow()

    private val shown = MutableStateFlow(emptySet<String>())

    /** Unseen songs past the one in view while the screen is open; null while it is shut. */
    val ahead = MutableStateFlow<Int?>(null)

    private val _exhausted = MutableStateFlow(false)
    /** Every seed followed and nothing to show: only then does the screen say so. */
    val exhausted: StateFlow<Boolean> = _exhausted.asStateFlow()

    @kotlin.concurrent.Volatile
    private var homeSeeds = emptyList<Song>()

    /** Starts (or keeps) the reel filling; [shelves] are Home's, the last of the seeds. */
    fun warm(shelves: List<HomeShelf>) {
        // Taken off the bar: Preview does nothing at all ([stopPreviewWork]).
        if (!AppSettings.navPreview.value) return
        forgetIfSignedOut()
        if (shelves.isNotEmpty()) homeSeeds = previewSongs(shelves).shuffled()
        if (job?.isActive != true) job = scope.launch { fill() }
        if (filesJob?.isActive != true) filesJob = scope.launch { fetchAhead() }
    }

    private var signOutsSeen = PreviewReset.signOuts.value

    /** An account signed out since the reel last filled: start over, as for someone new. */
    private fun forgetIfSignedOut() {
        val now = PreviewReset.signOuts.value
        if (now == signOutsSeen) return
        signOutsSeen = now
        job?.cancel()
        filesJob?.cancel()
        _found.value = emptyList()
        shown.value = emptySet()
        fetched.clear()
        _exhausted.value = false
        PreviewTaste.forget()
    }

    private var filesJob: Job? = null
    /** Songs whose video has been fetched to disk, or tried: one go each. */
    private val fetched = HashSet<String>()

    /**
     * The next [ON_DISK] unseen songs' videos and clips fetched into files ([PreviewClips]), so the reel
     * opens on a picture already there. Only while Preview is shut: open, its
     * pager readies the next pages itself, and a file fetched then would go unused.
     */
    private suspend fun fetchAhead() {
        // Shut and online only; on mobile data just the first song, the one an open lands on (some
        // 6 MB, kept until it is seen), so the reel opens on its picture there too.
        combine(found, shown, ahead, AppSettings.meteredConnection) { _, _, open, metered ->
            when {
                open != null || metered == null -> 0
                metered -> ON_DISK_METERED
                else -> ON_DISK
            }
        }
            .collect { count ->
                for (item in unseen().take(count)) {
                    val id = item.song.videoId
                    if (!fetched.add(id)) continue
                    // Picture and sound both, so the open neither waits on a stream nor starts silent.
                    val video = PreviewClips.prepare(id, item.video) ?: item.video
                    val preview = PreviewClips.prepareAudio(id, item.preview.clipUrl)?.let { item.preview.copy(clipUrl = it) } ?: item.preview
                    _found.update { all -> all.map { if (it.song.videoId == id) PreviewItem(it.song, video, preview) else it } }
                }
            }
    }

    fun open(shelves: List<HomeShelf>) {
        forgetIfSignedOut()
        ahead.value = unseen().size
        warm(shelves)
    }

    /**
     * Everything stopped and let go, as Preview is taken off the bar: the reel's search, the files
     * fetched ahead, and what it holds in memory. What it has learnt stays saved for when it returns.
     */
    fun stop() {
        job?.cancel()
        filesJob?.cancel()
        _found.value = emptyList()
        shown.value = emptySet()
        fetched.clear()
        _exhausted.value = false
        ahead.value = null
        resume = null
        PreviewTaste.save()
        PreviewTaste.forget()
        PreviewClips.clear()
    }

    /** The song in view when an artist was opened from it: the reel reopens on it, not past it. */
    var resume: PreviewItem? = null

    fun close() {
        ahead.value = null
        PreviewTaste.save()
    }

    fun shown(videoId: String) {
        shown.update { it + videoId }
        PreviewTaste.seen(videoId)
    }

    fun shownIds(): Set<String> = shown.value

    fun unseen(): List<PreviewItem> = found.value.filter { it.song.videoId !in shown.value }

    private suspend fun fill(): Unit = coroutineScope {
        val month = ListeningStats.summary(ReplayPeriod.THIS_MONTH).songs
        val allTime = ListeningStats.summary(ReplayPeriod.ALL_TIME).songs
        val heard = (month + allTime).mapTo(HashSet()) { it.song.videoId }
        val heardKeys = (month + allTime).mapTo(HashSet()) { PreviewTaste.songKey(it.song) }
        val taste = PreviewTaste.memory()
        val seenBefore = taste.seen.toHashSet()
        // Real plays only: a preview heard here adds minutes but never a play, so Preview
        // can't end up seeding itself from its own previews.
        val own = month.filter { it.plays > 0 }.ifEmpty { allTime.filter { it.plays > 0 } }
            .take(PREVIEW_SEEDS * 2)
            // Weighted shuffle (key = u^(1/plays)): the most played lead more often, never always.
            .sortedByDescending { Random.nextDouble().pow(1.0 / it.plays) }
            .map { it.song }
        val picks = taste.picks.map(::idOnly)

        // The other sources, read only once Preview is opened: a listener who never opens it
        // never pays for them. They join the pool as they arrive; radio fills the reel meanwhile.
        val playlistSeeds = MutableStateFlow(emptyList<Song>())
        // Songs already in a playlist are the listener's own, no discovery: radio from them is.
        val playlistKeys = MutableStateFlow(emptySet<Int>())
        val incoming = MutableStateFlow(emptyList<PreviewTaste.Candidate>())
        launch {
            ahead.first { it != null }
            launch {
                val profile = PreviewSources.profile() ?: return@launch
                PreviewTaste.playlistArtists = profile.artists
                playlistKeys.value = profile.known
                playlistSeeds.value = profile.seeds()
            }
            launch { incoming.update { it + runCatching { PreviewSources.newReleases() }.getOrDefault(emptyList()).map { s -> PreviewTaste.Candidate(s, PreviewSource.NEW) } } }
            launch { incoming.update { it + runCatching { PreviewSources.forYou() }.getOrDefault(emptyList()).map { s -> PreviewTaste.Candidate(s, PreviewSource.FOR_YOU) } } }
        }

        val tried = HashSet<String>()
        // Every song on offer not yet shown; a radio song counts how many seeds' radios offered it.
        val pool = HashMap<String, PreviewTaste.Candidate>()
        val taken = HashSet<String>()
        fun fresh(song: Song) = song.videoId !in heard && song.videoId !in seenBefore && !isVariant(song) &&
            PreviewTaste.songKey(song).let { it !in heardKeys && it !in taken && it.hashCode() !in playlistKeys.value } &&
            PreviewTaste.affinity(song) > PreviewTaste.BLOCKED
        while (isActive) {
            // Until fewer than AHEAD unseen are waiting: counted from the song in view while the
            // screen is open, from the whole unseen reel while it is shut.
            combine(found, shown, ahead) { all, seen, open -> open ?: all.count { it.song.videoId !in seen } }
                .first { it < AHEAD }
            incoming.getAndUpdate { emptyList() }.filter { fresh(it.song) }
                .forEach { pool.getOrPut(it.song.videoId) { it }.hits++ }
            // The songs just loved first: the mood of the moment. Then, in turns, the listener's
            // picks from the reel, their playlists and their most played; then where the reel went.
            val seed = (
                PreviewTaste.hot.map(::idOnly).asSequence() +
                    PreviewSources.interleave(picks, playlistSeeds.value, own) +
                    found.value.asReversed().asSequence().map { it.song } + homeSeeds
                ).firstOrNull { it.videoId !in tried }
            if (seed == null && pool.isEmpty()) {
                // Nothing left to follow: until Home brings more, the reel is what it is.
                _exhausted.value = unseen().isEmpty()
                delay(2_000)
                continue
            }
            if (seed != null) {
                tried += seed.videoId
                PreviewSources.resolve(seed)?.let { YtMusicRepository.radio(it.videoId).getOrNull() }.orEmpty()
                    .filter(::fresh)
                    .distinctBy { it.videoId }
                    // Found on the seed's lane: a thread followed from song to song keeps its genre and mood.
                    .forEach { pool.getOrPut(it.videoId) { PreviewTaste.Candidate(it, lane = PreviewTaste.lane(seed.videoId) ?: seed.videoId) }.hits++ }
            }
            val recent = found.value.takeLast(RECENT_ARTISTS).mapTo(HashSet()) { PreviewTaste.artistKey(it.song) }
            val (lane, paced) = PreviewTaste.pace(pool.values, PreviewTaste.run, recent, PER_SEED)
            // Pacing passes over an artist just shown; with nothing else left, take them anyway.
            val batch = paced.ifEmpty { PreviewTaste.pace(pool.values, PreviewTaste.run, emptySet(), PER_SEED).second }
            lane?.let(PreviewTaste::enter)
            batch.forEach { pool.remove(it.song.videoId); taken += PreviewTaste.songKey(it.song) }
            val before = found.value.size
            // Looked up together, joined in the batch's order, so the pace holds on screen.
            batch.map { offered ->
                async {
                    // A Spotify song is matched to its YouTube song only now, about to be shown.
                    val song = PreviewSources.resolve(offered.song)
                        ?.takeIf { it.videoId !in heard && it.videoId !in seenBefore }
                        ?.let { withoutAi(listOf(it)).firstOrNull() } ?: return@async null
                    previewItem(song)?.let { offered to it }
                }
            }.forEach { pending ->
                val (offered, item) = pending.await() ?: return@forEach
                PreviewTaste.cameFrom(item.song.videoId, offered.source, offered.lane)
                _found.update { all -> if (all.any { it.song.videoId == item.song.videoId }) all else all + item }
                _exhausted.value = false
            }
            // Nothing new, or Apple turning lookups away (it allows few a minute): a breath before the next seed.
            if (found.value.size == before) delay(3_000)
        }
    }

    /** A seed known by its id alone: radio needs nothing more. */
    private fun idOnly(videoId: String) = Song(videoId, "", "", null)

    /** Songs just found whose artists sit out the next batch. */
    private const val RECENT_ARTISTS = 4
}

/** Preview taken off the navigation bar: every bit of its work stopped (see [PreviewFeed.stop]). */
fun stopPreviewWork() = PreviewFeed.stop()
