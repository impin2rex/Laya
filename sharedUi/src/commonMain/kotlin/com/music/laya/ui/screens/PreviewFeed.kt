package com.music.laya.ui.screens

import com.music.laya.data.YtMusicRepository
import com.music.laya.data.preview.PreviewClips
import com.music.laya.data.settings.AppSettings
import com.music.laya.data.model.HomeShelf
import com.music.laya.data.stats.ListeningStats
import com.music.laya.data.stats.RankedSong
import com.music.laya.data.stats.ReplayPeriod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Preview's reel, found ahead of time as Muzo warms its own: [warm] starts filling it once
 * Home has shelves, so a tap on Preview opens on a video already chosen rather than on a
 * spinner. It keeps [AHEAD] songs the listener hasn't been shown ready; a song shown once
 * isn't shown again this session.
 *
 * Seeded from the listener's own plays, as Muzo seeds from its history: the songs played most
 * this month (all time when the month is empty), each followed into its radio, minus anything
 * already played; then the reel's own songs; Home's cards last, for someone who has played
 * nothing yet.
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
    private var homeSeeds = emptyList<String>()

    /** Starts (or keeps) the reel filling; [shelves] are Home's, the last of the seeds. */
    fun warm(shelves: List<HomeShelf>) {
        if (shelves.isNotEmpty()) homeSeeds = previewSongs(shelves).shuffled().map { it.videoId }
        if (job?.isActive != true) job = scope.launch { fill() }
        if (filesJob?.isActive != true) filesJob = scope.launch { fetchAhead() }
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
        ahead.value = unseen().size
        warm(shelves)
    }

    fun close() {
        ahead.value = null
    }

    fun shown(videoId: String) = shown.update { it + videoId }

    fun shownIds(): Set<String> = shown.value

    fun unseen(): List<PreviewItem> = found.value.filter { it.song.videoId !in shown.value }

    private suspend fun fill() {
        val month = ListeningStats.summary(ReplayPeriod.THIS_MONTH).songs
        val allTime = ListeningStats.summary(ReplayPeriod.ALL_TIME).songs
        val heard = (month + allTime).mapTo(HashSet()) { it.song.videoId }
        // Real plays only: a preview heard here adds minutes but never a play, so Preview
        // can't end up seeding itself from its own previews.
        fun played(ranked: List<RankedSong>) = ranked.filter { it.plays > 0 }.map { it.song.videoId }
        val own = played(month).ifEmpty { played(allTime) }.take(PREVIEW_SEEDS).shuffled()
        val tried = HashSet<String>()
        while (scope.isActive) {
            // Until fewer than AHEAD unseen are waiting: counted from the song in view while the
            // screen is open, from the whole unseen reel while it is shut.
            combine(found, shown, ahead) { all, seen, open -> open ?: all.count { it.song.videoId !in seen } }
                .first { it < AHEAD }
            val seed = (own.asSequence() + found.value.asReversed().asSequence().map { it.song.videoId } + homeSeeds)
                .firstOrNull { it !in tried }
            if (seed == null) {
                // Nothing left to follow: until Home brings more, the reel is what it is.
                _exhausted.value = unseen().isEmpty()
                delay(2_000)
                continue
            }
            tried += seed
            val known = found.value.mapTo(HashSet()) { it.song.videoId }
            val fresh = YtMusicRepository.radio(seed).getOrNull().orEmpty()
                .filter { it.videoId !in known && it.videoId !in heard && !isVariant(it) }
                .distinctBy { it.videoId }
                // A few from each seed, so one artist's radio doesn't fill the reel.
                .take(PER_SEED)
            val before = found.value.size
            // Shuffled, so a seed's radio doesn't open on the same song every time.
            coroutineScope {
                withoutAi(fresh).shuffled().forEach { song ->
                    launch {
                        previewItem(song)?.let { item ->
                            _found.update { all -> if (all.any { it.song.videoId == item.song.videoId }) all else all + item }
                            _exhausted.value = false
                        }
                    }
                }
            }
            // Nothing new, or Apple turning lookups away (it allows few a minute): a breath before the next seed.
            if (found.value.size == before) delay(3_000)
        }
    }
}
