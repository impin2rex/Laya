package com.music.laya.ui.tv.player

import com.music.laya.data.model.artworkAt
import androidx.compose.ui.res.stringResource
import com.music.laya.R
import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.runtime.produceState
import com.music.laya.data.bestpart.BestPart
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import android.widget.Toast
import com.music.laya.playback.Karaoke
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.media3.common.Player
import com.music.laya.data.NerdStats
import com.music.laya.data.canvas.CanvasArtwork
import com.music.laya.data.canvas.CanvasRepository
import com.music.laya.data.lyrics.LyricLine
import com.music.laya.ui.player.LyricsVersions
import com.music.laya.data.model.Song
import com.music.laya.data.settings.AppSettings
import com.music.laya.playback.PlaybackPosition
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.ic_dolby_atmos
import com.music.laya.sharedui.resources.ic_player_next
import com.music.laya.sharedui.resources.ic_player_pause
import com.music.laya.sharedui.resources.ic_player_play
import com.music.laya.sharedui.resources.ic_player_previous
import com.music.laya.ui.icons.LayaIcons
import com.music.laya.ui.player.ArtworkMeshBackdrop
import com.music.laya.ui.player.AutoMixCanvasLayer
import com.music.laya.ui.player.SyncedLyricsPanel
import com.music.laya.ui.player.rememberArtworkMesh
import com.music.laya.ui.tv.components.TvActivityIndicator
import com.music.laya.ui.tv.components.TvButton
import com.music.laya.ui.tv.components.TvRow
import com.music.laya.ui.tv.components.TvLockup
import com.music.laya.ui.tv.components.tvClick
import com.music.laya.ui.tv.components.tvInitialFocus
import com.music.laya.ui.tv.components.tvLift
import com.music.laya.ui.tv.components.tvPlatter
import com.music.laya.ui.tv.theme.TvGlass
import com.music.laya.ui.tv.theme.TvType
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import java.util.Locale

// ─────────────────────────────────────────────────────────────────────────────
// Backdrop
// ─────────────────────────────────────────────────────────────────────────────

/**
 * The artwork's colours, smeared into the phone's moving mesh, darkened a touch
 * so white type always reads over it.
 */
@Composable
fun TvPlayerBackground(
    artworkUrl: String?,
    modifier: Modifier = Modifier,
) {
    val mesh = rememberArtworkMesh(imageUrl = artworkUrl)
    Box(modifier = modifier.fillMaxSize()) {
        ArtworkMeshBackdrop(
            mesh = mesh,
            blurRadius = 34.dp,
            seam = 0.dp,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.22f)),
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Stage: artwork and lyrics
// ─────────────────────────────────────────────────────────────────────────────

/**
 * The cover, and the lyrics beside it when the song has them. Without lyrics the
 * cover sits centred and a little larger; it glides to the left as lyrics arrive.
 * The move is a single layer transform, so it costs no layout.
 */
@Composable
internal fun TvNowPlayingStage(
    song: Song,
    isPlaying: Boolean,
    position: PlaybackPosition,
    lyrics: List<LyricLine>,
    showLyrics: Boolean,
    lyricsLoading: Boolean,
    controlsVisible: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** A translation or romanization under each line — see [rememberLyricsVersions]. */
    subLines: List<LyricLine>? = null,
    /** The queue and the song's place in it, for the AutoMix Canvas blend. */
    queue: List<Song> = emptyList(),
    queueIndex: Int = 0,
) {
    // While the transport is up the lyrics fade out above it rather than run under it.
    val underControls by animateFloatAsState(if (controlsVisible) 1f else 0f, tween(320), label = "lyricsFade")
    val canvasEnabled by AppSettings.animatedCanvas.collectAsState()
    var canvas by remember(song.videoId) { mutableStateOf<CanvasArtwork?>(null) }
    LaunchedEffect(song.videoId, canvasEnabled) {
        canvas = if (canvasEnabled) CanvasRepository.canvasFor(song) else null
    }
    val side by animateFloatAsState(if (showLyrics) 1f else 0f, tween(520), label = "artToSide")

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val centredSize = (maxHeight * 0.62f).coerceAtMost(320.dp)
        val sideSize = (maxHeight * 0.54f).coerceAtMost(272.dp)
        val sideStart = 51.dp
        val lift = 21.dp // sit a little above centre, clear of the transport
        val centredX = (maxWidth - centredSize) / 2
        val centredY = (maxHeight - centredSize) / 2 - lift
        val sideY = (maxHeight - sideSize) / 2 - lift
        val shape = RoundedCornerShape(11.dp)

        Box(
            modifier = Modifier
                .offset(x = centredX, y = centredY)
                .size(centredSize)
                .graphicsLayer {
                    val scale = lerp(1f, sideSize / centredSize, side)
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = lerp(0f, (sideStart - centredX).toPx(), side)
                    translationY = lerp(0f, (sideY - centredY).toPx(), side)
                    shadowElevation = 29.dp.toPx()
                    this.shape = shape
                    clip = true
                },
        ) {
            // The phone's cover: through an Automix blend the next sleeve is revealed over this one in step with
            // the mix; any other change of song dissolves as before.
            val cover = com.music.laya.ui.player.rememberMiniAutoMixArtwork(
                song, queue, queueIndex, px = 720, ownSwitch = true, blur = true,
            )
            cover(song.thumbnailUrl.artworkAt(720) ?: song.thumbnailUrl, Modifier.fillMaxSize())
            AutoMixCanvasLayer(
                song = song,
                queue = queue,
                queueIndex = queueIndex,
                isPlaying = isPlaying,
                canvas = canvas,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // With the transport away, the song is named under the cover: the title and
        // artist the transport carries, riding the same glide to the side.
        val captionShown by animateFloatAsState(if (controlsVisible) 0f else 1f, tween(320), label = "captionFade")
        if (captionShown > 0f) {
            val captionGap = 14.dp
            val sideCaptionY = sideY + sideSize + captionGap
            Column(
                modifier = Modifier
                    .offset(x = centredX, y = centredY + centredSize + captionGap)
                    .width(centredSize)
                    .graphicsLayer {
                        val scale = lerp(1f, sideSize / centredSize, side)
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = scale
                        scaleY = scale
                        translationX = lerp(0f, (sideStart - centredX).toPx(), side)
                        translationY = lerp(0f, (sideCaptionY - (centredY + centredSize + captionGap)).toPx(), side)
                        alpha = captionShown
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = song.title,
                    style = TvType.Title.copy(fontSize = 19.sp, lineHeight = 24.sp),
                    color = TvGlass.TextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (song.artist.isNotBlank()) {
                    Text(
                        text = song.artist,
                        style = TvType.Body.copy(fontWeight = FontWeight.W400, fontSize = 14.sp),
                        color = TvGlass.TextSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (showLyrics || side > 0f) {
            Box(
                modifier = Modifier
                    .padding(start = sideStart + sideSize + 51.dp, end = 38.dp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        alpha = side
                        // Offscreen only while the mask is in use; otherwise the
                        // lyrics draw straight to the screen as usual.
                        compositingStrategy = if (underControls > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                    }
                    .drawWithContent {
                        drawContent()
                        if (underControls > 0f) {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.Black,
                                    0.56f to Color.Black,
                                    0.74f to Color.Black.copy(alpha = 1f - underControls),
                                    1f to Color.Black.copy(alpha = 1f - underControls),
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                    },
            ) {
                // The shared panel's type is sized for a phone held at arm's
                // length. Shrink only the glyphs: density stays whole, so its
                // dp geometry still lands on pixels.
                val density = LocalDensity.current
                val lyricDensity = remember(density) {
                    Density(density = density.density, fontScale = density.fontScale * LYRIC_FONT_SCALE)
                }
                CompositionLocalProvider(LocalDensity provides lyricDensity) {
                    SyncedLyricsPanel(
                        lines = lyrics,
                        trackKey = song.videoId,
                        position = position,
                        looking = lyricsLoading,
                        isPlaying = isPlaying,
                        onSeekToLine = onSeek,
                        centerFocus = true,
                        subLines = subLines,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Transport
// ─────────────────────────────────────────────────────────────────────────────

private const val LYRIC_FONT_SCALE = 0.8f

private val TransportScrim = Brush.verticalGradient(
    0f to Color.Transparent,
    0.4f to Color.Black.copy(alpha = 0.38f),
    1f to Color.Black.copy(alpha = 0.66f),
)

/**
 * The transport: what's playing and its quality on the left, the song's buttons
 * on the right, the scrubber under both. Up Next opens beneath the scrubber and
 * pushes the rest up.
 */
@Composable
internal fun TvTransport(
    song: Song,
    isPlaying: Boolean,
    isLoading: Boolean,
    position: PlaybackPosition,
    durationMs: Long,
    scrubTarget: Long?,
    isLiked: Boolean,
    lyricsAvailable: Boolean,
    lyricsOn: Boolean,
    /** Romanize and translate, as on the phone's lyrics page. */
    lyricVersions: LyricsVersions,
    upNextOpen: Boolean,
    scrubberFocus: FocusRequester,
    onScrub: (Long) -> Unit,
    onSelectOnScrubber: () -> Unit,
    onOpenUpNext: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleLyrics: () -> Unit,
    onToggleUpNext: () -> Unit,
    onMore: () -> Unit,
    upNext: @Composable () -> Unit,
    /** Switches between the song and its music video, from the same moment; null when there is no other cut. */
    onToggleVideo: (() -> Unit)? = null,
    playingVideo: Boolean = false,
    /** Opens the music video's quality picker; null while no video plays. */
    onOpenVideoQuality: (() -> Unit)? = null,
    versionSwitching: Boolean = false,
    /** Seeks straight to a moment; with it, the Best Part button is offered when the song has one. */
    onSeek: ((Long) -> Unit)? = null,
    /** The song's synced lyrics, for the Best Part chorus fallback when its replay curve is flat. */
    lyrics: List<com.music.laya.data.lyrics.LyricLine>? = null,
) {
    val showStats by AppSettings.showNerdStats.collectAsState()
    val bestPartOn by AppSettings.showBestPart.collectAsState()
    // ponytail: kept up for the whole track rather than hidden once heard as on
    // the phone, since a button vanishing under the D-pad's focus strands it.
    val bestPart by produceState<Long?>(null, song.videoId, bestPartOn, lyrics) {
        value = if (bestPartOn && onSeek != null) BestPart.startFor(song, lyrics) else null
    }
    val reverbOn by AppSettings.reverbEnabled.collectAsState()
    val karaokeOn by Karaoke.enabled.collectAsState()
    val karaokeMono by Karaoke.unavailable.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(karaokeMono) {
        if (karaokeMono) {
            Toast.makeText(context, context.getString(R.string.tv_mono_toast), Toast.LENGTH_SHORT).show()
        }
    }
    // Switched on before its model is here: say it is being fetched for first use (Settings
    // shows how far it has got), and say so if it fails (karaoke switches itself off then).
    val karaokeModel by com.music.laya.playback.ModelDownloads.karaoke.status.collectAsState()
    var karaokeFetching by remember { mutableStateOf(false) }
    LaunchedEffect(karaokeModel is com.music.laya.playback.ModelDownloads.State.Downloading, karaokeModel == com.music.laya.playback.ModelDownloads.State.Failed) {
        val downloading = karaokeModel is com.music.laya.playback.ModelDownloads.State.Downloading
        when {
            downloading && karaokeOn && !karaokeFetching -> {
                karaokeFetching = true
                Toast.makeText(
                    context,
                    context.getString(R.string.tv_karaoke_model_first_use, com.music.laya.playback.ModelDownloads.karaoke.megabytes),
                    Toast.LENGTH_LONG,
                ).show()
            }
            karaokeModel == com.music.laya.playback.ModelDownloads.State.Failed && karaokeFetching -> {
                karaokeFetching = false
                Toast.makeText(context, context.getString(R.string.tv_model_failed), Toast.LENGTH_LONG).show()
            }
            !downloading -> karaokeFetching = false
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind { drawRect(TransportScrim) }
            .padding(start = 45.dp, end = 45.dp, top = 77.dp, bottom = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = TvType.Title.copy(fontSize = 19.sp, lineHeight = 24.sp),
                    color = TvGlass.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOf(song.artist, song.albumName.orEmpty()).filter { it.isNotBlank() }.joinToString(" — "),
                    style = TvType.Body.copy(fontWeight = FontWeight.W400, fontSize = 14.sp),
                    color = TvGlass.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                com.music.laya.data.listentogether.ListenTogether.state.collectAsState().value.code?.let { partyCode ->
                    Text(
                        text = stringResource(R.string.listen_together_in_party, partyCode),
                        style = TvType.Caption,
                        color = TvGlass.TextSecondary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                TvQualityLine(showStats = showStats, modifier = Modifier.padding(top = 6.dp))
                if (showStats) TvUpgradeMissLine(song.videoId)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                TvTransportButton(
                    icon = if (isLiked) LayaIcons.HeartFilled else LayaIcons.Heart,
                    contentDescription = if (isLiked) stringResource(R.string.tv_unlove) else stringResource(R.string.tv_love),
                    onClick = onToggleLike,
                )
                // Audio or video: lit while the video plays, and showing what a press gives.
                if (onToggleVideo != null) {
                    TvTransportButton(
                        icon = if (playingVideo) LayaIcons.MusicNote else Icons.Rounded.Videocam,
                        contentDescription = if (playingVideo) stringResource(R.string.tv_switch_to_audio) else stringResource(R.string.tv_switch_to_video),
                        active = playingVideo,
                        enabled = !versionSwitching,
                        onClick = onToggleVideo,
                    )
                }
                if (onOpenVideoQuality != null) {
                    TvTransportButton(
                        icon = Icons.Rounded.Hd,
                        contentDescription = stringResource(R.string.tv_video_quality),
                        onClick = onOpenVideoQuality,
                    )
                    // VLC's aspect button: best fit, fit screen, fill — remembered for every video.
                    TvTransportButton(
                        icon = Icons.Rounded.AspectRatio,
                        contentDescription = androidx.compose.ui.res.stringResource(com.music.laya.R.string.video_scale),
                        onClick = { AppSettings.setVideoScale(AppSettings.videoScale.value.next) },
                    )
                }
                bestPart?.let { start ->
                    TvTransportButton(
                        icon = Icons.Rounded.AutoAwesome,
                        contentDescription = stringResource(R.string.tv_skip_to_best_part),
                        onClick = { onSeek?.invoke(start) },
                    )
                }
                TvTransportButton(
                    icon = LayaIcons.LyricsQuote,
                    contentDescription = stringResource(R.string.tv_lyrics),
                    active = lyricsOn,
                    enabled = lyricsAvailable,
                    onClick = onToggleLyrics,
                )
                // The phone's lyric buttons, beside the lyrics they are for and
                // only while those are up: romanize, translate, then karaoke.
                if (lyricsOn) {
                    TvTransportButton(
                        icon = Icons.Rounded.Language,
                        contentDescription = if (lyricVersions.showingRomanization) stringResource(R.string.tv_show_original_lyrics) else stringResource(R.string.tv_romanize_lyrics),
                        active = lyricVersions.showingRomanization || lyricVersions.romanizing,
                        enabled = !lyricVersions.romanizationPointless,
                        onClick = lyricVersions.toggleRomanization,
                    )
                    TvTransportButton(
                        icon = Icons.Rounded.Translate,
                        contentDescription = if (lyricVersions.showingTranslation) stringResource(R.string.tv_show_original_lyrics) else stringResource(R.string.tv_translate_lyrics),
                        active = lyricVersions.showingTranslation || lyricVersions.translating,
                        enabled = !lyricVersions.translationPointless,
                        onClick = lyricVersions.toggleTranslation,
                    )
                    TvTransportButton(
                        icon = LayaIcons.KaraokeMic,
                        contentDescription = if (karaokeOn) stringResource(R.string.tv_restore_vocals) else stringResource(R.string.tv_sing_along),
                        active = karaokeOn && !karaokeMono,
                        onClick = { Karaoke.setEnabled(!karaokeOn) },
                    )
                }
                TvTransportButton(
                    icon = LayaIcons.Queue,
                    contentDescription = stringResource(R.string.tv_up_next),
                    active = upNextOpen,
                    onClick = onToggleUpNext,
                )
                // The same switch as Settings › Reverb, lit while it is on;
                // the room itself is tuned there.
                TvTransportButton(
                    icon = Icons.Rounded.Waves,
                    contentDescription = if (reverbOn) stringResource(R.string.tv_reverb_on) else stringResource(R.string.tv_reverb_off),
                    active = reverbOn,
                    onClick = { AppSettings.setReverbEnabled(!reverbOn) },
                )
                TvTransportButton(
                    icon = Icons.Rounded.MoreHoriz,
                    contentDescription = stringResource(R.string.more),
                    onClick = onMore,
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        TvScrubber(
            position = position,
            durationMs = durationMs,
            isPlaying = isPlaying,
            isLoading = isLoading,
            scrubTarget = scrubTarget,
            focusRequester = scrubberFocus,
            onScrub = onScrub,
            onSelect = onSelectOnScrubber,
            onDown = onOpenUpNext,
        )
        AnimatedVisibility(
            visible = upNextOpen,
            enter = expandVertically(tween(300)) + fadeIn(tween(240)),
            exit = shrinkVertically(tween(260)) + fadeOut(tween(180)),
        ) {
            Column {
                Spacer(modifier = Modifier.height(18.dp))
                upNext()
            }
        }
    }
}

/** A round glyph button on the transport; [active] keeps it lit while focus is elsewhere. */
@Composable
private fun TvTransportButton(
    icon: ImageVector?,
    contentDescription: String,
    onClick: () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true,
    size: androidx.compose.ui.unit.Dp = 37.dp,
    badge: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // Disabled reads in the glyph alone. Fading the whole button let its shadow show through the
    // platter, and a shadow cast by a circle this small is drawn as a polygon: a hexagon flashed up
    // on every switch. For the same reason the lift casts no shadow here at all — the platter
    // fading back to glass as focus leaves (a press that opens a dialog) bared it as well.
    val glyph = (if (focused) TvGlass.OnPlatter else TvGlass.TextPrimary)
        .let { if (enabled) it else it.copy(alpha = it.alpha * 0.4f) }
    Box(
        modifier = Modifier
            .size(size)
            .tvLift(interaction, CircleShape, focusedScale = 1.1f, elevation = 0.dp)
            .tvPlatter(interaction, resting = if (active) TvGlass.FillSelected else TvGlass.Fill)
            .tvClick(interaction, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = glyph,
                modifier = Modifier.size(size * 0.46f),
            )
        } else if (badge != null) {
            // The phone's Repeat One: the digit in place of the loop.
            Text(
                text = badge,
                style = TvType.Body.copy(fontSize = 14.sp, fontWeight = FontWeight.W700),
                color = glyph,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Scrubber
// ─────────────────────────────────────────────────────────────────────────────

/**
 * The playhead. Its bar is drawn straight from [PlaybackPosition] on every frame
 * while playing — carried forward between the player's readings by the time they
 * were taken — so it glides rather than stepping, and redraws only itself.
 * Left and right scrub; the seek happens once the presses stop.
 */
@Composable
private fun TvScrubber(
    position: PlaybackPosition,
    durationMs: Long,
    isPlaying: Boolean,
    isLoading: Boolean,
    scrubTarget: Long?,
    focusRequester: FocusRequester,
    onScrub: (Long) -> Unit,
    onSelect: () -> Unit,
    onDown: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(isPlaying) {
        // ~10 redraws a second, not every vsync: the bar moves a few px per second.
        if (isPlaying) while (true) {
            withFrameNanos { frame.longValue = it }
            delay(100)
        }
    }
    val thickness by animateDpAsState(if (focused) 6.dp else 4.dp, tween(160), label = "scrubThickness")
    // Automix's planned blend, as the phone's scrubber marks it (ThinSlider): a white patch, feathered at both ends,
    // fading in once known and out when gone. Hidden while scrubbing, as there.
    val window by AppSettings.smartTransitionWindow.collectAsState()
    val liveWindow = window?.takeIf { scrubTarget == null && it.end > it.start }
    var shownWindow by remember { mutableStateOf(liveWindow) }
    LaunchedEffect(liveWindow) { if (liveWindow != null) shownWindow = liveWindow }
    val windowAlpha by animateFloatAsState(if (liveWindow != null) 1f else 0f, tween(500), label = "automixWindow")

    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .focusRequester(focusRequester)
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> { onScrub(-10_000L); true }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> { onScrub(10_000L); true }
                        KeyEvent.KEYCODE_DPAD_DOWN -> { onDown(); true }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            onSelect(); true
                        }
                        else -> false
                    }
                }
                .focusable(interactionSource = interaction)
                .drawBehind {
                    val now = frame.longValue
                    val shown = scrubTarget ?: livePosition(position, isPlaying, now, durationMs)
                    val fraction = if (durationMs > 0) (shown.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                    val h = thickness.toPx()
                    val top = (size.height - h) / 2f
                    val radius = CornerRadius(h / 2f)
                    drawRoundRect(
                        color = Color.White.copy(alpha = if (focused) 0.30f else 0.22f),
                        topLeft = Offset(0f, top),
                        size = Size(size.width, h),
                        cornerRadius = radius,
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = if (focused) 1f else 0.88f),
                        topLeft = Offset(0f, top),
                        size = Size(size.width * fraction, h),
                        cornerRadius = radius,
                    )
                    shownWindow?.takeIf { windowAlpha > 0f }?.let { w ->
                        val from = size.width * w.start.coerceIn(0f, 1f)
                        val to = size.width * w.end.coerceIn(0f, 1f)
                        val span = to - from
                        if (span > 0f) {
                            val f = (span * 0.4f).coerceIn(6.dp.toPx(), 40.dp.toPx()).coerceAtMost(span / 2f) / span
                            val full = 0.5f * windowAlpha
                            val ramp = (0..6).map { step ->
                                val t = step / 6f
                                t to Color.White.copy(alpha = full * t * t * (3f - 2f * t))
                            }
                            val stops = ramp.map { (t, c) -> f * t to c } + ramp.reversed().map { (t, c) -> 1f - f * t to c }
                            drawRoundRect(
                                brush = Brush.horizontalGradient(colorStops = stops.toTypedArray(), startX = from, endX = to),
                                topLeft = Offset(0f, top),
                                size = Size(size.width, h),
                                cornerRadius = radius,
                            )
                        }
                    }
                    if (focused) {
                        val x = (size.width * fraction).coerceIn(h, size.width - h)
                        drawCircle(Color.White, radius = h * 1.15f, center = Offset(x, size.height / 2f))
                    }
                },
        )
        TvScrubTimes(
            position = position,
            durationMs = durationMs,
            scrubTarget = scrubTarget,
            isLoading = isLoading,
        )
    }
}

private fun livePosition(position: PlaybackPosition, isPlaying: Boolean, frameNanos: Long, durationMs: Long): Long {
    val read = position.positionMs
    if (!isPlaying || !position.advancing || position.sampledAtNanos == 0L || frameNanos == 0L) return read
    val carried = (frameNanos - position.sampledAtNanos) / 1_000_000L
    return (read + carried.coerceIn(0L, 1_500L)).coerceAtMost(durationMs.coerceAtLeast(read))
}

/** Elapsed on the left, remaining on the right — recomposed once a second, not once a frame. */
@Composable
private fun TvScrubTimes(
    position: PlaybackPosition,
    durationMs: Long,
    scrubTarget: Long?,
    isLoading: Boolean,
) {
    val second by remember(position) { derivedStateOf { position.positionMs / 1000L } }
    val shownMs = scrubTarget ?: (second * 1000L)
    Box(modifier = Modifier.fillMaxWidth().padding(top = 3.dp)) {
        Text(
            text = formatClock(shownMs),
            style = TvType.Caption,
            color = if (scrubTarget != null) TvGlass.TextPrimary else TvGlass.TextSecondary,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        if (isLoading) {
            TvActivityIndicator(size = 13.dp, modifier = Modifier.align(Alignment.Center))
        }
        Text(
            text = if (durationMs > 0) "-" + formatClock((durationMs - shownMs).coerceAtLeast(0L)) else "",
            style = TvType.Caption,
            color = TvGlass.TextSecondary,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

internal fun formatClock(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

// ─────────────────────────────────────────────────────────────────────────────
// Quality
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun TvUpgradeMissLine(mediaId: String) {
    val misses by NerdStats.upgradeMisses.collectAsState()
    val why = misses[mediaId] ?: return
    Text(
        text = stringResource(R.string.pipeline_upgrade_not_used, why),
        style = TvType.Body.copy(fontWeight = FontWeight.W400, fontSize = 12.sp),
        color = TvGlass.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/**
 * Apple Music's quality badge — Dolby Atmos, Hi-Res Lossless or Lossless — read
 * from what's actually decoding, and with Stats for Nerds on, the stream itself.
 */
@Composable
private fun TvQualityLine(showStats: Boolean, modifier: Modifier = Modifier) {
    val snapshot by NerdStats.current.collectAsState()
    val stats = snapshot ?: return
    val label = when {
        stats.isDolbyAtmos -> stringResource(R.string.dolby_atmos)
        stats.isHiRes -> stringResource(R.string.tv_hires_lossless)
        stats.isLossless -> stringResource(R.string.lossless)
        else -> null
    }
    val channels = when (val n = stats.channels) {
        null -> null
        1 -> stringResource(R.string.mono)
        2 -> stringResource(R.string.stereo)
        else -> "$n ch"
    }
    val detail = if (showStats) streamDetail(stats, channels) else null
    if (label == null && detail.isNullOrBlank()) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (label != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = 0.16f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (stats.isDolbyAtmos) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_dolby_atmos),
                        contentDescription = null,
                        tint = TvGlass.TextPrimary.copy(alpha = 0.85f),
                        modifier = Modifier.height(9.dp),
                    )
                }
                Text(
                    text = label,
                    style = TvType.Caption.copy(fontSize = 11.sp, fontWeight = FontWeight.W600),
                    color = TvGlass.TextPrimary.copy(alpha = 0.85f),
                )
            }
        }
        if (!detail.isNullOrBlank()) {
            Text(text = detail, style = TvType.Caption, color = TvGlass.TextTertiary, maxLines = 1)
        }
    }
}

/** The phone's stats line (PlayerControls' describe): "FLAC · 24-bit · 96 kHz · 4608 kbps · Stereo", whichever parts are known. */
private fun streamDetail(s: NerdStats.Snapshot, channels: String?): String {
    val codec = when (val mime = s.mimeType?.lowercase()) {
        null -> null
        "audio/flac" -> "FLAC"
        "audio/alac" -> "ALAC"
        "audio/mp4a-latm", "audio/aac" -> "AAC"
        "audio/opus" -> "Opus"
        "audio/vorbis" -> "Vorbis"
        "audio/mpeg" -> "MP3"
        "audio/eac3", "audio/eac3-joc" -> "Dolby Digital Plus"
        "audio/ac3" -> "Dolby Digital"
        "audio/ac4" -> "Dolby AC-4"
        "audio/raw" -> "PCM"
        else -> mime.substringAfter('/').uppercase()
    }
    val depth = s.bitDepth?.let { "$it-bit" }
    val rate = s.sampleRateHz?.let { NerdStats.megahertzLabel(it) ?: khz(it) } // DSD reads in MHz, as on the phone
    val bitrate = s.bitrateKbps?.takeIf { it > 0 }?.let { "$it kbps" }
    return listOfNotNull(codec, depth, rate, bitrate, channels).joinToString(" · ")
}

private fun khz(hz: Int): String {
    val k = hz / 1000f
    return if (k % 1f == 0f) "${k.toInt()} kHz" else String.format(Locale.US, "%.1f kHz", k)
}

// ─────────────────────────────────────────────────────────────────────────────
// Up Next
// ─────────────────────────────────────────────────────────────────────────────

/** What plays after this song, with the queue's Shuffle, Repeat and Autoplay. */
@Composable
internal fun TvUpNext(
    queue: List<Song>,
    currentIndex: Int,
    shuffle: Boolean,
    repeatMode: Int,
    autoplay: Boolean,
    firstCardFocus: FocusRequester,
    onJump: (Int) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleAutoplay: () -> Unit,
) {
    val upcoming = remember(queue, currentIndex) { queue.drop(currentIndex + 1) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.tv_up_next),
                style = TvType.Headline,
                color = TvGlass.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvTransportButton(
                    icon = LayaIcons.Shuffle,
                    contentDescription = stringResource(R.string.shuffle),
                    active = shuffle,
                    size = 32.dp,
                    onClick = onToggleShuffle,
                )
                TvTransportButton(
                    icon = if (repeatMode == Player.REPEAT_MODE_ONE) null else LayaIcons.Repeat,
                    contentDescription = when (repeatMode) {
                        Player.REPEAT_MODE_ONE -> stringResource(R.string.tv_repeat_one)
                        Player.REPEAT_MODE_ALL -> stringResource(R.string.tv_repeat_all)
                        else -> stringResource(R.string.tv_repeat_off)
                    },
                    active = repeatMode != Player.REPEAT_MODE_OFF,
                    badge = if (repeatMode == Player.REPEAT_MODE_ONE) "1" else null,
                    size = 32.dp,
                    onClick = onCycleRepeat,
                )
                TvTransportButton(
                    icon = LayaIcons.Infinity,
                    contentDescription = stringResource(R.string.tv_autoplay),
                    active = autoplay,
                    size = 32.dp,
                    onClick = onToggleAutoplay,
                )
            }
        }
        if (upcoming.isEmpty()) {
            Text(
                text = if (autoplay) stringResource(R.string.tv_autoplay_on) else stringResource(R.string.tv_autoplay_off),
                style = TvType.Callout,
                color = TvGlass.TextSecondary,
                modifier = Modifier
                    .padding(vertical = 21.dp)
                    .focusRequester(firstCardFocus)
                    .focusable(),
            )
        } else {
            val indexed = remember(upcoming) { upcoming.withIndex().toList() }
            TvRow(
                items = indexed,
                key = { "${it.value.videoId}#${it.index}" },
                leading = 0.dp,
                trailing = 19.dp,
                spacing = 16.dp,
                top = 13.dp,
                bottom = 5.dp,
            ) { i, entry ->
                TvLockup(
                    title = entry.value.title,
                    subtitle = entry.value.artist,
                    artworkUrl = entry.value.thumbnailUrl,
                    width = 99.dp,
                    onClick = { onJump(currentIndex + 1 + i) },
                    modifier = if (i == 0) Modifier.focusRequester(firstCardFocus) else Modifier,
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Feedback
// ─────────────────────────────────────────────────────────────────────────────

internal enum class TvFlash { Play, Pause, Next, Previous }

/**
 * The glyph that answers a remote press while the transport is hidden — play,
 * pause, next, previous — in the phone's own transport icons. Shows, holds, fades.
 */
@Composable
internal fun TvFlashGlyph(flash: TvFlash?, tick: Int, modifier: Modifier = Modifier) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(tick) {
        if (tick == 0) return@LaunchedEffect
        alpha.snapTo(1f)
        delay(420)
        alpha.animateTo(0f, tween(360))
    }
    val shown = flash ?: return
    Box(
        modifier = modifier
            .size(94.dp)
            .graphicsLayer {
                this.alpha = alpha.value
                val s = 0.92f + 0.08f * alpha.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.34f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(
                when (shown) {
                    TvFlash.Play -> Res.drawable.ic_player_play
                    TvFlash.Pause -> Res.drawable.ic_player_pause
                    TvFlash.Next -> Res.drawable.ic_player_next
                    TvFlash.Previous -> Res.drawable.ic_player_previous
                },
            ),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(40.dp),
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Nothing playing
// ─────────────────────────────────────────────────────────────────────────────

@Composable
internal fun TvNothingPlaying(onBrowse: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(38.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = LayaIcons.MusicNote,
            contentDescription = null,
            tint = TvGlass.TextTertiary,
            modifier = Modifier.size(58.dp),
        )
        Spacer(modifier = Modifier.height(19.dp))
        Text(text = stringResource(R.string.tv_not_playing_title), style = TvType.Title, color = TvGlass.TextPrimary)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.tv_not_playing_message),
            style = TvType.Callout,
            color = TvGlass.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 384.dp),
        )
        Spacer(modifier = Modifier.height(21.dp))
        TvButton(text = stringResource(R.string.tv_browse_music), onClick = onBrowse, modifier = Modifier.width(208.dp).tvInitialFocus())
    }
}
