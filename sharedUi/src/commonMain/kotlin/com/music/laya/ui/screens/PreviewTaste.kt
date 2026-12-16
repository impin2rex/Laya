package com.music.laya.ui.screens

import com.music.laya.data.model.Song
import com.music.laya.data.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * What Preview has learnt about the listener, and how it ranks the songs on offer with it.
 *
 * Kept across launches ([Memory]):
 * - **Seen**: the last [SEEN_KEEP] songs shown, never shown again until they fall off the end.
 * - **Picks**: songs the listener acted on (played in full, liked, added, shared): the reel's
 *   best seeds, since they say what this listener wants *discovered*, not just what they replay.
 * - **Artists**: a score per lead artist, up for a clip heard through or acted on, down for one
 *   swiped past in seconds. Faded a little every launch, so old moods let go.
 * - **Sources**: how often a song from each [PreviewSource] held the listener, so the reel leans
 *   on radio, new releases or Spotify's picks as this listener's habits say.
 *
 * This session only, the **mood**: the same artist scores, counted double and forgotten on
 * restart, and the songs just loved ([hot]), whose radios are followed next. A run of skips or
 * a song played through turns the reel within a few swipes, as a feed does.
 *
 * Ranking ([ranked]): songs several seeds' radios agree on first (the closest thing to
 * "people who like these also like" without a server), then taste and mood, then how the source
 * does, then a coin toss so the reel keeps exploring.
 *
 * Pacing ([pace]): the reel keeps to one lane (one radio thread: roughly a genre and mood) for a
 * stretch, with a detour into another lane and a surprise from outside radio in every batch, and
 * moves to the next lane when the listener tires of it or starts skipping, as a feed does.
 */
internal object PreviewTaste {
    private const val SEEN_KEEP = 600
    private const val PICKS_KEEP = 30
    private const val ARTISTS_KEEP = 200
    private const val MAX = 5.0
    /** An artist swiped past this often (taste and mood together) is left out of the reel. */
    const val BLOCKED = -4.0
    private const val FADE = 0.95
    private const val HOT_KEEP = 5
    /** Songs in one lane before the reel moves on; [LONG_RUN] while the listener holds half of them. */
    private const val RUN = 8
    private const val LONG_RUN = 12

    internal data class SourceStats(val shown: Int = 0, val held: Int = 0) {
        /** Held per shown, a third before anything is known: 0 when as good as the rest start. */
        val rate get() = (held + 1.0) / (shown + 3.0)
    }

    internal data class Memory(
        val seen: List<String> = emptyList(),
        val picks: List<String> = emptyList(),
        val artists: Map<String, Double> = emptyMap(),
        val sources: Map<PreviewSource, SourceStats> = emptyMap(),
    )

    private val memory = MutableStateFlow<Memory?>(null)
    private var unsaved = 0

    private val mood = MutableStateFlow(emptyMap<String, Double>())
    private val _hot = MutableStateFlow(emptyList<String>())
    /** Songs just loved, newest first: the next seeds. */
    val hot: List<String> get() = _hot.value

    /** Which source each song this session came from. */
    private val sourceOf = MutableStateFlow(emptyMap<String, PreviewSource>())

    fun memory(): Memory = memory.value ?: decode(AppSettings.previewMemory()).let { loaded ->
        val faded = loaded.copy(artists = loaded.artists.mapValues { it.value * FADE })
        memory.compareAndSet(null, faded)
        memory.value!!
    }

    /** Artists kept across the listener's playlists, 0 to 2 (see [PreviewSources.Profile.artists]). */
    @kotlin.concurrent.Volatile
    var playlistArtists: Map<String, Double> = emptyMap()

    /** Playlist taste, plus what the reel has learnt, plus this session's mood, counted double. */
    fun affinity(song: Song): Double = artistKey(song).let {
        (playlistArtists[it] ?: 0.0) + (memory().artists[it] ?: 0.0) + 2 * (mood.value[it] ?: 0.0)
    }

    fun sourceRate(source: PreviewSource): Double = (memory().sources[source] ?: SourceStats()).rate

    fun cameFrom(videoId: String, source: PreviewSource, lane: String) {
        sourceOf.update { it + (videoId to source) }
        laneOf.update { it + (videoId to lane) }
    }

    /** The lane a song this session came from: the radio thread it was found on, roughly one genre and mood. */
    fun lane(videoId: String): String? = laneOf.value[videoId]
    private val laneOf = MutableStateFlow(emptyMap<String, String>())

    /** The stretch of the reel in one lane so far: songs of it shown, held and skipped. */
    internal data class Run(val lane: String? = null, val shown: Int = 0, val held: Int = 0, val skipped: Int = 0) {
        /** Time for another lane: one is tired of it ([RUN] songs, [LONG_RUN] while it holds half), or skipping through it. */
        val spent: Boolean
            get() = lane == null || shown >= (if (held * 2 >= shown) LONG_RUN else RUN) || (skipped >= 2 && skipped * 2 > shown)
    }

    private val _run = MutableStateFlow(Run())
    val run: Run get() = _run.value

    /** The reel moves into [lane]; a lane it is already in carries on. */
    fun enter(lane: String) = _run.update { if (it.lane == lane) it else Run(lane) }

    private fun inRun(videoId: String, change: (Run) -> Run) =
        _run.update { if (it.lane != null && laneOf.value[videoId] == it.lane) change(it) else it }

    fun seen(videoId: String) {
        inRun(videoId) { it.copy(shown = it.shown + 1) }
        memory()
        memory.update { m -> m!!.copy(seen = (m.seen - videoId + videoId).takeLast(SEEN_KEEP)) }
        count(videoId, held = false)
        if (++unsaved >= 10) save()
    }

    /** A swipe away after [heardMs] of the clip; [ended] when it played through. */
    fun watched(song: Song, heardMs: Long, ended: Boolean) = when {
        ended || heardMs >= 20_000 -> {
            inRun(song.videoId) { it.copy(held = it.held + 1) }
            reacted(song, 1.0)
        }
        heardMs < 4_000 -> {
            inRun(song.videoId) { it.copy(skipped = it.skipped + 1) }
            reacted(song, -1.0)
        }
        else -> Unit
    }

    /** [weight] up or down on [song]'s artist; a strong one (3+) makes the song a seed. */
    fun reacted(song: Song, weight: Double) {
        memory()
        val key = artistKey(song)
        fun Map<String, Double>.plus(w: Double) = this + (key to ((this[key] ?: 0.0) + w).coerceIn(-MAX, MAX))
        mood.update { it.plus(weight) }
        if (weight >= 1) {
            _hot.update { (listOf(song.videoId) + (it - song.videoId)).take(HOT_KEEP) }
            count(song.videoId, held = true)
        }
        memory.update { m ->
            val artists = m!!.artists.plus(weight)
                .let { all -> if (all.size <= ARTISTS_KEEP) all else all.entries.sortedByDescending { abs(it.value) }.take(ARTISTS_KEEP).associate { it.toPair() } }
            val picks = if (weight >= 3) (listOf(song.videoId) + (m.picks - song.videoId)).take(PICKS_KEEP) else m.picks
            m.copy(artists = artists, picks = picks)
        }
        save()
    }

    /** Shown once ([held] false), then held at most once, per song and session. */
    private val counted = HashSet<String>()
    private fun count(videoId: String, held: Boolean) {
        val source = sourceOf.value[videoId] ?: return
        if (!counted.add(videoId + held)) return
        memory.update { m ->
            val s = m!!.sources[source] ?: SourceStats()
            m.copy(sources = m.sources + (source to if (held) SourceStats(s.shown, s.held + 1) else SourceStats(s.shown + 1, s.held)))
        }
    }

    /** After a sign-out ([com.music.laya.data.preview.PreviewReset]): nothing learnt, nothing shown. */
    fun forget() {
        memory.value = null
        mood.value = emptyMap()
        _hot.value = emptyList()
        sourceOf.value = emptyMap()
        laneOf.value = emptyMap()
        _run.value = Run()
        counted.clear()
        playlistArtists = emptyMap()
        unsaved = 0
    }

    fun save() {
        unsaved = 0
        memory.value?.let { AppSettings.setPreviewMemory(encode(it)) }
    }

    /**
     * A song on offer, seen in [hits] seeds' radios so far (1 for a song from elsewhere), found in
     * [lane]: the radio thread it came from (its seed's lane, or the seed itself), or its source.
     */
    internal class Candidate(
        val song: Song,
        val source: PreviewSource = PreviewSource.RADIO,
        val lane: String = source.name,
    ) { var hits = 0 }

    /** [pool] best first: radio agreement, taste and mood, the source's record, then chance. */
    fun ranked(
        pool: Collection<Candidate>,
        affinity: (Song) -> Double = ::affinity,
        sourceRate: (PreviewSource) -> Double = ::sourceRate,
        random: Random = Random.Default,
    ): List<Candidate> = pool
        .map { it to (it.hits - 1) + 0.5 * affinity(it.song) + 3 * (sourceRate(it.source) - 1.0 / 3) + 1.5 * random.nextDouble() }
        .sortedByDescending { it.second }
        .map { it.first }

    /**
     * The next [take] songs and the lane they keep to, paced as a feed is: mostly the lane in
     * [run], one detour into another lane after the first two, and a surprise from outside radio
     * (a new release, Spotify's picks) last. Once [Run.spent], the best other lane takes over.
     * One song per artist, none by an artist in [recentArtists] (the songs just found).
     */
    fun pace(
        pool: Collection<Candidate>,
        run: Run,
        recentArtists: Set<String>,
        take: Int,
        ranked: List<Candidate> = ranked(pool),
    ): Pair<String?, List<Candidate>> {
        val lane = if (run.spent) ranked.firstOrNull { it.lane != run.lane }?.lane ?: run.lane else run.lane
        val chosen = HashSet<Candidate>()
        val artists = HashSet(recentArtists)
        // Sequences go one song at a time through filter, take and onEach, so each pick sees the last.
        fun pick(n: Int, where: (Candidate) -> Boolean) = ranked.asSequence()
            .filter { it !in chosen && where(it) && artistKey(it.song) !in artists }
            .take(maxOf(0, n))
            .onEach { chosen += it; artists += artistKey(it.song) }
            .toList()
        val main = pick(take - 2) { it.lane == lane }
        val detour = pick(1) { it.lane != lane && it.source == PreviewSource.RADIO }
        val surprise = pick(1) { it.lane != lane && it.source != PreviewSource.RADIO }
        val rest = pick(take - main.size - detour.size - surprise.size) { true }
        return lane to (main.take(2) + detour + main.drop(2) + rest + surprise)
    }

    /** The lead artist, folded: "Dua Lipa, DaBaby" and "dua lipa feat. X" are the same person. */
    fun artistKey(song: Song): String =
        song.artist.lowercase().split(',', '&', '•').first().substringBefore(" feat").substringBefore(" ft.").trim()

    /** One song however it was uploaded: "Song (Official Video)", "Song [Remastered]" and "Song - Live" match "Song". */
    fun songKey(song: Song): String =
        artistKey(song) + "|" + song.title.lowercase().replace(BRACKETS, "").substringBefore(" - ").trim()

    private val BRACKETS = Regex("[(\\[][^)\\]]*[)\\]]")

    // Lines: seen ids, pick ids, one "#SOURCE<TAB>shown<TAB>held" per source, one "artist<TAB>score×100" per artist.
    internal fun encode(m: Memory): String = buildString {
        appendLine(m.seen.joinToString(","))
        appendLine(m.picks.joinToString(","))
        m.sources.forEach { (source, s) -> append('#').append(source.name).append('\t').append(s.shown).append('\t').appendLine(s.held) }
        m.artists.forEach { (artist, score) ->
            append(artist.replace('\t', ' ').replace('\n', ' ').removePrefix("#")).append('\t').appendLine((score * 100).roundToInt())
        }
    }

    internal fun decode(text: String?): Memory {
        if (text.isNullOrBlank()) return Memory()
        val lines = text.lines()
        fun ids(i: Int) = lines.getOrNull(i)?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        val (sourceLines, artistLines) = lines.drop(2).partition { it.startsWith("#") }
        val sources = sourceLines.mapNotNull { line ->
            val parts = line.removePrefix("#").split('\t')
            val source = PreviewSource.entries.firstOrNull { it.name == parts[0] } ?: return@mapNotNull null
            source to SourceStats(parts.getOrNull(1)?.toIntOrNull() ?: 0, parts.getOrNull(2)?.toIntOrNull() ?: 0)
        }.toMap()
        val artists = artistLines.mapNotNull { line ->
            val tab = line.lastIndexOf('\t').takeIf { it > 0 } ?: return@mapNotNull null
            line.substring(tab + 1).toIntOrNull()?.let { line.substring(0, tab) to it / 100.0 }
        }.toMap()
        return Memory(ids(0), ids(1), artists, sources)
    }
}
