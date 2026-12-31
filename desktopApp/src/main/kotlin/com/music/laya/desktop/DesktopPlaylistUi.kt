package com.music.laya.desktop

import androidx.compose.ui.graphics.ImageBitmap
import com.music.laya.ui.crop.CoverCropDialog
import androidx.compose.foundation.Image
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import org.jetbrains.compose.resources.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.music.laya.data.model.PlaylistPrivacy
import com.music.laya.data.model.Song
import com.music.laya.data.model.UiState
import com.music.laya.data.model.UserPlaylist
import com.music.laya.data.spotify.SpotifyPlaylist
import com.music.laya.sharedui.resources.Res as SharedRes
import com.music.laya.sharedui.resources.ic_logo
import com.music.laya.sharedui.resources.ic_youtube_music
import com.music.laya.sharedui.resources.spotify_logo
import com.music.laya.ui.components.SourceBadge
import com.music.laya.ui.components.contextClick
import org.jetbrains.compose.resources.DrawableResource
import com.music.laya.ui.icons.LayaIcons

/** Where a track goes: one of the account's playlists, a local one, or a new one. */
@Composable
internal fun DesktopPlaylistDialog(
    /** What is being added: one track, or the queue's whole selection. */
    songs: List<Song>,
    accountPlaylists: List<UserPlaylist>,
    localPlaylists: List<DesktopPlaylist>,
    signedIn: Boolean,
    /** Whether every one of [songs] is something YouTube can be asked to hold. */
    canUseAccount: Boolean,
    busy: Boolean,
    error: String?,
    onPickAccount: (UserPlaylist) -> Unit,
    onPickLocal: (DesktopPlaylist) -> Unit,
    onCreate: (String, PlaylistPrivacy) -> Unit,
    onDismiss: () -> Unit,
    /** The Spotify account's own playlists (Liked Songs first); any track can go in, matched to Spotify's. */
    spotifyPlaylists: List<SpotifyPlaylist> = emptyList(),
    onPickSpotify: (SpotifyPlaylist) -> Unit = {},
    /** Makes it on Spotify instead: name, public, cover JPEG. Null (signed out of Spotify) hides the choice. */
    onCreateSpotify: ((String, Boolean, ByteArray?) -> Unit)? = null,
    /** Picks a folder and makes a playlist of its audio files on this computer. */
    onCreateFromFolder: () -> Unit,
) {
    var creating by remember { mutableStateOf(songs.isEmpty()) }

    DesktopDialogFrame(onDismiss = onDismiss) {
        if (creating) {
            NewPlaylistForm(
                // Nowhere to go back to when the dialog opened onto the form; its own dismiss is
                // the way out.
                onBack = if (songs.isEmpty()) null else ({ creating = false }),
                signedIn = signedIn && canUseAccount,
                busy = busy,
                error = error,
                onCreate = onCreate,
                onCreateSpotify = onCreateSpotify,
                onCreateFromFolder = onCreateFromFolder.takeIf { songs.isEmpty() },
            )
            return@DesktopDialogFrame
        }

        DialogHeading(
            if (songs.size > 1) {
                DesktopStrings.plural("d_add_n_songs", songs.size, "Add %1\$d song", "Add %1\$d songs")
            } else {
                DesktopStrings["add_to_playlist", "Add to playlist"]
            },
            songs.singleOrNull()?.let { "${it.title} — ${it.artist}" }.orEmpty(),
        )
        error?.let { DialogError(it) }
        DialogAction(LayaIcons.Plus, "New playlist", enabled = !busy) { creating = true }

        if (signedIn && !canUseAccount) {
            Text(
                if (songs.size > 1) {
                    DesktopStrings["d_some_tracks_not_from_youtube_music", "Some of these tracks are not from YouTube Music, so they can only go in a playlist kept here."]
                } else {
                    DesktopStrings["d_this_track_is_not_from_youtube_music_so_it_can_only_go_i", "This track is not from YouTube Music, so it can only go in a playlist kept here."]
                },
                style = MaterialTheme.typography.bodySmall,
                color = DesktopSecondary,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
            )
        }
        val account = if (canUseAccount) accountPlaylists else emptyList()
        when {
            busy && account.isEmpty() && localPlaylists.isEmpty() && spotifyPlaylists.isEmpty() -> Box(
                Modifier.fillMaxWidth().height(96.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = DesktopAccent, modifier = Modifier.size(22.dp))
            }
            account.isEmpty() && localPlaylists.isEmpty() && spotifyPlaylists.isEmpty() -> Text(
                when {
                    !signedIn -> "No playlists on this computer yet. Sign in to see the ones on your account."
                    // Signed in, but this track cannot go on the account — so offering to sign in
                    // would be answering a question nobody asked.
                    !canUseAccount -> "No playlists on this computer yet. Make one and this track goes straight into it."
                    else -> "No playlists yet. Make one and this song goes straight into it."
                },
                style = MaterialTheme.typography.bodySmall,
                color = DesktopSecondary,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
            )
            else -> LazyColumn(Modifier.heightIn(max = 320.dp)) {
                if (account.isNotEmpty()) {
                    item(key = "heading:account") { DialogSectionHeading("On your account") }
                    items(account.size, key = { account[it].playlistId }) { index ->
                        val playlist = account[index]
                        DialogAction(
                            LayaIcons.Queue,
                            playlist.title,
                            subtitle = playlist.subtitle,
                            enabled = !busy,
                            badge = SharedRes.drawable.ic_youtube_music,
                        ) { onPickAccount(playlist) }
                    }
                }
                if (spotifyPlaylists.isNotEmpty()) {
                    item(key = "heading:spotify") { DialogSectionHeading(DesktopStrings["spotify", "Spotify"]) }
                    items(spotifyPlaylists.size, key = { "spotify:" + spotifyPlaylists[it].id }) { index ->
                        val playlist = spotifyPlaylists[index]
                        DialogAction(
                            LayaIcons.Queue,
                            playlist.name,
                            subtitle = playlist.owner.orEmpty(),
                            enabled = !busy,
                            badge = SharedRes.drawable.spotify_logo,
                        ) { onPickSpotify(playlist) }
                    }
                }
                if (localPlaylists.isNotEmpty()) {
                    item(key = "heading:local") { DialogSectionHeading("On this computer") }
                    items(localPlaylists.size, key = { localPlaylists[it].id }) { index ->
                        val playlist = localPlaylists[index]
                        DialogAction(
                            LayaIcons.Queue,
                            playlist.title,
                            subtitle = "${playlist.songs.size} songs",
                            enabled = !busy,
                            badge = SharedRes.drawable.ic_logo,
                        ) { onPickLocal(playlist) }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

/** Name and visibility, and nothing else. */
@Composable
private fun NewPlaylistForm(
    onBack: (() -> Unit)?,
    signedIn: Boolean,
    busy: Boolean,
    error: String?,
    onCreate: (String, PlaylistPrivacy) -> Unit,
    onCreateSpotify: ((String, Boolean, ByteArray?) -> Unit)?,
    onCreateFromFolder: (() -> Unit)?,
) {
    var name by remember { mutableStateOf("") }
    var privacy by remember { mutableStateOf(PlaylistPrivacy.PRIVATE) }
    // Spotify has no Unlisted, and takes a cover photo.
    var toSpotify by remember { mutableStateOf(false) }
    var cover by remember { mutableStateOf<ImageBitmap?>(null) }
    // A picked photo waiting in the cropper.
    var cropping by remember { mutableStateOf<ImageBitmap?>(null) }
    val focusRequester = remember { FocusRequester() }
    // The form exists to be typed into; opening it already focused saves the click that would
    // otherwise always follow.
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    val submit = {
        if (name.isNotBlank() && !busy) {
            if (toSpotify && onCreateSpotify != null) onCreateSpotify(name.trim(), privacy == PlaylistPrivacy.PUBLIC, cover?.let(::spotifyCoverJpeg))
            else onCreate(name.trim(), privacy)
        }
    }

    Row(
        Modifier.fillMaxWidth().padding(start = if (onBack != null) 8.dp else 22.dp, end = 22.dp, top = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        onBack?.let {
            IconButton(onClick = it) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, DesktopStrings["back", "Back"], tint = Color.White)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                DesktopStrings["new_playlist", "New playlist"],
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            Text(
                when {
                    toSpotify -> DesktopStrings["saved_to_spotify_account", "Saved to your Spotify account"]
                    signedIn -> "Saved to your YouTube Music account"
                    else -> "Saved on this computer"
                },
                style = MaterialTheme.typography.bodySmall,
                color = DesktopSecondary,
            )
        }
    }
    error?.let { DialogError(it) }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 16.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (name.isEmpty()) {
                Text(DesktopStrings["playlist_name", "Playlist name"], style = MaterialTheme.typography.bodyLarge, color = DesktopSecondary)
            }
            BasicTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                cursorBrush = SolidColor(DesktopAccent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
            )
        }
        if (name.isNotEmpty()) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).clickable { name = "" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, DesktopStrings["clear_name", "Clear name"], tint = DesktopSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }

    onCreateFromFolder?.let {
        DialogAction(Icons.Rounded.Folder, DesktopStrings["d_playlist_from_folder", "Create from folder"], enabled = !busy, onClick = it)
    }

    if (onCreateSpotify != null) {
        DialogSectionHeading(DesktopStrings["save_to", "Save to"])
        // Wraps onto a second line when the pills don't fit.
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrivacyPill(
                painterResource(SharedRes.drawable.ic_youtube_music),
                if (signedIn) DesktopStrings["youtube_music", "YouTube Music"] else "This computer",
                !toSpotify,
            ) { toSpotify = false }
            PrivacyPill(painterResource(SharedRes.drawable.spotify_logo), DesktopStrings["spotify", "Spotify"], toSpotify) {
                toSpotify = true
                if (privacy == PlaylistPrivacy.UNLISTED) privacy = PlaylistPrivacy.PRIVATE
            }
        }
    }

    if (signedIn || toSpotify) {
        DialogSectionHeading("Who can see it")
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlaylistPrivacy.entries.filter { !toSpotify || it != PlaylistPrivacy.UNLISTED }.forEach { option ->
                PrivacyPill(rememberVectorPainter(option.icon), option.label, option == privacy) { privacy = option }
            }
        }
    }

    cropping?.let { picked ->
        CoverCropDialog(
            image = picked,
            title = DesktopStrings["crop_photo", "Crop photo"],
            cancelLabel = DesktopStrings["cancel", "Cancel"],
            doneLabel = DesktopStrings["done", "Done"],
            onCancel = { cropping = null },
            onDone = { cropped, _ -> cover = cropped; cropping = null },
        )
    }

    if (toSpotify) {
        DialogSectionHeading(DesktopStrings["cover_photo", "Cover photo"])
        Row(
            Modifier
                .fillMaxWidth()
                .desktopHoverFill(corner = 0.dp)
                .clickable { pickCoverPhoto()?.let { cropping = it } }
                .padding(horizontal = 22.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap = cover
                if (bitmap != null) {
                    Image(bitmap, DesktopStrings["cover_photo", "Cover photo"], Modifier.size(56.dp), contentScale = ContentScale.Crop)
                } else {
                    Icon(Icons.Rounded.AddPhotoAlternate, null, tint = DesktopSecondary)
                }
            }
            Spacer(Modifier.width(14.dp))
            Text(DesktopStrings["add_photo", "Add photo"], color = Color.White, modifier = Modifier.weight(1f))
            if (cover != null) {
                IconButton(onClick = { cover = null }) {
                    Icon(Icons.Rounded.Close, DesktopStrings["clear", "Clear"], tint = DesktopSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(color = DesktopAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(12.dp))
        }
        TextButton(onClick = submit, enabled = name.isNotBlank() && !busy) {
            Text(DesktopStrings["create_playlist", "Create playlist"], color = if (name.isBlank() || busy) DesktopSecondary else DesktopAccent)
        }
    }
}

/** A name for something that already exists — renaming a playlist. */
@Composable
internal fun DesktopRenamePlaylistDialog(
    current: String,
    busy: Boolean,
    error: String?,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(current) { mutableStateOf(current) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    val submit = { if (name.isNotBlank() && name.trim() != current && !busy) onRename(name.trim()) }

    DesktopDialogFrame(onDismiss = onDismiss) {
        DialogHeading("Rename playlist", current)
        error?.let { DialogError(it) }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 14.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            BasicTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                cursorBrush = SolidColor(DesktopAccent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
            )
        }
        DialogButtons(
            busy = busy,
            confirmLabel = DesktopStrings["rename", "Rename"],
            confirmEnabled = name.isNotBlank() && name.trim() != current,
            onConfirm = submit,
            onDismiss = onDismiss,
        )
    }
}

/** The one destructive playlist action, so the one that asks first. */
@Composable
internal fun DesktopDeletePlaylistDialog(
    title: String,
    /** A Spotify playlist, which leaves the Spotify account instead. */
    spotify: Boolean,
    /** A playlist kept on this computer, which only leaves here. */
    local: Boolean = false,
    busy: Boolean,
    error: String?,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    DesktopDialogFrame(onDismiss = onDismiss) {
        DialogHeading(
            "Delete playlist",
            if (local) "“$title” will be removed from this computer. The songs in it are not deleted."
            else "“$title” will be removed from your ${if (spotify) "Spotify" else "YouTube Music"} account, on every " +
                "device. The songs in it are not deleted.",
        )
        error?.let { DialogError(it) }
        DialogButtons(
            busy = busy,
            confirmLabel = DesktopStrings["delete", "Delete"],
            confirmEnabled = true,
            onConfirm = onDelete,
            onDismiss = onDismiss,
        )
    }
}

/**
 * Dragging the rows of a playlist the account owns into a new order, then sending it.
 *
 * The list is fetched whole rather than taken from the page on screen: a reorder names every entry
 * it moves against, and one read short would push the rows it never saw.
 */
@Composable
internal fun DesktopReorderPlaylistDialog(
    browseId: String,
    busy: Boolean,
    error: String?,
    onSave: (original: List<Song>, reordered: List<Song>) -> Unit,
    onDismiss: () -> Unit,
    /** The app's song menu, planted under the cursor by the host this list runs in. */
    songContextMenu: @Composable (Song, () -> Unit) -> Unit,
) {
    val entries by produceState<UiState<List<Song>>>(UiState.Loading, browseId) {
        value = DesktopSearchClient.playlistEntries(browseId).fold(
            onSuccess = { UiState.Success(it) },
            onFailure = { UiState.Error(it.message ?: "Could not load the playlist") },
        )
    }
    // Null until a row has been dragged: an untouched list has nothing to send.
    var draft by remember(browseId) { mutableStateOf<List<Song>?>(null) }

    DesktopDialogFrame(onDismiss = onDismiss) {
        DialogHeading(
            DesktopStrings["reorder_playlist", "Edit order"],
            DesktopStrings["d_reorder_subtitle", "Drag the rows into the order you want, then save."],
        )
        error?.let { DialogError(it) }
        when (val state = entries) {
            UiState.Loading -> Box(
                Modifier.fillMaxWidth().height(240.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = DesktopAccent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            }

            is UiState.Error -> Box(
                Modifier.fillMaxWidth().height(240.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = DesktopSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 22.dp),
                )
            }

            is UiState.Success -> DesktopPointerMenuHost<Song>(
                menu = { song, onDismiss -> songContextMenu(song, onDismiss) },
                modifier = Modifier.fillMaxWidth().height(380.dp),
            ) { openContextMenu ->
                CompositionLocalProvider(LocalDesktopContextMenu provides openContextMenu) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        ReorderableSongList(
                            songs = state.data,
                            draft = draft,
                            onReorder = { draft = it },
                        )
                    }
                }
            }
        }
        DialogButtons(
            busy = busy,
            confirmLabel = DesktopStrings["save", "Save"],
            confirmEnabled = draft != null,
            onConfirm = {
                val original = (entries as? UiState.Success)?.data
                val reordered = draft
                if (original != null && reordered != null) onSave(original, reordered)
            },
            onDismiss = onDismiss,
        )
    }
}

/**
 * The draggable rows. A plain column, not a lazy list: the drag measures itself against the rows it
 * has, and a lazy list would recycle one out from under the pointer.
 */
@Composable
private fun ReorderableSongList(
    songs: List<Song>,
    draft: List<Song>?,
    onReorder: (List<Song>) -> Unit,
) {
    // The list as the user last left it, or the one that was loaded while nothing has been dragged.
    var live by remember(songs) { mutableStateOf(draft ?: songs) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var totalDrag by remember { mutableStateOf(0f) }
    var startIndex by remember { mutableStateOf(0) }
    var startOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    val heights = remember { mutableStateMapOf<String, Float>() }

    // An entry's stable name: its set-video-id, falling back to its place for one without.
    fun keyOf(song: Song, index: Int) = song.setVideoId ?: "${song.videoId}-$index"
    fun topOf(list: List<String>, index: Int): Float {
        var top = 0f
        for (slot in 0 until index.coerceAtMost(list.size)) top += heights[list[slot]] ?: 0f
        return top
    }

    val keys = remember(live) { live.mapIndexed { index, song -> keyOf(song, index) } }
    Column {
        keys.forEachIndexed { slot, key ->
            key(key) {
                val song = live[slot]
                val dragging = key == dragged
                Column(
                    Modifier
                        .fillMaxWidth()
                        .onSizeChanged { heights[key] = it.height.toFloat() }
                        .zIndex(if (dragging) 1f else 0f)
                        // Read in the draw phase, so a drag moves the row without recomposing the list.
                        .graphicsLayer {
                            translationY = if (dragging) {
                                totalDrag - (topOf(keys, keys.indexOf(key)) - topOf(startOrder, startIndex))
                            } else {
                                0f
                            }
                        }
                        .background(if (dragging) Color.White.copy(alpha = 0.08f) else Color.Transparent),
                ) {
                    if (slot > 0) DesktopCardRule()
                    ReorderSongRow(
                        song = song,
                        number = slot + 1,
                        onDragStart = {
                            dragged = key
                            totalDrag = 0f
                            startOrder = keys
                            startIndex = keys.indexOf(key)
                        },
                        onDragEnd = {
                            dragged = null
                            onReorder(live)
                        },
                        onDragCancel = {
                            dragged = null
                            live = songs
                        },
                        onDrag = { amount ->
                            totalDrag += amount
                            val layout = startOrder.map { heights[it] ?: 0f }
                            if (layout.all { it > 0f }) {
                                val target = reorderTargetSlot(layout, startIndex, totalDrag)
                                val at = live.indices.firstOrNull { keyOf(live[it], it) == key } ?: return@ReorderSongRow
                                if (target != at) {
                                    live = live.toMutableList().apply { add(target, removeAt(at)) }
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReorderSongRow(
    song: Song,
    number: Int,
    onDragStart: () -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onDrag: (Float) -> Unit,
) {
    val openContextMenu = LocalDesktopContextMenu.current
    // The gesture below outlives the composition it started in (it is keyed to the
    // song, not to the order), so it must call the newest callbacks: the ones it
    // captured at the first frame of a drag still describe the order from before
    // the first swap, and moved the wrong row once the list had changed under it.
    val currentDragStart by rememberUpdatedState(onDragStart)
    val currentDragEnd by rememberUpdatedState(onDragEnd)
    val currentDragCancel by rememberUpdatedState(onDragCancel)
    val currentDrag by rememberUpdatedState(onDrag)
    Row(
        Modifier.fillMaxWidth().contextClick { openContextMenu(song) }.padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.DragHandle,
            DesktopStrings["drag_to_reorder", "Drag to reorder"],
            tint = DesktopSecondary,
            modifier = Modifier
                .size(20.dp)
                .pointerInput(song.setVideoId, song.videoId) {
                    detectDragGestures(
                        onDragStart = { currentDragStart() },
                        onDragEnd = { currentDragEnd() },
                        onDragCancel = { currentDragCancel() },
                    ) { change, amount ->
                        change.consume()
                        currentDrag(amount.y)
                    }
                },
        )
        Spacer(Modifier.width(10.dp))
        Text(
            number.toString(),
            Modifier.width(24.dp),
            color = DesktopSecondary,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.width(8.dp))
        DesktopArtwork(song.thumbnailUrl, Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                song.artist,
                color = DesktopSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The panel every dialog on this page sits in: the app's own glass over a scrim, rather than
 * Material's surface.
 */
@Composable
private fun DesktopDialogFrame(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        val shape = RoundedCornerShape(20.dp)
        Box(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .clip(shape)
                .desktopBarGlass(shape),
        ) {
            // Swallows clicks that land on the panel's own background so they do not reach the
            // scrim behind it and dismiss what was just clicked.
            Box(
                Modifier
                    .matchParentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            )
            Column(Modifier.padding(bottom = 8.dp)) { content() }
        }
    }
}

@Composable
private fun DialogHeading(title: String, subtitle: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 20.dp),
    )
    if (subtitle.isNotBlank()) {
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = DesktopSecondary,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 6.dp),
        )
    }
}

@Composable
private fun DialogSectionHeading(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = DesktopSecondary,
        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 4.dp),
    )
}

@Composable
private fun DialogError(message: String) {
    Text(
        message,
        style = MaterialTheme.typography.bodySmall,
        color = DesktopAccent,
        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 10.dp),
    )
}

@Composable
private fun DialogAction(
    icon: ImageVector,
    label: String,
    subtitle: String = "",
    enabled: Boolean = true,
    /** The service the playlist lives on, marked after its name. */
    badge: DrawableResource? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .desktopHoverFill(corner = 0.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                badge?.let {
                    Spacer(Modifier.width(6.dp))
                    SourceBadge(it)
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = DesktopSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DialogButtons(
    busy: Boolean,
    confirmLabel: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(color = DesktopAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(12.dp))
        }
        TextButton(onClick = onDismiss, enabled = !busy) { Text(DesktopStrings["cancel", "Cancel"], color = DesktopSecondary) }
        TextButton(onClick = onConfirm, enabled = confirmEnabled && !busy) {
            Text(confirmLabel, color = if (confirmEnabled && !busy) DesktopAccent else DesktopSecondary)
        }
    }
}

@Composable
private fun PrivacyPill(icon: Painter, label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) DesktopAccent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            null,
            tint = if (selected) DesktopAccent else DesktopSecondary,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) Color.White else DesktopSecondary,
        )
    }
}

private val PlaylistPrivacy.icon: ImageVector
    get() = when (this) {
        PlaylistPrivacy.PRIVATE -> Icons.Rounded.Lock
        PlaylistPrivacy.UNLISTED -> Icons.Rounded.Link
        PlaylistPrivacy.PUBLIC -> Icons.Rounded.Public
    }
