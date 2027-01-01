package com.music.laya.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.music.laya.data.canvas.CanvasArtwork
import com.music.laya.data.innertube.InnertubeParser
import com.music.laya.data.model.HomeShelf
import com.music.laya.data.model.LikeStatus
import com.music.laya.data.model.Song
import com.music.laya.data.model.artworkAt
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.add_to_playlist
import com.music.laya.sharedui.resources.back
import com.music.laya.sharedui.resources.preview
import com.music.laya.sharedui.resources.preview_empty
import com.music.laya.sharedui.resources.preview_play_full
import com.music.laya.sharedui.resources.preview_subtitle
import com.music.laya.sharedui.resources.like
import com.music.laya.sharedui.resources.more
import com.music.laya.sharedui.resources.mute
import com.music.laya.sharedui.resources.play
import com.music.laya.sharedui.resources.share
import com.music.laya.sharedui.resources.unmute
import com.music.laya.ui.components.LocalAppBackdrop
import com.music.laya.ui.components.backdrop.backdrops.layerBackdrop
import com.music.laya.ui.components.backdrop.backdrops.rememberLayerBackdrop
import com.music.laya.ui.components.isGlassSupported
import com.music.laya.ui.components.liquidGlass
import com.music.laya.ui.icons.LayaIcons
import com.music.laya.ui.rememberIsForeground
import com.music.laya.ui.player.CanvasArtworkPlayer
import com.music.laya.ui.player.KeepScreenOn
import com.music.laya.ui.player.artistCredits
import com.music.laya.ui.theme.LockPortrait
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.music.laya.data.preview.ItunesPreview
import com.music.laya.data.innertube.InnerTubeXResolver
import com.music.laya.data.bestpart.BestPart
import com.music.laya.data.stats.ArtistFacts
import com.music.laya.data.model.SearchFilter
import com.music.laya.data.model.SearchResult
import com.music.laya.data.model.durationMillis
import com.music.laya.data.preview.ItunesPreviews
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlin.random.Random
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import com.music.laya.data.canvas.CanvasRepository
import com.music.laya.data.canvas.CanvasSource
import com.music.laya.data.canvas.SpotifyCanvas
import com.music.laya.data.canvas.normalizeForMatch
import com.music.laya.data.canvas.splitArtists
import com.music.laya.data.settings.AppSettings
import com.music.laya.platform.ConcurrentMap
import com.music.laya.data.YtMusicRepository
import com.music.laya.data.MonotonicClock
import com.music.laya.data.aifilter.AiSongs
import org.jetbrains.compose.resources.stringResource

/**
 * Preview's own player for the clips, apart from the app's player: a preview
 * touches neither the queue nor the listening history. Read from the main thread.
 */
interface ClipPlayer {
    /** Starts [url] from its top, unpaused. */
    fun play(url: String)
    /** Fetches [url] to disk ahead of its [play], without playing anything. */
    fun prefetch(url: String)
    /** Loads [url], paused, on a second player, for the next [play] of it to start at once. */
    fun ready(url: String)
    fun setPaused(paused: Boolean)
    fun setMuted(muted: Boolean)
    /** How far into the clip, or -1 until it has started. */
    val positionMs: Long
    /** The clip has run out, or failed. */
    val ended: Boolean
    fun release()
}

/** A song in the feed: the video shown, silent, and the Apple clip heard over it. */
internal class PreviewItem(val song: Song, val video: CanvasArtwork, val preview: ItunesPreview)

/**
 * The picture for [song]'s page. With Spotify connected, its Canvas when it has one, as Muzo's
 * reel shows; else its music video, through the HLS playlist the Canvas player plays muted on
 * both platforms. Nothing else: Apple's and Tidal's motion covers are mostly the still cover
 * barely moving, which on a reel reads as a picture where a video should be.
 */
private suspend fun videoFor(song: Song): CanvasArtwork? {
    spotifyCanvas(song)?.let { return it }
    val video = (if (song.isVideo) song else YtMusicRepository.resolveVideo(song))?.takeIf { isOwnVideo(it, song) }
    val playlist = video?.let { runCatching { InnerTubeXResolver.videoHlsManifest(it.videoId) }.getOrNull() }
        ?: return null
    // The part people replay most (the hook, the dance), as Muzo's reel opens mid-video; a third
    // in when YouTube has no curve for it, past the label card and the intro either way.
    val start = runCatching { BestPart.startFor(video) }.getOrNull()
        ?: (video.durationText.durationMillis() * 3 / 10)
    return CanvasArtwork(url = playlist, title = song.title, artist = song.artist, startMs = start)
}

/** Spotify's lookups for the reel, a couple at a time: the feed tries a seed's whole radio at once. */
private val spotifyLookups = Semaphore(2)

/**
 * [song]'s Spotify Canvas, when the listener has Spotify connected and the song has one. Handed
 * to [CanvasRepository] as the song's canvas, so "Play full song" opens on the same clip, its
 * bytes already on disk, without a second search.
 */
private suspend fun spotifyCanvas(song: Song): CanvasArtwork? {
    if (AppSettings.spotifySpdcToken.value.isBlank()) return null
    CanvasRepository.cached(song)?.takeIf { it.source == CanvasSource.SPOTIFY }?.let { return it }
    val found = spotifyLookups.withPermit {
        withTimeoutOrNull(8_000) { runCatching { SpotifyCanvas.search(song.title, song.artist, song.albumName) }.getOrNull() }
    }?.takeIf { it.matches(song.title, song.artist, null) } ?: return null
    CanvasRepository.adopt(song, found)
    return found
}

/**
 * Whether [video] is [song]'s own: the label's official video, or an upload on the artist's own
 * channel. Never a lyric video, nor a fan's or another label's re-upload, which the player's
 * video switch will settle for but a reel shouldn't.
 */
private fun isOwnVideo(video: Song, song: Song): Boolean {
    if (with(YtMusicRepository) { video.isLyricVideo() }) return false
    if (video.videoType == "OMV") return true
    fun key(name: String) = name.normalizeForMatch().replace(" ", "").removeSuffix("vevo")
    val credited = splitArtists(song.artist).map(::key).toSet()
    return splitArtists(video.artist).any { key(it) in credited }
}

/**
 * How far to zoom [frame] (a frame of the clip as shown) so black bars cut into the video itself
 * (a widescreen film inside a 16:9 frame) fall off the screen's top and bottom: 1 when it has
 * none, null when the frame is all dark and says nothing either way.
 */
internal fun letterboxZoom(frame: ImageBitmap): Float? {
    val px = frame.toPixelMap()
    return letterboxZoom(px.width, px.height) { x, y -> px[x, y].let { maxOf(it.red, it.green, it.blue) } }
}

/** [letterboxZoom] over a [w] by [h] frame whose pixel at x, y is as bright as [brightness] says (0..1). */
internal fun letterboxZoom(w: Int, h: Int, brightness: (Int, Int) -> Float): Float? {
    fun dark(y: Int) = (0 until w).all { x -> brightness(x, y) < 0.08f }
    val top = (0 until h).firstOrNull { !dark(it) } ?: return null
    val bottom = h - 1 - (h - 1 downTo 0).first { !dark(it) }
    // Bars come in pairs; a dark sky over a lit street is a scene, kept as it is.
    val bar = minOf(top, bottom)
    return (h.toFloat() / (h - 2 * bar)).coerceIn(1f, 1.8f)
}

/** Songs found to have no video this session: another seed's radio bringing one back isn't looked up again. */
private val noVideo = ConcurrentMap<String, Unit>()

/**
 * [song] with a video to show and an Apple clip to hear, or null: Preview is a reel, and a song
 * with only a still cover is left out. The video is found first, so Apple (which allows few
 * lookups a minute) is asked only about songs that will be shown.
 */
internal suspend fun previewItem(song: Song): PreviewItem? {
    if (song.videoId in noVideo) return null
    val video = runCatching { videoFor(song) }.getOrNull()
    if (video == null) {
        noVideo[song.videoId] = Unit
        return null
    }
    return ItunesPreviews.find(song)?.let { PreviewItem(song, video, it) }
}

/**
 * [songs] without the AI-generated ones, whatever the hide-AI setting says: Preview
 * promotes what it plays, and that is no place for them. Unchecked songs are looked up
 * first; one still unknown after the wait is kept, and passed over later if it is flagged.
 */
internal suspend fun withoutAi(songs: List<Song>): List<Song> {
    withTimeoutOrNull(8_000) { AiSongs.check(songs.map { it.videoId }) }
    return songs.filterNot { AiSongs.isAi(it.videoId) }
}

/**
 * The pages around the one in view readied ahead, video and sound alike: the upper limit, so
 * the reel never holds more than these at once whatever else changes. Each has its video loaded
 * (paused on its frame) and its clip fetched; the next one's clip is loaded on the second player.
 */
private const val READY_BEHIND = 1
private const val READY_AHEAD = 2
private val READY = -READY_BEHIND..READY_AHEAD

/** How many of the listener's most played songs seed the feed. */
internal const val PREVIEW_SEEDS = 15

/** How many of the ranked pool are tried after each seed; only those with a video join the feed. */
internal const val PER_SEED = 6

/** Re-cuts of a song rather than a song: Muzo leaves these out of its reel too. */
private val VARIANT = Regex("(?i)\\b(sped ?up|speed ?up|slowed|reverb|lo-?fi|nightcore|8d audio)\\b")

internal fun isVariant(song: Song): Boolean = VARIANT.containsMatchIn(song.title)

/** Home's own Recents shelf: songs just heard, which are no discovery. */
private const val RECENTS_SHELF = "Recents"

/**
 * The songs Preview previews: every track card on the listener's Home feed,
 * which YouTube Music already picks from their listening, once each.
 */
fun previewSongs(shelves: List<HomeShelf>): List<Song> =
    shelves.asSequence()
        .filter { it.title != RECENTS_SHELF }
        .flatMap { it.items.asSequence() }
        .mapNotNull { item ->
            item.videoId?.let { Song(it, item.title, InnertubeParser.artistFromSubtitle(item.subtitle), item.thumbnailUrl) }
        }
        .distinctBy { it.videoId }
        .toList()

/**
 * Preview: a vertical feed of previews, one full-screen song at a time, as
 * reels are. Each settled page plays Apple's 30-second clip of its song in
 * [clips], then moves on; "Play full song" hands the song to the app's player.
 * [clips] is released as Preview closes.
 */
@Composable
fun PreviewScreen(
    shelves: List<HomeShelf>,
    clips: ClipPlayer,
    /** The app's own player is playing: started from its widget, notification or lock screen. */
    appPlaying: Boolean,
    /** Stops the app's own player, for a clip the listener resumes. */
    onPauseApp: () -> Unit,
    likeStatuses: Map<String, LikeStatus>,
    onPlayFull: (Song) -> Unit,
    onToggleLike: (Song) -> Unit,
    onAddToPlaylist: (Song) -> Unit,
    onShare: (Song) -> Unit,
    onMore: (Song) -> Unit,
    onOpenArtist: (browseId: String?, name: String) -> Unit,
    onClose: () -> Unit,
) {
    // The reel was warmed before the tap (see [PreviewFeed]): what is ready and not yet seen
    // shows at once, and what the feed finds from here joins the tail.
    DisposableEffect(Unit) {
        PreviewFeed.open(shelves)
        onDispose { PreviewFeed.close() }
    }
    // Back from an artist opened here: the song left on first, then the rest as before.
    val unseenAtOpen = remember {
        val back = PreviewFeed.resume.also { PreviewFeed.resume = null }
        listOfNotNull(back) + PreviewFeed.unseen().filter { it.song.videoId != back?.song?.videoId }
    }
    var feed by remember { mutableStateOf(unseenAtOpen) }
    LaunchedEffect(Unit) {
        val shownBefore = PreviewFeed.shownIds()
        PreviewFeed.found.collect { all ->
            val have = feed.mapTo(HashSet()) { it.song.videoId }
            val more = all.filter { it.song.videoId !in have && it.song.videoId !in shownBefore }
            if (more.isNotEmpty()) feed = feed + more
        }
    }
    val exhausted by PreviewFeed.exhausted.collectAsState()
    // On the cover tapped on Home's card; the ones before it stay unseen, a swipe back.
    val startPage = remember {
        val id = PreviewFeed.startAt.also { PreviewFeed.startAt = null }
        unseenAtOpen.indexOfFirst { it.song.videoId == id }.coerceAtLeast(0)
    }
    val pager = rememberPagerState(initialPage = startPage) { feed.size }
    // Seen as it settles, so the next open starts past it and the feed keeps a few ahead.
    LaunchedEffect(pager.settledPage, feed) {
        feed.getOrNull(pager.settledPage)?.let { PreviewFeed.shown(it.song.videoId) }
        PreviewFeed.ahead.value = feed.size - pager.settledPage - 1
    }
    var muted by rememberSaveable { mutableStateOf(false) }
    var userPaused by remember { mutableStateOf(false) }
    /** The page in view's clip has started: its video holds on its frame until then. */
    var soundStarted by remember { mutableStateOf(false) }

    PlatformBackHandler(enabled = true, onBack = onClose)
    LockPortrait()
    LaunchedEffect(muted) { clips.setMuted(muted) }
    // Nothing plays behind another app, the home screen or a locked phone; back in front, it
    // carries on unless the listener had paused it.
    // The app's player started after the open (its widget, notification or lock screen, often
    // from the home screen): the clip gives way and stays paused, back in front too, so the two
    // never play at once. Only once it was seen stopped: it is still stopping as Preview opens.
    val foreground = rememberIsForeground()
    val appWasQuiet = remember { booleanArrayOf(false) }
    LaunchedEffect(foreground, appPlaying) {
        if (!appPlaying) appWasQuiet[0] = true
        when {
            appPlaying && appWasQuiet[0] -> {
                userPaused = true
                clips.setPaused(true)
            }
            !userPaused -> clips.setPaused(!foreground)
        }
    }
    // Awake while a preview plays, as the player keeps it for lyrics; a pause lets it sleep.
    KeepScreenOn(enabled = !userPaused && feed.isNotEmpty())
    DisposableEffect(clips) { onDispose { clips.release() } }

    // Keyed on the song in view, not on the feed: songs joining the tail (often, just after the
    // open) restarted this, and the clip with it, from its first second again and again.
    val inView = feed.getOrNull(pager.settledPage)?.song?.videoId
    LaunchedEffect(inView) {
        val page = pager.settledPage
        val item = feed.getOrNull(page) ?: return@LaunchedEffect
        userPaused = false
        // Flagged after it joined the feed: passed over, never previewed.
        if (AiSongs.isAi(item.song.videoId)) {
            if (page + 1 < feed.size) pager.scrollToPage(page + 1)
            return@LaunchedEffect
        }
        soundStarted = false
        clips.play(item.preview.clipUrl)
        // The pages the videos are readied for get their clips too, the same ones: the next one
        // loaded on the second player, to start at once; the rest fetched to disk.
        for (offset in READY) {
            val url = feed.getOrNull(page + offset)?.preview?.clipUrl ?: continue
            when (offset) {
                0 -> Unit
                1 -> clips.ready(url)
                else -> clips.prefetch(url)
            }
        }
        // The video holds on its frame until the sound starts, so the two begin together; one
        // whose sound hasn't started in 10 s, or failed, is let go and passed over.
        var waited = 0L
        while (clips.positionMs < 0 && !clips.ended && waited < 10_000) {
            delay(40)
            waited += 40
        }
        soundStarted = true
        // How long it held the listener is the reel's main signal (see [PreviewTaste.watched]); a clip
        // that never started says nothing about the song.
        val start = MonotonicClock.nowMs()
        val played = clips.positionMs >= 0
        try {
            while (!clips.ended && clips.positionMs >= 0) delay(250)
        } finally {
            if (played) PreviewTaste.watched(item.song, MonotonicClock.nowMs() - start, clips.ended)
        }
        if (page + 1 < feed.size) pager.animateScrollToPage(page + 1)
    }

    val screenBackdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // The next two pages are composed and their videos readied, paused on their first frame,
        // so a swipe lands on a picture already moving rather than on its cover.
        VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize().layerBackdrop(screenBackdrop),
            beyondViewportPageCount = maxOf(READY_BEHIND, READY_AHEAD),
            key = { feed[it].song.videoId },
        ) { page ->
            val item = feed[page]
            val song = item.song
            PreviewPage(
                song = song,
                video = item.video,
                artwork = item.preview.artworkUrl ?: song.artworkAt(1200),
                active = page == pager.settledPage,
                // The page before too, paused on its frame, so a swipe back lands on the picture.
                ready = page - pager.settledPage in READY,
                userPaused = userPaused,
                waitingForSound = !soundStarted,
                liked = likeStatuses[song.videoId] == LikeStatus.LIKE,
                onTap = {
                    userPaused = !userPaused
                    if (!userPaused) onPauseApp()
                    clips.setPaused(userPaused)
                },
                onPlayFull = { PreviewTaste.reacted(song, 4.0); onPlayFull(song) },
                onToggleLike = {
                    PreviewTaste.reacted(song, if (likeStatuses[song.videoId] == LikeStatus.LIKE) -2.0 else 3.0)
                    onToggleLike(song)
                },
                onAddToPlaylist = { PreviewTaste.reacted(song, 3.0); onAddToPlaylist(song) },
                onShare = { PreviewTaste.reacted(song, 3.0); onShare(song) },
                onMore = { onMore(song) },
                onOpenArtist = { id, name ->
                    PreviewTaste.reacted(song, 2.0)
                    PreviewFeed.resume = item
                    onOpenArtist(id, name)
                },
            )
        }
        if (feed.isEmpty() && !exhausted) {
            CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
        } else if (feed.isEmpty()) {
            Text(
                stringResource(Res.string.preview_empty),
                color = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
        }
        CompositionLocalProvider(LocalAppBackdrop provides screenBackdrop) {
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.back), onClose)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(Res.string.preview), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(Res.string.preview_subtitle),
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            RoundButton(
                if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                stringResource(if (muted) Res.string.unmute else Res.string.mute),
                onClick = { muted = !muted },
            )
        }
        }
    }
}

@Composable
private fun PreviewPage(
    song: Song,
    video: CanvasArtwork,
    artwork: String?,
    active: Boolean,
    ready: Boolean,
    userPaused: Boolean,
    waitingForSound: Boolean,
    liked: Boolean,
    onTap: () -> Unit,
    onPlayFull: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShare: () -> Unit,
    onMore: () -> Unit,
    onOpenArtist: (String?, String) -> Unit,
) {
    val pageBackdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
      // The picture alone, recorded for the glass buttons over it to bend and blur.
      // Clipped to the page: a video zoomed past its own bars would otherwise paint them over
      // the page above it, as the next page's (readied ahead) did over the one in view.
      Box(Modifier.fillMaxSize().clipToBounds().layerBackdrop(pageBackdrop)) {
        // The cover only where the video can't be: on a page not readied, or one whose video
        // failed or is slow. Under a video on its way it flashed up for the moment before the
        // first frame, where the reel should open straight on the picture.
        var rendered by remember(video) { mutableStateOf(false) }
        var late by remember(video) { mutableStateOf(false) }
        LaunchedEffect(video, active) {
            if (!active) return@LaunchedEffect
            delay(1_500)
            late = true
        }
        if (!ready || (late && !rendered)) {
            AsyncImage(
                model = artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (ready) {
            // Bars cut into the video itself are zoomed off the screen: the least any frame showed,
            // so one dark scene can't push the picture in further than the film's own bars.
            var zoom by remember(video) { mutableStateOf<Float?>(null) }
            // A few looks settle it; frames aren't read back off the GPU for the rest of the clip,
            // nor at all past the first on a page readied ahead.
            var looks by remember(video) { mutableStateOf(0) }
            val scale by animateFloatAsState(zoom ?: 1f, label = "previewZoom")
            // Paused with the clip, and until its page is the one in view: the Canvas player
            // otherwise runs on whenever the app is in front.
            val paused = !active || userPaused || waitingForSound
            CanvasArtworkPlayer(
                canvas = video,
                isPlaying = !paused,
                pausedForTransition = paused,
                onRenderedChanged = { rendered = it },
                onFrameCaptured = { frame ->
                    looks++
                    letterboxZoom(frame)?.let { z -> zoom = minOf(zoom ?: z, z) }
                },
                refreshFrameEveryMs = if (active && looks < 4) 2_000 else null,
                frameCapturePx = 96,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale },
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.55f),
                    0.2f to Color.Transparent,
                    0.55f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.8f),
                ),
            ),
        )
      }
      CompositionLocalProvider(LocalAppBackdrop provides pageBackdrop) {
        // The tap target, laid over the picture rather than on its parent: the Canvas clip is a
        // platform view on Android, and a touch landing on it never reached the pager's swipe.
        // A tap pauses; a double tap likes (never unlikes, as on Instagram) and pops a heart where
        // it landed. Telling the two apart holds a single tap back by the double-tap window.
        val hearts = remember { mutableStateListOf<HeartBurst>() }
        val tap by rememberUpdatedState(onTap)
        val isLiked by rememberUpdatedState(liked)
        val like by rememberUpdatedState(onToggleLike)
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                var next = 0
                detectTapGestures(
                    onTap = { tap() },
                    onDoubleTap = { at ->
                        hearts += HeartBurst(next++, at, Random.nextInt(-15, 16).toFloat())
                        if (!isLiked) like()
                    },
                )
            },
        )
        AnimatedVisibility(
            visible = active && userPaused,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Box(
                Modifier.size(64.dp).glass(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, stringResource(Res.string.play), tint = Color.White, modifier = Modifier.size(34.dp))
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        song.title,
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 34.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    PreviewArtists(song, onOpenArtist)
                }
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    RoundButton(
                        if (liked) LayaIcons.HeartFilled else LayaIcons.Heart,
                        stringResource(Res.string.like),
                        onToggleLike,
                        tint = if (liked) Color(0xFFFF375F) else Color.White,
                    )
                    RoundButton(Icons.Rounded.AddCircleOutline, stringResource(Res.string.add_to_playlist), onAddToPlaylist)
                    RoundButton(Icons.Rounded.IosShare, stringResource(Res.string.share), onShare)
                    RoundButton(Icons.Rounded.MoreHoriz, stringResource(Res.string.more), onMore)
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(30.dp)).background(Color.White).clickable(onClick = onPlayFull),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.preview_play_full), color = Color.Black, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // Over everything, and without a pointer handler of its own, so taps go straight through.
        hearts.forEach { burst -> key(burst.id) { HeartPop(burst) { hearts.remove(burst) } } }
      }
    }
}

/** One double tap's heart: where it landed, and its slight tilt. */
private class HeartBurst(val id: Int, val at: Offset, val tilt: Float)

/** Pops in past full size, settles with a bounce, then shrinks, rises and fades away. */
@Composable
private fun HeartPop(burst: HeartBurst, onDone: () -> Unit) {
    val scale = remember { Animatable(0f) }
    val alpha = remember { Animatable(1f) }
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        scale.animateTo(1.2f, tween(140, easing = FastOutSlowInEasing))
        scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium))
        delay(220)
        launch { rise.animateTo(-90f, tween(320, easing = FastOutLinearInEasing)) }
        launch { scale.animateTo(0.6f, tween(320)) }
        alpha.animateTo(0f, tween(320))
        onDone()
    }
    val half = with(LocalDensity.current) { (HEART_SIZE / 2).roundToPx() }
    Icon(
        LayaIcons.HeartFilled,
        contentDescription = null,
        tint = Color(0xFFFF375F),
        modifier = Modifier
            .offset { IntOffset(burst.at.x.roundToInt() - half, burst.at.y.roundToInt() - half) }
            .size(HEART_SIZE)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                this.alpha = alpha.value
                translationY = rise.value.dp.toPx()
                rotationZ = burst.tilt
            },
    )
}

private val HEART_SIZE = 110.dp

/**
 * The credit line: a stack of initials and the names. One artist opens on a
 * tap; several fold out above the line first, one row each with its photo, as there is no
 * telling which name a tap on the shared line meant.
 */
@Composable
private fun PreviewArtists(song: Song, onOpenArtist: (String?, String) -> Unit) {
    val credits = remember(song) { artistCredits(song.artist, song.artists, song.artistId) }
    if (credits.isEmpty()) return
    var open by remember(song.videoId) { mutableStateOf(false) }
    Column {
        AnimatedVisibility(open) {
            Column(Modifier.padding(bottom = 8.dp)) {
                credits.forEach { credit ->
                    Row(
                        Modifier.clickable { onOpenArtist(credit.browseId, credit.name) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ArtistAvatar(credit.name)
                        Spacer(Modifier.width(10.dp))
                        Text(credit.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        Row(
            Modifier.clickable {
                val only = credits.singleOrNull()
                if (only != null) onOpenArtist(only.browseId, only.name) else open = !open
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Open, each row carries its own face, so the stack steps aside.
            AnimatedVisibility(!open) {
                Row {
                    Box {
                        credits.take(3).forEachIndexed { i, credit ->
                            ArtistAvatar(credit.name, Modifier.offset(x = (i * 20).dp))
                        }
                    }
                    Spacer(Modifier.width((10 + 20 * (credits.take(3).size - 1)).dp))
                }
            }
            Text(
                credits.joinToString(", ") { it.name },
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (credits.size > 1) {
                Icon(
                    Icons.Rounded.KeyboardArrowUp,
                    null,
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.padding(start = 6.dp).graphicsLayer { rotationZ = if (open) 180f else 0f },
                )
            }
        }
    }
}

/** [name]'s round photo, over its initial until (and unless) the photo loads. */
@Composable
private fun ArtistAvatar(name: String, modifier: Modifier = Modifier) {
    // Seeded from the cache: AnimatedVisibility drops the avatars when the stack folds, and
    // a fresh search on each return showed the initial until it answered.
    val photo by produceState(ArtistFacts.imageFor(name) ?: foundPhotos[name], name) {
        if (value == null) value = runCatching { artistPhoto(name) }.getOrNull()?.also { foundPhotos[name] = it }
    }
    Box(
        modifier.size(32.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .border(1.5.dp, Color.Black.copy(alpha = 0.6f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.take(1).uppercase(),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
        AsyncImage(photo, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** Photos [artistPhoto] found this session, by name. Main-thread only. */
private val foundPhotos = mutableMapOf<String, String>()

/** [name]'s picture off a YouTube Music artist search: only when the top hit is that name, never a stranger's. */
private suspend fun artistPhoto(name: String): String? =
    YtMusicRepository.search(name, SearchFilter.ARTISTS).getOrNull()
        ?.filterIsInstance<SearchResult.Browse>()
        ?.firstOrNull()?.item
        ?.takeIf { it.title.equals(name, ignoreCase = true) }
        ?.thumbnailUrl

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit, tint: Color = Color.White) {
    Box(
        Modifier.size(56.dp).glass().clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(26.dp))
    }
}

/**
 * Clear glass over the picture: the app's liquid glass, bending and blurring the
 * [LocalAppBackdrop] in place, with only a light shade so a white glyph holds on a
 * bright frame. A plain shaded disc where the platform can't draw glass.
 */
@Composable
private fun Modifier.glass(): Modifier =
    if (isGlassSupported()) liquidGlass(CircleShape, surfaceTint = Color.White.copy(alpha = 0.1f))
    else clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)

/**
 * Home's way into Preview: the covers of the next songs in its reel, each opening it on that
 * song, and what it is. Blank tiles hold their places until the reel has found them.
 */
@Composable
internal fun PreviewCard(onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val upcoming by PreviewFeed.upcoming.collectAsState(PreviewFeed.upcomingNow())
    fun openAt(song: Song?) {
        PreviewFeed.startAt = song?.videoId
        onOpen()
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(20.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.6f)).clickable { openAt(upcoming.firstOrNull()) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Overlapped only a little: each cover is a button of its own.
        Box(Modifier.width((44 + 36 * (PreviewFeed.CARD_COVERS - 1)).dp).height(44.dp)) {
            repeat(PreviewFeed.CARD_COVERS) { i ->
                val song = upcoming.getOrNull(i)
                val tile = Modifier.offset(x = (i * 36).dp).size(44.dp).clip(RoundedCornerShape(10.dp))
                    .background(scheme.surfaceVariant).border(1.5.dp, scheme.surface, RoundedCornerShape(10.dp))
                if (song == null) Box(tile)
                else AsyncImage(
                    model = song.artworkAt(120),
                    contentDescription = song.title,
                    contentScale = ContentScale.Crop,
                    modifier = tile.clickable { openAt(song) },
                )
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(stringResource(Res.string.preview), color = scheme.onSurface, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(Res.string.preview_subtitle),
                color = scheme.onSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.size(36.dp).clip(CircleShape).background(scheme.onSurface), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, null, tint = scheme.surface, modifier = Modifier.size(22.dp))
        }
    }
}
