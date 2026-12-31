package com.music.laya.ios

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.laya.ui.components.trackArtScale
import com.music.laya.data.model.ROW_ART_PX
import com.music.laya.data.model.Song
import com.music.laya.data.model.artworkAt
import com.music.laya.data.settings.AppSettings
import com.music.laya.data.settings.SongSort
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.all_songs_downloaded
import com.music.laya.sharedui.resources.cancel
import com.music.laya.sharedui.resources.cancel_all
import com.music.laya.sharedui.resources.clear
import com.music.laya.sharedui.resources.download_done_count
import com.music.laya.sharedui.resources.download_failed_count
import com.music.laya.sharedui.resources.download_waiting_count
import com.music.laya.sharedui.resources.downloads
import com.music.laya.sharedui.resources.nothing_downloading
import com.music.laya.sharedui.resources.retry
import com.music.laya.sharedui.resources.sort_date_added_toggle
import com.music.laya.sharedui.resources.sort_default
import com.music.laya.sharedui.resources.sort_title_ascending
import com.music.laya.sharedui.resources.sort_title_descending
import com.music.laya.ui.components.liquidGlass
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.music.laya.sharedui.resources.downloaded
import com.music.laya.sharedui.resources.downloading_progress
import com.music.laya.sharedui.resources.queued
import com.music.laya.sharedui.resources.starting
import com.music.laya.ui.components.ExplicitSongTitle
import com.music.laya.ui.components.thumbnailBorder
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** One asked-for track and where it has got to; null once saved (or deleted since), which counts as done. */
private fun stateOf(song: Song, active: Map<String, IosDownloadState>): IosDownloadState? = active[song.videoId]

/** Android's DownloadSession.State, read off what IosDownloads already tracks. */
private class Batch(val items: List<Song>, val active: Map<String, IosDownloadState>, unseen: Boolean) {
    val waiting = items.count { stateOf(it, active).let { s -> s is IosDownloadState.Queued || s is IosDownloadState.Running } }
    val failed = items.count { stateOf(it, active) is IosDownloadState.Failed }
    val finished = items.size - waiting - failed
    val busy get() = waiting > 0
    val fraction: Float get() = if (items.isEmpty()) 0f else items.sumOf { song ->
        when (val s = stateOf(song, active)) {
            IosDownloadState.Queued -> 0.0
            is IosDownloadState.Running -> s.fraction.toDouble()
            else -> 1.0
        }
    }.toFloat() / items.size
    val visible = items.isNotEmpty() && (busy || unseen)
}

@Composable
private fun rememberBatch(): Batch {
    val asked by IosDownloads.asked.collectAsState()
    val active by IosDownloads.active.collectAsState()
    val unseen by IosDownloads.unseen.collectAsState()
    return remember(asked, active, unseen) { Batch(asked, active, unseen) }
}

/**
 * Android's TopBarDownloadButton, in the release page's glass pill beside •••: there while a batch is going and
 * until its outcome has been looked at, drawing the whole batch's progress as a ring.
 */
@Composable
internal fun IosDownloadsButton(onClick: () -> Unit) {
    val batch = rememberBatch()
    val progress by animateFloatAsState(batch.fraction, tween(300))
    AnimatedVisibility(
        visible = batch.visible,
        enter = expandHorizontally(tween(260), expandFrom = Alignment.End) + fadeIn(tween(160, delayMillis = 100)),
        exit = fadeOut(tween(120)) + shrinkHorizontally(tween(220, delayMillis = 60), shrinkTowards = Alignment.End),
    ) {
        val tint = if (batch.failed > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        IconButton(onClick = onClick) {
            Box(contentAlignment = Alignment.Center) {
                if (batch.busy) {
                    CircularProgressIndicator(
                        progress = { progress.coerceAtLeast(0.02f) },
                        modifier = Modifier.size(26.dp),
                        color = tint,
                        trackColor = tint.copy(alpha = 0.22f),
                        strokeWidth = 2.dp,
                        strokeCap = StrokeCap.Round,
                        gapSize = 0.dp,
                    )
                }
                Icon(
                    when {
                        batch.failed > 0 -> Icons.Rounded.ErrorOutline
                        batch.busy -> Icons.Rounded.ArrowDownward
                        else -> Icons.Rounded.DownloadDone
                    },
                    contentDescription = stringResource(Res.string.downloads),
                    tint = tint,
                    modifier = Modifier.size(if (batch.busy) 15.dp else 22.dp),
                )
            }
        }
    }
}

/** The scrim and glass panel Android's frosted top-bar menus sit on, anchored under the pill. */
@Composable
private fun IosGlassPanel(
    onDismiss: () -> Unit,
    fullWidth: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.48f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.TopEnd,
    ) {
        Column(
            Modifier.windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 56.dp, start = 20.dp, end = 20.dp)
                .then(if (fullWidth) Modifier.fillMaxWidth() else Modifier.width(IntrinsicSize.Max))
                .liquidGlass(shape)
                .clip(shape)
                // Taps on the panel itself stay in it.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            content = content,
        )
    }
}

/** Android's FrostedSortMenu: Date added flips its arrow and stays open; the rest pick and close. */
@Composable
internal fun IosSortMenu(browseId: String, selected: SongSort, onDismiss: () -> Unit) {
    IosGlassPanel(onDismiss, fullWidth = false) {
        val dateActive = selected == SongSort.DATE_ADDED_ASC || selected == SongSort.DATE_ADDED_DESC
        val rotation by animateFloatAsState(if (selected == SongSort.DATE_ADDED_ASC) 180f else 0f, tween(200))
        Spacer(Modifier.height(8.dp))
        SortRow(
            stringResource(Res.string.sort_date_added_toggle),
            trailing = {
                if (dateActive) Icon(Icons.Rounded.ArrowUpward, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.rotate(rotation))
            },
        ) {
            AppSettings.setDetailSongSort(browseId, if (selected == SongSort.DATE_ADDED_DESC) SongSort.DATE_ADDED_ASC else SongSort.DATE_ADDED_DESC)
        }
        listOf(
            SongSort.DEFAULT to Res.string.sort_default,
            SongSort.TITLE_ASC to Res.string.sort_title_ascending,
            SongSort.TITLE_DESC to Res.string.sort_title_descending,
        ).forEach { (option, label) ->
            SortRow(stringResource(label), trailing = {
                if (option == selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
            }) {
                AppSettings.setDetailSongSort(browseId, option)
                onDismiss()
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SortRow(label: String, trailing: @Composable () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(24.dp))
        Box(Modifier.size(24.dp)) { trailing() }
    }
}

/**
 * Android's DownloadManagerSheet, as the same bottom sheet: every track asked for this sitting and what became of
 * it, with Cancel all while any are going (Clear once none are) and a cancel or retry on each row. Closing it marks
 * the batch seen.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun IosDownloadManager(onDismiss: () -> Unit) {
    val batch = rememberBatch()
    val close = { IosDownloads.markSeen(); onDismiss() }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.downloads), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
                    val parts = listOfNotNull(
                        batch.waiting.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.download_waiting_count, it, it) },
                        batch.finished.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.download_done_count, it, it) },
                        batch.failed.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.download_failed_count, it, it) },
                    )
                    Text(
                        when {
                            parts.isEmpty() -> stringResource(Res.string.nothing_downloading)
                            batch.busy || batch.failed > 0 -> parts.joinToString(" · ")
                            else -> pluralStringResource(Res.plurals.all_songs_downloaded, batch.finished, batch.finished)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (batch.failed > 0 && !batch.busy) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (batch.busy) {
                    // Only what is still going: a finished row stays, which is what this list is for.
                    TextButton(onClick = {
                        batch.items.filter { stateOf(it, batch.active).let { s -> s is IosDownloadState.Queued || s is IosDownloadState.Running } }
                            .forEach { IosDownloads.cancel(it.videoId) }
                    }) { Text(stringResource(Res.string.cancel_all)) }
                } else {
                    TextButton(onClick = { IosDownloads.clearSession(); onDismiss() }) { Text(stringResource(Res.string.clear)) }
                }
            }
            if (batch.busy) {
                LinearProgressIndicator(
                    progress = { batch.fraction },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(3.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(8.dp))
            }
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items(batch.items, key = { it.videoId }) { song -> DownloadRow(song, stateOf(song, batch.active)) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Android's DownloadManagerRow: cover (marked once settled), title, credit, then where it has got to. */
@Composable
private fun DownloadRow(song: Song, state: IosDownloadState?) {
    val failed = state as? IosDownloadState.Failed
    val settled = state == null || failed != null
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = RoundedCornerShape(8.dp)
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            AsyncImage(
                model = song.thumbnailUrl.artworkAt(ROW_ART_PX),
                contentScale = trackArtScale(),
                contentDescription = null,
                modifier = Modifier.size(44.dp).clip(shape).thumbnailBorder(shape).background(MaterialTheme.colorScheme.surfaceVariant),
            )
            if (settled) {
                Box(Modifier.size(44.dp).clip(shape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                    Icon(
                        if (failed != null) Icons.Rounded.ErrorOutline else Icons.Rounded.DownloadDone,
                        contentDescription = null,
                        tint = if (failed != null) MaterialTheme.colorScheme.error else Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            ExplicitSongTitle(song = song, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
            Text(
                song.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            when (state) {
                IosDownloadState.Queued -> RowStatus(stringResource(Res.string.queued))
                is IosDownloadState.Running -> {
                    LinearProgressIndicator(
                        progress = { state.fraction },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                        strokeCap = StrokeCap.Round,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                    Spacer(Modifier.height(3.dp))
                    RowStatus(
                        if (state.fraction > 0f) stringResource(Res.string.downloading_progress, (state.fraction * 100).toInt())
                        else stringResource(Res.string.starting),
                    )
                }
                is IosDownloadState.Failed -> RowStatus(state.reason, MaterialTheme.colorScheme.error)
                null -> RowStatus(stringResource(Res.string.downloaded))
            }
        }
        Spacer(Modifier.width(8.dp))
        when {
            failed != null -> RowAction(Icons.Rounded.Refresh, stringResource(Res.string.retry)) { IosDownloads.enqueue(song) }
            !settled -> RowAction(Icons.Rounded.Close, stringResource(Res.string.cancel)) { IosDownloads.cancel(song.videoId) }
            else -> Spacer(Modifier.width(36.dp))
        }
    }
}

@Composable
private fun RowStatus(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun RowAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}
