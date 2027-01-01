package com.music.laya.ios

import com.music.laya.data.SongInfoRepository
import androidx.compose.runtime.snapshotFlow
import com.music.laya.data.settings.MusicVideoChoice
import com.music.laya.data.aifilter.AiSongs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.music.laya.data.NerdStats
import com.music.laya.data.TelemetryProvenance
import com.music.laya.data.TrackLog
import com.music.laya.data.stats.ListeningRecorder
import com.music.laya.platform.currentTimeMillis
import io.ktor.http.Url
import com.music.laya.data.listentogether.PartyTrack
import com.music.laya.data.listentogether.ListenTogether
import com.music.laya.playback.toQueueSong
import com.music.laya.data.YtMusicRepository
import com.music.laya.data.innertube.PlaybackTracker
import com.music.laya.data.innertube.PlayerClient
import com.music.laya.data.innertube.StreamResolver
import com.music.laya.data.innertube.YouTubePremium
import com.music.laya.data.model.QueueEntryIdentity
import com.music.laya.data.model.QueueTier
import com.music.laya.data.model.Song
import com.music.laya.data.model.entryIdentityAt
import com.music.laya.playback.AutoMixVisualFeed
import com.music.laya.data.model.artworkAt
import com.music.laya.data.settings.AppSettings
import com.music.laya.data.settings.SmartAnalysis
import com.music.laya.data.settings.TrackAnalysisState
import com.music.laya.data.settings.TransitionWindow
import com.music.laya.playback.smart.AnalysisSource
import com.music.laya.playback.smart.AutomixAnalyzer
import com.music.laya.playback.smart.CrossfadeMode
import com.music.laya.playback.smart.TrackAnalysis
import com.music.laya.playback.smart.TransitionTrackInfo
import com.music.laya.playback.smart.planTransition
import com.music.laya.data.sources.SourceKind
import com.music.laya.data.sources.SourceRegistry
import com.music.laya.data.sources.SourceResolver
import com.music.laya.data.sources.SourceStream
import com.music.laya.data.sources.StreamFormat
import com.music.laya.data.sources.StreamRequest
import com.music.laya.data.sources.TrackMatcher
import com.music.laya.playback.youtubeSeedFor
import com.music.laya.platform.ioDispatcher
import com.music.laya.playback.Karaoke
import com.music.laya.playback.karaoke.IosKaraoke
import com.music.laya.playback.karaoke.IosPcmStream
import com.music.laya.playback.karaoke.KaraokeStems
import com.music.laya.playback.PlaybackPosition
import com.music.laya.playback.EqLayout
import com.music.laya.data.settings.EqualizerMode
import com.music.laya.playback.QueueBuilder
import com.music.laya.playback.manualCurve
import com.music.laya.playback.toneCurve
import com.music.laya.playback.QueueEdits
import com.music.laya.playback.QueueSource
import com.music.laya.playback.QueueTimeline
import com.music.laya.playback.QueueTimeline.asQueueEntry
import com.music.laya.ui.player.RepeatModes
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import com.music.laya.playback.karaoke.KaraokeNative
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSDate
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.cant_cast_track
import com.music.laya.sharedui.resources.couldnt_load_tracks
import com.music.laya.sharedui.resources.couldnt_play_song
import com.music.laya.sharedui.resources.no_better_copy
import com.music.laya.sharedui.resources.radio_started
import com.music.laya.sharedui.resources.switch_to_youtube_failed

/** Android's rule: googlevideo in bounded ranges (it throttles one long read), any other host in one open request. */
private fun chunkBytesFor(url: String) = PlayerClient.rangeBytesFor(url)

/** Retries of one broken track before it is left paused for the listener; reset by a different track or a quiet minute. */
private const val MAX_RECOVERIES = 3

/** Most AutoPlay tracks queued ahead at once, same as Android's MAX_QUEUED_AUTOPLAY. */
private const val MAX_AUTOPLAY = 10
/** Tracks a started station opens with, same as Android's and the desktop's INITIAL_RADIO_TRACKS. */
private const val INITIAL_RADIO_TRACKS = 24

/** How long a source ranked above YouTube gets before a track starts on YouTube regardless (Android's SUBSTITUTE_TIMEOUT_MS). */
private const val SUBSTITUTE_TIMEOUT_MS = 20_000L
/** Android's UPGRADE_MIN_REMAINING_MS: an upgrade this close to the end is not worth the swap. */
private const val UPGRADE_MIN_REMAINING_MS = 20_000L
/** Android's DirectSourceGate.WINDOW_MS: how far ahead of a transition the next track may be resolved. */
private const val DIRECT_WINDOW_MS = 25_000L
/** Android's DirectSourceGate.LOOKUP_TIMEOUT_MS: how long a start waits on the sources before YouTube. */
private const val DIRECT_LOOKUP_TIMEOUT_MS = 15_000L
private const val DIRECT_MISS_KEPT_MS = 30 * 60_000L

/** Android's DEFAULT_SMART_FALLBACK_SECONDS: the fade a pair gets before it is analysed, when the slider says Off. */
private const val DEFAULT_SMART_FALLBACK_SECONDS = 6.0
/** How far ahead of an Automix blend its artwork pair is armed, for the incoming cover's decode. */
private const val AUTOMIX_VISUAL_ARM_LEAD_SEC = 8.0

/** Tracks kept queued on the receiver after the playing one (Android CastPlayback.AHEAD), so it moves on alone with the phone asleep. */
private const val CAST_AHEAD = 3

/** What [IosPlayer.open] hands the engine, and what the source said about it. */
private class Opened(
    val url: String,
    val headers: Map<String, String>,
    val mime: String,
    val length: Long,
    val sourceName: String,
    val format: StreamFormat? = null,
    /** A better copy that may still arrive (a lossless search that outlasted the quick answer). */
    val pending: Deferred<SourceStream?>? = null,
    /** The source serving it, so the second look ([SourceResolver.upgradeFor]) doesn't ask it again. */
    val sourceConfigId: String? = null,
    /** Direct Source Stream's answer: plays to the end, no second look. */
    val direct: Boolean = false,
    /** YouTube Premium's audio (its Opus streamed by the engine's PremiumResourceLoader), not the AAC every account gets. */
    val premium: Boolean = false,
) {
    /** A file already on the phone (a download or Local Music): nothing to upgrade, revert or cast. */
    val isFile: Boolean get() = sourceName == DOWNLOADED || sourceName == ON_THIS_DEVICE
}

private const val DOWNLOADED = "Downloaded"
private const val ON_THIS_DEVICE = "On this device"

private class KaraokeSource(val url: String, val headers: Map<String, String>, val mime: String, val length: Long)

/**
 * Queue + transport state driving the Swift [AudioEngine]. Swift holds the listener weakly, so
 * whoever composes this must `remember` it.
 */
class IosPlayer(private val engine: AudioEngine, private val scope: CoroutineScope) : AudioEngineListener {
    companion object {
        private var instance: IosPlayer? = null

        /** The player once built, for Laya Connect, which never builds one. */
        val current: IosPlayer? get() = instance

        /**
         * The process's one player. A widget's AudioPlaybackIntent can start the app in the background, where
         * iOS refuses to bring up any UI (continue-in-foreground from a widget is denied), so the player must
         * be buildable with none: it restores its persisted queue in init, and the UI adopts the same instance
         * when it later starts. Its scope is the process's, not a composition's, for the same reason.
         */
        fun shared(engine: AudioEngine): IosPlayer =
            instance ?: IosPlayer(engine, CoroutineScope(SupervisorJob() + Dispatchers.Main)).also { instance = it }

        /** What [videoId] was last opened from, for the lyrics share video to cut the song from. */
        internal fun shareStream(videoId: String): IosShareStream? =
            instance?.streams?.get(videoId)?.let { IosShareStream(it.url, it.headers, it.mime, it.length, chunkBytesFor(it.url)) }
    }

    var queue by mutableStateOf(emptyList<Song>()); private set
    var index by mutableStateOf(-1); private set
    var isPlaying by mutableStateOf(false); private set
    var isLoading by mutableStateOf(false); private set
    var durationMs by mutableStateOf(0L); private set
    val position = PlaybackPosition()
    /** The track playing comes from a source ranked above YouTube (the player menu offers "Revert to original"). */
    var playingFromSource by mutableStateOf(false); private set
    /** A hand-asked "Upgrade quality" lookup is running (the menu row waits). */
    var upgrading by mutableStateOf(false); private set

    val song: Song? get() = queue.getOrNull(index)
    val hasNext get() = manualNext() >= 0
    val hasPrevious get() = index > 0

    /** Sleep timer, as Android's SleepTimer: a minutes preset (null = off) or "pause when this track ends". */
    var sleepMinutes by mutableStateOf<Int?>(null); private set
    var sleepAfterTrack by mutableStateOf(false); private set
    /** When a minutes timer fires, in NSDate seconds (Android's SleepTimer.deadline), for the menu's m:ss countdown. */
    var sleepDeadline by mutableStateOf<Double?>(null); private set
    private var sleepJob: Job? = null

    fun startSleep(minutes: Int) {
        cancelSleep()
        sleepMinutes = minutes
        sleepDeadline = NSDate().timeIntervalSinceReferenceDate + minutes * 60.0
        sleepJob = scope.launch { delay(minutes * 60_000L); cancelSleep(); pauseOut() }
    }
    fun startSleepAfterTrack() { cancelSleep(); sleepAfterTrack = true; syncTransition() }
    fun cancelSleep() { sleepJob?.cancel(); sleepJob = null; sleepMinutes = null; sleepDeadline = null; sleepAfterTrack = false; syncTransition() }

    private var startJob: Job? = null
    private var nextJob: Job? = null
    private var upgradeJob: Job? = null
    private var autoplayJob: Job? = null
    private var preloaded = -1
    /** Tracks whose current stream came from a source above YouTube, so a failure can fall back once. */
    private val offSite = mutableSetOf<String>()
    /** What [resolveInto] last handed the engine for each track, so Karaoke can decode the same bytes. */
    private val streams = mutableMapOf<String, KaraokeSource>()
    /** Entry ids of the upcoming tracks as they were before Shuffle, so turning it off can restore them. */
    private var preShuffle = emptyList<String?>()
    /** Set while a restored track sits paused and unloaded; the first play loads it and seeks here. */
    private var pendingMs: Long? = null
    private var lastSavedAt = 0L
    private val party = IosPartySync(scope, this)

    /**
     * Drops upcoming radio/AutoPlay songs known to be AI-generated, when the filter is on: the ones
     * whose lookup was still in flight when [YtMusicRepository.radio] handed them over. The
     * listener's own picks stay. True when the queue changed (and [queueChanged] has run for it).
     */
    private fun dropAiAutoplay(flagged: Set<String>): Boolean {
        if (!AiSongs.hide.value || flagged.isEmpty() || locked()) return false
        val kept = queue.filterIndexed { i, s -> i <= index || !(s.fromAutoplay && s.videoId in flagged) }
        if (kept.size == queue.size) return false
        queue = kept
        queueChanged()
        return true
    }

    init {
        engine.setListener(this)
        scope.launch { combine(AiSongs.hide, AiSongs.flagged) { _, flagged -> flagged }.collect { dropAiAutoplay(it) } }
        IosCast.player = this
        IosMusicVideo.player = this
        IosScrobbler.attach(scope)
        // Song info for the track being listened to, fetched ahead of anyone opening it.
        scope.launch { snapshotFlow { song?.takeIf { isPlaying } }.collect { SongInfoRepository.playing(it) } }
        SongInfoRepository.localFiles = { IosLocalMusic.songInfo(it) }
        IosVolume.level.value = localVolume()
        IosVolume.setter = ::setLocalVolume
        // "In-app volume" on or off, or its level moved: the engine plays at it, and the bar shows it.
        scope.launch {
            combine(AppSettings.independentVolume, AppSettings.appVolume) { _, _ -> AppSettings.appGain() }.collect {
                engine.setAppVolume(it)
                if (!IosCast.active) IosVolume.level.value = localVolume()
            }
        }
        IosPlayerStore.load()?.let { s ->
            queue = s.songs; index = s.index; pendingMs = s.positionMs; durationMs = s.durationMs
            position.report(s.positionMs)
            announce() // mini player, lock screen card, Karaoke binding
        }
        // Same moments Android saves: leaving the foreground (the progress cadence covers the rest).
        listOf("UIApplicationWillResignActiveNotification", "UIApplicationDidEnterBackgroundNotification").forEach {
            NSNotificationCenter.defaultCenter.addObserverForName(it, null, NSOperationQueue.mainQueue) { _ -> saveState() }
        }
        party.start()
        scope.launch { AppSettings.spatialAudio.collect { IosDsp.setSpatial(it) } }
        // In a party every device runs on the party's clock: no speed change, no skipped silences (Android's
        // effectivePlaybackSpeed). The listener's settings stay saved and apply again on leaving.
        val inParty = ListenTogether.state.map { it.inParty }.distinctUntilChanged()
        scope.launch { combine(AppSettings.playbackSpeed, inParty) { speed, party -> if (party) 1f else speed }.collect { engine.setSpeed(it) } }
        scope.launch {
            combine(AppSettings.crossfadeSeconds, AppSettings.smartFadeEnabled, AppSettings.repeatMode, ListenTogether.state.map { it.inParty }) { _, _, _, _ -> }
                .collect { syncTransition() }
        }
        scope.launch { combine(AppSettings.reverbEnabled, AppSettings.reverb) { on, r -> on to r }.collect { (on, r) -> IosDsp.setReverb(on, r) } }
        scope.launch { combine(Karaoke.enabled, Karaoke.level) { on, l -> on to l }.collect { (on, l) -> IosDsp.setKaraoke(on, l) } }
        scope.launch { combine(Karaoke.enabled, Karaoke.warm) { on, warm -> on || warm }.distinctUntilChanged().collect { bindKaraoke() } }
        scope.launch {
            combine(AppSettings.reverbEnabled, Karaoke.enabled, AppSettings.spatialAudio, AppSettings.skipSilence, inParty) { r, k, sp, s, party ->
                (r || k || sp) to (s && !party)
            }
                .distinctUntilChanged().collect { (dsp, silence) -> engine.setEffects(dsp, silence) }
        }
        scope.launch {
            combine(
                AppSettings.equalizerEnabled, AppSettings.equalizerMode, AppSettings.equalizerBands,
                AppSettings.equalizerToneX, AppSettings.equalizerToneY, AppSettings.equalizerFocused,
                AppSettings.equalizerBalance,
            ) { it }.collect { v ->
                val c = when (v[1] as EqualizerMode) {
                    EqualizerMode.DYNAMIC -> toneCurve(v[3] as Int, v[4] as Int, v[5] as Boolean)
                    EqualizerMode.MANUAL -> manualCurve(@Suppress("UNCHECKED_CAST") (v[2] as List<Float>))
                }
                val on = v[0] as Boolean
                // Off = a flat curve, so the filters glide out instead of clicking.
                engine.setEqualizer(
                    if (on) c.gainsDb.toList() else List(EqLayout.SLOTS) { 0f }, c.qs.toList(),
                    if (on) c.preampDb else 0f, if (on) v[6] as Float else 0f,
                )
            }
        }
    }

    /**
     * Tells the engine whether the queued track is joined by a crossfade, under Android's CrossfadeController rules:
     * never in a party (each member would start the next song at its own moment), on Cast, on repeat-one (a track
     * fading into itself), or with the sleep timer due at this track's end (the pause would land mid-fade).
     * A skip or a seek is never a fade: they restart or cancel the engine's.
     */
    private fun syncTransition() {
        val off = IosCast.active || ListenTogether.state.value.inParty || sleepAfterTrack || autoNext() == index
        when {
            off -> noTransition()
            AppSettings.smartFadeEnabled.value -> automix(position.positionMs)
            else -> {
                AppSettings.smartTransitionWindow.value = null // Automix's seek-bar marker goes with it (CrossfadeController)
                // Android's classic crossfade: the shared renderer at its defaults (equal power, nothing filtered).
                val fadeMs = AppSettings.crossfadeSeconds.value * 1000L
                val next = queue.getOrNull(autoNext())
                IosTransition.setPlan(
                    if (fadeMs <= 0) null else IosTransitionPlan(
                        source = null, cueSec = 0.0, inRate = 1.0, outRate = 1.0, beatMs = 0, startMs = -1, fadeMs = fadeMs,
                        outAnalysis = TrackAnalysis(), inAnalysis = TrackAnalysis(), inDurationSec = next?.let(::secondsOf) ?: 0.0,
                    ),
                )
                engine.setTransition(-1, fadeMs, 0, 1f, 1f)
                transitionAtMs = if (fadeMs > 0 && durationMs > 0) durationMs - fadeMs else -1
            }
        }
    }

    private fun noTransition() {
        if (IosTransition.live == null) cancelAutoMixVisual()
        AppSettings.smartTransitionWindow.value = null
        IosTransition.setPlan(null)
        engine.setTransition(-1, 0, 0, 1f, 1f)
        transitionAtMs = -1
    }

    /** Where the queued track's fade is due to start in this one (ms), or -1 for none: Direct Source's window counts to it. */
    private var transitionAtMs = -1L

    // ---- Automix (Android's CrossfadeController.considerSmartTransition; the blend itself is rendered by IosTransition) ----

    private val analyzer = AutomixAnalyzer(scope, ::chunkBytesFor)
    private var lastVerdict = ""

    private fun source(s: Song) = streams[s.videoId]?.let { AnalysisSource(it.url, it.headers, it.mime, it.length) }

    /** "3:45" / "1:02:03" as seconds, or 0 when the row states none. */
    private fun secondsOf(s: Song) = s.durationText?.split(':')?.mapNotNull { it.trim().toIntOrNull() }
        ?.fold(0) { acc, part -> acc * 60 + part }?.toDouble() ?: 0.0

    /**
     * Asks for the analysis of the playing and the next track (a no-op once measured), publishes the stats line's
     * state, and hands the engine the planner's window for this pair. The decode, the DSP and the beat model all run
     * on the analyzer's worker; this only reads what they have finished.
     */
    private fun automix(positionMs: Long) {
        val cur = song ?: return
        val next = queue.getOrNull(autoNext())
        // A restored queue not started yet has its saved length but nothing loaded: no plan, no "analysed" in nerd stats.
        if (pendingMs != null) return
        val dur = durationMs.takeIf { it > 0 } ?: return
        // A video's own audio only; one switched to its audio release mixes as music.
        if (next == null || cur.isVideo || next.isVideo) {
            AppSettings.smartTransitionWindow.value = null
            noTransition()
            return
        }
        source(cur)?.let { analyzer.request(cur.videoId, it, dur / 1000.0) }
        source(next)?.let { analyzer.request(next.videoId, it, secondsOf(next)) }
        val state = SmartAnalysis(analyzer.stateOf(cur.videoId), analyzer.stateOf(next.videoId))
        if (AppSettings.smartAnalysis.value != state) AppSettings.smartAnalysis.value = state

        val a = analyzer.analysisFor(cur.videoId)
        val b = analyzer.analysisFor(next.videoId)
        val plan = planTransition(
            analysis = a,
            nextAnalysis = b,
            currentTrack = TransitionTrackInfo(cur.videoId, dur, cur.title, cur.artist),
            nextTrack = TransitionTrackInfo(next.videoId, (secondsOf(next) * 1000).toLong(), next.title, next.artist),
            currentTime = positionMs / 1000.0,
            duration = dur / 1000.0,
            fadeSeconds = AppSettings.crossfadeSeconds.value.takeIf { it > 0 }?.toDouble() ?: DEFAULT_SMART_FALLBACK_SECONDS,
            mode = CrossfadeMode.SMART,
            advanced = true,
        )
        val verdict = "${plan.reason}|${plan.transitionStyle}|start=${plan.transitionStart}|fade=${plan.fadeMs}|cue=${plan.incomingCueTime}" +
            "|rate=${plan.incomingPlaybackRate}/${plan.outgoingPlaybackRate}|blocked=${plan.blocked}|bpm=${a.bpm}/${b.bpm}"
        if (verdict != lastVerdict) { lastVerdict = verdict; println("Automix plan ${cur.videoId}->${next.videoId}: $verdict") }

        val measured = setOf(TrackAnalysisState.ANALYSED, TrackAnalysisState.REFINING)
        AppSettings.smartTransitionWindow.value = if (!plan.blocked && plan.markerVisible && state.current in measured && state.next in measured) {
            TransitionWindow((plan.transitionStart * 1000.0 / dur).toFloat().coerceIn(0f, 1f), (plan.transitionEnd * 1000.0 / dur).toFloat().coerceIn(0f, 1f))
        } else null
        if (plan.blocked || plan.fadeMs <= 0) return noTransition()
        IosTransition.setPlan(
            IosTransitionPlan(
                source = plan, cueSec = plan.incomingCueTime, inRate = plan.incomingPlaybackRate, outRate = plan.outgoingPlaybackRate,
                beatMs = (plan.beatSeconds * 1000).toLong(), startMs = (plan.transitionStart * 1000).toLong(), fadeMs = plan.fadeMs,
                outAnalysis = a, inAnalysis = b, inDurationSec = secondsOf(next),
            ),
        )
        transitionAtMs = (plan.transitionStart * 1000).toLong()
        engine.setTransition(
            (plan.transitionStart * 1000).toLong(), plan.fadeMs, (plan.incomingCueTime * 1000).toLong(),
            plan.incomingPlaybackRate.toFloat(), plan.outgoingPlaybackRate.toFloat(),
        )
        armAutoMixVisual(autoNext(), plan.transitionStart, positionMs)
    }

    /**
     * Arms the artwork's AutoMix pair a few seconds ahead of the blend, so the incoming cover can be decoded before
     * the reveal (Android arms it with the standby player). Never while a blend runs: after its handoff this is the
     * next pair being planned, and the one on screen is still dissolving.
     */
    private fun armAutoMixVisual(nextIndex: Int, startSec: Double, positionMs: Long) {
        if (IosTransition.live != null) return
        val armed = AutoMixVisualFeed.pending(IosTransition.visualGeneration)
        if (armed != null) {
            if (armed.outgoing.identity == queue.entryIdentityAt(index) && armed.incoming.identity == queue.entryIdentityAt(nextIndex)) return
            cancelAutoMixVisual()
        }
        if (positionMs / 1000.0 < startSec - AUTOMIX_VISUAL_ARM_LEAD_SEC) return
        IosTransition.visualGeneration = AutoMixVisualFeed.arm(queue, index, nextIndex)
    }

    private fun cancelAutoMixVisual() {
        AutoMixVisualFeed.cancel(IosTransition.visualGeneration)
        IosTransition.visualGeneration = null
    }

    /** A host that holds the controls takes them from every listener: the call does nothing. */
    private fun locked() = ListenTogether.state.value.controlsLocked

    /** A user action: refused while locked, and told to the party once done. */
    private inline fun intent(block: () -> Unit) {
        if (locked()) return
        block()
        party.onLocalIntent()
    }

    fun play(songs: List<Song>, startIndex: Int) = intent {
        val entries = songs.map { it.asQueueEntry(QueueTier.CONTEXT) }
        if (AppSettings.shuffleEnabled.value) {
            queue = QueueTimeline.shuffledStartingOrder(entries, startIndex)
            start(0)
        } else {
            queue = entries
            start(startIndex)
        }
    }

    /**
     * Android's playRadio for a one-off tap (Home, Explore): just [song], labelled with [source], ahead of whatever
     * the listener queued themselves; autoplay carries on from it.
     */
    fun playOneOff(song: Song, source: QueueSource) = intent {
        queue = QueueTimeline.buildOneOffQueue(queue, index, song, source)
        start(0)
    }

    /** Where Next goes: the following track, wrapping to the top under Repeat all. */
    private fun manualNext() = when {
        index + 1 < queue.size -> index + 1
        AppSettings.repeatMode.value == RepeatModes.ALL && queue.isNotEmpty() -> 0
        else -> -1
    }

    /** Where playback goes by itself: the same track under Repeat one. */
    private fun autoNext() = if (AppSettings.repeatMode.value == RepeatModes.ONE) index else manualNext()

    // While Laya Connect sends the music to another device, the transport goes there instead.
    fun next() { if (!IosConnect.forward("next")) intent { manualNext().let { if (it >= 0) start(it) } } }
    fun previous() { if (!IosConnect.forward("previous")) intent { if (hasPrevious) start(index - 1) else rawSeek(0) } }
    fun jumpTo(i: Int) {
        if (IosConnect.speakerPeer.value != null) queue.getOrNull(i)?.let { IosConnect.forwardJump(it.videoId) } else
        intent { if (i in queue.indices) start(i) }
    }
    fun togglePlayPause() { if (!IosConnect.forward("toggle")) setPlaying(!isPlaying) }
    fun setPlaying(play: Boolean) {
        if (IosConnect.forward(if (play) "play" else "pause")) return
        if (party.handleLockedPlayPause(play)) return
        val at = pendingMs
        if (!play) { cancelAutoMixVisual(); pauseOut() } else if (at != null) start(index, at) else resumeOut()
        party.onLocalIntent()
    }

    private fun saveState() { if (song != null) IosPlayerStore.saveState(pendingMs ?: position.positionMs, durationMs) }

    fun seekTo(ms: Long) { if (!IosConnect.forward("seek", ms)) intent { rawSeek(ms) } }

    /** Music another device handed here over Laya Connect: its queue, from its place. */
    internal fun connectLoad(songs: List<Song>, at: Int, fromMs: Long, play: Boolean) {
        queue = songs.map { it.asQueueEntry(QueueTier.CONTEXT) }
        start(at, fromMs)
        if (!play) pauseOut()
    }

    private fun rawSeek(ms: Long) {
        cancelAutoMixVisual()
        if (pendingMs != null) { pendingMs = ms; position.seeks++; position.report(ms); return }
        if (IosCast.active) { castSeekAt = NSDate().timeIntervalSinceReferenceDate; IosCast.native?.seekTo(ms) } else
        engine.seekTo(ms)
        position.seeks++
        position.report(ms)
    }

    /**
     * Starts the station YouTube Music builds around [song], as Android's song menu does. The radio is
     * fetched before the queue is touched, so a failed request leaves what was playing alone. When [song]
     * is already playing it keeps playing and the station replaces the queue around it.
     */
    fun startRadio(song: Song) {
        val about = song.videoId
        if (locked()) return TrackLog.w("Laya", "radio: refused, party controls are locked", about = about)
        TrackLog.d("Laya", "radio: starting on '${song.title}' (queue ${queue.size}, index $index)", about = about)
        scope.launch {
            val seed = youtubeSeedFor(song) ?: song.videoId
            val fetched = YtMusicRepository.radio(seed)
            fetched.exceptionOrNull()?.let { TrackLog.w("Laya", "radio: fetch for $seed failed: ${it.message}", about = about) }
            val related = QueueBuilder.extend(
                listOf(song), fetched.getOrNull().orEmpty(), INITIAL_RADIO_TRACKS,
                preferVideos = song.isVideo && seed == song.videoId,
            )
            TrackLog.d("Laya", "radio: seed $seed gave ${fetched.getOrNull()?.size ?: 0} tracks, ${related.size} kept", about = about)
            if (related.isEmpty()) return@launch IosPlayerHost.showMessage(Res.string.couldnt_load_tracks)
            val current = queue.getOrNull(index)
            if (current?.videoId == song.videoId) intent {
                queue = listOf(current) + related.map { it.asQueueEntry(QueueTier.CONTEXT) }
                index = 0
                queueChanged()
            } else play(listOf(song.copy(radioName = song.title)) + related, 0)
            TrackLog.d(
                "Laya",
                "radio: ${if (current?.videoId == song.videoId) "replaced the queue around" else "started"} the track; queue now ${queue.size}, index $index",
                about = about,
            )
            IosPlayerHost.showMessage(Res.string.radio_started, song.title)
        }
    }

    fun playNext(song: Song) = enqueue(listOf(song), next = true)
    fun addToQueue(song: Song) = enqueue(listOf(song), next = false)
    /** A whole release, kept in its own order. */
    fun playNext(songs: List<Song>) = enqueue(songs, next = true)
    fun addToQueue(songs: List<Song>) = enqueue(songs, next = false)

    private fun enqueue(songs: List<Song>, next: Boolean) = intent {
        if (songs.isEmpty()) return@intent
        if (queue.isEmpty()) return@intent play(songs, 0)
        val at = QueueTimeline.findUserQueueInsertionIndex(queue, index, next)
        queue = queue.toMutableList().apply { addAll(at, songs.map { it.asQueueEntry(QueueTier.USER_QUEUE) }) }
        queueChanged()
    }

    fun removeAt(i: Int) = intent {
        if (i !in queue.indices || i == index) return@intent
        queue = queue.toMutableList().apply { removeAt(i) }
        if (i < index) index--
        queueChanged()
    }

    private class Removal(val token: Long, val before: List<Song>, val removed: List<Int>)
    private var lastRemoval: Removal? = null
    private var removalTokens = 0L

    /** The queue screen's removal: rows by identity, one Undo token for the lot. Null when nothing went. */
    fun removeEntries(entries: List<QueueEntryIdentity>): Long? {
        var token: Long? = null
        intent {
            val before = queue
            val indices = QueueEdits.resolve(before, entries, QueueEdits.songKey).filter { it != index }
            if (indices.isEmpty()) return@intent
            val (kept, at) = QueueEdits.remove(before, index, indices)
            queue = kept
            index = at
            token = ++removalTokens
            lastRemoval = Removal(removalTokens, before, indices)
            queueChanged()
        }
        return token
    }

    /** Puts back what [removeEntries] answered [token] for, unless the queue has moved on too far. */
    fun undoRemoval(token: Long): Boolean {
        val removal = lastRemoval?.takeIf { it.token == token } ?: return false
        lastRemoval = null
        var done = false
        intent {
            val (restored, at) = QueueEdits.restore(removal.before, removal.removed, queue, index, QueueEdits.sameSong)
                ?: return@intent
            queue = restored
            index = at
            done = true
            queueChanged()
        }
        return done
    }

    /** A swipe into Next in queue: its head or tail, per the swipe setting. */
    fun moveToUserQueue(entry: QueueEntryIdentity): Boolean {
        var done = false
        intent {
            val from = QueueEdits.resolve(queue, listOf(entry), QueueEdits.songKey).singleOrNull() ?: return@intent
            val (moved, at) = QueueEdits.moveToUserQueue(queue, index, from, AppSettings.swipeToPlayNext.value) ?: return@intent
            queue = moved
            index = at
            done = true
            queueChanged()
        }
        return done
    }

    fun move(from: Int, to: Int) = intent {
        if (from !in queue.indices || to !in queue.indices || from == to) return@intent
        queue = queue.toMutableList().apply { add(to, removeAt(from)) }
        index = when {
            from == index -> to
            from < index && to >= index -> index - 1
            from > index && to <= index -> index + 1
            else -> index
        }
        queueChanged()
    }

    /** Clear drops the listener's own queued tracks; the album / playlist and AutoPlay stay. */
    fun clearUserQueue() = intent {
        val drop = QueueTimeline.upcomingUserQueueIndices(queue.map { it.queueTier }, index).toSet()
        if (drop.isEmpty()) return@intent
        queue = queue.filterIndexed { i, _ -> i !in drop }
        queueChanged()
    }

    /** Shuffle as an edit to the upcoming queue (same rules as Android's QueueShuffle): your queue stays pinned first. */
    fun setShuffle(on: Boolean) = intent {
        AppSettings.setShuffleEnabled(on)
        if (index !in queue.indices) return@intent
        val head = queue.take(index + 1)
        val upcoming = queue.drop(index + 1)
        val tiers = upcoming.map { it.queueTier }
        val order = if (on) {
            preShuffle = upcoming.map { it.queueEntryId }
            QueueTimeline.shuffledUpcomingOrder(tiers)
        } else {
            val at = preShuffle.withIndex().associate { (i, id) -> id to i }
            QueueTimeline.sectionedOrder(upcoming.indices.sortedBy { at[upcoming[it].queueEntryId] ?: Int.MAX_VALUE }, tiers)
        }
        queue = head + order.map { upcoming[it] }
        queueChanged()
    }

    fun cycleRepeat() = AppSettings.setRepeatMode(
        when (AppSettings.repeatMode.value) {
            RepeatModes.OFF -> RepeatModes.ALL
            RepeatModes.ALL -> RepeatModes.ONE
            else -> RepeatModes.OFF
        },
    )

    fun setAutoplay(on: Boolean) {
        if (ListenTogether.state.value.inParty) return ListenTogether.setAutoplay(on)
        AppSettings.setAutoplay(on)
        if (on) topUpAutoplay()
    }

    // ---- Listen Together: the party's writes to the engine, which are never intents ----

    internal fun partyPause() = pauseOut()
    internal fun partyResume() { if (pendingMs != null) start(index, pendingMs ?: 0) else resumeOut() }
    internal fun partySeek(ms: Long) = rawSeek(ms)
    /** Listen Together's speed nudge (PartyDriftCorrector.rate); the listener's own speed is 1 in a party. */
    internal fun partyRate(rate: Float) = engine.setSpeed(rate)

    /** Puts the party's running order on this device and starts the track at [at]. */
    internal fun partyLoad(tracks: List<PartyTrack>, at: Int) {
        queue = tracks.map { it.toQueueSong().let { s -> s.asQueueEntry(s.queueTier) } }
        start(at)
    }

    /** Replaces what follows the playing track with the party's, keeping the entries already here. */
    internal fun partyUpcoming(tracks: List<PartyTrack>) {
        val head = queue.take(index + 1)
        val have = queue.drop(index + 1)
        if (have.map { it.videoId to (it.queueTier == QueueTier.AUTOPLAY) } == tracks.map { it.videoId to it.fromAutoplay }) return
        val reuse = have.groupBy { it.videoId }.mapValues { it.value.toMutableList() }
        queue = head + tracks.map { t ->
            reuse[t.videoId]?.takeIf { it.isNotEmpty() }?.removeAt(0)
                ?.let { it.copy(queueTier = if (t.fromAutoplay) QueueTier.AUTOPLAY else QueueTier.USER_QUEUE) }
                ?: t.toQueueSong().let { s -> s.asQueueEntry(s.queueTier) }
        }
        IosPlayerStore.saveQueue(queue, index)
        announce()
        preResolveNext()
    }

    private fun queueChanged() {
        if (dropAiAutoplay(AiSongs.flagged.value)) return
        AiSongs.request(queue.drop(index + 1).filter { it.fromAutoplay }.map { it.videoId })
        IosPlayerStore.saveQueue(queue, index)
        announce()
        preResolveNext()
        topUpAutoplay()
    }

    /** AutoPlay: on the last track, append the radio for it (Android's loadAutoplayTracks, minus party and module sources). */
    private fun topUpAutoplay() {
        val seed = song ?: return
        val inParty = ListenTogether.state.value
        // A party has one AutoPlay supplier, elected the way Android does; the others wait for its queue.
        if (inParty.inParty && (!inParty.playback.autoplayEnabled || inParty.you?.memberId != partyAutoplaySupplier(inParty))) return
        if (!inParty.inParty && !AppSettings.autoplay.value || AppSettings.repeatMode.value == RepeatModes.ALL ||
            index != queue.lastIndex || autoplayJob?.isActive == true
        ) return
        autoplayJob = scope.launch {
            val seedId = youtubeSeedFor(seed) ?: return@launch
            val related = YtMusicRepository.radio(seedId).getOrNull() ?: return@launch
            if (song?.videoId != seed.videoId || index != queue.lastIndex) return@launch
            val extra = QueueBuilder.extend(
                queue, related, MAX_AUTOPLAY, preferVideos = seed.isVideo && seedId == seed.videoId, seed = seed,
            )
            if (extra.isEmpty()) return@launch
            queue = queue + extra.map { it.asQueueEntry(QueueTier.AUTOPLAY) }
            announce()
            preResolveNext()
            party.onLocalIntent()
        }
    }

    fun seekFraction(f: Float) { if (durationMs > 0) seekTo((f * durationMs).toLong()) }

    /**
     * YouTube's own stream for [videoId], the only path before addons existed. As on Android, with Premium
     * audio switched on ([YouTubePremium.on]) a Premium account gets Premium's audio from the first note
     * (Opus 256, which the engine streams as MP4); anything else plays the AAC.
     */
    private suspend fun youtube(videoId: String): Opened {
        if (YouTubePremium.on && videoId !in premiumFailed) {
            val premium = runCatching { StreamResolver.premiumStream(videoId) }.getOrNull()
            val length = premium?.url?.let { Regex("[?&]clen=(\\d+)").find(it)?.groupValues?.get(1)?.toLongOrNull() }
            if (premium != null && length != null) {
                NerdStats.onStreamPicked(videoId, premium.kbps)
                // audio/webm (Opus) takes the engine's Premium loader; audio/mp4 (AAC 256) streams as any AAC does.
                return Opened(premium.url, StreamResolver.mediaHeadersFor(premium.url), premium.mimeType.substringBefore(';').trim(), length, "YouTube", premium = true)
            }
        }
        val url = StreamResolver.resolve(videoId)
        // googlevideo URLs carry the format as ?mime=audio%2Fmp4
        val mime = url.substringAfter("mime=", "audio%2Fmp4").substringBefore('&').replace("%2F", "/")
        return Opened(url, StreamResolver.mediaHeadersFor(url), mime, StreamResolver.contentLength(videoId) ?: -1L, "YouTube")
    }

    /** Tracks whose Premium stream failed to play; they stay on the AAC for the session. */
    private val premiumFailed = mutableSetOf<String>()

    /** A source's answer as the engine wants it. A YouTube answer goes back through [youtube] for its headers and length. */
    private suspend fun fromSource(stream: SourceStream, pending: Deferred<SourceStream?>? = null): Opened {
        val config = stream.sourceConfigId?.let(SourceRegistry::config)
        if (config?.kind == SourceKind.YOUTUBE && stream.matchedId != null) return youtube(stream.matchedId!!)
        return Opened(
            url = stream.url,
            headers = stream.headers,
            mime = mimeOf(stream),
            length = -1L, // the loader learns the size from the first Content-Range
            sourceName = config?.displayName ?: "Source",
            format = stream.format,
            pending = pending,
            sourceConfigId = stream.sourceConfigId,
        )
    }

    /** The container AVPlayer should expect, from the codec the source stated or else the file extension. */
    private fun mimeOf(stream: SourceStream): String {
        val ext = stream.url.substringBefore('?').substringAfterLast('.', "").lowercase()
        return when (stream.format.codec ?: ext) {
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "aiff" -> "audio/aiff"
            "mp3" -> "audio/mpeg"
            "aac" -> if (ext == "aac") "audio/aac" else "audio/mp4" // bare ADTS vs AAC in MP4
            else -> "audio/mp4" // alac, m4a, mp4
        }
    }

    /**
     * Where Android decides which source plays a track (PlaybackService's resolver): a row that came from
     * a source is resolved by it, falling back through the rest; a YouTube row is offered to every source
     * ranked above YouTube first, racing YouTube itself so a slow addon costs nothing.
     *
     * [patient] is for the track after the one playing, where nobody is waiting: the lookup may take its
     * time and the lossless answer is preferred over the quick one.
     */
    private suspend fun open(song: Song, patient: Boolean): Opened {
        // A file in Local Music has nowhere else to come from; found by its path in Documents, since the app's
        // own folder moves between installs.
        if (song.isLocalFile) {
            val url = IosLocalMusic.fileUrl(song.videoId) ?: error("${song.title} is no longer in Local Music")
            return Opened(url, emptyMap(), audioMimeOf(url), -1L, ON_THIS_DEVICE)
        }
        // A downloaded copy always wins: no lookup, no network (a bad file falls back to the stream like any failed source).
        IosDownloads.fileUrl(song.videoId)?.let { url ->
            return Opened(url, emptyMap(), audioMimeOf(url), -1L, DOWNLOADED)
        }
        // Reverted by hand: YouTube's own audio, whatever the track was queued from, until "Upgrade quality".
        if (IosOriginalVersion.isPinned(song.videoId)) youtubeSeedFor(song)?.let { return youtube(it) }
        val target = TrackMatcher.targetOf(song)
        SourceRegistry.parseTrackKey(song.videoId)?.let { (configId, trackId) ->
            // Addon rows play as the row the listener picked, never its Atmos sibling or YouTube's copy (MIX_PARAM).
            val mix = if (SourceRegistry.config(configId)?.kind == SourceKind.ADDON) {
                when (song.sourceQuality) {
                    null -> SourceResolver.MIX_ANY
                    "DOLBY" -> SourceResolver.MIX_ATMOS
                    else -> SourceResolver.MIX_STEREO
                }
            } else null
            val late = CompletableDeferred<SourceStream?>()
            val askedAt = com.music.laya.platform.currentTimeMillis()
            val stream = withTimeoutOrNull(SUBSTITUTE_TIMEOUT_MS * 6) { SourceResolver.resolve(configId, trackId, target, mix, late) }
            TrackLog.d(
                "Laya",
                "iOS resolve of '${song.title}' (${SourceRegistry.config(configId)?.displayName ?: configId}) took " +
                    "${com.music.laya.platform.currentTimeMillis() - askedAt}ms → ${stream?.format?.summary ?: "nothing"}",
                about = song.videoId,
            )
            stream ?: error("No enabled source could serve ${song.title}")
            return fromSource(stream, late.takeIf { !it.isCompleted })
        }
        if (!SourceResolver.canSubstituteForYouTube()) return youtube(song.videoId)
        if (directActive()) {
            // Direct Source Stream (Android's DirectSourceGate): the sources are waited for and their answer plays
            // from the first note. YouTube only when nothing answered in time; a lookup still going swaps in later.
            val lookup = directLookup(song, target)
            val found = withTimeoutOrNull(DIRECT_LOOKUP_TIMEOUT_MS) { runCatching { lookup.await() }.getOrNull() }
            if (found != null) {
                val o = fromSource(found)
                return Opened(o.url, o.headers, o.mime, o.length, o.sourceName, o.format, sourceConfigId = o.sourceConfigId, direct = true)
            }
            val onYouTube = youtube(song.videoId)
            return if (lookup.isActive) Opened(onYouTube.url, onYouTube.headers, onYouTube.mime, onYouTube.length, onYouTube.sourceName, pending = lookup)
            else onYouTube
        }
        if (patient) {
            val warmed = runCatching { SourceResolver.prefetchSubstitute(target, patient = true) }.getOrNull()
            return warmed?.let { fromSource(it) } ?: youtube(song.videoId)
        }
        val late = CompletableDeferred<SourceStream?>()
        val lookup = scope.async(ioDispatcher) { withTimeoutOrNull(SUBSTITUTE_TIMEOUT_MS) { SourceResolver.substituteForYouTube(target, late) } }
        val fallback = scope.async(ioDispatcher) { runCatching { youtube(song.videoId) } }
        // First past the post. A YouTube answer that failed has not won anything; one that won starts the track,
        // and a FLAC found later swaps in.
        val quick: SourceStream? = select {
            lookup.onAwait { it }
            fallback.onAwait { r -> if (r.isSuccess) null else lookup.await() }
        }
        if (quick != null) {
            fallback.cancel()
            return fromSource(quick, late.takeIf { !it.isCompleted })
        }
        val onYouTube = fallback.await().getOrThrow()
        // The lookup is still looking (or missed): what it lands on later swaps in mid-song.
        return if (lookup.isActive) Opened(onYouTube.url, onYouTube.headers, onYouTube.mime, onYouTube.length, onYouTube.sourceName, pending = lookup)
        else onYouTube.also { late.cancel() }
    }

    private suspend fun resolveInto(song: Song, next: Boolean) = withContext(ioDispatcher) {
        val o = open(song, patient = next)
        hand(song, o, next)
        if (!next) watchUpgrade(song, o)
    }

    /** Gives the engine [o] and records what it is, for Karaoke and the nerd stats. */
    private fun hand(song: Song, o: Opened, next: Boolean, swap: Boolean = false) {
        streams[song.videoId] = KaraokeSource(o.url, o.headers, o.mime, o.length)
        if (o.sourceName != "YouTube") offSite += song.videoId else offSite -= song.videoId
        if (!next) playingFromSource = o.sourceName != "YouTube" && !o.isFile
        // Host only: addon URLs carry the owner's token in the path or query.
        TrackLog.d(
            "Laya",
            "iOS player ${if (next) "queued" else "opened"} via ${o.sourceName} (${runCatching { Url(o.url).host }.getOrDefault("?")}) " +
                "mime=${o.mime} declared=${o.format?.summary ?: "nothing"} ua=${if (o.headers.containsKey("User-Agent")) "custom" else "default"}",
            about = song.videoId,
        )
        NerdStats.recordSource(song.videoId, o.sourceName)
        o.format?.let { NerdStats.onSourceStream(song.videoId, it, o.sourceName) }
        if (!next) playingOpened = song.videoId to o else queuedOpened = song.videoId to o
        if (next) { syncTransition(); engine.setNext(o.url, o.headers, o.mime, o.length, chunkBytesFor(o.url)) } // plan first: the engine parks the track by it
        else if (swap) engine.swapCurrent(o.url, o.headers, o.mime, o.length, chunkBytesFor(o.url))
        else {
            engine.play(o.url, o.headers, o.mime, o.length, chunkBytesFor(o.url))
            // Queued behind the engine's own hop to the main thread, so it lands after the old track is stopped.
            scope.launch { handing = false }
        }
    }

    /**
     * Between [start] and the engine being handed the new track, its progress is still the old track's. Taken as
     * the new one's, it cleared [isLoading] and put the old position on the new song: a party was told the new
     * track at the old one's playhead (past the end of a shorter song, so it never played), and a retry resumed there.
     */
    private var handing = false

    /** What the engine was last handed as the next track, for the second look when it starts by itself. */
    @Volatile private var queuedOpened: Pair<String, Opened>? = null

    /** Direct Source Stream is on and has a source above YouTube to stream from; never in a party. */
    private fun directActive(): Boolean =
        AppSettings.directSourceStream.value && !ListenTogether.state.value.inParty && SourceResolver.directSources().isNotEmpty()

    /** One lookup per track, shared by the next-track prefetch and the play itself. */
    private val directLookups = com.music.laya.platform.ConcurrentMap<String, Deferred<SourceStream?>>()
    /** Tracks no source had (a clean miss), so a later play doesn't wait out the lookup again. ponytail: session-long. */
    private val directMissed = com.music.laya.platform.ConcurrentMap<String, Long>()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun directLookup(song: Song, target: TrackMatcher.Target): Deferred<SourceStream?> {
        val now = com.music.laya.platform.currentTimeMillis()
        directMissed[song.videoId]?.let { at -> if (now - at < DIRECT_MISS_KEPT_MS) return CompletableDeferred(null) }
        directLookups[song.videoId]?.takeIf { !it.isCompleted || runCatching { it.getCompleted() }.getOrNull() != null }?.let { return it }
        if (directLookups.size > 32) directLookups.clear()
        if (directMissed.size > 256) directMissed.clear()
        return scope.async(ioDispatcher) {
            // A row queued without a runtime can't be held to one; YouTube's is one metadata call away.
            val withLength = if (target.durationSec != null) target else target.copy(
                durationSec = withTimeoutOrNull(5_000) {
                    YtMusicRepository.trackLinks(song.videoId).getOrNull()?.durationText?.let(TrackMatcher::secondsOf)
                },
            )
            // ponytail: no preview-size check here (Android's StreamLengthProbe is JVM-only); the runtime match covers most.
            val answer = runCatching { SourceResolver.directStream(withLength) }.getOrNull()
            if (answer != null && answer.stream == null && !answer.errored) {
                directMissed[song.videoId] = com.music.laya.platform.currentTimeMillis()
            }
            answer?.stream
        }.also { directLookups[song.videoId] = it }
    }

    /**
     * Swaps to the better copy a source lands on while [song] is playing, at the same position and without a break
     * in the audio ([AudioEngine.swapCurrent]). Only when it is the same recording (runtime within the resolver's drift).
     *
     * Two steps, as Android's QualityUpgrade.lookAgain: the quick lookup still running when playback started gets
     * first refusal; then, if what plays is still short of a lossless request, every source is asked again with every
     * module waited for ([SourceResolver.upgradeFor]). The quick race gives up on a slow Tidal or Qobuz backend to
     * start the audio; without this second look the track stayed on JioSaavn's 320 or YouTube for its whole length.
     */
    private fun watchUpgrade(song: Song, o: Opened) {
        upgradeJob?.cancel()
        upgradeJob = scope.launch {
            var playing = o
            o.pending?.let { pending ->
                NerdStats.onLosslessRaceStart(song.videoId) // the player's "Upgrading quality" label, as on Android
                val better = try { runCatching { pending.await() }.getOrNull() } finally { NerdStats.onLosslessRaceEnd(song.videoId) }
                if (better != null) swapIn(song, better, o.format)?.let { playing = it }
            }
            if (this@IosPlayer.song?.videoId != song.videoId || !wantsSecondLook(song, playing)) return@launch
            val found = lookAgain(song, playing, byHand = false) ?: return@launch
            swapIn(song, found, playing.format)
        }
    }

    /** Whether [playing] is still short of what the connection asks for, and the sources may be asked again. */
    private fun wantsSecondLook(song: Song, playing: Opened): Boolean {
        if (playing.direct || playing.isFile || IosOriginalVersion.isPinned(song.videoId)) return false
        if (SourceRegistry.parseTrackKey(song.videoId) != null || !SourceResolver.canSubstituteForYouTube()) return false
        if (SourceResolver.requestForNow() !is StreamRequest.Lossless) return false
        val f = playing.format
        return f?.isLossless != true && f?.isDolbyAtmos != true
    }

    /** The patient search, matched against the runtime the engine reports (Android's effectiveTargetDuration). */
    private suspend fun lookAgain(song: Song, playing: Opened, byHand: Boolean): SourceStream? {
        val playingSec = withTimeoutOrNull(10_000) {
            while (durationMs <= 0) delay(250)
            (durationMs / 1000).toInt()
        } ?: return null
        val target = TrackMatcher.targetOf(song)
        val expected = target.durationSec
        val sec = if (expected != null && TrackMatcher.isSevereMismatch(expected, playingSec)) expected else playingSec
        NerdStats.onLosslessRaceStart(song.videoId)
        return try {
            withContext(ioDispatcher) {
                withTimeoutOrNull(SUBSTITUTE_TIMEOUT_MS * 2) {
                    runCatching {
                        SourceResolver.upgradeFor(target.copy(durationSec = sec), playing = playing.format, servedBy = playing.sourceConfigId, byHand = byHand)
                    }.getOrNull()
                }
            }
        } finally { NerdStats.onLosslessRaceEnd(song.videoId) }
    }

    /** Swaps [better] in under [song] if it beats [current] and is the same recording; the copy handed, or null. */
    private suspend fun swapIn(song: Song, better: SourceStream, current: StreamFormat?): Opened? {
        if (this.song?.videoId != song.videoId) return null
        if (!SourceResolver.worthSwapping(better.format, current)) return null
        val playingSec = durationMs.takeIf { it > 0 }?.let { (it / 1000).toInt() }
        if (!SourceResolver.sameRecordingAs(better.durationSec, playingSec)) {
            val copySec = better.durationSec
            if (copySec != null && playingSec != null) NerdStats.noteDurationMiss(song.videoId, sourceNameOf(better), copySec, playingSec)
            return null
        }
        if (durationMs - position.positionMs < UPGRADE_MIN_REMAINING_MS) return null
        val opened = withContext(ioDispatcher) { fromSource(better) }
        if (this.song?.videoId != song.videoId) return null
        hand(song, opened, next = false, swap = true) // the engine crossfades it in at the position it has reached
        NerdStats.clearUpgradeMiss(song.videoId)
        preResolveNext() // the swap dropped the engine's queued item
        return opened
    }

    private fun sourceNameOf(stream: SourceStream): String =
        stream.sourceConfigId?.let { SourceRegistry.config(it)?.displayName } ?: "Source"

    /** What the engine was last handed for the playing track — the copy a switch away keeps. */
    private var playingOpened: Pair<String, Opened>? = null

    /**
     * The copy each version of the playing track was on when it was switched away from — the
     * FLAC or AAC a source found, not just YouTube's — so switching back opens it again rather
     * than looking it up anew. For the length of the track.
     */
    private val versionOpened = mutableMapOf<String, Opened>()

    /** A switch between the playing track's music video and its audio-only release is under way. */
    var versionSwitching by mutableStateOf(false); private set

    /**
     * The audio/video switch, as the phone's: the playing track becomes [target] — its music video
     * or its audio-only release — from the moment it has reached, the engine crossfading the new
     * copy in without a break ([AudioEngine.swapCurrent]). The same queue entry, so the queue and a
     * party still see one item, and the same listen in history ([PlaybackTracker.onVersionSwapped]).
     */
    fun swapVersion(target: Song, onDone: (Boolean) -> Unit = {}) {
        val s = song ?: return onDone(false)
        if (versionSwitching || target.videoId == s.videoId) return onDone(false)
        versionSwitching = true
        val at = index
        val swapped = target.copy(
            queueTier = s.queueTier,
            queueEntryId = s.queueEntryId,
            radioName = s.radioName,
            playbackSource = s.playbackSource,
            playbackSourceType = s.playbackSourceType,
            playbackSourceId = s.playbackSourceId,
        )
        scope.launch {
            val ok = try {
                playingOpened?.takeIf { it.first == s.videoId }?.let { versionOpened[s.videoId] = it.second }
                val kept = versionOpened[swapped.videoId]
                val o = kept ?: withContext(ioDispatcher) {
                    if (swapped.isVideo) youtube(swapped.videoId) else open(swapped, patient = false)
                }
                if (song?.videoId != s.videoId || index != at) return@launch onDone(false)
                PlaybackTracker.onVersionSwapped(s, swapped)
                queue = queue.toMutableList().also { it[at] = swapped }
                NerdStats.onTrackTransition(swapped.videoId)
                hand(swapped, o, next = false, swap = true)
                if (kept == null && !swapped.isVideo) watchUpgrade(swapped, o)
                announce()
                preResolveNext() // the swap dropped the engine's queued item
                IosPlayerStore.saveQueue(queue, index)
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackLog.w("Laya", "iOS version switch failed for ${s.title}: ${e.message}", about = s.videoId)
                false
            } finally {
                versionSwitching = false
            }
            onDone(ok)
        }
    }

    /**
     * The playhead for Listen Together: read live off the engine, as Android reads ExoPlayer, falling back to the last
     * report run on by the time since (while casting, mid-hand-over, or a seek still landing).
     */
    internal fun partyPositionMs(): Long {
        if (!IosCast.active && pendingMs == null) engine.currentPositionMs().takeIf { it >= 0 }?.let { return it }
        return com.music.laya.playback.PartySyncLogic.livePositionMs(
            position.positionMs, position.sampledAtNanos, com.music.laya.platform.nanoTime(), isPlaying,
        )
    }

    /** Where the audio is now — the last reading run on by the time since while it plays — for the music video to follow. */
    fun audioClockMs(): Long {
        if (!isPlaying || isLoading) return position.positionMs
        return position.positionMs + (com.music.laya.platform.nanoTime() - position.sampledAtNanos) / 1_000_000
    }

    /** The player menu's "Revert to original": YouTube's own audio for this track from now on, swapped in without a break. */
    fun revertToOriginal() {
        val s = song ?: return
        if (!playingFromSource) return
        IosOriginalVersion.pin(s.videoId)
        upgradeJob?.cancel()
        scope.launch {
            runCatching {
                val id = withContext(ioDispatcher) { youtubeSeedFor(s) } ?: error("no YouTube match for ${s.title}")
                val o = withContext(ioDispatcher) { youtube(id) }
                if (song?.videoId != s.videoId) return@launch
                NerdStats.clearDeclared(s.videoId)
                hand(s, o, next = false, swap = true)
                preResolveNext()
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) return@onFailure
                IosOriginalVersion.unpin(s.videoId)
                IosPlayerHost.showMessage(Res.string.switch_to_youtube_failed, s.title)
            }
        }
    }

    /** The menu's "Upgrade quality": lifts a revert and asks the sources again now, swapping the copy in if one has the track. */
    fun upgradeQuality() {
        val s = song ?: return
        if (upgrading) return
        IosOriginalVersion.unpin(s.videoId)
        SourceRegistry.clearCompletedAddonTrackCalls() // a manual retry wants the addon's answer now, not a cached miss
        upgradeJob?.cancel()
        upgrading = true
        NerdStats.onLosslessRaceStart(s.videoId) // the player's "Upgrading quality" label, as on Android
        upgradeJob = scope.launch {
            try {
                val late = CompletableDeferred<SourceStream?>()
                val quick = withContext(ioDispatcher) {
                    withTimeoutOrNull(SUBSTITUTE_TIMEOUT_MS) { SourceResolver.substituteForYouTube(TrackMatcher.targetOf(s), late) ?: late.await() }
                }
                // Short of lossless (or nothing): the patient search, every module waited for, as Android's by-hand upgrade.
                val current = playingOpened?.takeIf { it.first == s.videoId }?.second
                val patient = if (quick == null || (SourceResolver.requestForNow() is StreamRequest.Lossless &&
                        quick.format.isLossless != true && !quick.format.isDolbyAtmos)) {
                    current?.let { lookAgain(s, it, byHand = true) }
                } else null
                val better = patient ?: quick
                NerdStats.onLosslessRaceEnd(s.videoId)
                if (song?.videoId != s.videoId) return@launch
                if (durationMs - position.positionMs < UPGRADE_MIN_REMAINING_MS) return@launch
                val playingSec = durationMs.takeIf { it > 0 }?.let { (it / 1000).toInt() }
                val betterSec = better?.durationSec
                if (better != null && betterSec != null && playingSec != null && !SourceResolver.sameRecordingAs(betterSec, playingSec)) {
                    NerdStats.noteDurationMiss(s.videoId, sourceNameOf(better), betterSec, playingSec)
                }
                if (better == null || !SourceResolver.sameRecordingAs(better.durationSec, playingSec)) {
                    IosPlayerHost.showMessage(Res.string.no_better_copy, s.title)
                    return@launch
                }
                val o = withContext(ioDispatcher) { fromSource(better) }
                if (song?.videoId != s.videoId) return@launch
                hand(s, o, next = false, swap = true)
                preResolveNext()
            } finally { upgrading = false; NerdStats.onLosslessRaceEnd(s.videoId) }
        }
    }

    private fun start(i: Int, fromMs: Long = 0) {
        cancelAutoMixVisual()
        // The last pair's seek-bar marker and nerd stats' "analysed": automix() states this pair's once the track
        // reports a length.
        AppSettings.smartTransitionWindow.value = null
        AppSettings.smartAnalysis.value = SmartAnalysis()
        transitionAtMs = -1
        // A track starting: what the last one's versions were playing is no longer wanted.
        versionOpened.clear()
        val song = queue.getOrNull(i) ?: return
        ListeningRecorder.onStopped() // as PlaybackService on a transition: repeat-one's second pass must not continue the first
        // YouTube history: close the outgoing play. A retry of the same track mid-way (recover) is not a new play.
        if (fromMs == 0L || song.videoId != this.song?.videoId) { PlaybackTracker.onTrackChanged(trackedSec); trackedSec = 0 }
        index = i
        NerdStats.onTrackTransition(song.videoId)
        TrackLog.onTrackStarted(song.videoId)
        pendingMs = null
        isLoading = true
        handing = true
        durationMs = 0
        position.report(fromMs)
        IosPlayerStore.saveQueue(queue, i)
        IosPlayerStore.saveState(fromMs, 0)
        nextJob?.cancel()
        upgradeJob?.cancel()
        startJob?.cancel()
        if (IosCast.active) return castLoad(song, fromMs, play = true)
        startJob = scope.launch {
            runCatching { resolveInto(song, next = false) }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) return@onFailure
                    println("IosPlayer: ${it.message ?: it}")
                    if (it is StreamResolver.PermanentlyUnplayableException) {
                        isLoading = false
                        IosPlayerHost.showMessage(Res.string.couldnt_play_song, song.title)
                    } else recover(song, it.message ?: "resolve failed", 0)
                }
                .onSuccess { if (fromMs > 0) engine.seekTo(fromMs); announce(); preResolveNext(); topUpAutoplay() }
        }
    }

    private fun announce() {
        Karaoke.trackChanged(song?.videoId) // karaoke is per song, as on Android
        bindKaraoke()
        // Sized for the lock screen, which shows the cover up to its full width: the track's own
        // URL is a list row's thumbnail (often 60 or 120 px) and came out blurred there (#27).
        song?.let { engine.setNowPlaying(it.title, it.artist, it.albumName, it.artworkAt(LOCK_SCREEN_ART_PX) ?: it.thumbnailUrl) }
        engine.setQueueCapabilities(hasNext, hasPrevious)
        song?.let(::announceAnimatedArtwork)
    }

    private var animatedArtworkJob: Job? = null

    /**
     * The track's animated cover for the lock screen (#90), under the same rules as the player's: the setting on, and
     * not on mobile data unless that is allowed too. iOS takes only a file, so the clip is the one kept on disk for the
     * player ([IosClipCache]), fetched once if it isn't there yet. Apple, Tidal or Community motion art, never a
     * Spotify Canvas: see [com.music.laya.data.canvas.CanvasRepository.lockScreenCanvasFor].
     */
    private fun announceAnimatedArtwork(track: Song) {
        animatedArtworkJob?.cancel()
        val allowed = AppSettings.animatedCanvas.value &&
            (AppSettings.meteredConnection.value != true || AppSettings.canvasOverCellular.value)
        if (!allowed) return
        animatedArtworkJob = scope.launch {
            val file = withContext(Dispatchers.Default) {
                val canvas = com.music.laya.data.canvas.CanvasRepository.lockScreenCanvasFor(track) ?: return@withContext null
                // The tall rendition where Apple has one: the iPhone's lock screen takes only 3:4 (#90).
                val url = canvas.tallUrl ?: canvas.url
                url.takeIf { it.startsWith("file:") } ?: IosClipCache.fileFor(url)
            } ?: return@launch
            if (song?.videoId == track.videoId) engine.setAnimatedArtwork(track.title, file)
        }
    }

    /** Hands the tap the neural vocal of the track playing (Android's bindKaraoke), or nothing to stay on classic. */
    private fun bindKaraoke() {
        val id = song?.videoId
        val source = id?.let { streams[it] }
        val native = IosKaraoke.native
        IosDsp.bindStems(
            if (source == null || native == null || !(Karaoke.enabled.value || Karaoke.warm.value)) null
            else KaraokeStems.forTrack(id, id) {
                native.openPcm(source.url, source.headers, source.mime, source.length, chunkBytesFor(source.url))?.let(::IosPcmStream)
            },
        )
    }

    /** Resolves the following track now so the engine can start it gaplessly. */
    private fun preResolveNext() {
        if (IosCast.active) return castReconcile()
        nextJob?.cancel()
        preloaded = autoNext()
        val upcoming = queue.getOrNull(preloaded) ?: return engine.clearNext()
        val at = preloaded
        nextJob = scope.launch {
            runCatching {
                // Direct Source Stream: nothing is fetched for the next track until it is within the window of playing.
                if (directActive() && SourceRegistry.parseTrackKey(upcoming.videoId) == null) {
                    // Android's automix_opus reads: Automix measures YouTube's copy now, while the play waits for the
                    // window, or the next track is analysed too late to blend. The play's copy replaces it in hand().
                    if (AppSettings.smartFadeEnabled.value && !upcoming.isVideo && streams[upcoming.videoId] == null) {
                        runCatching { youtube(upcoming.videoId) }.getOrNull()?.let { yt ->
                            if (streams[upcoming.videoId] == null) streams[upcoming.videoId] = KaraokeSource(yt.url, yt.headers, yt.mime, yt.length)
                        }
                    }
                    // Counted to the fade, as Android's gate. Under Automix only until this track has loaded: the
                    // lookup alone took most of the window (measured: a seek 14 s ahead of a blend, Tidal queued and
                    // ready 4.5 s after it began, "window missed"). The engine still fetches no audio for the next
                    // track until it is near (materializeNextIfDue), which a seek near the end triggers at once.
                    while (durationMs <= 0 || (!AppSettings.smartFadeEnabled.value &&
                            transitionAtMs.takeIf { it > 0 }.let { it ?: durationMs } - position.positionMs > DIRECT_WINDOW_MS)) delay(1_000)
                }
                // "Prefer music-only": the next video becomes its audio release now, before the
                // transition, so AutoMix (which never mixes into a video) can blend into it.
                val audio = if (MusicVideoChoice.swapAheadWanted(upcoming, ListenTogether.state.value.inParty)) {
                    YtMusicRepository.resolveAudio(upcoming).takeIf { it.videoId != upcoming.videoId }
                } else null
                val next = if (audio != null && queue.getOrNull(at) === upcoming) {
                    MusicVideoChoice.audioInPlaceOf(upcoming, audio).also { swapped ->
                        queue = queue.toMutableList().also { it[at] = swapped }
                        IosPlayerStore.saveQueue(queue, index)
                    }
                } else upcoming
                resolveInto(next, next = true)
            }
        }
    }

    // ---- Cast (Android's CastPlayback): this queue stays, the receiver owns the clock ----

    private fun pauseOut() = if (IosCast.active) IosCast.native?.pause() else engine.pause()
    private fun resumeOut() = if (IosCast.active) IosCast.native?.play() else engine.resume()

    /** The track whose load the receiver has not answered yet; its status, not the old one's, is believed meanwhile. */
    private var castLoading: String? = null
    private var castSeekAt = 0.0
    private var castReconcileJob: Job? = null

    /** What the receiver can open by itself, or null (with a notice) for a local file or a source that needs headers. */
    private suspend fun castItem(s: Song, patient: Boolean): CastItem? {
        val o = withContext(ioDispatcher) { runCatching { open(s, patient) }.getOrNull() }
        if (o == null || o.isFile || (o.sourceName != "YouTube" && o.headers.isNotEmpty())) return null
        return CastItem(o.url, o.mime, s.videoId, s.title, s.artist, s.albumName, s.thumbnailUrl?.takeIf { it.startsWith("http") })
    }

    private fun castLoad(s: Song, at: Long, play: Boolean) {
        val native = IosCast.native ?: return
        castLoading = s.videoId
        isLoading = true
        position.report(at)
        pendingMs = null
        if (play && at == 0L && native.jumpTo(s.videoId)) { announce(); castReconcile(); return } // already queued there: instant
        startJob = scope.launch {
            val item = castItem(s, patient = false)
            if (item == null || !IosCast.active || song?.videoId != s.videoId) {
                if (item == null) { IosPlayerHost.showMessage(Res.string.cant_cast_track); castLoading = null; isLoading = false }
                return@launch
            }
            native.load(item, at, play)
            announce()
        }
    }

    internal fun castBegan(resumed: Boolean) {
        val s = song ?: return
        val playing = isPlaying
        val at = pendingMs ?: position.positionMs
        engine.pause()
        syncTransition()
        IosVolume.setter = { IosCast.native?.setVolume(it) }
        // A session that outlived the app and is already on this track keeps going instead of restarting.
        if (resumed && IosCast.native?.currentMediaId() == s.videoId) { pendingMs = null; castReconcile() } else castLoad(s, at, play = playing)
    }

    /** The receiver let go: its place comes back to the phone, paused unless the listener chose "Stop casting" while it played. */
    internal fun castEnded(resumeHere: Boolean) {
        castLoading = null
        IosVolume.setter = ::setLocalVolume
        IosVolume.level.value = localVolume()
        val at = position.positionMs
        val was = isPlaying
        isPlaying = false
        isLoading = false
        if (song == null) return
        if (resumeHere && was) start(index, at) else pendingMs = at
    }

    internal fun castStatus(mediaId: String?, positionMs: Long, durationMs: Long, state: Int) {
        val loading = castLoading
        if (loading != null) {
            if (state == 5) { castLoading = null; isLoading = false; IosPlayerHost.showMessage(Res.string.cant_cast_track); return }
            if (mediaId != loading || state !in 1..2) return
            castLoading = null
            castReconcile()
        } else if (mediaId != null && mediaId != song?.videoId) { // the receiver moved on by itself, or its own remote did
            val to = queue.indices.filter { queue[it].videoId == mediaId }.minByOrNull { kotlin.math.abs(it - index) } ?: return
            index = to
            NerdStats.onTrackTransition(mediaId)
            IosPlayerStore.saveQueue(queue, index)
            announce()
            castReconcile()
            topUpAutoplay()
            party.onLocalIntent()
        }
        isPlaying = state == 1
        isLoading = state == 3
        if (durationMs > 0) this.durationMs = durationMs
        // A seek is asked now and answered a moment later; until then the receiver's clock still reads the old place.
        if (NSDate().timeIntervalSinceReferenceDate - castSeekAt > 1.5) position.report(positionMs)
        if (state == 4) autoNext().let { if (it >= 0) start(it) else isPlaying = false } // ran out of the few tracks it holds
        IosScrobbler.onTick(song, isPlaying, position.positionMs, this.durationMs)
        if (!isPlaying && song != null) saveState()
    }

    /** Makes the receiver's queue after the playing track match the next few of ours (Android's reconcileOnce). */
    private fun castReconcile() {
        castReconcileJob?.cancel()
        castReconcileJob = scope.launch {
            delay(300) // let the receiver's own status catch up with whatever just changed it
            val native = IosCast.native ?: return@launch
            if (castLoading != null || !IosCast.active) return@launch
            val want = if (AppSettings.repeatMode.value == RepeatModes.ONE) emptyList() else queue.drop(index + 1).take(CAST_AHEAD)
            val have = native.aheadIds()
            var keep = 0
            while (keep < have.size && keep < want.size && have[keep] == want[keep].videoId) keep++
            if (keep == have.size && keep == want.size) return@launch
            if (keep < have.size) native.trimAhead(keep)
            val playing = song?.videoId
            for (next in want.drop(keep)) {
                val item = castItem(next, patient = true) ?: break
                if (!IosCast.active || song?.videoId != playing) return@launch
                native.append(item)
            }
        }
    }

    override fun onProgress(positionMs: Long, durationMs: Long, isPlaying: Boolean, isBuffering: Boolean) {
        if (IosCast.active) { // the receiver owns the clock; a lock-screen Play that woke this engine goes to it instead
            if (isPlaying) { engine.pause(); IosCast.native?.play() }
            return
        }
        if (handing && isLoading) return
        position.report(positionMs)
        // A blend starts the incoming track at its cue, well past 0: a jump the lyrics must take, not steer towards.
        if (advanced) { advanced = false; position.seeks++ }
        this.durationMs = durationMs
        this.isPlaying = isPlaying
        isLoading = isBuffering
        recordListening(isPlaying, durationMs)
        IosScrobbler.onTick(song, isPlaying, positionMs, durationMs)
        if (isPlaying && AppSettings.smartFadeEnabled.value && pendingMs == null) syncTransition()
        // Position about every 5 s while playing, and straight away on pause.
        val now = NSDate().timeIntervalSinceReferenceDate.toLong()
        if (pendingMs == null && song != null && (!isPlaying || now - lastSavedAt >= 5)) { lastSavedAt = now; saveState() }
    }

    /** Set by [onAdvancedToNext] until the new track's first reading (see [onProgress]). */
    private var advanced = false

    private var lastListenTickAt = 0L
    /** Last position reported to PlaybackTracker, which closes a play out on it. */
    private var trackedSec = 0L

    /** PlaybackService's sampler: a tick every PROGRESS_SAMPLE_MS while audio plays, and a stop the moment it does not. */
    private fun recordListening(playing: Boolean, durationMs: Long) {
        val now = currentTimeMillis()
        if (!playing) {
            if (lastListenTickAt != 0L) { lastListenTickAt = 0L; ListeningRecorder.onStopped() }
            return
        }
        if (now - lastListenTickAt < LISTEN_SAMPLE_MS) return
        lastListenTickAt = now
        song?.let { ListeningRecorder.onSample(it, durationMs) }
        // The account's history (PlaybackService's sampler): registers the play once audible, then reports watch time.
        song?.let { s ->
            trackedSec = position.positionMs / 1000
            PlaybackTracker.onPlaying(s)
            PlaybackTracker.onProgress(s.videoId, trackedSec)
        }
    }

    override fun onAudioFormat(mimeType: String?, sampleRateHz: Int, channels: Int, bitDepth: Int, bitrateKbps: Int) {
        val id = song?.videoId ?: return
        val lossless = NerdStats.isLosslessMime(mimeType)
        // The resolver's figure first (as Android); AVFoundation's estimate off a half-loaded stream only as a fallback.
        // A lossless source states no bitrate worth trusting; the engine's figure (bytes over runtime) is the measured one.
        val (kbps, provenance) = NerdStats.sourceBitrate(id) { bitrateKbps.takeIf { it > 0 } }
            ?: bitrateKbps.takeIf { it > 0 && lossless }?.let { it to TelemetryProvenance.MEASURED }
            ?: (null to TelemetryProvenance.UNKNOWN)
        println("IosPlayer: decoder reports $mimeType ${sampleRateHz}Hz ${channels}ch ${bitDepth}-bit ${bitrateKbps}kbps; source said ${NerdStats.declaredFormat(id)?.summary ?: "nothing"}")
        NerdStats.publish(
            NerdStats.Snapshot(
                mimeType = mimeType,
                bitrateKbps = kbps,
                sampleRateHz = sampleRateHz.takeIf { it > 0 },
                channels = channels.takeIf { it > 0 },
                bitDepth = bitDepth.takeIf { lossless && it > 0 },
                sourceName = NerdStats.exactSourceFor(id) ?: "YouTube",
                bitrateProvenance = provenance,
                claimed = NerdStats.declaredFormat(id),
                mediaId = id,
            ),
            NerdStats.currentGeneration,
        )
        IosPlayerHost.outputFormat.value = com.music.laya.ui.player.OutputFormatUi(outputSummary(), (outputRateHz() ?: 0) > 48_000)
    }

    override fun onEnded() {
        if (IosCast.active) return
        if (sleepAfterTrack) { cancelSleep(); isPlaying = false; PlaybackTracker.onPlaybackFinished(trackedSec); IosScrobbler.onStopped(); return }
        val ended = song?.videoId
        // In a party another device may already have moved everyone on: follow it, don't race it.
        if (party.followsPartyAfter(ended)) return
        autoNext().let { if (it >= 0) start(it) else { isPlaying = false; PlaybackTracker.onPlaybackFinished(trackedSec); IosScrobbler.onStopped() } }
        party.onLocalIntent(endedVideoId = ended)
    }

    override fun onAdvancedToNext() {
        if (IosCast.active) return
        ListeningRecorder.onStopped()
        PlaybackTracker.onTrackChanged(trackedSec)
        trackedSec = 0
        val ended = song?.videoId
        index = preloaded
        if (sleepAfterTrack) { cancelSleep(); engine.pause() }
        NerdStats.onTrackTransition(song?.videoId)
        // A gapless or blended start never went through hand(next = false): what it plays is noted here.
        val queued = queuedOpened?.takeIf { it.first == song?.videoId }?.second
        queuedOpened = null
        val now = song
        if (now != null && queued != null) {
            playingOpened = now.videoId to queued
            watchUpgrade(now, queued) // a gapless start gets the second look a tapped one does
        }
        position.report(0)
        advanced = true
        transitionAtMs = -1 // the last track's fade; this one's is planned on its ticks
        IosPlayerStore.saveQueue(queue, index)
        announce()
        preResolveNext()
        topUpAutoplay()
        party.onLocalIntent(endedVideoId = ended)
    }

    override fun onError(message: String, httpStatus: Int) {
        println("IosPlayer: $message ($httpStatus)")
        val failed = song ?: run { isLoading = false; return }
        if (playingOpened?.let { it.first == failed.videoId && it.second.premium } == true) premiumFailed += failed.videoId
        // Android's PlaybackFallback: a source that failed after being picked is not asked again, YouTube plays instead.
        if (!offSite.remove(failed.videoId)) return recover(failed, "$message ($httpStatus)", httpStatus)
        val via = NerdStats.exactSourceFor(failed.videoId) ?: "source"
        // The failed source is not asked again for this track, so the next-ranked one (JioSaavn, say) gets its turn,
        // and YouTube when none is left. Without this every retry substituted the same broken copy again.
        val failedSource = playingOpened?.takeIf { it.first == failed.videoId }?.second?.sourceConfigId
        failedSource?.let { SourceResolver.notePlaybackFailed(TrackMatcher.targetOf(failed), it) }
        TrackLog.w("Laya", "$via failed to play: $message ($httpStatus), trying the next source", about = failed.videoId)
        NerdStats.clearDeclared(failed.videoId)
        val at = position.positionMs
        upgradeJob?.cancel()
        startJob = scope.launch {
            runCatching {
                val o = withContext(ioDispatcher) {
                    // A downloaded copy, or a source that can't be named, has nothing to skip: straight to YouTube.
                    (if (failedSource != null) runCatching { open(failed, patient = false) }.getOrNull() else null)
                        ?: youtube(youtubeSeedFor(failed) ?: error("no YouTube match for ${failed.title}"))
                }
                if (song?.videoId != failed.videoId) return@launch
                hand(failed, o, next = false)
                if (at > 0) engine.seekTo(at)
                watchUpgrade(failed, o)
                preResolveNext()
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) return@onFailure
                isLoading = false
                println("IosPlayer: fallback after a failed source failed: ${it.message ?: it}")
            }
        }
    }

    private var recoverFor: String? = null
    private var recoverCount = 0
    private var recoverAt = 0.0

    /**
     * A track that broke (a dropped connection, a refused URL) starts again where it stopped, with a fresh
     * URL when the old one was refused. It is never skipped: after [MAX_RECOVERIES] it waits, paused, for Play.
     */
    private fun recover(failed: Song, reason: String, httpStatus: Int) {
        if (httpStatus > 0) streams[failed.videoId]?.url?.let { StreamResolver.onPlaybackRefused(it, httpStatus) }
        val now = NSDate().timeIntervalSinceReferenceDate
        if (recoverFor != failed.videoId || now - recoverAt > 60) { recoverFor = failed.videoId; recoverCount = 0 }
        recoverAt = now
        val at = pendingMs ?: position.positionMs
        // A break in the last seconds is the end of the track (the engine says so too): retrying there replays the tail.
        if (durationMs > 0 && at >= durationMs - 3_000) { TrackLog.d("Laya", "broke at the end ($reason); moving on", about = failed.videoId); return onEnded() }
        if (++recoverCount > MAX_RECOVERIES) {
            TrackLog.w("Laya", "gave up after $MAX_RECOVERIES retries: $reason", about = failed.videoId)
            isLoading = false
            isPlaying = false
            pendingMs = at // Play tries again from here
            IosPlayerHost.showMessage(Res.string.couldnt_play_song, failed.title)
            return
        }
        TrackLog.w("Laya", "playback broke ($reason); retry $recoverCount at ${at} ms", about = failed.videoId)
        isLoading = true
        scope.launch {
            delay(recoverCount * 1000L)
            if (song?.videoId == failed.videoId) start(index, at)
        }
    }

    override fun onVolumeChanged(level: Float) {
        if (!IosCast.active && !AppSettings.independentVolume.value) IosVolume.level.value = level
    }

    /** The volume bar's level on this phone: the app's own with "In-app volume" on, the system's otherwise. */
    private fun localVolume(): Float =
        if (AppSettings.independentVolume.value) AppSettings.appVolume.value else engine.systemVolume()

    private fun setLocalVolume(level: Float) {
        if (AppSettings.independentVolume.value) AppSettings.setAppVolume(level) else engine.setSystemVolume(level)
    }
    // The lock screen, Control Center and headphones are the listener's own buttons: they go where the app's do, so
    // a party hears them. Straight to the engine, a pause was undone by the next reconcile within a second.
    override fun onRemotePlayPause(play: Boolean) = setPlaying(play)
    override fun onRemoteSeek(positionMs: Long) = seekTo(positionMs)
    override fun onSystemPause() = party.onSystemPause()
    override fun onRemoteNext() = next()
    override fun onRemotePrevious() = previous()
    override fun onRemoteLike() { onRemoteLike?.invoke() }

    /** The app's own like toggle, for the lock screen's Like / Favorite. Set by the UI, which owns likes. */
    var onRemoteLike: (() -> Unit)? = null
    fun setLockScreenLike(available: Boolean, liked: Boolean) = engine.setLikeState(available, liked)
}

/** The member a party's AutoPlay queue comes from: the host, else the lowest id among those connected. */
/** The lock screen and Control Center cover: a Pro Max's lock screen is 1290 px across. */
private const val LOCK_SCREEN_ART_PX = 1200

/** PlaybackService.PROGRESS_SAMPLE_MS: the listening record is fed on this beat. */
private const val LISTEN_SAMPLE_MS = 5_000L

private fun partyAutoplaySupplier(party: ListenTogether.State): String? {
    val host = party.members.firstOrNull { it.isHost && it.connected }?.memberId
    if (party.hostOnlyControl) return host
    return host ?: party.members.asSequence().filter { it.connected }.minByOrNull { it.memberId }?.memberId
}
