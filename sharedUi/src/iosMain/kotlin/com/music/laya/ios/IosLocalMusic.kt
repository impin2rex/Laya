package com.music.laya.ios

import com.music.laya.data.TagText
import com.music.laya.data.LocalFileInfo
import platform.AVFoundation.AVMetadataCommonKeyCreationDate
import platform.AVFAudio.AVEncoderBitDepthHintKey
import platform.AVFAudio.AVLinearPCMBitDepthKey
import platform.AVFAudio.AVAudioFile
import com.music.laya.data.model.DetailPage
import com.music.laya.data.model.ShelfItem
import com.music.laya.data.model.Song
import com.music.laya.data.model.UiState
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.couldnt_import_music
import com.music.laya.sharedui.resources.imported_songs
import com.music.laya.sharedui.resources.local_music
import com.music.laya.sharedui.resources.local_music_empty
import com.music.laya.sharedui.resources.local_playlist_subtitle
import com.music.laya.sharedui.resources.song_count_plural
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.use
import okio.Path
import okio.Path.Companion.toPath
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import platform.AVFoundation.AVMetadataCommonKeyAlbumName
import platform.AVFoundation.AVMetadataCommonKeyArtist
import platform.AVFoundation.AVMetadataCommonKeyArtwork
import platform.AVFoundation.AVMetadataCommonKeyTitle
import platform.AVFoundation.AVMetadataItem
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.commonKey
import platform.AVFoundation.commonMetadata
import platform.AVFoundation.identifier
import platform.AVFoundation.metadata
import platform.AVFoundation.dataValue
import platform.AVFoundation.stringValue
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.Foundation.writeToFile
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UniformTypeIdentifiers.UTTypeAudio
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.create
import platform.Foundation.base64EncodedStringWithOptions
import com.music.laya.data.settings.AppSettings
import com.music.laya.data.NonMusicAudio
import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.darwin.NSObject

/** Browse id of the Library's Local Music page, the one Android uses. */
internal const val LOCAL_MUSIC_BROWSE_ID = "local:all"

/** The Library link that opens the Files picker rather than a page. */
internal const val LOCAL_IMPORT_ID = "local:import"

/** A Local Music song's id: this prefix and its path under Documents. */
internal const val LOCAL_FILE_PREFIX = "local:file:"

/** A playlist kept on this device: this prefix and its id in [IosLocalPlaylists]. */
internal const val LOCAL_PLAYLIST_PREFIX = "local:playlist:"

/** A song from the folder chosen in Settings: this prefix and its path under that folder. */
internal const val LOCAL_FOLDER_PREFIX = "local:folder:"

internal val Song.isLocalFile: Boolean get() = videoId.startsWith(LOCAL_FILE_PREFIX) || videoId.startsWith(LOCAL_FOLDER_PREFIX)

internal fun isLocalPage(browseId: String) = browseId == LOCAL_MUSIC_BROWSE_ID || browseId.startsWith(LOCAL_PLAYLIST_PREFIX)

/** Local Music or one of the device's playlists, as a page; null for any other id, or a playlist since deleted. */
internal fun localPage(browseId: String): DetailPage? = when {
    browseId == LOCAL_MUSIC_BROWSE_ID -> IosLocalMusic.page()
    browseId.startsWith(LOCAL_PLAYLIST_PREFIX) -> IosLocalPlaylists.page(browseId)
    else -> null
}

/** "audio/…" for a file URL's extension, as the player's AudioEngine wants it. */
internal fun audioMimeOf(url: String) = when (url.substringAfterLast('.').lowercase()) {
    "flac" -> "audio/flac"; "wav" -> "audio/wav"; "aif", "aiff" -> "audio/aiff"; "mp3" -> "audio/mpeg"; "aac" -> "audio/aac"
    else -> "audio/mp4"
}

// ponytail: page labels read synchronously, as IosDownloads.page() does; it is called from click handlers too.
private fun <T> blocking(block: suspend () -> T): T = kotlinx.coroutines.runBlocking { block() }

private val fs = FileSystem.SYSTEM

private fun dirOf(kind: ULong): Path =
    (NSSearchPathForDirectoriesInDomains(kind, NSUserDomainMask, true).first() as String).toPath().also { fs.createDirectories(it) }

/**
 * Local Music: the audio files in the app's Documents, which the Files app shows as On My iPhone › Laya (the user
 * copies songs there, or picks them with [import]), and in the one folder elsewhere the user may hand Laya in
 * Settings ([pickFolder], Android's Local music folder). Songs exported by Downloads live in Documents too and are
 * left out: they are already on the Downloads page.
 *
 * A song's id is its path under one of those two rather than a file URL, because the app's container moves between
 * installs; [fileUrl] turns it into today's URL when it plays.
 */
internal object IosLocalMusic {
    private val docs by lazy { dirOf(NSDocumentDirectory) }
    private val artDir by lazy { dirOf(NSCachesDirectory) / "LocalArt" }
    private val audio = setOf("mp3", "m4a", "aac", "flac", "wav", "aif", "aiff", "caf", "alac")

    /** A file's song, and whether it is talk or a recording (see [NonMusicAudio]). */
    private class Read(val stamp: String, val song: Song, val nonMusic: Boolean)

    /** Each file's tags by id, read once per size and modification time. */
    private val read = mutableMapOf<String, Read>()
    private val scanning = Mutex()

    private val _songs = MutableStateFlow<List<Song>?>(null)
    /** What the last [refresh] found, by title; null before the first. */
    val songs: StateFlow<List<Song>?> = _songs.asStateFlow()

    private fun pathOf(id: String): Path? {
        val (root, relative) = when {
            id.startsWith(LOCAL_FILE_PREFIX) -> docs to id.removePrefix(LOCAL_FILE_PREFIX)
            id.startsWith(LOCAL_FOLDER_PREFIX) -> (folder() ?: return null) to id.removePrefix(LOCAL_FOLDER_PREFIX)
            else -> return null
        }
        if (relative.split('/').any { it == ".." }) return null
        return root / relative
    }

    private fun urlOf(path: Path) = NSURL.fileURLWithPath(path.toString()).absoluteString ?: "file://$path"

    /** Today's file URL for a Local Music song's id, or null when the file is gone. */
    fun fileUrl(id: String): String? = pathOf(id)?.takeIf { fs.exists(it) }?.let(::urlOf)

    /** The scanned row for [song], with this install's file and artwork paths; [song] itself when it isn't one. */
    fun fresh(song: Song): Song =
        if (!song.isLocalFile) song
        else _songs.value?.firstOrNull { it.videoId == song.videoId }
            ?: song.copy(localUri = fileUrl(song.videoId), localPath = pathOf(song.videoId)?.toString())

    /** Reads Documents and the chosen folder again; only new or changed files have their tags read. */
    suspend fun refresh(): List<Song> = scanning.withLock {
        withContext(Dispatchers.Default) {
            val exported = IosDownloads.exportedFiles()
            val own = audioIn(docs).filterNot { it.parent == docs && it.name in exported }
            // A folder inside Documents is already read as part of it.
            val picked = folder()?.takeUnless { it.toString().startsWith(docs.toString()) }
            val all = own.mapNotNull { songAt(it, docs, LOCAL_FILE_PREFIX) } +
                picked?.let { root -> audioIn(root).mapNotNull { songAt(it, root, LOCAL_FOLDER_PREFIX) } }.orEmpty()
            // "Filter non-music audio", as on Android: voice memos, podcasts, clips and WAV recordings stay out.
            val filter = AppSettings.filterNonMusicAudio.value
            _songs.value = all.filterNot { filter && it.nonMusic }.map { it.song }.sortedBy { it.title.lowercase() }
            _songs.value!!
        }
    }

    /**
     * The audio files anywhere under [root]. One kept only in iCloud shows as a hidden ".Name.mp3.icloud" stand-in;
     * it is asked to download, and joins the list on a later scan once it has.
     */
    @OptIn(ExperimentalForeignApi::class)
    private fun audioIn(root: Path): List<Path> {
        val all = runCatching { fs.listRecursively(root).toList() }.getOrDefault(emptyList())
        all.filter { it.name.startsWith(".") && it.name.endsWith(".icloud") }.forEach { stub ->
            val real = stub.parent!! / stub.name.removePrefix(".").removeSuffix(".icloud")
            if (real.name.substringAfterLast('.', "").lowercase() in audio) {
                NSFileManager.defaultManager.startDownloadingUbiquitousItemAtURL(NSURL.fileURLWithPath(real.toString()), null)
            }
        }
        return all.filter { it.name.substringAfterLast('.', "").lowercase() in audio && !it.name.startsWith(".") }
    }

    private fun songAt(path: Path, root: Path, prefix: String): Read? {
        val id = prefix + path.relativeTo(root).toString()
        val meta = fs.metadataOrNull(path) ?: return null
        val stamp = "${meta.size}:${meta.lastModifiedAtMillis}"
        return read[id]?.takeIf { it.stamp == stamp }
            ?: songOf(path, id, stamp, meta.lastModifiedAtMillis).also { read[id] = it }
    }

    /** One file's tags; a file without them is named "Artist - Title" (as Downloads exports) or by its name. */
    private fun songOf(path: Path, id: String, stamp: String, modified: Long?): Read {
        val url = NSURL.fileURLWithPath(path.toString())
        val asset = AVURLAsset.URLAssetWithURL(url, null)
        val tags = asset.commonMetadata.filterIsInstance<AVMetadataItem>()
        fun tag(key: String?) = tags.firstOrNull { it.commonKey == key }?.stringValue?.trim()?.takeIf { it.isNotEmpty() }
        val stem = path.name.substringBeforeLast('.')
        val named = stem.split(" - ", limit = 2).takeIf { it.size == 2 }
        val art = tags.firstOrNull { it.commonKey == AVMetadataCommonKeyArtwork }?.dataValue?.let { data ->
            fs.createDirectories(artDir)
            val file = artDir / "${id.hashCode().toUInt()}-${stamp.hashCode().toUInt()}.img"
            if (fs.exists(file) || data.writeToFile(file.toString(), true)) "file://$file" else null
        }
        val duration = IosDownloads.fileDuration(path)
        val song = Song(
            videoId = id,
            title = tag(AVMetadataCommonKeyTitle) ?: named?.get(1) ?: stem,
            artist = tag(AVMetadataCommonKeyArtist) ?: named?.get(0).orEmpty(),
            thumbnailUrl = art,
            durationText = duration,
            albumName = tag(AVMetadataCommonKeyAlbumName),
            localUri = urlOf(path),
            localPath = path.toString(),
            localDateModifiedSeconds = modified?.div(1000),
        )
        // Genre lives in each format's own tag (ID3 TCON, iTunes ©gen); iTunes also flags a podcast outright (pcst).
        val all = asset.metadata.filterIsInstance<AVMetadataItem>()
        val genre = all.firstOrNull { it.identifier?.let { i -> i.endsWith("TCON") || i.endsWith("%A9gen") } == true }?.stringValue
        val nonMusic = path.name.endsWith(".wav", ignoreCase = true) ||
            all.any { it.identifier?.endsWith("pcst") == true } ||
            NonMusicAudio.isNonMusicGenre(genre) ||
            NonMusicAudio.isNonMusic(path.toString(), millisOf(duration))
        return Read(stamp, song, nonMusic)
    }

    /**
     * Song info for a file in Local Music: its tags and format, and every text tag, where a
     * downloader may have left the YouTube link it saved from.
     */
    @OptIn(ExperimentalForeignApi::class)
    fun songInfo(song: Song): LocalFileInfo? {
        val path = song.localPath?.toPath() ?: return null
        val meta = fs.metadataOrNull(path) ?: return null
        val url = NSURL.fileURLWithPath(path.toString())
        val asset = AVURLAsset.URLAssetWithURL(url, null)
        val common = asset.commonMetadata.filterIsInstance<AVMetadataItem>()
        val all = asset.metadata.filterIsInstance<AVMetadataItem>()
        fun tag(key: String?) = common.firstOrNull { it.commonKey == key }?.stringValue?.trim()?.takeIf { it.isNotEmpty() }
        val format = runCatching { AVAudioFile(forReading = url, error = null).fileFormat }.getOrNull()
        val bits = format?.settings?.let { settings ->
            (settings[AVLinearPCMBitDepthKey] ?: settings[AVEncoderBitDepthHintKey]) as? Number
        }?.toInt()
        val millis = millisOf(IosDownloads.fileDuration(path))
        val size = meta.size
        return LocalFileInfo(
            album = tag(AVMetadataCommonKeyAlbumName),
            date = tag(AVMetadataCommonKeyCreationDate),
            genre = all.firstOrNull { it.identifier?.let { i -> i.endsWith("TCON") || i.endsWith("%A9gen") } == true }
                ?.stringValue?.trim()?.takeIf { it.isNotEmpty() && !it.matches(Regex("\\(\\d+\\)")) },
            codec = path.name.substringAfterLast('.', "").uppercase().let { if (it == "M4A") "AAC" else it }.takeIf { it.isNotEmpty() },
            bitsPerSample = bits,
            sampleRateHz = format?.sampleRate?.toInt(),
            bitrateKbps = if (size != null && millis > 0) (size * 8 / millis).toInt() else null,
            sizeBytes = size,
            // Walked from the file itself: Apple's reader leaves out FLAC's comments and mixes in lyrics.
            texts = runCatching {
                fs.openReadOnly(path).use { handle ->
                    TagText.of(
                        TagText.Source(size ?: handle.size()) { offset, length ->
                            val buffer = ByteArray(length.coerceAtLeast(0))
                            var got = 0
                            while (got < buffer.size) {
                                val n = handle.read(offset + got, buffer, got, buffer.size - got)
                                if (n <= 0) break
                                got += n
                            }
                            buffer.copyOf(got)
                        },
                    )
                }
            }.getOrDefault(emptyList()),
        )
    }

    /** "m:ss" or "h:mm:ss" in milliseconds; 0 when unknown. */
    private fun millisOf(duration: String?): Long =
        duration?.split(':')?.mapNotNull { it.toLongOrNull() }?.fold(0L) { acc, n -> acc * 60 + n }?.times(1000) ?: 0L

    // ---- The chosen folder -----------------------------------------------------

    /**
     * Saved in [AppSettings.localMusicFolderUri] (Android keeps its folder's uri there) as a security-scoped
     * bookmark: iOS's lasting permission to read a folder outside the app, which survives restarts.
     */
    private const val BOOKMARK = "ios-bookmark:"
    private var resolvedFor: String? = null
    private var resolved: NSURL? = null

    /** The chosen folder, opened for reading; null when none was chosen or it can't be opened any more. */
    @OptIn(ExperimentalForeignApi::class)
    private fun folder(): Path? {
        val saved = AppSettings.localMusicFolderUri.value
        if (!saved.startsWith(BOOKMARK)) return null
        if (saved != resolvedFor) {
            resolvedFor = saved
            resolved?.stopAccessingSecurityScopedResource()
            resolved = NSData.create(base64EncodedString = saved.removePrefix(BOOKMARK), options = 0u)?.let { data ->
                memScoped {
                    val stale = alloc<BooleanVar>()
                    NSURL.URLByResolvingBookmarkData(data, 0u, null, stale.ptr, null)?.also { url ->
                        url.startAccessingSecurityScopedResource()
                        // Moved or renamed since: still found, and saved again so it is found next time too.
                        if (stale.value) bookmarkOf(url)?.let { fresh -> resolvedFor = fresh; AppSettings.setLocalMusicFolderUri(fresh) }
                    }
                }
            }
        }
        return resolved?.path?.toPath()
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun bookmarkOf(url: NSURL): String? =
        url.bookmarkDataWithOptions(0u, null, null, null)?.base64EncodedStringWithOptions(0u)?.let { BOOKMARK + it }

    /** The chosen folder's name for Settings; null when none was chosen, [lost] when it can't be opened. */
    fun folderLabel(lost: String): String? = when {
        !AppSettings.localMusicFolderUri.value.startsWith(BOOKMARK) -> null
        else -> folder()?.name ?: lost
    }

    /** The chosen folder's songs, freshly read; empty when there is no folder or it can't be opened. */
    suspend fun folderSongs(): List<Song> {
        val root = folder() ?: return emptyList()
        return refresh().filter { it.localPath?.startsWith("$root/") == true }
    }

    /** The Files folder picker; the folder picked is kept and read alongside Laya's own, [then] once it has been read. */
    fun pickFolder(then: suspend () -> Unit = {}) {
        present(UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeFolder))) { urls ->
            val url = urls.firstOrNull() ?: return@present
            url.startAccessingSecurityScopedResource()
            bookmarkOf(url)?.let(AppSettings::setLocalMusicFolderUri)
            url.stopAccessingSecurityScopedResource()
            MainScope().launch { refresh(); then() }
        }
    }

    /** Forgets the chosen folder; Local Music goes back to Laya's own. */
    fun clearFolder() {
        AppSettings.setLocalMusicFolderUri("")
        MainScope().launch { refresh() }
    }

    /** The Local Music page; its songs are the last scan's (the page itself asks for a fresh one as it opens). */
    fun page(): DetailPage {
        val songs = _songs.value
        val title = blocking { getString(Res.string.local_music) }
        return DetailPage(
            LOCAL_MUSIC_BROWSE_ID,
            title,
            // Empty, the line under the title says how songs get here; the page's one button (Add songs) imports.
            when {
                songs == null -> ""
                songs.isEmpty() -> blocking { getString(Res.string.local_music_empty) }
                else -> blocking { getPluralString(Res.plurals.song_count_plural, songs.size, songs.size) }
            },
            songs?.firstOrNull { it.thumbnailUrl != null }?.thumbnailUrl,
            songs?.let { UiState.Success(it) } ?: UiState.Loading,
        )
    }

    // ---- Importing ------------------------------------------------------------

    /** Held while the picker is up: it keeps only a weak reference to its delegate. */
    private var picker: PickerDelegate? = null

    private class PickerDelegate(val onPicked: (List<NSURL>) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
        override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
            picker = null
            onPicked(didPickDocumentsAtURLs.filterIsInstance<NSURL>())
        }

        override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
            picker = null
        }
    }

    /**
     * The Files picker, for any number of audio files, copied into Documents (a clash is numbered, "Name (1).mp3").
     * [notify] says how many arrived.
     */
    fun import(notify: (String) -> Unit) {
        val controller = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeAudio), asCopy = true)
        controller.allowsMultipleSelection = true
        present(controller) { urls ->
            val moved = urls.count { url -> url.path?.toPath()?.let(::adopt) == true }
            MainScope().launch {
                refresh()
                notify(
                    if (moved == 0 && urls.isNotEmpty()) getString(Res.string.couldnt_import_music)
                    else getPluralString(Res.plurals.imported_songs, moved, moved),
                )
            }
        }
    }

    private fun present(controller: UIDocumentPickerViewController, onPicked: (List<NSURL>) -> Unit) {
        var top = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return
        while (true) top = top.presentedViewController ?: break
        val delegate = PickerDelegate(onPicked)
        picker = delegate
        controller.delegate = delegate
        top.presentViewController(controller, true, null)
    }

    /** Moves the picker's copy at [from] into Documents under a free name. */
    private fun adopt(from: Path): Boolean = runCatching {
        val stem = from.name.substringBeforeLast('.')
        val ext = from.name.substringAfterLast('.', "")
        val to = generateSequence(0) { it + 1 }
            .map { n -> docs / (if (n == 0) from.name else "$stem ($n).$ext") }
            .first { !fs.exists(it) }
        runCatching { fs.atomicMove(from, to) }.getOrElse { fs.copy(from, to); fs.delete(from) }
    }.isSuccess
}

/**
 * Playlists kept on this device (Android's LocalPlaylistStore): any song can go in, a Local Music file or a YouTube
 * track alike, and nothing needs an account. Saved as JSON in Application Support.
 */
internal object IosLocalPlaylists {
    @Serializable
    private data class Track(
        val id: String, val title: String, val artist: String, val thumb: String? = null, val duration: String? = null,
        val album: String? = null, val albumId: String? = null, val artistId: String? = null, val video: Boolean = false,
    )

    @Serializable
    private data class Stored(val id: String, val title: String, val tracks: List<Track>)

    data class Playlist(val id: String, val title: String, val songs: List<Song>) {
        val browseId get() = LOCAL_PLAYLIST_PREFIX + id
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val file by lazy { dirOf(NSApplicationSupportDirectory) / "local-playlists.json" }

    private val _playlists = MutableStateFlow(load())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    private fun load(): List<Playlist> = runCatching {
        json.decodeFromString(ListSerializer(Stored.serializer()), fs.read(file) { readUtf8() }).map { p ->
            Playlist(p.id, p.title, p.tracks.map { t ->
                Song(
                    videoId = t.id, title = t.title, artist = t.artist, thumbnailUrl = t.thumb, durationText = t.duration,
                    albumName = t.album, albumId = t.albumId, artistId = t.artistId, isVideo = t.video,
                )
            })
        }
    }.getOrDefault(emptyList())

    private fun save(list: List<Playlist>) {
        _playlists.value = list
        val stored = list.map { p ->
            Stored(p.id, p.title, p.songs.map { s ->
                // A Local Music file's artwork path is this install's; it is read off the file again instead.
                Track(
                    s.videoId, s.title, s.artist, s.thumbnailUrl?.takeUnless { it.startsWith("file:") }, s.durationText,
                    s.albumName, s.albumId, s.artistId, s.isVideo,
                )
            })
        }
        val tmp = file.parent!! / "local-playlists.json.tmp"
        fs.write(tmp) { writeUtf8(json.encodeToString(ListSerializer(Stored.serializer()), stored)) }
        fs.atomicMove(tmp, file)
    }

    private fun idOf(browseId: String) = browseId.removePrefix(LOCAL_PLAYLIST_PREFIX)

    fun get(browseId: String) = _playlists.value.firstOrNull { it.id == idOf(browseId) }

    fun create(title: String, songs: List<Song>): Playlist {
        val made = Playlist(com.music.laya.platform.currentTimeMillis().toString(), title, songs.distinctBy { it.videoId })
        save(listOf(made) + _playlists.value)
        return made
    }

    /** How many of [songs] went in (the rest were there already); null for no such playlist. */
    fun add(browseId: String, songs: List<Song>): Int? {
        val playlist = get(browseId) ?: return null
        val known = playlist.songs.mapTo(HashSet()) { it.videoId }
        val missing = songs.distinctBy { it.videoId }.filterNot { it.videoId in known }
        if (missing.isNotEmpty()) save(_playlists.value.map { if (it.id == playlist.id) it.copy(songs = it.songs + missing) else it })
        return missing.size
    }

    fun remove(browseId: String, videoId: String) =
        save(_playlists.value.map { p -> if (p.id == idOf(browseId)) p.copy(songs = p.songs.filterNot { it.videoId == videoId }) else p })

    fun rename(browseId: String, title: String) =
        save(_playlists.value.map { if (it.id == idOf(browseId)) it.copy(title = title) else it })

    fun delete(browseId: String) = save(_playlists.value.filterNot { it.id == idOf(browseId) })

    fun page(browseId: String): DetailPage? {
        val playlist = get(browseId) ?: return null
        val songs = playlist.songs.map(IosLocalMusic::fresh)
        return DetailPage(
            playlist.browseId,
            playlist.title,
            blocking { getString(Res.string.local_playlist_subtitle, songs.size) },
            songs.firstOrNull { it.thumbnailUrl != null }?.thumbnailUrl,
            UiState.Success(songs),
        )
    }

    /** The Library's On Device shelf. */
    fun shelfItems(): List<ShelfItem> = _playlists.value.map { p ->
        ShelfItem(
            title = p.title,
            subtitle = blocking { getString(Res.string.local_playlist_subtitle, p.songs.size) },
            thumbnailUrl = p.songs.map(IosLocalMusic::fresh).firstOrNull { it.thumbnailUrl != null }?.thumbnailUrl,
            videoId = null,
            browseId = p.browseId,
        )
    }
}
