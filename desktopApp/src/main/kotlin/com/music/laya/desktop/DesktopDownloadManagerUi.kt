package com.music.laya.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Android's DownloadSession.State, read off the queue: this sitting's batch and whether its outcome was seen. */
internal class Batch(val items: List<DesktopDownloadItem>, unseen: Boolean) {
    val waiting = items.count { !it.state.settled }
    val failed = items.count { it.state is DesktopDownloadState.Failed }
    val finished = items.count { it.state is DesktopDownloadState.Done }
    val busy get() = waiting > 0

    /** A settled track counts as whole either way, so one failure can't leave the ring forever short. */
    val fraction: Float get() = if (items.isEmpty()) 0f else items.sumOf {
        when (val s = it.state) {
            DesktopDownloadState.Queued -> 0.0
            is DesktopDownloadState.Running -> s.fraction.toDouble()
            else -> 1.0
        }
    }.toFloat() / items.size

    val visible = items.isNotEmpty() && (busy || unseen)
}

@Composable
private fun rememberBatch(): Batch {
    val active by DesktopDownloadQueue.active.collectAsState()
    val unseen by DesktopDownloadQueue.unseen.collectAsState()
    return remember(active, unseen) { Batch(active.values.sortedBy(DesktopDownloadItem::sequence), unseen) }
}

/**
 * Android's TopBarDownloadButton, left of the account photo: there while a batch is going and until its outcome
 * has been looked at, drawing the whole batch's progress as a ring, then a tick or a warning.
 */
@Composable
internal fun DesktopDownloadsButton(onClick: () -> Unit) {
    val batch = rememberBatch()
    val progress by animateFloatAsState(batch.fraction, tween(300))
    val tint by animateColorAsState(if (batch.failed > 0) DesktopDestructive else DesktopAccent, tween(220))
    AnimatedVisibility(
        visible = batch.visible,
        enter = expandHorizontally(tween(260), expandFrom = Alignment.End) + fadeIn(tween(160, delayMillis = 100)),
        exit = fadeOut(tween(120)) + shrinkHorizontally(tween(220, delayMillis = 60), shrinkTowards = Alignment.End),
    ) {
        DesktopToolbarButton(onClick = onClick, size = 32.dp) {
            Box(contentAlignment = Alignment.Center) {
                if (batch.busy) {
                    CircularProgressIndicator(
                        progress = { progress.coerceAtLeast(0.02f) },
                        modifier = Modifier.size(22.dp),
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
                    contentDescription = when {
                        batch.busy -> DesktopStrings.format("downloads_progress", (batch.fraction * 100).toInt(), fallback = "Downloads · %1\$d%%")
                        batch.failed > 0 -> DesktopStrings.plural("downloads_failed_count", batch.failed, "%1\$d download failed", "%1\$d downloads failed")
                        else -> DesktopStrings["downloads_finished", "Downloads · finished"]
                    },
                    tint = tint,
                    modifier = Modifier.size(if (batch.busy) 13.dp else 19.dp),
                )
            }
        }
    }
}

/**
 * Android's DownloadManagerSheet, as a dialog: every track asked for this sitting and what became of it, with
 * Cancel all while any are going (Clear once none are) and a cancel or retry on each row. Closing it marks the
 * batch seen, which is what takes the indicator down.
 */
@Composable
internal fun DesktopDownloadManagerDialog(onDismiss: () -> Unit) {
    val batch = rememberBatch()
    val close = { DesktopDownloadQueue.markSeen(); onDismiss() }

    DesktopDialogPanel(onDismiss = close, maxWidth = 520) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(DesktopStrings["downloads", "Downloads"], style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text(
                    batch.summary(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (batch.failed > 0 && !batch.busy) DesktopDestructive else DesktopSecondary,
                )
            }
            if (batch.busy) {
                TextButton(onClick = DesktopDownloadQueue::cancelAll) {
                    Text(DesktopStrings["cancel_all", "Cancel all"], color = DesktopSecondary)
                }
            } else {
                TextButton(onClick = { DesktopDownloadQueue.clearFinished(); onDismiss() }) {
                    Text(DesktopStrings["clear", "Clear"], color = DesktopSecondary)
                }
            }
        }
        // The batch's own bar: "how much longer", which is what someone opening this mid-album wants.
        if (batch.busy) {
            LinearProgressIndicator(
                progress = { batch.fraction },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(3.dp),
                color = DesktopAccent,
                trackColor = DesktopAccent.copy(alpha = 0.18f),
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(8.dp))
        }
        HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.12f))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
            items(batch.items, key = { it.song.videoId }) { item -> DownloadRow(item) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Android's DownloadManagerRow: cover (marked once settled), title, credit, then where it has got to. */
@Composable
private fun DownloadRow(item: DesktopDownloadItem) {
    val state = item.state
    val failed = state as? DesktopDownloadState.Failed
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = RoundedCornerShape(8.dp)
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            DesktopArtwork(item.song.thumbnailUrl, Modifier.size(44.dp).clip(shape), px = 120)
            if (state.settled) {
                Box(Modifier.size(44.dp).clip(shape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                    Icon(
                        if (failed != null) Icons.Rounded.ErrorOutline else Icons.Rounded.DownloadDone,
                        contentDescription = null,
                        tint = if (failed != null) DesktopDestructive else Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.song.title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                item.song.artist.ifBlank { DesktopStrings["unknown_artist", "Unknown artist"] },
                style = MaterialTheme.typography.bodyMedium,
                color = DesktopSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            when (state) {
                DesktopDownloadState.Queued -> RowStatus(DesktopStrings["queued", "Queued"])
                is DesktopDownloadState.Running -> {
                    LinearProgressIndicator(
                        progress = { state.fraction },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = DesktopAccent,
                        trackColor = DesktopAccent.copy(alpha = 0.18f),
                        strokeCap = StrokeCap.Round,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                    Spacer(Modifier.height(3.dp))
                    RowStatus(
                        if (state.fraction > 0f) {
                            DesktopStrings.format("downloading_progress", (state.fraction * 100).toInt(), fallback = "Downloading · %1\$d%%")
                        } else {
                            DesktopStrings["starting", "Starting"]
                        },
                    )
                }
                DesktopDownloadState.Done -> RowStatus(DesktopStrings["saved_to_laya_folder", "Saved to Music/Laya"])
                is DesktopDownloadState.Failed -> RowStatus(state.reason, DesktopDestructive)
            }
        }
        Spacer(Modifier.width(8.dp))
        when {
            failed != null -> RowAction(Icons.Rounded.Refresh, DesktopStrings["retry", "Retry"]) { DesktopDownloadQueue.retry(item.song.videoId) }
            !state.settled -> RowAction(Icons.Rounded.Close, DesktopStrings["cancel", "Cancel"]) { DesktopDownloadQueue.cancel(item.song.videoId) }
            else -> Spacer(Modifier.width(36.dp))
        }
    }
}

@Composable
private fun RowStatus(text: String, color: Color = DesktopSecondary) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun RowAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = DesktopSecondary, modifier = Modifier.size(20.dp))
    }
}

/** Counts, as Android's: what a percentage can't say is that thirty-nine of forty arrived and one did not. */
internal fun Batch.summary(): String {
    val parts = listOfNotNull(
        waiting.takeIf { it > 0 }?.let { DesktopStrings.plural("download_waiting_count", it, "%1\$d waiting", "%1\$d waiting") },
        finished.takeIf { it > 0 }?.let { DesktopStrings.plural("download_done_count", it, "%1\$d downloaded", "%1\$d downloaded") },
        failed.takeIf { it > 0 }?.let { DesktopStrings.plural("download_failed_count", it, "%1\$d failed", "%1\$d failed") },
    )
    return when {
        parts.isEmpty() -> DesktopStrings["nothing_downloading", "Nothing downloading"]
        busy || failed > 0 -> parts.joinToString(" · ")
        else -> DesktopStrings.plural("all_songs_downloaded", finished, "All %1\$d song downloaded", "All %1\$d songs downloaded")
    }
}
