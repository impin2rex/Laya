package com.music.laya.ios

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import com.music.laya.ui.crop.CoverCropDialog
import com.music.laya.ui.crop.fitSpotifyCover
import com.music.laya.ui.keyboard.dismissKeyboardOnTouchOutside
import com.music.laya.ui.keyboard.keyboardField
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.platform.LocalFocusManager
import com.music.laya.sharedui.resources.cancel
import com.music.laya.sharedui.resources.crop_photo
import com.music.laya.sharedui.resources.done
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.music.laya.data.YtMusicRepository
import com.music.laya.data.model.PlaylistPrivacy
import com.music.laya.data.model.Song
import com.music.laya.data.spotify.SpotifyAccount
import com.music.laya.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.add_photo
import com.music.laya.sharedui.resources.clear
import com.music.laya.sharedui.resources.clear_name
import com.music.laya.sharedui.resources.cover_photo
import com.music.laya.sharedui.resources.create_playlist
import com.music.laya.sharedui.resources.ic_youtube_music
import com.music.laya.sharedui.resources.ic_logo
import com.music.laya.sharedui.resources.saved_on_this_device
import com.music.laya.sharedui.resources.this_device
import com.music.laya.sharedui.resources.new_playlist
import com.music.laya.sharedui.resources.no_audio_in_folder
import com.music.laya.sharedui.resources.playlist_from_folder
import com.music.laya.sharedui.resources.playlist_name
import com.music.laya.sharedui.resources.save_to
import com.music.laya.sharedui.resources.saved_to_spotify_account
import com.music.laya.sharedui.resources.saved_to_youtube_music_account
import com.music.laya.sharedui.resources.spotify
import com.music.laya.sharedui.resources.spotify_cover_failed
import com.music.laya.sharedui.resources.spotify_logo
import com.music.laya.sharedui.resources.spotify_playlist_created
import com.music.laya.sharedui.resources.spotify_playlist_failed
import com.music.laya.sharedui.resources.who_can_see_it
import com.music.laya.sharedui.resources.youtube_music
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSData
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy

/**
 * Android's new-playlist form, for the Library tile: a name, where it's saved (YouTube Music or, once signed in to
 * it, Spotify), who can see it, and for Spotify a cover photo. Saving is done here: [onCreated] lands on the new playlist, and [notify] says how a Spotify one went.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IosNewPlaylistSheet(
    signedIn: Boolean,
    spotifyConnected: Boolean,
    /** What it starts with: the songs Add to playlist was raised for; empty from the Library tile. */
    songs: List<Song> = emptyList(),
    onDismiss: () -> Unit,
    /** The new playlist's page id and title, to land on it. */
    onCreated: (browseId: String, title: String) -> Unit,
    notify: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var privacy by remember { mutableStateOf(PlaylistPrivacy.PRIVATE) }
    // A Local Music file can only be kept on this device; so is any playlist made with neither account.
    val deviceOnly = songs.any { it.isLocalFile }
    val youtube = signedIn && !deviceOnly
    val spotify = spotifyConnected && !deviceOnly
    var toDevice by remember { mutableStateOf(!youtube && !spotify) }
    // Spotify is the only account choice with no YouTube Music account.
    var toSpotify by remember { mutableStateOf(!youtube && spotify) }
    // The cropped square, as previewed; [coverSource] and [coverSquare] are what's uploaded: UIKit cuts and encodes
    // the upright original, as it did before the cropper (Skia's encoder came out without a picture on iOS).
    var cover by remember { mutableStateOf<ImageBitmap?>(null) }
    var coverSource by remember { mutableStateOf<UIImage?>(null) }
    var coverSquare by remember { mutableStateOf<IntRect?>(null) }
    // A picked photo waiting in the cropper.
    var cropping by remember { mutableStateOf<UprightPhoto?>(null) }
    val focusManager = LocalFocusManager.current

    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val submit: () -> Unit = submit@{
        if (name.isBlank() || busy) return@submit
        busy = true
        val title = name.trim()
        scope.launch {
            if (toDevice) {
                val made = IosLocalPlaylists.create(title, songs)
                onCreated(made.browseId, made.title)
            } else if (toSpotify) {
                val made = runCatching { SpotifyAccount.create(title, privacy == PlaylistPrivacy.PUBLIC, songs.distinctBy { it.videoId }) }.getOrNull()
                val source = coverSource
                val square = coverSquare
                val coverOk = made != null && (source == null || square == null || run {
                    val jpeg = spotifyCoverJpeg(source, square)
                    val sent = jpeg?.let { runCatching { SpotifyAccount.setCover(made.id, it) } }
                    sent?.exceptionOrNull()?.let { println("Laya: Spotify cover refused: ${it.message}") }
                    if (jpeg == null) println("Laya: Spotify cover could not be encoded")
                    sent?.isSuccess == true
                })
                made?.let { onCreated(SPOTIFY_PAGE_PREFIX + it.id, it.name) }
                notify(
                    when {
                        made == null -> getString(Res.string.spotify_playlist_failed)
                        !coverOk -> getString(Res.string.spotify_cover_failed)
                        else -> getString(Res.string.spotify_playlist_created, made.name)
                    },
                )
            } else {
                // YouTube takes 50 at creation; the rest go in after, as on Android.
                val ids = songs.map { it.videoId }.distinct()
                YtMusicRepository.createPlaylist(title, privacy, ids.take(50)).onSuccess { id ->
                    ids.drop(50).chunked(50).forEach { YtMusicRepository.addToPlaylist(id, it) }
                    onCreated("VL$id", title)
                }
            }
            onDismiss()
        }
    }

    // ponytail: only the Local music folder from Settings (picked here when there is none), since a folder song's id is
    // its path under that one folder; any other folder needs a bookmark kept per playlist.
    val folderName = remember { IosLocalMusic.folderLabel("")?.takeIf { it.isNotEmpty() } }
    val createFromFolder: suspend () -> Unit = {
        busy = true
        val found = IosLocalMusic.folderSongs()
        if (found.isEmpty()) {
            notify(getString(Res.string.no_audio_in_folder))
        } else {
            val made = IosLocalPlaylists.create(IosLocalMusic.folderLabel("").orEmpty(), found)
            onCreated(made.browseId, made.title)
        }
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            // A touch anywhere but the name box puts the keyboard away.
            Modifier.fillMaxWidth().imePadding().dismissKeyboardOnTouchOutside(),
        ) {
            Column(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 8.dp)) {
                Text(stringResource(Res.string.new_playlist), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
                Text(
                    stringResource(
                        when {
                            toDevice -> Res.string.saved_on_this_device
                            toSpotify -> Res.string.saved_to_spotify_account
                            else -> Res.string.saved_to_youtube_music_account
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 16.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(11.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (name.isEmpty()) {
                        Text(stringResource(Res.string.playlist_name), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onBackground),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        modifier = Modifier.keyboardField().fillMaxWidth().focusRequester(focus),
                    )
                }
                if (name.isNotEmpty()) {
                    Box(Modifier.size(28.dp).clip(CircleShape).clickable { name = "" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Close, stringResource(Res.string.clear_name), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (songs.isEmpty()) {
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(enabled = !busy) {
                            focusManager.clearFocus()
                            if (folderName != null) scope.launch { createFromFolder() } else IosLocalMusic.pickFolder(createFromFolder)
                        }
                        .padding(horizontal = 22.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.playlist_from_folder), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
                        // Which folder it will read.
                        folderName?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }

            // Only when there is an account to choose instead of this device.
            if (youtube || spotify) {
                Heading(stringResource(Res.string.save_to))
                // Wraps This device onto the next line when all three pills don't fit.
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (youtube) {
                        Pill(painterResource(Res.drawable.ic_youtube_music), stringResource(Res.string.youtube_music), !toSpotify && !toDevice) {
                            toSpotify = false; toDevice = false
                        }
                    }
                    if (spotify) {
                        Pill(painterResource(Res.drawable.spotify_logo), stringResource(Res.string.spotify), toSpotify && !toDevice) {
                            toSpotify = true; toDevice = false
                            if (privacy == PlaylistPrivacy.UNLISTED) privacy = PlaylistPrivacy.PRIVATE
                        }
                    }
                    Pill(painterResource(Res.drawable.ic_logo), stringResource(Res.string.this_device), toDevice) { toDevice = true }
                }
            }

            // A playlist on this device is seen by no one else.
            if (!toDevice) Heading(stringResource(Res.string.who_can_see_it))
            if (!toDevice) Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Spotify has no Unlisted.
                PlaylistPrivacy.entries.filter { !toSpotify || it != PlaylistPrivacy.UNLISTED }.forEach { option ->
                    val icon = when (option) {
                        PlaylistPrivacy.PRIVATE -> Icons.Rounded.Lock
                        PlaylistPrivacy.UNLISTED -> Icons.Rounded.Link
                        PlaylistPrivacy.PUBLIC -> Icons.Rounded.Public
                    }
                    Pill(rememberVectorPainter(icon), option.label, option == privacy) { privacy = option }
                }
            }

            if (toSpotify && !toDevice) {
                Heading(stringResource(Res.string.cover_photo))
                Row(
                    Modifier.fillMaxWidth().clickable { focusManager.clearFocus(); pickSpotifyCover { picked -> if (picked != null) cropping = picked } }
                        .padding(horizontal = 22.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bitmap = cover
                        if (bitmap != null) {
                            Image(bitmap, stringResource(Res.string.cover_photo), Modifier.size(64.dp), contentScale = ContentScale.Crop)
                        } else {
                            Icon(Icons.Rounded.AddPhotoAlternate, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(stringResource(Res.string.add_photo), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
                    if (cover != null) {
                        IconButton(onClick = { cover = null; coverSource = null; coverSquare = null }) {
                            Icon(Icons.Rounded.Close, stringResource(Res.string.clear), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            Button(onClick = submit, enabled = name.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(Res.string.create_playlist))
            }
            Spacer(Modifier.height(28.dp))
        }
    }
    cropping?.let { picked ->
        CoverCropDialog(
            image = picked.bitmap,
            title = stringResource(Res.string.crop_photo),
            cancelLabel = stringResource(Res.string.cancel),
            doneLabel = stringResource(Res.string.done),
            onCancel = { cropping = null },
            onDone = { cropped, square ->
                cover = cropped
                coverSource = picked.image
                coverSquare = square
                cropping = null
            },
        )
    }
}

@Composable
private fun Heading(text: String) = Text(
    text.uppercase(),
    style = MaterialTheme.typography.labelMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 16.dp, bottom = 8.dp),
)

/** Android's PrivacyPill. */
@Composable
private fun Pill(icon: Painter, label: String, selected: Boolean, onClick: () -> Unit) {
    val content = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.clip(RoundedCornerShape(percent = 50))
            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(start = 11.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = content, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = content)
    }
}

// ── The photo picker ────────────────────────────────────────────────────────

/** A picked photo drawn upright: [image] for UIKit to cut the cover from, [bitmap] the same pixels for the cropper. */
internal class UprightPhoto(val image: UIImage, val bitmap: ImageBitmap)

/** Held while the picker is up: it keeps only a weak reference to its delegate. */
private var coverPicker: CoverPickerDelegate? = null

private class CoverPickerDelegate(val onPicked: (UprightPhoto?) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, null)
        coverPicker = null
        val provider = (didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider ?: return
        provider.loadDataRepresentationForTypeIdentifier("public.image") { data, _ ->
            val upright = data?.let(::uprightPhoto)
            dispatch_async(dispatch_get_main_queue()) { onPicked(upright) }
        }
    }
}

/** The system photo picker, one image; [onPicked] gets it upright, for the cropper (see [uprightPhoto]). */
private fun pickSpotifyCover(onPicked: (UprightPhoto?) -> Unit) {
    var top = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return
    while (true) top = top.presentedViewController ?: break
    val config = PHPickerConfiguration().apply {
        filter = PHPickerFilter.imagesFilter
        selectionLimit = 1
    }
    val picker = PHPickerViewController(config)
    val delegate = CoverPickerDelegate(onPicked)
    coverPicker = delegate
    picker.delegate = delegate
    top.presentViewController(picker, true, null)
}

/**
 * [data] drawn upright (UIImage applies the photo's orientation, which Skia's decoder doesn't) at scale 1 with its
 * shorter side at most 1600px, so its points are its pixels and the cropper's square lines up with it.
 */
@OptIn(ExperimentalForeignApi::class)
private fun uprightPhoto(data: NSData): UprightPhoto? {
    val image = UIImage.imageWithData(data) ?: return null
    val (w, h) = image.size.useContents { width to height }
    if (w <= 0.0 || h <= 0.0) return null
    val scale = minOf(1.0, 1600.0 / minOf(w, h))
    val format = UIGraphicsImageRendererFormat.defaultFormat().apply { this.scale = 1.0 }
    val drawn = UIGraphicsImageRenderer(CGSizeMake(w * scale, h * scale), format).imageWithActions { _ ->
        image.drawInRect(CGRectMake(0.0, 0.0, w * scale, h * scale))
    }
    val bytes = UIImageJPEGRepresentation(drawn, 0.95)?.toByteArray() ?: return null
    val bitmap = runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull() ?: return null
    return UprightPhoto(drawn, bitmap)
}

/** [square] of the upright [source] (its pixels, from the cropper) as Spotify takes a cover; see [fitSpotifyCover]. */
@OptIn(ExperimentalForeignApi::class)
private fun spotifyCoverJpeg(source: UIImage, square: IntRect): ByteArray? {
    val side = 640.0
    val k = side / square.width
    val (w, h) = source.size.useContents { width to height }
    val format = UIGraphicsImageRendererFormat.defaultFormat().apply { scale = 1.0; opaque = true }
    val cover = UIGraphicsImageRenderer(CGSizeMake(side, side), format).imageWithActions { _ ->
        source.drawInRect(CGRectMake(-square.left * k, -square.top * k, w * k, h * k))
    }
    return fitSpotifyCover { quality -> UIImageJPEGRepresentation(cover, quality / 100.0)?.toByteArray() }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray =
    ByteArray(length.toInt()).also { bytes -> if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) } }
