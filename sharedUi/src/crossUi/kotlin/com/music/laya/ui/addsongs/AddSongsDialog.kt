package com.music.laya.ui.addsongs

// Compiled into both :sharedUi (phone, tablet) and :desktopApp, which share no UI module, so it takes its labels and
// its artwork as arguments instead of reading either one's resources or image loader.

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.music.laya.data.YtMusicRepository
import com.music.laya.data.model.SearchFilter
import com.music.laya.data.model.SearchResult
import com.music.laya.data.model.Song
import com.music.laya.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.laya.data.spotify.SpotifyAccount
import com.music.laya.data.spotify.SpotifyTrack
import com.music.laya.data.spotify.asPendingSong
import com.music.laya.data.spotify.matchedRow
import com.music.laya.data.spotify.spotifyTrackUri
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.music.laya.ui.keyboard.dismissKeyboardOnTouchOutside
import com.music.laya.ui.keyboard.keyboardField

/**
 * The songs on this device, as a playlist kept here offers them: a tab of its own beside the search, opened first,
 * that the field filters. [add] puts one song in that playlist, answering as [addToPage] does.
 */
class DeviceSongs(
    val tabLabel: String,
    val searchTabLabel: String,
    val emptyLabel: String,
    val load: suspend () -> List<Song>,
    val add: suspend (Song) -> String?,
)

/**
 * Searching for songs to put on the playlist page [browseId], a + on each result: YouTube Music for a `VL…` page,
 * Spotify's own catalogue for a Spotify one. Adds as it goes; [onAdded] gets each song with its new row id
 * (YouTube's setVideoId, or the Spotify track uri), so the page behind can show it at once. [alreadyIn] are the
 * page's video ids and row ids, shown ticked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSongsDialog(
    browseId: String,
    alreadyIn: Set<String>,
    title: String,
    placeholder: String,
    doneLabel: String,
    onAdded: (song: Song, rowId: String?) -> Unit,
    onDismiss: () -> Unit,
    artwork: @Composable (url: String?, modifier: Modifier) -> Unit,
    /** A playlist kept on this device: its files to pick from, and where a song goes instead of an account. */
    device: DeviceSongs? = null,
) {
    // A Spotify playlist takes Spotify's tracks as they are, rather than YouTube's matched over.
    val spotify = device == null && browseId.startsWith(SPOTIFY_PAGE_PREFIX)
    var spotifyTracks by remember { mutableStateOf<Map<String, SpotifyTrack>>(emptyMap()) }
    var query by remember { mutableStateOf("") }
    var onDevice by remember { mutableStateOf(device != null) }
    val deviceSongs by produceState<List<Song>?>(null) { value = device?.load?.invoke().orEmpty() }
    var results by remember { mutableStateOf<List<Song>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf(alreadyIn) }
    var adding by remember { mutableStateOf(emptySet<String>()) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    // Up with the search; the device tab opens on its list, not under a keyboard.
    LaunchedEffect(onDevice) { if (!onDevice) focus.requestFocus() }
    LaunchedEffect(query, onDevice) {
        if (onDevice || query.isBlank()) { results = emptyList(); return@LaunchedEffect }
        delay(350) // typing settles before a search goes out
        searching = true
        results = if (spotify) {
            val tracks = runCatching { SpotifyAccount.search(query.trim()) }.getOrDefault(emptyList())
            spotifyTracks = spotifyTracks + tracks.associateBy { spotifyTrackUri(it.id) }
            tracks.map { it.asPendingSong() }.distinctBy(Song::videoId)
        } else searchSongs(query)
        searching = false
    }

    fun add(song: Song) {
        val key = song.addKey()
        if (key in adding || key in added) return
        adding = adding + key
        scope.launch {
            val rowId = runCatching { device?.add?.invoke(song) ?: addToPage(browseId, song) }.getOrNull()
            // A Spotify track goes on the page as its YouTube Music version, as the page's own rows are.
            val row = spotifyTracks[key]?.takeIf { rowId != null }?.matchedRow() ?: song
            adding = adding - key
            if (rowId != null) {
                added = added + key
                onAdded(row, rowId.ifEmpty { null })
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.dismissKeyboardOnTouchOutside().widthIn(max = 480.dp).fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(vertical = 16.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            if (device != null) {
                PrimaryTabRow(selectedTabIndex = if (onDevice) 0 else 1, containerColor = MaterialTheme.colorScheme.surface) {
                    Tab(onDevice, onClick = { onDevice = true }, text = { Text(device.tabLabel) })
                    Tab(!onDevice, onClick = { onDevice = false }, text = { Text(device.searchTabLabel) })
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)).padding(12.dp),
            ) {
                if (query.isEmpty()) Text(placeholder, color = MaterialTheme.colorScheme.onSurfaceVariant)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.keyboardField().fillMaxWidth().focusRequester(focus),
                )
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 420.dp)) {
                // On the device tab the field narrows the files rather than searching.
                val shown = if (onDevice) {
                    deviceSongs?.filter { query.isBlank() || query.trim().let { q -> it.title.contains(q, true) || it.artist.contains(q, true) } }
                } else results
                if (shown == null || !onDevice && searching && results.isEmpty()) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), strokeWidth = 2.dp)
                } else if (onDevice && deviceSongs.isNullOrEmpty()) {
                    Text(
                        device!!.emptyLabel,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                    )
                }
                LazyColumn(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    items(shown.orEmpty(), key = Song::videoId) { song ->
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            artwork(song.thumbnailUrl, Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    song.artist,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            when {
                                song.addKey() in adding -> CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
                                song.addKey() in added -> Icon(Icons.Rounded.Check, null, Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.primary)
                                else -> IconButton(onClick = { add(song) }) {
                                    Icon(Icons.Rounded.Add, title, tint = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End).padding(end = 12.dp)) { Text(doneLabel) }
        }
    }
}

/** What a result is ticked by: a Spotify track's uri (its page row may carry either video id), else its video id. */
private fun Song.addKey(): String = setVideoId?.takeIf { it.startsWith("spotify:track:") } ?: videoId

private suspend fun searchSongs(query: String): List<Song> =
    YtMusicRepository.search(query.trim(), SearchFilter.SONGS).getOrNull().orEmpty().mapNotNull {
        when (it) {
            is SearchResult.Track -> it.song
            is SearchResult.TopTrack -> it.song
            else -> null
        }
    }.distinctBy(Song::videoId)

/** Puts [song] on [browseId]; its new row id ("" when the service gave none), or null when it didn't go in. */
private suspend fun addToPage(browseId: String, song: Song): String? =
    if (browseId.startsWith(SPOTIFY_PAGE_PREFIX)) {
        SpotifyAccount.add(browseId.removePrefix(SPOTIFY_PAGE_PREFIX), listOf(song)).uris[song.videoId]
    } else {
        YtMusicRepository.addToPlaylist(browseId.removePrefix("VL"), listOf(song.videoId)).getOrNull()
            ?.let { it[song.videoId].orEmpty() }
    }
