package com.music.laya.ios

import androidx.compose.material.icons.rounded.Add
import com.music.laya.sharedui.resources.add_songs
import com.music.laya.sharedui.resources.delete_download_confirmation
import com.music.laya.sharedui.resources.delete_playlist_confirmation
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.PlayArrow
import com.music.laya.data.model.PlaybackSourceType
import com.music.laya.data.model.Song
import com.music.laya.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.laya.data.spotify.SpotifyImporter
import com.music.laya.data.spotify.SpotifyLibrary
import com.music.laya.data.spotify.spotifyTrackUri
import com.music.laya.sharedui.resources.couldnt_load_tracks
import com.music.laya.sharedui.resources.no_tracks_here
import com.music.laya.sharedui.resources.open
import com.music.laya.sharedui.resources.open_album
import com.music.laya.sharedui.resources.open_artist
import com.music.laya.sharedui.resources.open_playlist
import com.music.laya.sharedui.resources.play
import com.music.laya.sharedui.resources.shuffle
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.jetbrains.compose.resources.getString
import androidx.compose.foundation.background
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material3.IconButton
import com.music.laya.sharedui.resources.sort_songs
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.laya.ui.utils.guardSheetFromContentTouches
import com.music.laya.data.YtMusicRepository
import com.music.laya.data.model.BrowseType
import com.music.laya.data.model.DetailPage
import com.music.laya.data.model.ROW_ART_PX
import com.music.laya.data.model.UiState
import com.music.laya.data.model.artworkAt
import com.music.laya.data.model.isUnresolvedSpotify
import com.music.laya.data.settings.AppSettings
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.add_to_queue
import com.music.laya.sharedui.resources.delete_download
import com.music.laya.sharedui.resources.delete_playlist
import com.music.laya.sharedui.resources.download_all
import com.music.laya.sharedui.resources.downloaded
import com.music.laya.sharedui.resources.downloading
import com.music.laya.sharedui.resources.pin
import com.music.laya.sharedui.resources.pinned_playlist_limit
import com.music.laya.sharedui.resources.play_next
import com.music.laya.sharedui.resources.rename
import com.music.laya.sharedui.resources.share
import com.music.laya.sharedui.resources.unpin
import com.music.laya.ui.components.thumbnailBorder
import com.music.laya.ui.icons.LayaIcons
import org.jetbrains.compose.resources.stringResource

/** One row of Android's BrowseActionsSheet, drawn as a sheet row or a compact menu row. */
internal class IosBrowseAction(
    val icon: ImageVector,
    val label: String,
    val value: String? = null,
    val tint: Color? = null,
    val onClick: () -> Unit,
)

/** Outlives the menu, which closes before the tracks a card action needs have been fetched. */
private val cardScope = MainScope()

/**
 * A release's tracks for an action on it (Android's MainActivity.withBrowseSongs): the ones in hand, else fetched as
 * Android's MainViewModel.collectSongs does, then stamped with where they were played from.
 */
private fun withSongs(page: DetailPage, action: (List<Song>) -> Unit) {
    fun stamp(songs: List<Song>) = action(songs.map { song ->
        song.copy(
            albumName = if (page.type == BrowseType.ALBUM) song.albumName ?: page.title else song.albumName,
            playbackSource = page.title,
            playbackSourceType = PlaybackSourceType.BROWSE,
            playbackSourceId = page.browseId,
        )
    })
    // A Spotify page lists tracks YouTube never matched; those can't be queued or saved.
    val loaded = (page.songs as? UiState.Success)?.data.orEmpty().filterNot { it.isUnresolvedSpotify }
    if (loaded.isNotEmpty()) return stamp(loaded)
    cardScope.launch {
        val art = page.thumbnailUrl
        val result = when {
            page.browseId == DOWNLOADS_BROWSE_ID -> Result.success((IosDownloads.page().songs as? UiState.Success)?.data.orEmpty())
            page.browseId.startsWith(SPOTIFY_PAGE_PREFIX) -> runCatching { spotifySongs(page.browseId) }
            else -> YtMusicRepository.allSongs(page.browseId)
        }.map { songs -> if (art == null) songs else songs.map { if (it.thumbnailUrl == null) it.copy(thumbnailUrl = art) else it } }
        result.fold(
            { if (it.isEmpty()) IosPlayerHost.showMessage(getString(Res.string.no_tracks_here)) else stamp(it) },
            { IosPlayerHost.showMessage(it.message ?: getString(Res.string.couldnt_load_tracks)) },
        )
    }
}

/** A Spotify card's tracks as their YouTube matches, the unmatched left out (Android's MainViewModel.spotifySongs). */
private suspend fun spotifySongs(browseId: String): List<Song> = coroutineScope {
    val gate = Semaphore(6)
    SpotifyLibrary.tracks(browseId.removePrefix(SPOTIFY_PAGE_PREFIX)).map { track ->
        async {
            gate.withPermit {
                runCatching { SpotifyImporter.matchTrack(track) }.getOrNull()
                    ?.let { it.copy(thumbnailUrl = it.thumbnailUrl ?: track.imageUrl, setVideoId = spotifyTrackUri(track.id)) }
            }
        }
    }.awaitAll().filterNotNull()
}

/**
 * Android's BrowseActionsSheet rows, in its order: Play and Shuffle (from a card), Play next, Add to queue,
 * Download all, Open (from a card), Share, Pin, Rename, Delete, Delete download. Each row closes the menu first.
 * Reorder stays Android's (ponytail: its ReorderPlaylistPage lives in :app; port it to sharedUi to offer it here).
 */
@Composable
internal fun rememberBrowseActions(
    page: DetailPage,
    player: IosPlayer,
    onDismiss: () -> Unit,
    /** Null unless the account owns this playlist. */
    onRename: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    /** Set when the menu was raised from a card rather than the page: adds Play, Shuffle and Open. */
    onOpen: (() -> Unit)? = null,
    /** Opens Add songs, on the playlist's own page; null hides it. */
    onAddSongs: (() -> Unit)? = null,
    /** What the Library lists (libraryPlaylistIds): Pin is offered only for these, Unpin for anything pinned. */
    libraryIds: Set<String>,
): List<IosBrowseAction> {
    val songs = (page.songs as? UiState.Success)?.data.orEmpty().filterNot { it.isUnresolvedSpotify }
    val local = page.browseId.startsWith("local:")
    val active by IosDownloads.active.collectAsState()
    val saved by IosDownloads.savedIds.collectAsState()
    val pinned by AppSettings.pinnedPlaylists.collectAsState()
    val fromCard = onOpen != null
    var confirmingDelete by remember(page.browseId) { mutableStateOf(false) }
    var confirmingDeleteDownload by remember(page.browseId) { mutableStateOf(false) }
    val limit = stringResource(Res.string.pinned_playlist_limit, AppSettings.MAX_PINNED_PLAYLISTS)
    fun act(action: (List<Song>) -> Unit): () -> Unit = { onDismiss(); withSongs(page, action) }
    return buildList {
        if (fromCard) {
            add(IosBrowseAction(Icons.Rounded.PlayArrow, stringResource(Res.string.play), onClick = act { AppSettings.setShuffleEnabled(false); player.play(it, 0) }))
            add(IosBrowseAction(LayaIcons.Shuffle, stringResource(Res.string.shuffle), onClick = act {
                AppSettings.setShuffleEnabled(true)
                player.play(it, it.indices.random())
            }))
        }
        // A page held in hand with nothing on it would queue nothing; a card fetches its tracks first.
        if (fromCard || songs.isNotEmpty()) {
            add(IosBrowseAction(Icons.AutoMirrored.Rounded.PlaylistPlay, stringResource(Res.string.play_next), onClick = act(player::playNext)))
            add(IosBrowseAction(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(Res.string.add_to_queue), onClick = act(player::addToQueue)))
        }
        if (!local && (fromCard || songs.isNotEmpty())) {
            // Android's three states: waiting on this release's tracks, all saved, or not yet (unknown on an unopened card).
            val waiting = songs.any { active[it.videoId] is IosDownloadState.Queued || active[it.videoId] is IosDownloadState.Running }
            val downloaded = !waiting && songs.isNotEmpty() && songs.all { it.videoId in saved }
            add(IosBrowseAction(
                icon = when { waiting -> LayaIcons.Clock; downloaded -> LayaIcons.Check; else -> LayaIcons.Download },
                label = stringResource(Res.string.download_all),
                value = when { waiting -> stringResource(Res.string.downloading); downloaded -> stringResource(Res.string.downloaded); else -> null },
                onClick = act { it.forEach(IosDownloads::enqueue) }, // enqueue skips what's saved or running
            ))
        }
        onOpen?.let { open ->
            val label = when (page.type) {
                BrowseType.ALBUM -> stringResource(Res.string.open_album)
                BrowseType.ARTIST -> stringResource(Res.string.open_artist)
                BrowseType.PLAYLIST -> stringResource(Res.string.open_playlist)
                BrowseType.OTHER -> stringResource(Res.string.open)
            }
            add(IosBrowseAction(LayaIcons.ChevronRight, label) { onDismiss(); open() })
        }
        // A Spotify playlist shares Spotify's own link, not a YouTube one.
        if (!local && (page.type == BrowseType.ALBUM || page.type == BrowseType.PLAYLIST)) {
            com.music.laya.data.spotify.releaseShareUrl(page.browseId, page.type == BrowseType.PLAYLIST)?.let { url ->
                add(IosBrowseAction(Icons.Rounded.Share, stringResource(Res.string.share)) { onDismiss(); shareText(url) })
            }
        }
        if (page.type == BrowseType.PLAYLIST && !local && (page.browseId in libraryIds || page.browseId in pinned)) {
            val isPinned = page.browseId in pinned
            add(IosBrowseAction(LayaIcons.Pin, stringResource(if (isPinned) Res.string.unpin else Res.string.pin)) {
                onDismiss()
                if (!AppSettings.togglePinnedPlaylist(page.browseId) && !isPinned) IosPlayerHost.showMessage(limit)
            })
        }
        onAddSongs?.let { add(IosBrowseAction(Icons.Rounded.Add, stringResource(Res.string.add_songs)) { onDismiss(); it() }) }
        onRename?.let { add(IosBrowseAction(Icons.Rounded.Edit, stringResource(Res.string.rename)) { onDismiss(); it() }) }
        // Android's two taps in place: the row turns into its own red confirmation, and only that deletes.
        val error = MaterialTheme.colorScheme.error
        onDelete?.let { delete ->
            add(
                if (confirmingDelete) IosBrowseAction(Icons.Rounded.DeleteForever, stringResource(Res.string.delete_playlist_confirmation, page.title), tint = error) { onDismiss(); delete() }
                else IosBrowseAction(Icons.Rounded.Delete, stringResource(Res.string.delete_playlist)) { confirmingDelete = true },
            )
        }
        if (!local && songs.any { it.videoId in saved }) {
            add(
                if (confirmingDeleteDownload) IosBrowseAction(Icons.Rounded.DeleteForever, stringResource(Res.string.delete_download_confirmation, page.title), tint = error) {
                    onDismiss()
                    songs.forEach { if (it.videoId in saved) IosDownloads.delete(it.videoId) }
                } else IosBrowseAction(Icons.Rounded.Delete, stringResource(Res.string.delete_download)) { confirmingDeleteDownload = true },
            )
        }
    }
}

/**
 * Android's BrowseActionsSheet as a bottom sheet: the release page's own overflow, and a card's menu when it wasn't
 * opened by a hold (a held card lifts into [IosHeldContextMenu] instead).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IosBrowseMenu(
    page: DetailPage,
    player: IosPlayer,
    onDismiss: () -> Unit,
    /** Null unless the account owns this playlist. */
    onRename: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onOpen: (() -> Unit)? = null,
    onAddSongs: (() -> Unit)? = null,
    libraryIds: Set<String>,
) {
    val actions = rememberBrowseActions(page, player, onDismiss, onRename, onDelete, onOpen, onAddSongs, libraryIds)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0) },
    ) {
        // Capped and guarded the same way as IosSongMenu, for the same jumpy-sheet reasons.
        val maxHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * 0.85f }
        Column(
            Modifier.guardSheetFromContentTouches(sheetState, partialHeight = true).heightIn(max = maxHeight)
                .navigationBarsPadding().verticalScroll(rememberScrollState()),
        ) {
            ListItem(
                leadingContent = {
                    val shape = if (page.type == BrowseType.ARTIST) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(8.dp)
                    AsyncImage(
                        model = page.thumbnailUrl.artworkAt(ROW_ART_PX),
                        contentDescription = null,
                        modifier = Modifier.size(52.dp).clip(shape).thumbnailBorder(shape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                },
                headlineContent = { Text(page.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) },
                supportingContent = { Text(page.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
            // The same rows as the held popup, in the sheet's layout (Android's ActionRow).
            actions.forEach { a -> IosMenuRow(a.icon, a.label, a.value, a.tint, onClick = a.onClick) }
        }
    }
}

/** Liked Music is the account's, but an auto playlist: YouTube won't rename or delete it. Spotify's Liked Songs neither. */
internal fun DetailPage.editable(signedIn: Boolean) =
    if (browseId.startsWith(LOCAL_PLAYLIST_PREFIX)) true
    else if (browseId.startsWith(com.music.laya.data.spotify.SPOTIFY_PAGE_PREFIX)) {
        com.music.laya.data.spotify.SpotifyAccount.ownsPage(browseId) &&
            browseId != com.music.laya.data.spotify.SPOTIFY_PAGE_PREFIX + com.music.laya.data.spotify.SpotifyLibrary.LIKED_ID
    } else signedIn && owned == true && browseId != YtMusicRepository.LIKED_MUSIC

/** Android's sort button on a release page; its glass menu ([IosSortMenu]) is drawn over the app by the caller. */
@Composable
internal fun IosSongSortButton(onClick: () -> Unit) {
    // Drawn inside the detail page's glass pill, so no circle of its own.
    IconButton(onClick = onClick) { Icon(Icons.AutoMirrored.Rounded.Sort, stringResource(Res.string.sort_songs)) }
}
