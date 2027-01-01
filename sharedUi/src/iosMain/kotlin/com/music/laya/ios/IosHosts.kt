package com.music.laya.ios

import com.music.laya.data.settings.VideoScale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.rounded.Lock
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.all_cache_cleared
import com.music.laya.sharedui.resources.folder_unavailable
import com.music.laya.sharedui.resources.laya_folder_only
import com.music.laya.sharedui.resources.stop_using_folder
import com.music.laya.sharedui.resources.stop_using_folder_subtitle
import com.music.laya.sharedui.resources.image_cache_cleared
import com.music.laya.sharedui.resources.song_cache_cleared
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.Modifier
import com.music.laya.data.canvas.CanvasArtwork
import com.music.laya.data.canvas.CanvasRepository
import com.music.laya.data.lyrics.LyricLine
import com.music.laya.data.lyrics.LyricsTranslation
import com.music.laya.data.model.Song
import com.music.laya.data.settings.AppSettings
import com.music.laya.data.settings.LastPlayerScreen
import com.music.laya.data.settings.LibraryViewType
import com.music.laya.ui.AppUiHost
import com.music.laya.ui.player.AudioOutputDevice
import com.music.laya.ui.player.CanvasVideoSpec
import com.music.laya.ui.player.LyricsRomanizationResult
import com.music.laya.ui.player.LyricsTranslationResult
import com.music.laya.ui.player.OutputFormatUi
import com.music.laya.ui.player.PlayerHost
import com.music.laya.ui.player.PlayerSettingsSource
import com.music.laya.ui.player.SystemVolume
import com.music.laya.ui.screens.SettingsHost
import dev.chrisbanes.haze.HazeState
import platform.Foundation.NSBundle
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/** Everything not overridden is hidden on iOS; Phase 5/6 fill in accounts, Listen Together, downloads. */
internal object IosSettingsHost : SettingsHost {
    override val hasEngineOptions = false // the AVPlayer engine has none of these yet
    override val hasCrossfade = true
    override val hasAutomix = true
    override val hasLiquidGlassOption = false
    override val party = IosParty.info
    override val hasDownloads = true
    override val hasSongCache = true
    override val exportDownloadsFolder = "Files › Laya" // IosDownloads: the app's Documents, shared with Files
    override val musicVideoInMiniPlayer = true
    override val hasDirectSourceStream = true // IosPlayer.open: the sources' copy from the first note
    override val hasQualityOptions = true // the Wi-Fi / mobile-data ceilings decide whether addons are asked
    override val appIconRow: (@Composable () -> Unit)?
        get() = if (IosAppIcon.supported) ({ IosAppIconPicker() }) else null
    /** Settings › Local Music: one folder outside Laya's own (Downloads, say), read alongside it. */
    @Composable
    override fun rememberLocalFolder(uri: String): com.music.laya.ui.screens.LocalMusicFolder {
        val lost = stringResource(Res.string.folder_unavailable)
        return com.music.laya.ui.screens.LocalMusicFolder(
            label = androidx.compose.runtime.remember(uri, lost) { IosLocalMusic.folderLabel(lost) },
            pick = { IosLocalMusic.pickFolder() },
            unsetLabel = stringResource(Res.string.laya_folder_only),
            clearTitle = stringResource(Res.string.stop_using_folder),
            clearSubtitle = stringResource(Res.string.stop_using_folder_subtitle),
            clear = IosLocalMusic::clearFolder,
        )
    }

    @Composable
    override fun versionName() =
        NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "1.0"

    override fun clearSongCache() {
        IosSongCache.clear()
        IosPlayerHost.showMessage(Res.string.song_cache_cleared)
    }

    override fun clearImageCache() {
        clearImages()
        IosPlayerHost.showMessage(Res.string.image_cache_cleared)
    }

    /** Songs, assembled analysis tracks, canvas and artist clips, artwork, artist art and signature answers, HTTP responses; downloads stay. */
    override fun clearAllCache() {
        IosSongCache.clear()
        clearImages()
        MainScope().launch(kotlinx.coroutines.Dispatchers.Default) {
            IosClipCache.clear()
            com.music.laya.data.canvas.AppleArtistArtRepository.clear()
            com.music.laya.data.canvas.ArtistSignatureRepository.clear()
        }
        platform.Foundation.NSURLCache.sharedURLCache.removeAllCachedResponses()
        IosPlayerHost.showMessage(Res.string.all_cache_cleared)
    }

    private fun clearImages() {
        val loader = coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE)
        loader.memoryCache?.clear()
        MainScope().launch(kotlinx.coroutines.Dispatchers.Default) { loader.diskCache?.clear() }
    }
}

internal object IosAppUiHost : AppUiHost {
    override val swipeToPlayNext = AppSettings.swipeToPlayNext
    override val homeRecentsViewType = AppSettings.homeRecentsViewType
    override fun setHomeRecentsViewType(value: LibraryViewType) = AppSettings.setHomeRecentsViewType(value)
    override val pinnedPlaylists = AppSettings.pinnedPlaylists
    override val librarySort = AppSettings.librarySort

    @Composable
    override fun downloadedIds(): Set<String> = IosDownloads.savedIds.collectAsState().value
}

internal object IosPlayerHost : PlayerHost {
    override val settings: PlayerSettingsSource = IosPlayerSettings

    override fun cachedCanvas(song: Song): CanvasArtwork? = CanvasRepository.cached(song)
    override suspend fun canvasFor(song: Song): CanvasArtwork? = CanvasRepository.canvasFor(song)

    @Composable
    override fun CanvasVideo(spec: CanvasVideoSpec, modifier: Modifier) = IosCanvasVideo(spec, modifier)

    override val musicVideoSupported: Boolean get() = true

    @Composable
    override fun MusicVideo(videoId: String, scale: VideoScale, onRenderedChanged: (Boolean) -> Unit, modifier: Modifier) =
        IosMusicVideoSurface(videoId, scale, onRenderedChanged, modifier)

    @Composable
    override fun MiniPlayerVideo(videoId: String, modifier: Modifier) {
        if (AppSettings.miniPlayerVideo.collectAsState().value) IosMusicVideoSurface(videoId, scale = VideoScale.FIT_SCREEN, onRenderedChanged = {}, modifier, mini = true)
    }

    override val pictureInPicture: (() -> Unit)? =
        if (IosMusicVideo.pictureInPictureSupported) IosMusicVideo::enterPictureInPicture else null

    // Skia records a layer drawn into another by value: a new frame alone doesn't reach the sleeve.
    override val musicVideoFrames get() = IosMusicVideo.frame

    override val musicVideoAspect get() = IosMusicVideo.aspect
    override val musicVideoQuality get() = IosMusicVideo.quality
    override fun setMusicVideoQuality(height: Int?) = IosMusicVideo.setQuality(height)

    @Composable
    override fun rememberRemoteArtworkUrl(song: Song?): String? = song?.thumbnailUrl

    override val volume = IosVolume

    @Composable
    override fun rememberAudioOutputs(): List<AudioOutputDevice> = rememberCurrentOutputs()

    @Composable
    override fun rememberOutputPicker(onOpen: () -> Unit): () -> Unit = onOpen

    // iOS cannot switch routes itself or list idle ones: the sheet's "Bluetooth & AirPlay" row hosts the system picker.
    override fun selectAudioOutput(id: Int?) = IosConnect.leavePeer()
    override val hasRoutePicker = true

    override val connectOutputs get() = IosConnect.outputs
    override fun refreshConnectOutputs() = IosConnect.discover()
    override fun selectConnectOutput(id: String) = IosConnect.selectPeer(id)

    @Composable
    override fun RoutePickerOverlay(modifier: Modifier) = IosRoutePicker(modifier)
    override val outputFormat = MutableStateFlow(OutputFormatUi())
    override val party = IosParty.ui
    override val castState = IosCast.ui

    @Composable
    override fun CastDialog(hazeState: HazeState, onDismiss: () -> Unit) = IosCastDialog(hazeState, onDismiss)

    override val lyricsShareAvailable: Boolean get() = true

    @Composable
    override fun LyricsShareSheet(hazeState: HazeState, request: com.music.laya.ui.player.LyricsShareRequest, onDismiss: () -> Unit) =
        com.music.laya.ui.player.LyricsShareSheetContent(hazeState, request, onDismiss)

    override suspend fun translateLyrics(trackId: String, lines: List<LyricLine>, targetLanguageTag: String) =
        when (val result = LyricsTranslation.translate(trackId, lines, targetLanguageTag)) {
            is LyricsTranslation.Result.Translated -> LyricsTranslationResult.Translated(result.lines)
            is LyricsTranslation.Result.SameLanguage -> LyricsTranslationResult.SameLanguage(result.language)
            LyricsTranslation.Result.Unavailable -> LyricsTranslationResult.Unavailable
        }

    override suspend fun romanizeLyrics(trackId: String, lines: List<LyricLine>, targetLanguageTag: String) =
        when (val result = LyricsTranslation.romanize(trackId, lines, targetLanguageTag)) {
            is LyricsTranslation.RomanizationResult.Romanized -> LyricsRomanizationResult.Romanized(result.lines)
            LyricsTranslation.RomanizationResult.AlreadyRomanized -> LyricsRomanizationResult.AlreadyRomanized
            LyricsTranslation.RomanizationResult.Unavailable -> LyricsRomanizationResult.Unavailable
        }

    /** The newest notice, shown by [LayaIosApp] as a snackbar. */
    val messages = MutableStateFlow<String?>(null)
    override fun showMessage(message: String) { messages.value = message }

    /** [showMessage] for a catalogue string, resolved off the caller's thread of control. */
    fun showMessage(res: StringResource, vararg args: Any) {
        MainScope().launch { messages.value = getString(res, *args) }
    }

    @Composable
    override fun AudioPipelineDialog(hazeState: HazeState, isPlaying: Boolean, onDismiss: () -> Unit) = IosAudioPipeline(hazeState, onDismiss)
}

private object IosPlayerSettings : PlayerSettingsSource {
    override val animatedCanvas get() = AppSettings.animatedCanvas // Spotify Canvas only on iOS
    override val audioQualityCellular get() = AppSettings.audioQualityCellular
    override val audioQualityWifi get() = AppSettings.audioQualityWifi
    override val canvasOverCellular get() = AppSettings.canvasOverCellular
    override val fullBleedArtwork get() = AppSettings.fullBleedArtwork
    override val hideSongStatus get() = AppSettings.hideSongStatus
    override val showQueueHistory get() = AppSettings.showQueueHistory
    override val hideVolumeBar get() = AppSettings.hideVolumeBar
    override val hideStatusBar get() = AppSettings.hideStatusBarInPlayer
    override val lastPlayerScreen get() = AppSettings.lastPlayerScreen
    override val legacyMeshGradient get() = AppSettings.legacyMeshGradient
    override val lyricsBlur get() = AppSettings.lyricsBlur
    // The listener's own offset alone, as Android: the lyrics are looked up by the playing copy's length, so they
    // are timed to it, and shifting them by its distance from YouTube's cut put them off.
    override val lyricsOffsetMs: StateFlow<Int> get() = AppSettings.lyricsOffsetMs
    override val lyricsSourceOrder get() = AppSettings.lyricsSourceOrder
    override val meteredConnection get() = AppSettings.meteredConnection
    override val preferUsbDac get() = AppSettings.preferUsbDac
    override val prioritizeSpotifyCanvas get() = AppSettings.prioritizeSpotifyCanvas
    override val reduceAnimation get() = AppSettings.reduceAnimation
    override val reduceDynamicBlur get() = AppSettings.reduceDynamicBlur
    override val squareVideoThumbnails get() = AppSettings.squareVideoThumbnails
    override val reverbEnabled get() = AppSettings.reverbEnabled
    override val showNerdStats get() = AppSettings.showNerdStats
    override val showBestPart get() = AppSettings.showBestPart
    override val smartAnalysis get() = AppSettings.smartAnalysis
    override val smartFadeEnabled get() = AppSettings.smartFadeEnabled
    override val smartMixInProgress get() = AppSettings.smartMixInProgress
    override val smartMixBlend get() = AppSettings.smartMixBlend
    override val smartTransitionWindow get() = AppSettings.smartTransitionWindow
    override val spotifyCanvasAutoHide get() = AppSettings.spotifyCanvasAutoHide
    override val syncedLyrics get() = AppSettings.syncedLyrics
    override val translationLanguage get() = AppSettings.translationLanguage
    override val versionAlignmentInProgress get() = AppSettings.versionAlignmentInProgress

    override fun setLastPlayerScreen(value: LastPlayerScreen) = AppSettings.setLastPlayerScreen(value)
    override fun setLyricsOffsetMs(value: Int) = AppSettings.setLyricsOffsetMs(value)
    override fun setReverbEnabled(value: Boolean) = AppSettings.setReverbEnabled(value)
}
