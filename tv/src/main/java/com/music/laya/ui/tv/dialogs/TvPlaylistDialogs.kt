package com.music.laya.ui.tv.dialogs

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import com.music.laya.R
import com.music.laya.data.model.Song
import com.music.laya.data.model.UserPlaylist
import com.music.laya.data.model.isUnresolvedSpotify
import com.music.laya.data.settings.AppSettings
import com.music.laya.data.settings.SongSort
import com.music.laya.playback.toMediaItem
import com.music.laya.ui.MainViewModel
import com.music.laya.ui.tv.components.TvDialog
import com.music.laya.ui.tv.components.TvDialogButton
import com.music.laya.ui.tv.components.TvListRow
import com.music.laya.ui.tv.components.TvTextField
import com.music.laya.ui.tv.components.tvInitialFocus

/**
 * A playlist's menu, the phone's playlist sheet cut to what a remote needs: queue its songs, and for one the
 * account owns (YouTube's or Spotify's) rename and delete. [onDeleted] lets an open page close behind it.
 */
@Composable
fun TvPlaylistMenuDialog(
    title: String,
    songs: List<Song>,
    editable: UserPlaylist?,
    viewModel: MainViewModel,
    mediaController: MediaController?,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit = {},
) {
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // A Spotify page's rows still matching (or never matched) on YouTube Music have nothing to play yet.
    val playable = songs.filterNot { it.isUnresolvedSpotify }

    if (renaming && editable != null) {
        var name by remember { mutableStateOf(editable.title) }
        TvDialog(title = stringResource(R.string.rename_playlist), onDismissRequest = { renaming = false }) {
            TvTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = editable.title,
                modifier = Modifier.tvInitialFocus(),
            )
            Spacer(Modifier.height(16.dp))
            TvDialogButton(
                text = stringResource(R.string.save),
                enabled = name.isNotBlank(),
                onClick = { viewModel.renamePlaylist(editable, name); onDismiss() },
            )
            Spacer(Modifier.height(6.dp))
            TvDialogButton(text = stringResource(R.string.cancel), onClick = { renaming = false })
        }
        return
    }

    TvDialog(title = title, onDismissRequest = onDismiss) {
        if (playable.isNotEmpty()) {
            TvListRow(
                title = stringResource(R.string.play_next),
                trailingIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                modifier = Modifier.tvInitialFocus(),
                onClick = {
                    mediaController?.let { it.addMediaItems(it.currentMediaItemIndex + 1, playable.map(Song::toMediaItem)) }
                    onDismiss()
                },
            )
            TvListRow(
                title = stringResource(R.string.add_to_queue),
                trailingIcon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                onClick = {
                    mediaController?.addMediaItems(playable.map(Song::toMediaItem))
                    onDismiss()
                },
            )
        }
        if (editable != null) {
            TvListRow(
                title = stringResource(R.string.rename),
                trailingIcon = Icons.Rounded.Edit,
                modifier = Modifier.tvInitialFocus(playable.isEmpty()),
                onClick = { renaming = true },
            )
            TvListRow(
                title = if (confirmDelete) {
                    stringResource(R.string.delete_playlist_confirmation, editable.title)
                } else {
                    stringResource(R.string.delete_playlist)
                },
                trailingIcon = Icons.Rounded.Delete,
                destructive = true,
                onClick = {
                    if (!confirmDelete) {
                        confirmDelete = true
                    } else {
                        viewModel.deletePlaylist(editable)
                        onDismiss()
                        onDeleted()
                    }
                },
            )
        }
        Spacer(Modifier.height(10.dp))
        TvDialogButton(text = stringResource(R.string.cancel), onClick = onDismiss, initialFocus = playable.isEmpty() && editable == null)
    }
}

/** The phone's song sort for one playlist page, kept per page in [AppSettings.detailSongSorts]. */
@Composable
fun TvSongSortDialog(browseId: String, onDismiss: () -> Unit) {
    val sorts by AppSettings.detailSongSorts.collectAsState()
    val selected = sorts[browseId] ?: SongSort.DEFAULT
    TvDialog(title = stringResource(R.string.sort_songs), onDismissRequest = onDismiss) {
        for (sort in SongSort.entries) {
            TvListRow(
                title = stringResource(
                    when (sort) {
                        SongSort.DEFAULT -> R.string.sort_default
                        SongSort.TITLE_ASC -> R.string.sort_title_ascending
                        SongSort.TITLE_DESC -> R.string.sort_title_descending
                        SongSort.DATE_ADDED_DESC -> R.string.sort_date_added
                        SongSort.DATE_ADDED_ASC -> R.string.sort_date_added_oldest
                    },
                ),
                trailingIcon = if (sort == selected) Icons.Rounded.Check else null,
                modifier = if (sort == selected) Modifier.tvInitialFocus() else Modifier,
                onClick = { AppSettings.setDetailSongSort(browseId, sort); onDismiss() },
            )
        }
    }
}
