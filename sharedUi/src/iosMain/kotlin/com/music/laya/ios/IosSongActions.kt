package com.music.laya.ios

import androidx.compose.material.icons.rounded.Add
import com.music.laya.sharedui.resources.new_playlist
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.music.laya.data.NerdStats
import com.music.laya.data.SongInfo
import com.music.laya.data.SongInfoRepository
import com.music.laya.data.TrackLog
import com.music.laya.data.YtMusicRepository
import com.music.laya.data.compactCount
import com.music.laya.data.model.Song
import com.music.laya.data.model.UserPlaylist
import com.music.laya.data.spotify.SpotifyAccount
import com.music.laya.sharedui.resources.ic_youtube_music
import com.music.laya.sharedui.resources.ic_logo
import com.music.laya.sharedui.resources.already_in_playlist
import com.music.laya.sharedui.resources.delete_local_playlist_question
import com.music.laya.sharedui.resources.spotify_logo
import com.music.laya.sharedui.resources.spotify_no_match
import com.music.laya.ui.components.SourceBadge
import androidx.compose.runtime.collectAsState
import org.jetbrains.compose.resources.DrawableResource
import com.music.laya.ui.components.PillTextField
import kotlinx.coroutines.launch
import platform.UIKit.UIPasteboard
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.add_to_playlist
import com.music.laya.sharedui.resources.add_to_playlist_failed
import com.music.laya.sharedui.resources.added_to_named_playlist
import com.music.laya.sharedui.resources.after_this_song
import com.music.laya.sharedui.resources.cancel
import com.music.laya.sharedui.resources.delete_playlist
import com.music.laya.sharedui.resources.delete_playlist_question
import com.music.laya.sharedui.resources.delete_spotify_playlist_question
import com.music.laya.sharedui.resources.playlist_name
import com.music.laya.sharedui.resources.rename
import com.music.laya.sharedui.resources.save
import com.music.laya.sharedui.resources.done
import com.music.laya.sharedui.resources.loading
import com.music.laya.sharedui.resources.minute_count
import com.music.laya.sharedui.resources.no_playlists
import com.music.laya.sharedui.resources.sleep_timer
import com.music.laya.sharedui.resources.song_info
import com.music.laya.sharedui.resources.song_info_album
import com.music.laya.sharedui.resources.song_info_comments
import com.music.laya.sharedui.resources.song_info_likes
import com.music.laya.sharedui.resources.song_info_release_date
import com.music.laya.sharedui.resources.song_info_views
import com.music.laya.sharedui.resources.turn_off_timer
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Android's "Copy log": the same TrackLog export (header, NerdStats, the track's resolver/source/player lines) on the pasteboard. Returns the line count. */
internal suspend fun copyTrackLog(song: Song): Int {
    val text = TrackLog.forTrack(song, NerdStats.current.value)
    UIPasteboard.generalPasteboard.string = text
    return text.lines().count()
}

@Composable
private fun PickRow(label: String, logo: DrawableResource? = null, onClick: () -> Unit) = ListItem(
    headlineContent = { Text(label) },
    leadingContent = logo?.let { { SourceBadge(it, size = 18.dp) } },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    modifier = Modifier.clickable(onClick = onClick),
)

/** Sleep timer picker with Android's presets (15/30/45/60) plus "end of track" and off. */
@Composable
internal fun IosSleepTimerDialog(player: IosPlayer, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.sleep_timer)) },
        text = {
            Column {
                listOf(15, 30, 45, 60).forEach { m ->
                    PickRow(pluralStringResource(Res.plurals.minute_count, m, m) + if (player.sleepMinutes == m) "  ✓" else "") { player.startSleep(m); onDismiss() }
                }
                PickRow(stringResource(Res.string.after_this_song) + if (player.sleepAfterTrack) "  ✓" else "") { player.startSleepAfterTrack(); onDismiss() }
                if (player.sleepMinutes != null || player.sleepAfterTrack) PickRow(stringResource(Res.string.turn_off_timer)) { player.cancelSleep(); onDismiss() }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(Res.string.done)) } },
    )
}

/** Same lookup as Android's SongInfoDialog (SongInfoRepository), same five rows. */
@Composable
internal fun IosSongInfoDialog(song: Song, onDismiss: () -> Unit) {
    val info by produceState<SongInfo?>(null, song) { value = SongInfoRepository.load(song) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.song_info)) },
        text = {
            Column {
                Text(song.title)
                Text(song.artist)
                if (info == null) Text(stringResource(Res.string.loading))
                else listOf(
                    stringResource(Res.string.song_info_album) to (info?.album ?: song.albumName),
                    stringResource(Res.string.song_info_release_date) to (info?.releaseDate ?: info?.releaseYear),
                    stringResource(Res.string.song_info_views) to info?.views?.let(::compactCount),
                    stringResource(Res.string.song_info_likes) to info?.likes,
                    stringResource(Res.string.song_info_comments) to info?.comments,
                ).forEach { (k, v) ->
                    ListItem(
                        headlineContent = { Text(k) },
                        trailingContent = { Text(v ?: "—") },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(Res.string.done)) } },
    )
}

/** Lists the account's playlists (the call Android's picker makes) and adds [song] to the tapped one. */
@Composable
internal fun IosPlaylistPicker(song: Song, onDismiss: () -> Unit, notify: (String) -> Unit, onNewPlaylist: (() -> Unit)? = null) =
    IosPlaylistPicker(listOf(song), onDismiss, notify, onNewPlaylist)

/** The same picker for many tracks — the queue's selection. */
@Composable
internal fun IosPlaylistPicker(
    songs: List<Song>,
    onDismiss: () -> Unit,
    notify: (String) -> Unit,
    /** Android's "New playlist" row: makes one with [songs] in it. Null hides it. */
    onNewPlaylist: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    // A Local Music file can go only in a playlist kept on this device; neither account could play it.
    val deviceOnly = songs.any { it.isLocalFile }
    // YouTube's list only while signed in there; Spotify's own playlists (Liked Songs first) beneath it.
    val playlists by produceState<List<UserPlaylist>?>(null) {
        value = if (IosAuth.signedIn.value && !deviceOnly) YtMusicRepository.userPlaylists().getOrDefault(emptyList()) else emptyList()
    }
    val spotify = SpotifyAccount.playlists.collectAsState().value.filter(SpotifyAccount::owns).takeUnless { deviceOnly }.orEmpty()
    val device by IosLocalPlaylists.playlists.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.add_to_playlist)) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                onNewPlaylist?.let { create ->
                    ListItem(
                        headlineContent = { Text(stringResource(Res.string.new_playlist)) },
                        leadingContent = { Icon(Icons.Rounded.Add, null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { onDismiss(); create() },
                    )
                }
                val list = playlists
                if (list == null) Text(stringResource(Res.string.loading))
                else if (list.isEmpty() && spotify.isEmpty() && device.isEmpty()) Text(stringResource(Res.string.no_playlists))
                list?.forEach { p ->
                    PickRow(p.title, Res.drawable.ic_youtube_music) {
                        onDismiss()
                        scope.launch {
                            YtMusicRepository.addToPlaylist(p.playlistId, songs.map { it.videoId }.distinct())
                                .onSuccess { notify(getString(Res.string.added_to_named_playlist, p.title)) }
                                .onFailure { notify(getString(Res.string.add_to_playlist_failed, p.title)) }
                        }
                    }
                }
                device.forEach { p ->
                    PickRow(p.title, Res.drawable.ic_logo) {
                        onDismiss()
                        scope.launch {
                            val added = IosLocalPlaylists.add(p.browseId, songs)
                            notify(
                                getString(
                                    if (added == null) Res.string.add_to_playlist_failed
                                    else if (added == 0) Res.string.already_in_playlist
                                    else Res.string.added_to_named_playlist,
                                    p.title,
                                ),
                            )
                        }
                    }
                }
                spotify.forEach { p ->
                    PickRow(p.name, Res.drawable.spotify_logo) {
                        onDismiss()
                        // Each YouTube track is matched to Spotify's; the ones without a match are named by count.
                        scope.launch {
                            runCatching { SpotifyAccount.add(p.id, songs.distinctBy { it.videoId }) }
                                .onSuccess { r ->
                                    // One message: the snackbar shows only the latest.
                                    val added = getString(Res.string.added_to_named_playlist, p.name)
                                    val noMatch = getString(Res.string.spotify_no_match, r.unmatched.size)
                                    notify(if (r.added == 0) noMatch else if (r.unmatched.isEmpty()) added else "$added · $noMatch")
                                }
                                .onFailure { notify(getString(Res.string.add_to_playlist_failed, p.name)) }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** Rename for one of the account's own playlists; [onSave] gets the trimmed name, only when it changed. */
@Composable
internal fun IosRenamePlaylistDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    val trimmed = name.trim()
    val canSave = trimmed.isNotEmpty() && trimmed != current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.rename)) },
        text = { PillTextField(value = name, onValueChange = { name = it }, placeholder = stringResource(Res.string.playlist_name)) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onSave(trimmed) }, enabled = canSave) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** Confirms deleting one of the account's own playlists. */
@Composable
internal fun IosDeletePlaylistDialog(title: String, spotify: Boolean, local: Boolean = false, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.delete_playlist)) },
        text = {
            val question = when {
                local -> Res.string.delete_local_playlist_question
                spotify -> Res.string.delete_spotify_playlist_question
                else -> Res.string.delete_playlist_question
            }
            Text(stringResource(question, title))
        },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onDelete() }) {
                Text(stringResource(Res.string.delete_playlist), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
