package com.music.laya.ios

import com.music.laya.sharedui.resources.song_info_file
import com.music.laya.sharedui.resources.song_info_genre
import org.jetbrains.compose.resources.StringResource
import com.music.laya.data.rows
import com.music.laya.data.SongInfoField
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.laya.data.SongInfo
import com.music.laya.data.SongInfoRepository
import com.music.laya.data.aifilter.AiSongs
import com.music.laya.data.compactCount
import com.music.laya.data.model.ROW_ART_PX
import com.music.laya.data.model.Song
import com.music.laya.data.model.artworkAt
import com.music.laya.data.settings.AppSettings
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.after_this_song
import com.music.laya.sharedui.resources.back
import com.music.laya.sharedui.resources.minute_count
import com.music.laya.sharedui.resources.one_hour
import com.music.laya.sharedui.resources.pause_after_a_while
import com.music.laya.sharedui.resources.pause_after_song
import com.music.laya.sharedui.resources.pause_countdown
import com.music.laya.sharedui.resources.running
import com.music.laya.sharedui.resources.sleep_timer
import com.music.laya.sharedui.resources.song_info
import com.music.laya.sharedui.resources.song_info_album
import com.music.laya.sharedui.resources.song_info_comments
import com.music.laya.sharedui.resources.song_info_error
import com.music.laya.sharedui.resources.song_info_likes
import com.music.laya.sharedui.resources.song_info_release_date
import com.music.laya.sharedui.resources.song_info_retry
import com.music.laya.sharedui.resources.song_info_unavailable
import com.music.laya.sharedui.resources.song_info_views
import com.music.laya.sharedui.resources.turn_off_timer
import com.music.laya.ui.components.ExplicitSongTitle
import com.music.laya.ui.components.thumbnailBorder
import com.music.laya.ui.components.trackArtSize
import com.music.laya.ui.theme.ArtworkPalette
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import platform.Foundation.NSDate

/**
 * Android's TintedSheet: the song sheet takes its artwork's colour, with the sleeve itself blurred across the top
 * ([IosArtworkBackdrop]), under its own small grip. The rows inside read [palette] through [LocalMenuPalette].
 */
@Composable
internal fun IosTintedSheet(palette: ArtworkPalette, imageUrl: String?, content: @Composable ColumnScope.() -> Unit) {
    val maxHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * 0.85f }
    Box(Modifier.fillMaxWidth().clip(SHEET_SHAPE)) {
        IosArtworkBackdrop(palette, imageUrl, Modifier.matchParentSize(), washFraction = 0.75f, artPx = ROW_ART_PX)
        Column(Modifier.fillMaxWidth().heightIn(max = maxHeight).navigationBarsPadding()) {
            // Drawn rather than Material's handle, whose padding puts half a row between the grip and the track.
            Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 34.dp, height = 4.dp).clip(CircleShape).background(palette.onBackground.copy(alpha = 0.35f)))
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), content = content)
        }
    }
}

private val SHEET_SHAPE = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

/** Android's ArtworkBackdrop: a flat tint, with the artwork blurred across the top and dissolved down into it. */
@Composable
internal fun IosArtworkBackdrop(
    palette: ArtworkPalette,
    imageUrl: String?,
    modifier: Modifier = Modifier,
    washFraction: Float = 0.72f,
    artPx: Int,
) {
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsState()
    Box(modifier.background(palette.background)) {
        if (!reduceDynamicBlur && imageUrl != null) {
            AsyncImage(
                model = imageUrl.artworkAt(artPx),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().fillMaxHeight(washFraction)
                    // Overscaled so the blur's clamped edges never reach a visible one.
                    .graphicsLayer { scaleX = 1.4f; scaleY = 1.4f }
                    .blur(72.dp, BlurredEdgeTreatment.Unbounded),
            )
        }
        val dark = isSystemInDarkTheme()
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to palette.background.copy(alpha = if (dark) 0.40f else 0.08f),
                    0.20f to palette.background.copy(alpha = if (dark) 0.55f else 0.25f),
                    0.55f to palette.background.copy(alpha = if (dark) 0.85f else 0.72f),
                    washFraction to palette.background,
                ),
            ),
        )
    }
}

/** Android's SheetTrackHeader: the sleeve, title (with its AI badge) and artist over the sheet's rows. */
@Composable
internal fun IosSheetTrackHeader(song: Song, subtitleColor: Color) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = song.artworkAt(ROW_ART_PX),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.trackArtSize(52.dp, song.isVideo).clip(RoundedCornerShape(8.dp))
                .thumbnailBorder(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Spacer(Modifier.width(14.dp))
        LaunchedEffect(song.videoId) { AiSongs.request(listOf(song.videoId)) }
        Column(Modifier.weight(1f)) {
            ExplicitSongTitle(song, MaterialTheme.typography.titleMedium, MaterialTheme.colorScheme.onBackground)
            Text(song.artist, style = MaterialTheme.typography.bodyMedium, color = subtitleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A sheet page's top: back arrow, title and a line under it, over a hairline (Android's SleepTimerPicker / SongInfoPage). */
@Composable
private fun PageHeader(title: String, subtitle: String, palette: ArtworkPalette, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(Res.string.back), tint = MaterialTheme.colorScheme.onBackground)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
}

/** Android's SleepTimerPicker: end of this song first, then the presets, and a way out once one runs. */
@Composable
internal fun IosSleepTimerPage(player: IosPlayer, palette: ArtworkPalette, onBack: () -> Unit) {
    val countdown = sleepCountdown(player)
    Column(Modifier.fillMaxWidth()) {
        PageHeader(
            stringResource(Res.string.sleep_timer),
            when {
                countdown != null -> stringResource(Res.string.pause_countdown, countdown)
                player.sleepAfterTrack -> stringResource(Res.string.pause_after_song)
                else -> stringResource(Res.string.pause_after_a_while)
            },
            palette,
            onBack,
        )
        SleepOption(stringResource(Res.string.after_this_song), player.sleepAfterTrack, palette.accent) { player.startSleepAfterTrack(); onBack() }
        listOf(15, 30, 45, 60).forEach { minutes ->
            SleepOption(
                if (minutes == 60) stringResource(Res.string.one_hour) else pluralStringResource(Res.plurals.minute_count, minutes, minutes),
                minutes == player.sleepMinutes,
                palette.accent,
            ) { player.startSleep(minutes); onBack() }
        }
        if (player.sleepMinutes != null || player.sleepAfterTrack) {
            IosMenuRow(Icons.Rounded.Close, stringResource(Res.string.turn_off_timer)) { player.cancelSleep(); onBack() }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SleepOption(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Rounded.Check, stringResource(Res.string.running), tint = accent, modifier = Modifier.size(22.dp))
    }
}

/** Android's sleepTimerStatus: the live m:ss, or "After this song", or null with no timer set. */
@Composable
internal fun sleepStatus(player: IosPlayer): String? =
    sleepCountdown(player) ?: stringResource(Res.string.after_this_song).takeIf { player.sleepAfterTrack }

@Composable
private fun sleepCountdown(player: IosPlayer): String? {
    val deadline = player.sleepDeadline
    val remaining by produceState<Double?>(null, deadline) {
        while (deadline != null) {
            value = (deadline - NSDate().timeIntervalSinceReferenceDate).coerceAtLeast(0.0)
            delay(1_000)
        }
        value = null
    }
    return remaining?.let {
        val s = it.toLong()
        "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }
}

/** Android's SongInfoPage: the sheet's own page, with a spinner per row while it loads and Retry on failure. */
@Composable
internal fun IosSongInfoPage(song: Song, palette: ArtworkPalette, onBack: () -> Unit) {
    var retry by remember(song.videoId) { mutableIntStateOf(0) }
    val info by produceState<SongInfo?>(null, song, retry) {
        value = null
        value = SongInfoRepository.load(song)
    }
    Column(Modifier.fillMaxWidth()) {
        PageHeader(stringResource(Res.string.song_info), listOf(song.title, song.artist).filter { it.isNotBlank() }.joinToString(" · "), palette, onBack)
        val unavailable = stringResource(Res.string.song_info_unavailable)
        info.rows(song).forEach { (field, value) -> InfoRow(stringResource(field.label), value ?: unavailable.takeIf { info != null }, palette) }
        if (info?.failed == true) {
            IosMenuRow(Icons.Rounded.Refresh, stringResource(Res.string.song_info_retry)) { retry++ }
            Text(stringResource(Res.string.song_info_error), Modifier.padding(horizontal = 22.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun InfoRow(label: String, value: String?, palette: ArtworkPalette) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.width(16.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (value == null) CircularProgressIndicator(color = palette.onBackgroundVariant, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            else Text(value, style = MaterialTheme.typography.bodyLarge, color = palette.accent, textAlign = TextAlign.End)
        }
    }
}

/** Android's LoadingActionRow: "Open album" / "Open artist" greyed with a spinner while their ids are looked up. */
@Composable
internal fun IosLoadingMenuRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    val menu = LocalCompactMenu.current
    val palette = LocalMenuPalette.current
    val onBg = palette?.onBackground ?: MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().then(
            if (menu) Modifier.heightIn(min = 46.dp).padding(horizontal = 18.dp, vertical = 11.dp)
            else Modifier.padding(horizontal = 22.dp, vertical = 15.dp),
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = onBg.copy(alpha = 0.4f), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = onBg.copy(alpha = 0.4f), modifier = Modifier.weight(1f))
        CircularProgressIndicator(
            color = palette?.onBackgroundVariant ?: MaterialTheme.colorScheme.onSurfaceVariant,
            strokeWidth = 2.dp,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** Each Song info row's label. */
internal val SongInfoField.label: StringResource
    get() = when (this) {
        SongInfoField.ALBUM -> Res.string.song_info_album
        SongInfoField.RELEASE_DATE -> Res.string.song_info_release_date
        SongInfoField.GENRE -> Res.string.song_info_genre
        SongInfoField.FILE -> Res.string.song_info_file
        SongInfoField.VIEWS -> Res.string.song_info_views
        SongInfoField.LIKES -> Res.string.song_info_likes
        SongInfoField.COMMENTS -> Res.string.song_info_comments
    }
