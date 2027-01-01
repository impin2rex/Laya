package com.music.laya.ui.screens

import com.music.laya.sharedui.resources.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import com.music.laya.data.settings.BitPerfectMode
import kotlin.math.abs
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brightness4
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.WebAssetOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.Wifi
import com.music.laya.data.lyrics.translationLanguageName
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import org.jetbrains.compose.resources.StringResource
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.laya.ui.components.isGlassSupported
import com.music.laya.ui.components.MessageState
import com.music.laya.ui.components.ReverbControls
import com.music.laya.ui.components.SearchField
import com.music.laya.ui.components.thumbnailBorder
import com.music.laya.ui.icons.LayaIcons
import com.music.laya.data.settings.NavBarSize
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.UnfoldLess
import com.music.laya.data.model.Account
import com.music.laya.data.NerdStats
import com.music.laya.data.canvas.ArtistSignatureRepository
import com.music.laya.data.settings.AppSettings
import com.music.laya.data.settings.OutputPcmMode
import com.music.laya.data.settings.AutomixPerformanceMode
import com.music.laya.playback.ModelDownloads
import com.music.laya.data.settings.AudioQuality
import com.music.laya.data.settings.DownloadQuality
import com.music.laya.data.settings.ThemeMode
import com.music.laya.data.settings.HomeDialSource
import com.music.laya.data.settings.HomeDialTileStyle
import com.music.laya.ui.player.appLanguageTag
import com.music.laya.ui.player.fullBleedArtworkAvailable
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Grouped settings, in the shape phones have taught people to expect: inset
 * cards of rows, a leading glyph per row, the current value on the right, and a
 * plain-language footer under any group whose effect isn't obvious from its
 * title. Anything with more than two choices opens a sheet rather than pushing
 * a row of chips into the layout.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    /** The window's width, for the gates that depend on it. */
    windowWidth: Dp,
    signedIn: Boolean,
    account: Account?,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    // A null entry point hides its row — iOS passes none until the page behind it exists.
    onAccountScrobbling: (() -> Unit)? = null,
    onEqualizer: (() -> Unit)? = null,
    onOpenReplay: (() -> Unit)? = null,
    onLyricsSources: (() -> Unit)? = null,
    onTranslationLanguage: (() -> Unit)? = null,
    onSources: (() -> Unit)? = null,
    onListenTogether: (() -> Unit)? = null,
    onWearOs: (() -> Unit)? = null,
    onSpotifyCanvasAuth: (() -> Unit)? = null,
    onAppLanguage: (() -> Unit)? = null,
    onEditSignatureApi: (() -> Unit)? = null,
) {
    val host = SettingsExtras.host
    val engineOptions = host.hasEngineOptions
    val qualityOptions = host.hasQualityOptions
    val crossfadeOption = host.hasCrossfade
    val automixOption = host.hasAutomix

    val wifiQuality by AppSettings.audioQualityWifi.collectAsStateWithLifecycle()
    val cellularQuality by AppSettings.audioQualityCellular.collectAsStateWithLifecycle()
    val metered by AppSettings.meteredConnection.collectAsStateWithLifecycle()
    val crossfade by AppSettings.crossfadeSeconds.collectAsStateWithLifecycle()
    val smartFade by AppSettings.smartFadeEnabled.collectAsStateWithLifecycle()
    val automixPerformance by AppSettings.automixPerformanceMode.collectAsStateWithLifecycle()
    val skipSilence by AppSettings.skipSilence.collectAsStateWithLifecycle()
    val dolbyAtmos by AppSettings.dolbyAtmos.collectAsStateWithLifecycle()
    val youtubePremiumAudio by AppSettings.youtubePremiumAudio.collectAsStateWithLifecycle()
    // A property of the hardware (null where the platform has no such row) —
    // see DeviceCodecs.playsDolbyAtmos, which caches the codec-list walk.
    val dolbyAtmosSupported = host.playsDolbyAtmos
    val spatialAudio by AppSettings.spatialAudio.collectAsStateWithLifecycle()
    val reverbEnabled by AppSettings.reverbEnabled.collectAsStateWithLifecycle()
    val reverb by AppSettings.reverb.collectAsStateWithLifecycle()
    val nerdStats by AppSettings.showNerdStats.collectAsStateWithLifecycle()
    val bestPart by AppSettings.showBestPart.collectAsStateWithLifecycle()
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val systemFont by AppSettings.systemFont.collectAsStateWithLifecycle()
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsStateWithLifecycle()
    val squareVideoThumbnails by AppSettings.squareVideoThumbnails.collectAsStateWithLifecycle()
    val liquidGlass by AppSettings.liquidGlass.collectAsStateWithLifecycle()
    val liquidGlassSupported = isGlassSupported()
    val lyricsBlur by AppSettings.lyricsBlur.collectAsStateWithLifecycle()
    val animatedCanvas by AppSettings.animatedCanvas.collectAsStateWithLifecycle()
    val canvasOverCellular by AppSettings.canvasOverCellular.collectAsStateWithLifecycle()
    val signatureApiEnabled by AppSettings.signatureApiEnabled.collectAsStateWithLifecycle()
    // Only the saved address is ever shown; the built-in one stays out of the UI.
    val signatureApiUrl by AppSettings.customSignatureApiUrl.collectAsStateWithLifecycle()
    val signatureServerOnline by ArtistSignatureRepository.server.online.collectAsStateWithLifecycle()
    LaunchedEffect(signatureApiEnabled, signatureApiUrl) { ArtistSignatureRepository.refreshServer() }
    val fullBleedArtwork by AppSettings.fullBleedArtwork.collectAsStateWithLifecycle()
    val legacyMeshGradient by AppSettings.legacyMeshGradient.collectAsStateWithLifecycle()
    val syncedLyrics by AppSettings.syncedLyrics.collectAsStateWithLifecycle()
    val lyricsSources by AppSettings.lyricsSources.collectAsStateWithLifecycle()
    val translationLanguage by AppSettings.translationLanguage.collectAsStateWithLifecycle()
    val theme by AppSettings.themeMode.collectAsStateWithLifecycle()
    val outputPcmMode by AppSettings.outputPcmMode.collectAsStateWithLifecycle()
    val preferUsbDac by AppSettings.preferUsbDac.collectAsStateWithLifecycle()
    val bitPerfectMode by AppSettings.bitPerfectMode.collectAsStateWithLifecycle()
    val usbAllowFixedVolume by AppSettings.usbAllowFixedVolume.collectAsStateWithLifecycle()
    val usbSoftwareVolume by AppSettings.usbSoftwareVolume.collectAsStateWithLifecycle()
    val convertForLimitedDac by AppSettings.convertForLimitedDac.collectAsStateWithLifecycle()
    // Android only; null hides the section. Ready means lossless tracks will go
    // to the exclusive output, so the rows it bypasses fade.
    val bitPerfect = host.bitPerfect?.collectAsStateWithLifecycle()?.value
    val bitPerfectReady = bitPerfect?.ready == true
    var pickingBitPerfect by remember { mutableStateOf(false) }
    var confirmBitPerfect by remember { mutableStateOf<BitPerfectMode?>(null) }
    var confirmFixedVolume by remember { mutableStateOf(false) }
    val loudnessNormalization by AppSettings.loudnessNormalization.collectAsStateWithLifecycle()
    val loudnessOffOnSpeaker by AppSettings.loudnessOffOnSpeaker.collectAsStateWithLifecycle()
    val outputStatus = host.audioOutput.collectAsStateWithLifecycle().value
    val playingFormat by NerdStats.current.collectAsStateWithLifecycle()
    val playingDolbyAtmos = playingFormat?.isDolbyAtmos == true
    val cacheLimitBytes by AppSettings.audioCacheLimitBytes.collectAsStateWithLifecycle()
    val showCacheFolder by AppSettings.showCacheFolder.collectAsStateWithLifecycle()
    val downloadQuality by AppSettings.downloadQuality.collectAsStateWithLifecycle()
    val wifiOnlyDownloads by AppSettings.wifiOnlyDownloads.collectAsStateWithLifecycle()
    val exportDownloads by AppSettings.exportDownloads.collectAsStateWithLifecycle()
    val directSourceStream by AppSettings.directSourceStream.collectAsStateWithLifecycle()
    val stopOnTaskRemoved by AppSettings.stopOnTaskRemoved.collectAsStateWithLifecycle()
    val hideVolumeBar by AppSettings.hideVolumeBar.collectAsStateWithLifecycle()
    val hideStatusBarInPlayer by AppSettings.hideStatusBarInPlayer.collectAsStateWithLifecycle()
    val hideSongStatus by AppSettings.hideSongStatus.collectAsStateWithLifecycle()
    val showQueueHistory by AppSettings.showQueueHistory.collectAsStateWithLifecycle()
    val swipeToPlayNext by AppSettings.swipeToPlayNext.collectAsStateWithLifecycle()
    val hideAiSongs by AppSettings.hideAiSongs.collectAsStateWithLifecycle()
    val dontRepeatSuggestions by AppSettings.dontRepeatSuggestions.collectAsStateWithLifecycle()
    val preferMusicOnly by AppSettings.preferMusicOnly.collectAsStateWithLifecycle()
    val independentVolume by AppSettings.independentVolume.collectAsStateWithLifecycle()
    val miniPlayerVideo by AppSettings.miniPlayerVideo.collectAsStateWithLifecycle()
    val smartVersionAlignment by AppSettings.smartVersionAlignment.collectAsStateWithLifecycle()
    val filterNonMusicAudio by AppSettings.filterNonMusicAudio.collectAsStateWithLifecycle()
    val localMusicFolderUri by AppSettings.localMusicFolderUri.collectAsStateWithLifecycle()
    val highPerformanceMode by AppSettings.highPerformanceMode.collectAsStateWithLifecycle()
    val performanceRefreshRate by AppSettings.performanceRefreshRate.collectAsStateWithLifecycle()
    var showPerformanceWarning by remember { mutableStateOf(false) }
    var showPerformanceConfirmation by remember { mutableStateOf(false) }
    val refreshRates = host.rememberRefreshRates(performanceRefreshRate) { showPerformanceConfirmation = true }
    val selectedPerformanceRefreshRate = refreshRates?.selected ?: performanceRefreshRate

    LaunchedEffect(selectedPerformanceRefreshRate, performanceRefreshRate) {
        if (selectedPerformanceRefreshRate != performanceRefreshRate) {
            AppSettings.setPerformanceRefreshRate(selectedPerformanceRefreshRate)
        }
    }

    val replayGenres by AppSettings.replayGenres.collectAsStateWithLifecycle()

    // Read here so the row can say "In a party · ABC123" rather than making
    // somebody open the screen to find out whether they are still in one.
    val party by host.party.collectAsStateWithLifecycle()

    // Filters the rows below — see [SettingsSearch]. Blank shows everything,
    // exactly as if the field weren't there.
    // Saveable so a search survives a trip into one of the pages it found.
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var picking by remember { mutableStateOf<QualityTarget?>(null) }
    var pickingDownloadQuality by remember { mutableStateOf(false) }
    var pickingAutomixPerformance by remember { mutableStateOf(false) }

    val localMusicFolder = host.rememberLocalFolder(localMusicFolderUri)
    // What the last export or import did, shown on the row that did it rather
    // than as a toast: a backup is the one action here whose outcome nobody can
    // check by looking at the app afterwards. Held per direction, or an import's
    // result reports itself under the word "Export".
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var importStatus by remember { mutableStateOf<String?>(null) }
    var confirmImport by remember { mutableStateOf(false) }
    var confirmClearSongCache by remember { mutableStateOf(false) }
    var confirmClearAllCache by remember { mutableStateOf(false) }
    val backup = host.rememberBackup(onExported = { exportStatus = it }, onImported = { importStatus = it })
    val version = host.versionName()

    // Made fresh on every pass rather than remembered: it tallies the rows
    // that answered to the query, and that tally has to start from zero each
    // time the query changes.
    // Settings open on the account and a list of categories, as Melo's do; a category shows its
    // own groups. A search reaches every row whatever page is open.
    // The open page is held outside the screen so the app's own back button (in its top bar)
    // closes it first, as it does a pushed page; Settings draws no back arrow of its own.
    val pageName by SettingsPages.open.collectAsStateWithLifecycle()
    val page = SettingsCategory.entries.firstOrNull { it.name == pageName }
    val search = SettingsSearch(searchQuery, page)
    PlatformBackHandler(enabled = page != null && searchQuery.isBlank()) { SettingsPages.closePage() }

    // What is left after a keystroke is a different list, and the offset the
    // last one was scrolled to means nothing in it.
    val scrollState = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
    var isFirstSearchComposition by remember { mutableStateOf(true) }
    LaunchedEffect(searchQuery) {
        if (isFirstSearchComposition) {
            // Skip the initial composition — on Activity recreation, and on
            // coming back from a page opened here: rememberSaveable already
            // restored the scroll position and the query it belongs to.
            isFirstSearchComposition = false
        } else {
            isFirstSearchComposition = false
            scrollState.scrollTo(0)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(contentPadding),
    ) {
        Text(
            text = page?.takeUnless { search.searching }?.let { stringResource(it.title) } ?: stringResource(Res.string.settings),
            style = MaterialTheme.typography.displayLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp),
        )
        // One scroll state serves the category list and every category, so the
        // list's own offset is kept apart and put back on Back (issue #106).
        // Only a real page change moves it: this also runs on coming back from
        // a page pushed over Settings, where rememberSaveable has already
        // restored the offset and scrolling to the top threw it away.
        var listOffset by rememberSaveable { mutableIntStateOf(0) }
        var shownPage by rememberSaveable { mutableStateOf(pageName) }
        LaunchedEffect(page) {
            val changed = shownPage != page?.name
            shownPage = page?.name
            if (page != null) {
                if (changed) scrollState.scrollTo(0)
                return@LaunchedEffect
            }
            if (changed) {
                // The list is taller than the category it replaces; wait for its
                // layout to make room, or the offset is clamped to the old height.
                withTimeoutOrNull(500) { snapshotFlow { scrollState.maxValue }.first { it >= listOffset } }
                scrollState.scrollTo(listOffset)
            }
            snapshotFlow { scrollState.value }.collect { listOffset = it }
        }
        if (page == null || search.searching) SearchField(
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            onSubmit = {},
            placeholder = stringResource(Res.string.settings_search_hint),
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
            trailing = {
                com.music.laya.ui.components.VoiceSearchButton(onResult = { searchQuery = it }, onPartial = { searchQuery = it })
            },
        )

        SearchableSettingsGroup(search, category = null) {
            if (onAccountScrobbling != null) {
                val accountTitle = stringResource(Res.string.account_integrations)
                // What the row opens is the scrobbling screen, so the services it
                // signs into are worth typing at this field even though none of
                // them is named on the row itself.
                row(accountTitle, "scrobbling", "last.fm", "listenbrainz") {
                    SettingsRow(
                        icon = Icons.Rounded.Person,
                        title = accountTitle,
                        subtitle = account?.email?.takeIf { it.isNotBlank() }
                            ?: stringResource(if (signedIn) Res.string.signed_in else Res.string.not_signed_in),
                        onClick = onAccountScrobbling,
                    )
                }
            }
            // Sits with the account rather than with Playback: a party is up to
            // five signed-in people, and being signed in is the whole of what
            // the row needs before it will do anything.
            if (onListenTogether != null) {
                val listenTogetherTitle = stringResource(Res.string.listen_together)
                row(listenTogetherTitle, "jam", "party", "sync", "friends") {
                    SettingsRow(
                        icon = Icons.Rounded.Groups,
                        title = listenTogetherTitle,
                        subtitle = party.code?.let {
                            stringResource(Res.string.listen_together_in_party, it)
                        } ?: stringResource(Res.string.listen_together_subtitle),
                        badge = party.memberCount.takeIf { it > 1 }?.toString(),
                        onClick = onListenTogether,
                    )
                }
            }
        }

        // The row that used to sit at the top of this group was called
        // "Lossless / HQ Audio" and toggled `SourceRegistry.setModuleEnabled` —
        // it switched the *module source* on and off, not lossless. Sources
        // above lists that as the module's own row now. Lossless itself is no
        // longer a setting at all — see
        // [SourceResolver.requestForNow][com.music.laya.data.sources.SourceResolver.requestForNow].
        if (page == null && !search.searching) {
            // Melo's order: what the app looks like, what you listen to, how the app behaves, and about it.
            for ((section, categories) in SETTINGS_SECTIONS) {
                SettingsGroup(header = stringResource(section)) {
                    categories.forEachIndexed { index, category ->
                        if (index > 0) RowDivider()
                        SettingsRow(
                            icon = category.icon,
                            title = stringResource(category.title),
                            subtitle = stringResource(category.subtitle),
                            onClick = { SettingsPages.open.value = category.name },
                        )
                    }
                }
            }
        }

        SearchableSettingsGroup(search, SettingsCategory.PLAYBACK, header = stringResource(Res.string.audio_quality)) {
            if (onSources != null) {
                val sourceTitle = stringResource(Res.string.source)
                val sourceSubtitle = stringResource(Res.string.sources_subtitle)
                row(sourceTitle, sourceSubtitle, "addon", "lossless") {
                    SettingsRow(
                        icon = Icons.Rounded.Extension,
                        title = sourceTitle,
                        subtitle = sourceSubtitle,
                        onClick = onSources,
                    )
                }
                // One line: it qualifies the Sources row rather than being a
                // setting of its own. Off for a party — holding each fetch until
                // a track is about to play would leave this phone behind.
                val directSourceTitle = stringResource(Res.string.direct_source_stream)
                row(directSourceTitle, "addon", "direct", "prefetch", "read-ahead", divided = false, available = host.hasDirectSourceStream) {
                    SettingsSubRow(
                        title = directSourceTitle,
                        checked = directSourceStream && !(party.code != null),
                        onCheckedChange = { if (!(party.code != null)) AppSettings.setDirectSourceStream(it) },
                        subtitle = stringResource(
                            if ((party.code != null)) Res.string.direct_source_stream_in_party else Res.string.direct_source_stream_subtitle,
                        ),
                    )
                }
            }
            val onWifiTitle = stringResource(Res.string.on_wifi)
            row(onWifiTitle, "wi-fi", "streaming quality", available = qualityOptions) {
                SettingsRow(
                    icon = Icons.Rounded.Wifi,
                    title = onWifiTitle,
                    badge = stringResource(Res.string.in_use).takeIf { metered == false },
                    value = wifiQuality.localizedLabel(),
                    onClick = { picking = QualityTarget.WIFI },
                )
            }
            val onMobileDataTitle = stringResource(Res.string.on_mobile_data)
            row(onMobileDataTitle, "cellular", "streaming quality", available = qualityOptions) {
                SettingsRow(
                    icon = Icons.Rounded.SignalCellularAlt,
                    title = onMobileDataTitle,
                    badge = stringResource(Res.string.in_use).takeIf { metered == true },
                    value = cellularQuality.localizedLabel(),
                    onClick = { picking = QualityTarget.CELLULAR },
                )
            }
            // Sits with the quality ceilings rather than with Playback: it
            // decides which version of a track gets fetched, the same question
            // the two rows above answer, and not how one is played back.
            //
            // Greyed rather than hidden where the device can't decode E-AC-3.
            // A missing row reads as a feature the app doesn't have; a disabled
            // one with a reason under it is the difference between "Laya
            // has no Atmos" and "this phone has no Dolby decoder", and only the
            // second is true. The stored preference is left untouched either
            // way — see [AppSettings.dolbyAtmos].
            if (dolbyAtmosSupported != null) {
                val dolbyAtmosTitle = stringResource(Res.string.dolby_atmos)
                row(dolbyAtmosTitle, "surround", "e-ac-3") {
                    BypassedByBitPerfect(bitPerfectReady) {
                        SettingsRow(
                            iconPainter = painterResource(Res.drawable.ic_dolby_atmos),
                            title = dolbyAtmosTitle,
                            subtitle = stringResource(
                                if (dolbyAtmosSupported) {
                                    Res.string.dolby_atmos_subtitle
                                } else {
                                    Res.string.dolby_atmos_unavailable
                                },
                            ),
                            enabled = dolbyAtmosSupported,
                            trailing = {
                                Switch(
                                    checked = dolbyAtmos && dolbyAtmosSupported,
                                    onCheckedChange = AppSettings::setDolbyAtmos,
                                    enabled = dolbyAtmosSupported,
                                    colors = SwitchDefaults.colors(
                                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                                        checkedBorderColor = MaterialTheme.colorScheme.primary,
                                    ),
                                )
                            },
                            onClick = { AppSettings.setDolbyAtmos(!dolbyAtmos) },
                        )
                    }
                }
            }
            val premiumAudioTitle = stringResource(Res.string.youtube_premium_audio)
            row(premiumAudioTitle, "youtube premium", "opus", "256", available = qualityOptions) {
                SettingsRow(
                    icon = Icons.Rounded.WorkspacePremium,
                    title = premiumAudioTitle,
                    subtitle = stringResource(Res.string.youtube_premium_audio_subtitle),
                    trailing = {
                        Switch(
                            checked = youtubePremiumAudio,
                            onCheckedChange = AppSettings::setYoutubePremiumAudio,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setYoutubePremiumAudio(!youtubePremiumAudio) },
                )
            }
        }

        // Its own group rather than rows bolted onto the two above, because a
        // download is not a third kind of connection. The ceilings answer "what
        // does this minute cost"; these answer "what am I keeping, and when may
        // it be fetched" — and those two questions only make sense read
        // together, which is what puts them side by side here.
        if (host.hasDownloads) SearchableSettingsGroup(search, SettingsCategory.STORAGE, header = stringResource(Res.string.downloads)) {
            val downloadQualityTitle = stringResource(Res.string.download_quality)
            row(downloadQualityTitle, "offline", "lossless") {
                SettingsRow(
                    icon = Icons.Rounded.Download,
                    title = downloadQualityTitle,
                    subtitle = stringResource(Res.string.download_quality_subtitle, downloadQuality.perTrack),
                    value = downloadQuality.localizedLabel(),
                    onClick = { pickingDownloadQuality = true },
                )
            }
            // Reads as part of Download quality above it, not as a setting
            // of its own — same treatment as Play animated cover over
            // cellular gets under Animated cover art.
            val downloadWifiOnlyTitle = stringResource(Res.string.download_wifi_only)
            row(downloadWifiOnlyTitle, "wi-fi", "cellular", divided = false) {
                SettingsSubRow(
                    title = downloadWifiOnlyTitle,
                    checked = wifiOnlyDownloads,
                    onCheckedChange = AppSettings::setWifiOnlyDownloads,
                    badge = stringResource(Res.string.blocking).takeIf { wifiOnlyDownloads && metered == true },
                )
            }
            val exportDownloadsTitle = stringResource(Res.string.export_compatible_downloads)
            row(exportDownloadsTitle, "music folder", divided = false, available = host.hasExportDownloads) {
                SettingsSubRow(
                    title = exportDownloadsTitle,
                    checked = exportDownloads,
                    onCheckedChange = AppSettings::setExportDownloads,
                    subtitle = host.exportDownloadsFolder.takeIf { exportDownloads },
                )
            }
        }

        SearchableSettingsGroup(
            search,
            SettingsCategory.PLAYBACK,
            header = stringResource(Res.string.playback),
            footer = stringResource(Res.string.bit_perfect_bypassed_footer).takeIf { bitPerfectReady },
        ) {
            val preferMusicOnlyTitle = stringResource(Res.string.prefer_music_only)
            // Not an engine option: both phones' players decide a music video's picture by it.
            row(preferMusicOnlyTitle, "video", "audio", "music video") {
                SettingsRow(
                    icon = Icons.Rounded.SmartDisplay,
                    title = preferMusicOnlyTitle,
                    subtitle = stringResource(Res.string.prefer_music_only_subtitle),
                    trailing = {
                        Switch(
                            checked = preferMusicOnly,
                            onCheckedChange = AppSettings::setPreferMusicOnly,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setPreferMusicOnly(!preferMusicOnly) },
                )
            }
            val independentVolumeTitle = stringResource(Res.string.independent_volume)
            row(independentVolumeTitle, "volume", "system volume", "media volume") {
                SettingsRow(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    title = independentVolumeTitle,
                    subtitle = stringResource(Res.string.independent_volume_subtitle),
                    trailing = {
                        Switch(
                            checked = independentVolume,
                            onCheckedChange = AppSettings::setIndependentVolume,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setIndependentVolume(!independentVolume) },
                )
            }
            val miniPlayerVideoTitle = stringResource(Res.string.mini_player_video)
            row(miniPlayerVideoTitle, "video", "mini player", "music video", available = host.musicVideoInMiniPlayer) {
                SettingsRow(
                    icon = Icons.Rounded.PictureInPictureAlt,
                    title = miniPlayerVideoTitle,
                    subtitle = stringResource(Res.string.mini_player_video_subtitle),
                    trailing = {
                        Switch(
                            checked = miniPlayerVideo,
                            onCheckedChange = AppSettings::setMiniPlayerVideo,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setMiniPlayerVideo(!miniPlayerVideo) },
                )
            }
            if (outputStatus != null) {
                val outputPrecisionTitle = stringResource(Res.string.output_precision)
                row(outputPrecisionTitle, "pcm", "bit depth", "sample rate", "dac") {
                    SettingsRow(
                        icon = Icons.Rounded.GraphicEq,
                        title = outputPrecisionTitle,
                        subtitle = outputStatus.summary,
                    )
                    SegmentedControl(
                        options = OutputPcmMode.entries.map(OutputPcmMode::label),
                        selectedIndex = OutputPcmMode.entries.indexOf(outputPcmMode),
                        onSelect = { AppSettings.setOutputPcmMode(OutputPcmMode.entries[it]) },
                        modifier = Modifier.padding(start = TEXT_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
                val preferUsbDacTitle = stringResource(Res.string.prefer_usb_dac)
                row(preferUsbDacTitle, "headphone", "output") {
                    SettingsSubRow(
                        title = preferUsbDacTitle,
                        checked = preferUsbDac,
                        onCheckedChange = AppSettings::setPreferUsbDac,
                        badge = stringResource(Res.string.connected).takeIf { outputStatus.isUsb },
                    )
                }
                if (bitPerfect != null) {
                    val bitPerfectTitle = stringResource(Res.string.bit_perfect_output)
                    row(bitPerfectTitle, "usb", "dac", "exclusive", "hi-res", "bitperfect") {
                        // The mode and the device it names can both be long, so they
                        // go under the title rather than beside it.
                        SettingsRow(
                            icon = Icons.Rounded.Usb,
                            title = bitPerfectTitle,
                            subtitleContent = {
                                Column {
                                    Text(
                                        text = bitPerfectSubtitle(bitPerfectMode, bitPerfect),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = bitPerfectMode.localizedLabel(),
                                        modifier = Modifier.padding(top = 2.dp),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            },
                            onClick = { pickingBitPerfect = true },
                        )
                    }
                    // The DAC's own attenuator: the only volume direct USB has, since
                    // nothing upstream may scale a sample.
                    bitPerfect.dacVolume?.let { volume ->
                        val dacVolumeTitle = stringResource(Res.string.dac_volume)
                        row(dacVolumeTitle, "volume", "usb", "dac", divided = false) {
                            SliderRow(
                                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                                title = dacVolumeTitle,
                                subtitle = stringResource(Res.string.dac_volume_subtitle),
                                value = "${oneDecimal(volume.currentDb)} dB",
                                sliderValue = volume.currentDb.toFloat(),
                                onSliderValue = { host.setDacVolumeDb(it.toDouble()) },
                                valueRange = volume.minDb.toFloat()..volume.maxDb.toFloat(),
                                steps = 0,
                            )
                        }
                    }
                    if (bitPerfectMode == BitPerfectMode.USB_DIRECT) {
                        val softwareVolumeTitle = stringResource(Res.string.usb_software_volume)
                        row(softwareVolumeTitle, "volume", "usb", "dac", "software", divided = false) {
                            SettingsSubRow(
                                title = softwareVolumeTitle,
                                subtitle = stringResource(Res.string.usb_software_volume_subtitle),
                                checked = usbSoftwareVolume,
                                onCheckedChange = AppSettings::setUsbSoftwareVolume,
                            )
                        }
                    }
                    // App volume already keeps such a DAC on direct USB; full scale is only the fallback without it.
                    if (bitPerfectMode == BitPerfectMode.USB_DIRECT && !usbSoftwareVolume) {
                        val fixedVolumeTitle = stringResource(Res.string.usb_allow_fixed_volume)
                        row(fixedVolumeTitle, "volume", "usb", "dac", divided = false) {
                            SettingsSubRow(
                                title = fixedVolumeTitle,
                                subtitle = stringResource(Res.string.usb_allow_fixed_volume_subtitle),
                                checked = usbAllowFixedVolume,
                                onCheckedChange = { on ->
                                    if (on) confirmFixedVolume = true else AppSettings.setUsbAllowFixedVolume(false)
                                },
                            )
                        }
                    }
                    if (bitPerfectMode != BitPerfectMode.OFF && bitPerfectMode in bitPerfect.supported) {
                        val convertTitle = stringResource(Res.string.convert_for_limited_dac)
                        row(convertTitle, "convert", "resample", "usb", "dac", "bitperfect", divided = false) {
                            SettingsSubRow(
                                title = convertTitle,
                                subtitle = stringResource(Res.string.convert_for_limited_dac_subtitle),
                                checked = convertForLimitedDac,
                                onCheckedChange = AppSettings::setConvertForLimitedDac,
                            )
                        }
                    }
                }
            }
            val loudnessTitle = stringResource(Res.string.loudness_normalization)
            row(loudnessTitle, "loudness", "volume", "normalize", "replaygain", "lufs", available = engineOptions) {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        title = loudnessTitle,
                        subtitle = stringResource(Res.string.loudness_normalization_subtitle),
                        trailing = {
                            Switch(
                                checked = loudnessNormalization,
                                onCheckedChange = AppSettings::setLoudnessNormalization,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { AppSettings.setLoudnessNormalization(!loudnessNormalization) },
                    )
                }
            }
            val loudnessSpeakerTitle = stringResource(Res.string.loudness_off_on_speaker)
            row(loudnessSpeakerTitle, "loudness", "speaker", "normalize", available = engineOptions) {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsSubRow(
                        title = loudnessSpeakerTitle,
                        checked = loudnessOffOnSpeaker,
                        onCheckedChange = AppSettings::setLoudnessOffOnSpeaker,
                    )
                }
            }
            // Automix decides its own length from each pair of tracks —
            // tempo, key, structure — so it replaces the manual slider rather
            // than needing it set to anything first.
            if (!smartFade) {
                val crossfadeTitle = stringResource(Res.string.crossfade)
                row(crossfadeTitle, "fade", "gapless", available = crossfadeOption) {
                    BypassedByBitPerfect(bitPerfectReady) {
                        SliderRow(
                            icon = Icons.Rounded.Waves,
                            title = crossfadeTitle,
                            subtitle = stringResource(Res.string.crossfade_subtitle),
                            value = if (crossfade == 0) stringResource(Res.string.off) else "${crossfade}s",
                            sliderValue = crossfade.toFloat(),
                            onSliderValue = { AppSettings.setCrossfadeSeconds(it.roundToInt()) },
                            valueRange = 0f..12f,
                            steps = 11,
                        )
                    }
                }
            }
            val automixTitle = stringResource(Res.string.automix)
            row(automixTitle, "crossfade", "smart fade", "mix", available = automixOption) {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = automixTitle,
                        subtitle = if (smartFade) {
                            stringResource(Res.string.automix_enabled_subtitle)
                        } else {
                            stringResource(Res.string.automix_disabled_subtitle)
                        },
                        trailing = {
                            Switch(
                                checked = smartFade,
                                onCheckedChange = AppSettings::setSmartFadeEnabled,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { AppSettings.setSmartFadeEnabled(!smartFade) },
                    )
                }
            }
            val automixPerformanceTitle = stringResource(Res.string.automix_performance)
            row(automixPerformanceTitle, "cpu", "battery", available = automixOption) {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = Icons.Rounded.Tune,
                        title = automixPerformanceTitle,
                        subtitle = stringResource(Res.string.automix_performance_subtitle),
                        value = automixPerformance.localizedLabel(),
                        onClick = { pickingAutomixPerformance = true },
                    )
                }
            }
            val automixModelTitle = stringResource(Res.string.automix_model)
            row(automixModelTitle, "automix", "model", "download", "storage", available = automixOption) {
                ModelRow(automixModelTitle, ModelDownloads.automix) { AppSettings.setSmartFadeEnabled(false) }
            }
            val karaokeModelTitle = stringResource(Res.string.karaoke_model)
            row(karaokeModelTitle, "karaoke", "model", "download", "storage", "vocals") {
                ModelRow(karaokeModelTitle, ModelDownloads.karaoke) {}
            }
            val skipSilenceTitle = stringResource(Res.string.skip_silence)
            row(skipSilenceTitle, "silence") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = Icons.AutoMirrored.Rounded.VolumeOff,
                        title = skipSilenceTitle,
                        // Silence skipping is Media3's own processor, and
                        // `DefaultAudioSink.configure` appends that processor list
                        // only on its 16-bit branch — the float branch gets the
                        // format converter and nothing else. So on a float track
                        // this switch really does nothing, and the row says so
                        // rather than letting someone toggle it and wonder. The
                        // equaliser is unaffected: it runs upstream of that sink.
                        subtitle = if (outputStatus?.isFloat == true) {
                            stringResource(Res.string.skip_silence_float_subtitle)
                        } else {
                            stringResource(Res.string.skip_silence_subtitle)
                        },
                        trailing = {
                            Switch(
                                checked = skipSilence,
                                onCheckedChange = AppSettings::setSkipSilence,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { AppSettings.setSkipSilence(!skipSilence) },
                    )
                }
            }
            val spatialAudioTitle = stringResource(Res.string.spatial_audio)
            row(spatialAudioTitle, "surround", "3d") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = Icons.Rounded.SurroundSound,
                        title = spatialAudioTitle,
                        // Widening a JOC stream would fight the object-based mix
                        // Dolby has already spatialized, so the service holds this
                        // off for the duration of an Atmos track — see
                        // `PlaybackService.applySpatialAudioEnabled`. Said on the
                        // row because the switch stays where the listener left it,
                        // and a switch reading "on" over an effect that is not
                        // running is the same silent lie the equaliser screen used
                        // to tell.
                        subtitle = if (playingDolbyAtmos) {
                            stringResource(Res.string.spatial_audio_atmos_subtitle)
                        } else {
                            stringResource(Res.string.spatial_audio_subtitle)
                        },
                        trailing = {
                            Switch(
                                checked = spatialAudio,
                                onCheckedChange = AppSettings::setSpatialAudio,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { AppSettings.setSpatialAudio(!spatialAudio) },
                    )
                }
            }
            // The switch and the room together, the room only while the
            // switch is on — the player's audio-output sheet carries the same
            // switch for flipping it mid-song, and this is where it is tuned.
            val reverbTitle = stringResource(Res.string.reverb)
            row(reverbTitle, "room", "hall", "plate", "cathedral", "ambience") {
                BypassedByBitPerfect(bitPerfectReady) {
                    SettingsRow(
                        icon = Icons.Rounded.Waves,
                        title = reverbTitle,
                        subtitle = stringResource(Res.string.reverb_subtitle),
                        trailing = {
                            Switch(
                                checked = reverbEnabled,
                                onCheckedChange = AppSettings::setReverbEnabled,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { AppSettings.setReverbEnabled(!reverbEnabled) },
                    )
                    AnimatedVisibility(visible = reverbEnabled) {
                        ReverbControls(
                            settings = reverb,
                            onChange = AppSettings::setReverb,
                            modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                        )
                    }
                }
            }
            // The system panel is not listed here as well. A device with a
            // Dolby or Dirac panel has something Laya cannot reproduce and
            // keeps its row — but one level in, at the foot of the equaliser
            // screen, rather than as a second equaliser entry alongside ours.
            if (onEqualizer != null) {
                val equalizerTitle = stringResource(Res.string.equalizer)
                row(equalizerTitle, "eq", "bass", "treble") {
                    BypassedByBitPerfect(bitPerfectReady) {
                        SettingsRow(
                            icon = Icons.Rounded.Tune,
                            title = equalizerTitle,
                            subtitle = stringResource(Res.string.equalizer_subtitle),
                            onClick = onEqualizer,
                        )
                    }
                }
            }
        }

        SearchableSettingsGroup(search, SettingsCategory.APPEARANCE, header = stringResource(Res.string.appearance)) {
            val themeTitle = stringResource(Res.string.theme)
            row(themeTitle, "dark mode", "light mode") {
                SettingsRow(icon = Icons.Rounded.Brightness4, title = themeTitle)
                SegmentedControl(
                    options = ThemeMode.entries.map { it.localizedLabel() },
                    selectedIndex = ThemeMode.entries.indexOf(theme),
                    onSelect = { AppSettings.setThemeMode(ThemeMode.entries[it]) },
                    modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                )
            }
            val colorBackgroundTitle = stringResource(Res.string.color_background)
            row(colorBackgroundTitle, "ambient", "background", "artwork", "colour", "color") {
                val colorBackground by AppSettings.colorBackground.collectAsStateWithLifecycle()
                SettingsRow(
                    icon = Icons.Rounded.Gradient,
                    title = colorBackgroundTitle,
                    subtitle = stringResource(Res.string.color_background_subtitle),
                    trailing = {
                        Switch(
                            checked = colorBackground,
                            onCheckedChange = AppSettings::setColorBackground,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setColorBackground(!colorBackground) },
                )
            }
            val artworkPageColorsTitle = stringResource(Res.string.artwork_page_colors)
            row(artworkPageColorsTitle, "gradient", "background", "artwork", "album", "playlist") {
                val artworkPageColors by AppSettings.artworkPageColors.collectAsStateWithLifecycle()
                SettingsRow(
                    icon = Icons.Rounded.Palette,
                    title = artworkPageColorsTitle,
                    subtitle = stringResource(Res.string.artwork_page_colors_subtitle),
                    trailing = {
                        Switch(
                            checked = artworkPageColors,
                            onCheckedChange = AppSettings::setArtworkPageColors,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setArtworkPageColors(!artworkPageColors) },
                )
            }
            val splashScreenTitle = stringResource(Res.string.splash_screen)
            row(splashScreenTitle, "splash", "launch", "startup", "logo", "animation") {
                val splashScreen by AppSettings.splashScreen.collectAsStateWithLifecycle()
                SettingsRow(
                    icon = Icons.Rounded.AutoAwesome,
                    title = splashScreenTitle,
                    subtitle = stringResource(Res.string.splash_screen_subtitle),
                    trailing = {
                        Switch(
                            checked = splashScreen,
                            onCheckedChange = AppSettings::setSplashScreen,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setSplashScreen(!splashScreen) },
                )
            }
            val systemFontTitle = stringResource(Res.string.system_font)
            row(systemFontTitle, "font", "typeface", "text") {
                SettingsRow(
                    icon = Icons.Rounded.TextFields,
                    title = systemFontTitle,
                    subtitle = stringResource(Res.string.system_font_subtitle),
                    trailing = {
                        Switch(
                            checked = systemFont,
                            onCheckedChange = AppSettings::setSystemFont,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setSystemFont(!systemFont) },
                )
            }
            val reduceAnimationTitle = stringResource(Res.string.reduce_animation)
            row(reduceAnimationTitle, "motion") {
                SettingsRow(
                    icon = Icons.Rounded.MotionPhotosOff,
                    title = reduceAnimationTitle,
                    subtitle = stringResource(Res.string.reduce_animation_subtitle),
                    trailing = {
                        Switch(
                            checked = reduceAnimation,
                            onCheckedChange = AppSettings::setReduceAnimation,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setReduceAnimation(!reduceAnimation) },
                )
            }
            val reduceDynamicBlurTitle = stringResource(Res.string.reduce_dynamic_blur)
            row(reduceDynamicBlurTitle, "blur", "performance") {
                SettingsRow(
                    icon = Icons.Rounded.BlurOff,
                    title = reduceDynamicBlurTitle,
                    subtitle = stringResource(Res.string.reduce_dynamic_blur_subtitle),
                    trailing = {
                        Switch(
                            checked = reduceDynamicBlur,
                            onCheckedChange = AppSettings::setReduceDynamicBlur,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setReduceDynamicBlur(!reduceDynamicBlur) },
                )
            }
            val squareVideoThumbnailsTitle = stringResource(Res.string.square_video_thumbnails)
            row(squareVideoThumbnailsTitle, "video", "artwork", "playlist") {
                SettingsRow(
                    icon = Icons.Rounded.CropSquare,
                    title = squareVideoThumbnailsTitle,
                    subtitle = stringResource(Res.string.square_video_thumbnails_subtitle),
                    trailing = {
                        Switch(
                            checked = squareVideoThumbnails,
                            onCheckedChange = AppSettings::setSquareVideoThumbnails,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setSquareVideoThumbnails(!squareVideoThumbnails) },
                )
            }
            val liquidGlassTitle = stringResource(Res.string.liquid_glass)
            row(liquidGlassTitle, "glass", "blur", available = host.hasLiquidGlassOption) {
                SettingsRow(
                    icon = Icons.Rounded.AutoAwesome,
                    title = liquidGlassTitle,
                    subtitle = stringResource(
                        if (liquidGlassSupported) {
                            Res.string.liquid_glass_subtitle
                        } else {
                            Res.string.liquid_glass_unavailable
                        },
                    ),
                    enabled = liquidGlassSupported,
                    trailing = {
                        Switch(
                            checked = liquidGlass,
                            onCheckedChange = AppSettings::setLiquidGlass,
                            enabled = liquidGlassSupported,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setLiquidGlass(!liquidGlass) },
                )
            }
            // Left out where the player won't honour it: a window too wide for
            // the player to fill and too narrow to stand a page beside it keeps
            // the sleeve either way. A docked pane is a phone's width, so it does
            // honour it — see [fullBleedArtworkAvailable].
            if (fullBleedArtworkAvailable(windowWidth)) {
                val fullScreenCoverArtTitle = stringResource(Res.string.full_screen_cover_art)
                row(fullScreenCoverArtTitle, "artwork", "player") {
                    SettingsRow(
                        icon = Icons.Rounded.Fullscreen,
                        title = fullScreenCoverArtTitle,
                        subtitle = stringResource(Res.string.full_screen_cover_art_subtitle),
                        trailing = {
                            Switch(
                                checked = fullBleedArtwork,
                                onCheckedChange = AppSettings::setFullBleedArtwork,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { AppSettings.setFullBleedArtwork(!fullBleedArtwork) },
                    )
                }
            }
            val legacyMeshGradientTitle = stringResource(Res.string.legacy_mesh_gradient)
            row(legacyMeshGradientTitle, "background", "player") {
                SettingsRow(
                    icon = Icons.Rounded.Gradient,
                    title = legacyMeshGradientTitle,
                    subtitle = stringResource(Res.string.legacy_mesh_gradient_subtitle),
                    trailing = {
                        Switch(
                            checked = legacyMeshGradient,
                            onCheckedChange = AppSettings::setLegacyMeshGradient,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setLegacyMeshGradient(!legacyMeshGradient) },
                )
            }
            if (onSpotifyCanvasAuth != null) {
                val animatedCoverArtTitle = stringResource(Res.string.animated_cover_art)
                // Carries the keywords of the rows that only appear once it is on,
                // so searching "spotify" with animated covers switched off turns up
                // the switch that brings the Spotify row back rather than nothing.
                row(animatedCoverArtTitle, "canvas", "video", "spotify") {
                    SettingsRow(
                        icon = Icons.Rounded.Animation,
                        title = animatedCoverArtTitle,
                        subtitle = stringResource(Res.string.animated_cover_art_subtitle),
                        trailing = {
                            Switch(
                                checked = animatedCanvas,
                                onCheckedChange = AppSettings::setAnimatedCanvas,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { AppSettings.setAnimatedCanvas(!animatedCanvas) },
                    )
                }
                // Reads as part of the Animated cover art option above it, not
                // as a separate setting. Nothing to narrow while the clip itself
                // is off. Defaults to off: a clip loops for as long as its track
                // plays, so on cellular this is not a one-time video cost but
                // that cost repeated on every loop — see AppSettings.canvasOverCellular.
                if (animatedCanvas) {
                    val coverCellularTitle = stringResource(Res.string.animated_cover_cellular)
                    row(coverCellularTitle, "canvas", "cellular", divided = false) {
                        SettingsSubRow(
                            title = coverCellularTitle,
                            checked = canvasOverCellular,
                            onCheckedChange = AppSettings::setCanvasOverCellular,
                        )
                    }
                    val spotifyCanvasTitle = stringResource(Res.string.integrate_spotify_canvas)
                    row(spotifyCanvasTitle, "spotify", "canvas", divided = false) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onSpotifyCanvasAuth)
                                .padding(start = ROW_INSET, end = ROW_INSET, top = 4.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = spotifyCanvasTitle,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Chevron()
                        }
                    }
                }
            }
            if (onEditSignatureApi != null) {
                val artistSignaturesTitle = stringResource(Res.string.artist_signatures)
                row(artistSignaturesTitle, "signature", "artist", "logo") {
                    SettingsRow(
                        icon = Icons.Rounded.Draw,
                        title = artistSignaturesTitle,
                        subtitle = stringResource(Res.string.artist_signatures_subtitle),
                        trailing = {
                            Switch(
                                checked = signatureApiEnabled,
                                onCheckedChange = AppSettings::setSignatureApiEnabled,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { AppSettings.setSignatureApiEnabled(!signatureApiEnabled) },
                    )
                }
                if (signatureApiEnabled) {
                    val signatureUrlTitle = stringResource(Res.string.artist_signatures_url)
                    row(signatureUrlTitle, "signature", "api", "url", divided = false) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onEditSignatureApi)
                                .padding(start = ROW_INSET, end = ROW_INSET, top = 4.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = signatureApiUrl.ifBlank {
                                        if (AppSettings.defaultSignatureApiUrl.isNotBlank()) {
                                            stringResource(Res.string.artist_signatures_builtin)
                                        } else {
                                            stringResource(Res.string.artist_signatures_unconfigured)
                                        }
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                signatureServerOnline?.let { online ->
                                    Text(
                                        text = stringResource(
                                            if (online) Res.string.artist_signatures_online else Res.string.listen_together_server_offline,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (online) SERVER_ONLINE_GREEN else MaterialTheme.colorScheme.error,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Chevron()
                        }
                    }
                }
            }
            val syncedLyricsTitle = stringResource(Res.string.synced_lyrics)
            // Same reasoning as Animated cover art above: the lyrics source and
            // translation rows are only here while this is on.
            row(syncedLyricsTitle, "lyrics", "translation", "lrclib", "musixmatch") {
                SettingsRow(
                    icon = Icons.AutoMirrored.Rounded.Notes,
                    title = syncedLyricsTitle,
                    subtitle = stringResource(Res.string.synced_lyrics_subtitle),
                    trailing = {
                        Switch(
                            checked = syncedLyrics,
                            onCheckedChange = AppSettings::setSyncedLyrics,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setSyncedLyrics(!syncedLyrics) },
                )
            }
            // Nothing to choose between while the feature is off, and the
            // sources are third-party services being reached on the user's
            // connection — which is the part worth being able to narrow.
            if (syncedLyrics) {
                val lyricsBlurTitle = stringResource(Res.string.blur_unfocused_lyrics)
                row(lyricsBlurTitle, "lyrics", "blur") {
                    SettingsRow(
                        icon = Icons.Rounded.BlurOn,
                        title = lyricsBlurTitle,
                        subtitle = stringResource(Res.string.blur_unfocused_lyrics_subtitle),
                        trailing = {
                            Switch(
                                checked = lyricsBlur,
                                onCheckedChange = AppSettings::setLyricsBlur,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { AppSettings.setLyricsBlur(!lyricsBlur) },
                    )
                }
                if (onLyricsSources != null) {
                    val lyricsSourcesTitle = stringResource(Res.string.lyrics_sources)
                    row(lyricsSourcesTitle, "lyrics", "lrclib", "musixmatch") {
                        SettingsRow(
                            icon = Icons.Rounded.Language,
                            title = lyricsSourcesTitle,
                            subtitle = lyricsSources
                                .sortedBy { it.ordinal }
                                .joinToString(", ") { it.label }
                                .ifEmpty { stringResource(Res.string.no_lyrics_sources_enabled) },
                            trailing = { Chevron() },
                            onClick = onLyricsSources,
                        )
                    }
                }
                if (onTranslationLanguage != null) {
                    val translationLanguageTitle = stringResource(Res.string.translation_language)
                    row(translationLanguageTitle, "lyrics", "translate") {
                        SettingsRow(
                            icon = Icons.Rounded.Translate,
                            title = translationLanguageTitle,
                            subtitle = if (translationLanguage.isBlank()) {
                                stringResource(Res.string.translation_language_subtitle)
                            } else {
                                translationLanguageName(translationLanguage, appLanguageTag())
                            },
                            trailing = { Chevron() },
                            onClick = onTranslationLanguage,
                        )
                    }
                }
            }
        }

        // The Home dials, ported from Melo (GPL-3.0) along with their settings:
        // everything past the first switch shapes the Speed Dial, so it goes
        // with it while the dial is off.
        val homeSpeedDial by AppSettings.homeSpeedDial.collectAsStateWithLifecycle()
        val homeArtistDial by AppSettings.homeArtistDial.collectAsStateWithLifecycle()
        val homeLuckyTile by AppSettings.homeLuckyTile.collectAsStateWithLifecycle()
        val homeDialSource by AppSettings.homeDialSource.collectAsStateWithLifecycle()
        val homeDialRows by AppSettings.homeDialRows.collectAsStateWithLifecycle()
        val homeDialTileStyle by AppSettings.homeDialTileStyle.collectAsStateWithLifecycle()
        val homeDialLabels by AppSettings.homeDialLabels.collectAsStateWithLifecycle()
        val homeDialNewReleaseTags by AppSettings.homeDialNewReleaseTags.collectAsStateWithLifecycle()
        val hiddenFromDial by AppSettings.hiddenFromDial.collectAsStateWithLifecycle()
        SearchableSettingsGroup(search, SettingsCategory.HOME, header = stringResource(Res.string.settings_home)) {
            val speedDialTitle = stringResource(Res.string.settings_home_speed_dial)
            // Carries the keywords of the rows that only appear once it is on.
            row(speedDialTitle, "tiles", "pins", "artists", "lucky", "random", "dice") {
                SettingsRow(
                    icon = Icons.Rounded.Apps,
                    title = speedDialTitle,
                    subtitle = stringResource(Res.string.settings_home_speed_dial_subtitle),
                    trailing = {
                        Switch(
                            checked = homeSpeedDial,
                            onCheckedChange = AppSettings::setHomeSpeedDial,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setHomeSpeedDial(!homeSpeedDial) },
                )
            }
            if (homeSpeedDial) {
                val artistDialTitle = stringResource(Res.string.settings_home_artist_dial)
                row(artistDialTitle, "artists", divided = false) {
                    SettingsSubRow(
                        title = artistDialTitle,
                        checked = homeArtistDial,
                        onCheckedChange = AppSettings::setHomeArtistDial,
                    )
                }
                val luckyTileTitle = stringResource(Res.string.settings_home_lucky_tile)
                row(luckyTileTitle, "lucky", "random", "dice", "shuffle", divided = false) {
                    SettingsSubRow(
                        title = luckyTileTitle,
                        checked = homeLuckyTile,
                        onCheckedChange = AppSettings::setHomeLuckyTile,
                    )
                }
                val dialSourceTitle = stringResource(Res.string.settings_home_dial_source)
                row(dialSourceTitle, "youtube", "history", "tiles") {
                    SettingsRow(icon = Icons.Rounded.History, title = dialSourceTitle)
                    SegmentedControl(
                        options = listOf(
                            stringResource(Res.string.settings_home_dial_source_youtube),
                            stringResource(Res.string.settings_home_dial_source_history),
                        ),
                        selectedIndex = HomeDialSource.entries.indexOf(homeDialSource),
                        onSelect = { AppSettings.setHomeDialSource(HomeDialSource.entries[it]) },
                        modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
                val dialRowsTitle = stringResource(Res.string.settings_home_dial_rows)
                row(dialRowsTitle, "rows", "grid", "size") {
                    val rowChoices = AppSettings.HOME_DIAL_ROWS.toList()
                    SettingsRow(icon = Icons.Rounded.GridView, title = dialRowsTitle)
                    SegmentedControl(
                        options = rowChoices.map { stringResource(Res.string.settings_home_dial_grid, it) },
                        selectedIndex = rowChoices.indexOf(homeDialRows),
                        onSelect = { AppSettings.setHomeDialRows(rowChoices[it]) },
                        modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
                val tileStyleTitle = stringResource(Res.string.settings_home_dial_tile_style)
                row(tileStyleTitle, "edge", "glass", "plain", "rim", "tiles") {
                    SettingsRow(icon = Icons.Rounded.BlurOn, title = tileStyleTitle)
                    SegmentedControl(
                        options = listOf(
                            stringResource(Res.string.settings_home_dial_tile_style_plain),
                            stringResource(Res.string.settings_home_dial_tile_style_edge),
                            stringResource(Res.string.settings_home_dial_tile_style_glass),
                        ),
                        selectedIndex = HomeDialTileStyle.entries.indexOf(homeDialTileStyle),
                        onSelect = { AppSettings.setHomeDialTileStyle(HomeDialTileStyle.entries[it]) },
                        modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                    )
                }
                val dialLabelsTitle = stringResource(Res.string.settings_home_dial_labels)
                row(dialLabelsTitle, "titles", "labels", divided = false) {
                    SettingsSubRow(
                        title = dialLabelsTitle,
                        checked = homeDialLabels,
                        onCheckedChange = AppSettings::setHomeDialLabels,
                    )
                }
                val dialNewTagsTitle = stringResource(Res.string.settings_home_dial_new_tags)
                row(dialNewTagsTitle, "new", "releases", "tag", divided = false) {
                    SettingsSubRow(
                        title = dialNewTagsTitle,
                        checked = homeDialNewReleaseTags,
                        onCheckedChange = AppSettings::setHomeDialNewReleaseTags,
                    )
                }
                if (hiddenFromDial.isNotEmpty()) {
                    val restoreTilesTitle = stringResource(Res.string.settings_home_restore_tiles, hiddenFromDial.size)
                    row(restoreTilesTitle, "restore", "removed", "hidden", "tiles") {
                        SettingsRow(
                            icon = Icons.Rounded.Restore,
                            title = restoreTilesTitle,
                            onClick = { hiddenFromDial.forEach { AppSettings.setHiddenFromDial(it, false) } },
                        )
                    }
                }
            }
        }

        val navPreview by AppSettings.navPreview.collectAsStateWithLifecycle()
        val navExplore by AppSettings.navExplore.collectAsStateWithLifecycle()
        val navRadio by AppSettings.navRadio.collectAsStateWithLifecycle()
        val navLabels by AppSettings.navLabels.collectAsStateWithLifecycle()
        val navBarSize by AppSettings.navBarSize.collectAsStateWithLifecycle()
        SearchableSettingsGroup(search, SettingsCategory.APPEARANCE, header = stringResource(Res.string.settings_nav_bar)) {
            // Home, Library and Search always stay; these three can come and go.
            listOf(
                Triple(Res.string.preview, navPreview, AppSettings::setNavPreview) to Icons.Rounded.Slideshow,
                Triple(Res.string.explore, navExplore, AppSettings::setNavExplore) to Icons.Rounded.Explore,
                Triple(Res.string.radio, navRadio, AppSettings::setNavRadio) to Icons.Rounded.Radio,
            ).forEach { (entry, icon) ->
                val (label, shown, set) = entry
                val title = stringResource(label)
                row(title, "navigation", "bar", "tabs", "hide", "show") {
                    SettingsRow(
                        icon = icon,
                        title = title,
                        subtitle = if (label == Res.string.preview) stringResource(Res.string.settings_nav_preview_subtitle) else null,
                        trailing = {
                            Switch(
                                checked = shown,
                                onCheckedChange = set,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { set(!shown) },
                    )
                }
            }
            val navLabelsTitle = stringResource(Res.string.settings_nav_labels)
            row(navLabelsTitle, "navigation", "bar", "text", "icons", "names") {
                SettingsRow(
                    icon = Icons.Rounded.Title,
                    title = navLabelsTitle,
                    subtitle = stringResource(Res.string.settings_nav_labels_subtitle),
                    trailing = {
                        Switch(
                            checked = navLabels,
                            onCheckedChange = AppSettings::setNavLabels,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setNavLabels(!navLabels) },
                )
            }
            // Only the glass bar folds: the plain one is two bars, stacked.
            val navBarFolds = liquidGlassSupported && (liquidGlass || !host.hasLiquidGlassOption)
            val navSizeTitle = stringResource(Res.string.settings_nav_size)
            row(navSizeTitle, "navigation", "bar", "shrink", "expand", "compact", "scroll", available = navBarFolds) {
                SettingsRow(
                    icon = Icons.Rounded.UnfoldLess,
                    title = navSizeTitle,
                    subtitle = stringResource(
                        when (navBarSize) {
                            NavBarSize.AUTO -> Res.string.settings_nav_size_auto_subtitle
                            NavBarSize.EXPANDED -> Res.string.settings_nav_size_expanded_subtitle
                            NavBarSize.SHRUNK -> Res.string.settings_nav_size_shrunk_subtitle
                        },
                    ),
                )
                SegmentedControl(
                    options = listOf(
                        stringResource(Res.string.video_quality_auto),
                        stringResource(Res.string.settings_nav_size_expanded),
                        stringResource(Res.string.settings_nav_size_shrunk),
                    ),
                    selectedIndex = navBarSize.ordinal,
                    onSelect = { AppSettings.setNavBarSize(NavBarSize.entries[it]) },
                    modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
                )
            }
            row(stringResource(Res.string.settings_nav_bar), "navigation", "bar", "preview", divided = false) {
                NavBarPreview(
                    showLabels = navLabels,
                    size = navBarSize,
                    canShrink = navBarFolds,
                    showPreview = navPreview,
                    showExplore = navExplore,
                    showRadio = navRadio,
                    modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, top = 4.dp, bottom = 14.dp),
                )
            }
        }

        if (refreshRates != null) SearchableSettingsGroup(search, SettingsCategory.GENERAL, header = stringResource(Res.string.performance)) {
            val highPerformanceModeTitle = stringResource(Res.string.high_performance_mode)
            row(highPerformanceModeTitle, "frame rate", "refresh rate", "hz", "battery", "smooth") {
                SettingsRow(
                    icon = LayaIcons.Performance,
                    title = highPerformanceModeTitle,
                    subtitle = if (highPerformanceMode) {
                        stringResource(Res.string.high_performance_active, selectedPerformanceRefreshRate)
                    } else {
                        stringResource(Res.string.high_performance_subtitle)
                    },
                    trailing = {
                        Switch(
                            checked = highPerformanceMode,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    showPerformanceWarning = true
                                } else {
                                    AppSettings.setHighPerformanceMode(false)
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = {
                        if (highPerformanceMode) {
                            AppSettings.setHighPerformanceMode(false)
                        } else {
                            showPerformanceWarning = true
                        }
                    },
                )
            }
            if (highPerformanceMode) {
                val refreshRateTitle = stringResource(Res.string.refresh_rate)
                row(refreshRateTitle, "hz", "frame rate") {
                    SettingsRow(
                        icon = LayaIcons.FrameRate,
                        title = refreshRateTitle,
                    )
                    SegmentedControl(
                        options = refreshRates.supported.map { "$it Hz" },
                        selectedIndex = refreshRates.supported.indexOf(selectedPerformanceRefreshRate),
                        onSelect = { index ->
                            AppSettings.setPerformanceRefreshRate(refreshRates.supported[index])
                        },
                        modifier = Modifier.padding(
                            start = TEXT_INSET,
                            end = ROW_INSET,
                            bottom = 14.dp,
                        ),
                    )
                }
            }
        }

        if (localMusicFolder != null) SearchableSettingsGroup(search, SettingsCategory.STORAGE, header = stringResource(Res.string.local_music)) {
            val localMusicFolderTitle = stringResource(Res.string.local_music_folder)
            row(localMusicFolderTitle, "folder", "offline", "files") {
                SettingsRow(
                    icon = Icons.Rounded.Folder,
                    title = localMusicFolderTitle,
                    subtitle = localMusicFolder.label ?: localMusicFolder.unsetLabel ?: stringResource(Res.string.all_audio_folders),
                    onClick = localMusicFolder.pick,
                )
            }
            if (localMusicFolderUri.isNotBlank()) {
                val useAllAudioFoldersTitle = localMusicFolder.clearTitle ?: stringResource(Res.string.use_all_audio_folders)
                row(useAllAudioFoldersTitle, "folder") {
                    SettingsRow(
                        icon = Icons.Rounded.LibraryMusic,
                        title = useAllAudioFoldersTitle,
                        subtitle = localMusicFolder.clearSubtitle ?: stringResource(Res.string.use_all_audio_folders_subtitle),
                        onClick = localMusicFolder.clear ?: { AppSettings.setLocalMusicFolderUri("") },
                    )
                }
            }
            val filterNonMusicAudioTitle = stringResource(Res.string.filter_non_music_audio)
            row(filterNonMusicAudioTitle, "podcast", "recording") {
                SettingsRow(
                    icon = Icons.Rounded.FilterAlt,
                    title = filterNonMusicAudioTitle,
                    subtitle = stringResource(Res.string.filter_non_music_audio_subtitle),
                    trailing = {
                        Switch(
                            checked = filterNonMusicAudio,
                            onCheckedChange = AppSettings::setFilterNonMusicAudio,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setFilterNonMusicAudio(!filterNonMusicAudio) },
                )
            }
        }

        val cacheUnlimited = cacheLimitBytes == AppSettings.UNLIMITED_CACHE_LIMIT_BYTES
        // The slider's last stop, one step past the largest fixed size, is
        // "Unlimited" — see [AppSettings.setAudioCacheLimitBytes].
        val cacheLimitMb = if (cacheUnlimited) CACHE_UNLIMITED_STOP_MB else (cacheLimitBytes / (1024 * 1024)).toInt()
        val unlimitedLabel = stringResource(Res.string.song_cache_unlimited)
        val cacheLimitLabel = if (cacheUnlimited) unlimitedLabel else formatCacheSize(cacheLimitMb)
        if (host.hasSongCache) SearchableSettingsGroup(search, SettingsCategory.STORAGE, header = stringResource(Res.string.storage)) {
            val showCacheFolderTitle = stringResource(Res.string.show_cache_folder)
            if (host.hasCacheFolder) row(showCacheFolderTitle, "cache", "cached songs", "library", "folder") {
                SettingsRow(
                    icon = Icons.Rounded.Cached,
                    title = showCacheFolderTitle,
                    subtitle = stringResource(Res.string.show_cache_folder_subtitle),
                    trailing = {
                        Switch(
                            checked = showCacheFolder,
                            onCheckedChange = AppSettings::setShowCacheFolder,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setShowCacheFolder(!showCacheFolder) },
                )
            }
            val songCacheLimitTitle = stringResource(Res.string.song_cache_limit)
            row(songCacheLimitTitle, "cache", "space", "unlimited") {
                SliderRow(
                    icon = Icons.Rounded.Storage,
                    title = songCacheLimitTitle,
                    subtitle = when {
                        cacheUnlimited -> stringResource(Res.string.song_cache_unlimited_subtitle)
                        cacheLimitMb > CACHE_WARNING_MB ->
                            stringResource(Res.string.song_cache_large_subtitle, cacheLimitLabel)
                        else -> stringResource(Res.string.song_cache_limit_subtitle)
                    },
                    value = cacheLimitLabel,
                    sliderValue = cacheLimitMb.toFloat(),
                    onSliderValue = {
                        AppSettings.setAudioCacheLimitBytes(it.roundToInt().toLong() * 1024 * 1024)
                    },
                    valueRange = (AppSettings.DEFAULT_CACHE_LIMIT_BYTES / (1024 * 1024)).toFloat()..
                        CACHE_UNLIMITED_STOP_MB.toFloat(),
                    steps = 19,
                )
            }
            val clearSongCacheTitle = stringResource(Res.string.clear_song_cache)
            row(clearSongCacheTitle, "cache", "free space") {
                SettingsRow(
                    icon = Icons.Rounded.DeleteSweep,
                    title = clearSongCacheTitle,
                    subtitle = stringResource(Res.string.clear_song_cache_subtitle),
                    onClick = { confirmClearSongCache = true },
                )
            }
            val clearImageCacheTitle = stringResource(Res.string.clear_image_cache)
            row(clearImageCacheTitle, "cache", "artwork", "free space") {
                SettingsRow(
                    icon = Icons.Rounded.DeleteSweep,
                    title = clearImageCacheTitle,
                    subtitle = stringResource(Res.string.clear_image_cache_subtitle),
                    onClick = host::clearImageCache,
                )
            }
            val clearAllCacheTitle = stringResource(Res.string.clear_all_cache)
            row(clearAllCacheTitle, "cache", "video", "audio", "storage", "free space") {
                SettingsRow(
                    icon = Icons.Rounded.DeleteSweep,
                    title = clearAllCacheTitle,
                    subtitle = stringResource(Res.string.clear_all_cache_subtitle),
                    onClick = { confirmClearAllCache = true },
                )
            }
        }

        // Only in a build that carries the watch app — see app/build.gradle.kts.
        if (onWearOs != null) {
            SearchableSettingsGroup(search, SettingsCategory.GENERAL) {
                row(stringResource(Res.string.wear_os_section), "watch", "wear os", "galaxy watch", "pixel watch", "install") {
                    host.WearOsRow(onClick = onWearOs)
                }
            }
        }

        SearchableSettingsGroup(search, SettingsCategory.YOUR_DATA, header = stringResource(Res.string.your_data)) {
            if (onOpenReplay != null) {
                val replayTitle = stringResource(Res.string.replay)
                row(replayTitle, "stats", "history", "wrapped") {
                    SettingsRow(
                        icon = Icons.Rounded.BarChart,
                        title = replayTitle,
                        subtitle = stringResource(Res.string.replay_subtitle),
                        onClick = onOpenReplay,
                    )
                }
                val workOutGenresTitle = stringResource(Res.string.work_out_genres)
                row(workOutGenresTitle, "genre", "replay") {
                    SettingsRow(
                        icon = Icons.Rounded.LocalOffer,
                        title = workOutGenresTitle,
                        subtitle = if (replayGenres) {
                            stringResource(Res.string.replay_genres_enabled_subtitle)
                        } else {
                            stringResource(Res.string.replay_genres_disabled_subtitle)
                        },
                        trailing = {
                            Switch(
                                checked = replayGenres,
                                onCheckedChange = AppSettings::setReplayGenres,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { AppSettings.setReplayGenres(!replayGenres) },
                    )
                }
            }
            if (backup != null) {
                val exportDataTitle = stringResource(Res.string.export_data)
                row(exportDataTitle, "backup") {
                    SettingsRow(
                        icon = Icons.Rounded.FileUpload,
                        title = exportDataTitle,
                        subtitle = exportStatus ?: stringResource(Res.string.export_data_subtitle),
                        onClick = backup.export,
                    )
                }
                val importDataTitle = stringResource(Res.string.import_data)
                row(importDataTitle, "backup", "restore") {
                    SettingsRow(
                        icon = Icons.Rounded.FileDownload,
                        title = importDataTitle,
                        subtitle = importStatus ?: stringResource(Res.string.import_data_subtitle),
                        onClick = { confirmImport = true },
                    )
                }
            }
        }

        // No footer: it only restated the stop-on-close row's own subtitle,
        // which sits four rows above it and says the same thing in fewer words.
        SearchableSettingsGroup(search, SettingsCategory.GENERAL, header = stringResource(Res.string.miscellaneous)) {
            val playNextOnSwipeTitle = stringResource(Res.string.play_next_on_swipe)
            row(playNextOnSwipeTitle, "swipe", "queue") {
                SettingsRow(
                    icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                    title = playNextOnSwipeTitle,
                    subtitle = if (swipeToPlayNext) {
                        stringResource(Res.string.swipe_plays_next)
                    } else {
                        stringResource(Res.string.swipe_adds_to_queue)
                    },
                    trailing = {
                        Switch(
                            checked = swipeToPlayNext,
                            onCheckedChange = AppSettings::setSwipeToPlayNext,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setSwipeToPlayNext(!swipeToPlayNext) },
                )
            }
            val hideAiSongsTitle = stringResource(Res.string.hide_ai_songs)
            row(hideAiSongsTitle, "ai", "generated", "slop", "filter") {
                SettingsRow(
                    icon = Icons.Rounded.SmartToy,
                    title = hideAiSongsTitle,
                    subtitle = stringResource(Res.string.hide_ai_songs_subtitle),
                    trailing = {
                        Switch(
                            checked = hideAiSongs,
                            onCheckedChange = AppSettings::setHideAiSongs,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setHideAiSongs(!hideAiSongs) },
                )
            }
            val dontRepeatSongsTitle = stringResource(Res.string.dont_repeat_songs)
            row(dontRepeatSongsTitle, "radio", "suggestions", available = engineOptions) {
                SettingsRow(
                    icon = Icons.Rounded.History,
                    title = dontRepeatSongsTitle,
                    subtitle = stringResource(Res.string.dont_repeat_songs_subtitle),
                    trailing = {
                        Switch(
                            checked = dontRepeatSuggestions,
                            onCheckedChange = AppSettings::setDontRepeatSuggestions,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setDontRepeatSuggestions(!dontRepeatSuggestions) },
                )
            }
            if (host.hasBackgroundService) {
                val stopMusicOnCloseTitle = stringResource(Res.string.stop_music_on_close)
                row(stopMusicOnCloseTitle, "notification", "background") {
                    SettingsRow(
                        icon = Icons.Rounded.MusicOff,
                        title = stopMusicOnCloseTitle,
                        subtitle = stringResource(Res.string.stop_music_on_close_subtitle),
                        trailing = {
                            Switch(
                                checked = stopOnTaskRemoved,
                                onCheckedChange = AppSettings::setStopOnTaskRemoved,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        },
                        onClick = { AppSettings.setStopOnTaskRemoved(!stopOnTaskRemoved) },
                    )
                }
            }
            val hideVolumeBarTitle = stringResource(Res.string.hide_volume_bar)
            row(hideVolumeBarTitle, "volume", "player") {
                SettingsRow(
                    icon = Icons.AutoMirrored.Rounded.VolumeOff,
                    title = hideVolumeBarTitle,
                    subtitle = stringResource(Res.string.hide_volume_bar_subtitle),
                    trailing = {
                        Switch(
                            checked = hideVolumeBar,
                            onCheckedChange = AppSettings::setHideVolumeBar,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setHideVolumeBar(!hideVolumeBar) },
                )
            }
            val hideStatusBarTitle = stringResource(Res.string.hide_status_bar_in_player)
            row(hideStatusBarTitle, "status bar", "immersive", "fullscreen", "player", available = engineOptions) {
                SettingsRow(
                    icon = Icons.Rounded.WebAssetOff,
                    title = hideStatusBarTitle,
                    subtitle = stringResource(Res.string.hide_status_bar_in_player_subtitle),
                    trailing = {
                        Switch(
                            checked = hideStatusBarInPlayer,
                            onCheckedChange = AppSettings::setHideStatusBarInPlayer,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setHideStatusBarInPlayer(!hideStatusBarInPlayer) },
                )
            }
            val showQueueHistoryTitle = stringResource(Res.string.show_queue_history)
            row(showQueueHistoryTitle, "player", "queue", "history", "previously played") {
                SettingsRow(
                    icon = Icons.Rounded.History,
                    title = showQueueHistoryTitle,
                    subtitle = stringResource(Res.string.show_queue_history_subtitle),
                    trailing = {
                        Switch(
                            checked = showQueueHistory,
                            onCheckedChange = AppSettings::setShowQueueHistory,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setShowQueueHistory(!showQueueHistory) },
                )
            }
            val hideSongStatusTitle = stringResource(Res.string.hide_song_status)
            row(hideSongStatusTitle, "player", "playing from", "played by") {
                SettingsRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = hideSongStatusTitle,
                    subtitle = stringResource(Res.string.hide_song_status_subtitle),
                    trailing = {
                        Switch(
                            checked = hideSongStatus,
                            onCheckedChange = AppSettings::setHideSongStatus,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setHideSongStatus(!hideSongStatus) },
                )
            }
        }

        if (onAppLanguage != null) SearchableSettingsGroup(search, SettingsCategory.GENERAL, header = stringResource(Res.string.language)) {
            val appLanguageTitle = stringResource(Res.string.app_language)
            row(appLanguageTitle, "locale", "translate") {
                SettingsRow(
                    icon = Icons.Rounded.Language,
                    title = appLanguageTitle,
                    subtitle = host.appLanguageName(),
                    onClick = onAppLanguage,
                )
            }
        }

        SearchableSettingsGroup(search, SettingsCategory.ADVANCED, header = stringResource(Res.string.advanced_options)) {
            val smartAlignmentTitle = stringResource(Res.string.smart_version_alignment)
            row(smartAlignmentTitle, "alignment", "sync", "waveform", "video", "audio", "skit", "intro", available = engineOptions) {
                SettingsRow(
                    icon = Icons.Rounded.GraphicEq,
                    title = smartAlignmentTitle,
                    subtitle = stringResource(Res.string.smart_version_alignment_subtitle),
                    trailing = {
                        Switch(
                            checked = smartVersionAlignment,
                            onCheckedChange = AppSettings::setSmartVersionAlignment,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setSmartVersionAlignment(!smartVersionAlignment) },
                )
            }
            val bestPartTitle = stringResource(Res.string.show_best_part)
            row(bestPartTitle, "best part", "chorus", "skip", "replayed", "highlight") {
                SettingsRow(
                    icon = Icons.Rounded.MusicNote,
                    title = bestPartTitle,
                    subtitle = stringResource(Res.string.show_best_part_subtitle),
                    trailing = {
                        Switch(
                            checked = bestPart,
                            onCheckedChange = AppSettings::setShowBestPart,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setShowBestPart(!bestPart) },
                )
            }
            val showNerdStatsTitle = stringResource(Res.string.show_nerd_stats)
            row(showNerdStatsTitle, "debug", "bitrate", "codec") {
                SettingsRow(
                    icon = Icons.Rounded.BarChart,
                    title = showNerdStatsTitle,
                    subtitle = stringResource(Res.string.show_nerd_stats_subtitle),
                    trailing = {
                        Switch(
                            checked = nerdStats,
                            onCheckedChange = AppSettings::setShowNerdStats,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                checkedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    },
                    onClick = { AppSettings.setShowNerdStats(!nerdStats) },
                )
            }
            host.connectRow?.let { connectRow ->
                // A product name, the same in every language.
                row("Laya Connect", "connect", "devices", "tv", "speaker", "wi-fi", "network", "pair") { connectRow() }
            }
            host.lockScreenRow?.let { lockScreenRow ->
                val lockScreenTitle = stringResource(Res.string.lock_screen_player)
                row(lockScreenTitle, "lock screen", "lockscreen", "lyrics", "keyguard", "album art") { lockScreenRow() }
            }
            host.appIconRow?.let { appIconRow ->
                val appIconTitle = stringResource(Res.string.app_icon)
                row(appIconTitle, "icon", "launcher", "logo") { appIconRow() }
            }
            host.supportedLinksRow?.let { linksRow ->
                val linksTitle = stringResource(Res.string.open_supported_links)
                row(linksTitle, "links", "open by default", "youtube", "spotify", "share") { linksRow() }
            }
        }

        // Read after every group above has had its turn at the query, which is
        // what makes this an accurate "nothing here" rather than a guess.
        if (search.searching && !search.anyMatch) {
            MessageState(stringResource(Res.string.settings_search_empty, searchQuery))
        }

        // The version line is the page's colophon, not a setting: it belongs to
        // the whole list, so it goes when the list is narrowed to a few rows.
        if (searchQuery.isBlank()) {
        Text(
            text = buildAnnotatedString {
                append("laya $version  ")
                val linkStyles = TextLinkStyles(
                    style = SpanStyle(
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline,
                    ),
                )
                withLink(LinkAnnotation.Url("https://github.com/impin2rex/Laya", linkStyles)) {
                    append("GitHub")
                }
                append("  ")
                withLink(LinkAnnotation.Url("https://github.com/impin2rex", linkStyles)) {
                    append("Developer")
                }
                append("  ")
                withLink(LinkAnnotation.Url("https://www.reddit.com/r/LayaMusic", linkStyles)) {
                    append("Reddit")
                }
                append("\n~YouTube Music, Spotify & Listen Together Backend")
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 24.dp, bottom = 8.dp),
        )
        }
    }

    picking?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { picking = null },
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            QualitySheet(
                target = target,
                selected = when (target) {
                    QualityTarget.WIFI -> wifiQuality
                    QualityTarget.CELLULAR -> cellularQuality
                },
                // Writes the one ceiling that was being edited and nothing
                // else. There used to be a `SourceRegistry.applyQualityPreset`
                // call here that flipped the module and JioSaavn switches to
                // match — which meant budgeting *mobile data* switched those
                // sources off while sitting on Wi-Fi, and coming back to Wi-Fi
                // never switched them on again. Which sources a rung consults
                // is now read per stream off the connection in force; see
                // [AudioQuality.permits].
                onSelect = { quality ->
                    when (target) {
                        QualityTarget.WIFI -> AppSettings.setAudioQualityWifi(quality)
                        QualityTarget.CELLULAR -> AppSettings.setAudioQualityCellular(quality)
                    }
                    picking = null
                },
            )
        }
    }

    if (pickingDownloadQuality) {
        ModalBottomSheet(
            onDismissRequest = { pickingDownloadQuality = false },
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            DownloadQualitySheet(
                selected = downloadQuality,
                onSelect = { quality ->
                    AppSettings.setDownloadQuality(quality)
                    pickingDownloadQuality = false
                },
            )
        }
    }

    if (pickingBitPerfect && bitPerfect != null) {
        ModalBottomSheet(
            onDismissRequest = { pickingBitPerfect = false },
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            BitPerfectSheet(
                selected = bitPerfectMode,
                supported = bitPerfect.supported,
                onSelect = { mode ->
                    pickingBitPerfect = false
                    // Leaving the mode needs no warning; entering it hands
                    // volume to the DAC, at full scale.
                    if (mode == BitPerfectMode.OFF) AppSettings.setBitPerfectMode(mode) else confirmBitPerfect = mode
                },
            )
        }
    }

    confirmBitPerfect?.let { mode ->
        AlertDialog(
            onDismissRequest = { confirmBitPerfect = null },
            title = { Text(stringResource(Res.string.bit_perfect_confirm_title)) },
            text = { Text(stringResource(Res.string.bit_perfect_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    AppSettings.setBitPerfectMode(mode)
                    confirmBitPerfect = null
                }) { Text(stringResource(Res.string.enable)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmBitPerfect = null }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }

    if (confirmFixedVolume) {
        AlertDialog(
            onDismissRequest = { confirmFixedVolume = false },
            title = { Text(stringResource(Res.string.usb_allow_fixed_volume_confirm_title)) },
            text = { Text(stringResource(Res.string.usb_allow_fixed_volume_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    AppSettings.setUsbAllowFixedVolume(true)
                    confirmFixedVolume = false
                }) { Text(stringResource(Res.string.enable)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmFixedVolume = false }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }

    if (pickingAutomixPerformance) {
        ModalBottomSheet(
            onDismissRequest = { pickingAutomixPerformance = false },
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            AutomixPerformanceSheet(
                selected = automixPerformance,
                onSelect = { mode ->
                    AppSettings.setAutomixPerformanceMode(mode)
                    pickingAutomixPerformance = false
                },
            )
        }
    }

    // Everything in the Cached songs folder goes with it, so say so first.
    if (confirmClearSongCache) {
        AlertDialog(
            onDismissRequest = { confirmClearSongCache = false },
            title = { Text(stringResource(Res.string.clear_song_cache_title)) },
            text = { Text(stringResource(Res.string.clear_song_cache_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearSongCache = false
                    host.clearSongCache()
                }) {
                    Text(stringResource(Res.string.clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearSongCache = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }

    if (confirmClearAllCache) {
        AlertDialog(
            onDismissRequest = { confirmClearAllCache = false },
            title = { Text(stringResource(Res.string.clear_all_cache_title)) },
            text = { Text(stringResource(Res.string.clear_all_cache_warning)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearAllCache = false
                    host.clearAllCache()
                }) {
                    Text(stringResource(Res.string.clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAllCache = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }

    // Asked before the picker opens rather than after a file is chosen: the
    // thing being confirmed is that this device's own history is about to be
    // thrown away, and that is true whichever file gets picked.
    if (confirmImport) {
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            title = { Text(stringResource(Res.string.import_backup_title)) },
            text = {
                Text(stringResource(Res.string.import_backup_warning))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmImport = false
                    backup?.import()
                }) {
                    Text(stringResource(Res.string.choose_file))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmImport = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }

    if (showPerformanceWarning) {
        AlertDialog(
            onDismissRequest = { showPerformanceWarning = false },
            title = { Text(stringResource(Res.string.high_performance_before_enabling)) },
            text = { Text(stringResource(Res.string.high_performance_battery_warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPerformanceWarning = false
                        refreshRates?.openBatterySettings?.invoke()
                    },
                ) {
                    Text(stringResource(Res.string.open_battery_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPerformanceWarning = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }

    if (showPerformanceConfirmation) {
        AlertDialog(
            onDismissRequest = { showPerformanceConfirmation = false },
            title = { Text(stringResource(Res.string.enable_high_performance_title)) },
            text = { Text(stringResource(Res.string.enable_high_performance_confirmation)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPerformanceConfirmation = false
                        AppSettings.setHighPerformanceMode(true)
                    },
                ) {
                    Text(stringResource(Res.string.enable))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPerformanceConfirmation = false }) {
                    Text(stringResource(Res.string.not_yet))
                }
            },
        )
    }
}

/** Which ceiling the open picker is editing. */
private enum class QualityTarget(val icon: ImageVector) {
    WIFI(Icons.Rounded.Wifi),
    CELLULAR(Icons.Rounded.SignalCellularAlt),
}

@Composable
private fun QualityTarget.localizedTitle(): String = stringResource(
    if (this == QualityTarget.WIFI) Res.string.wifi else Res.string.mobile_data,
)

@Composable
private fun AudioQuality.localizedLabel(): String = stringResource(
    when (this) {
        AudioQuality.LOW -> Res.string.low
        AudioQuality.MEDIUM -> Res.string.medium
        AudioQuality.HIGH -> Res.string.high
        AudioQuality.LOSSLESS -> Res.string.lossless
    },
)

@Composable
private fun DownloadQuality.localizedLabel(): String = stringResource(
    when (this) {
        DownloadQuality.STANDARD -> Res.string.standard
        DownloadQuality.HIGH -> Res.string.high
        DownloadQuality.LOSSLESS -> Res.string.lossless
    },
)

@Composable
private fun ThemeMode.localizedLabel(): String = stringResource(
    when (this) {
        ThemeMode.SYSTEM -> Res.string.system
        ThemeMode.LIGHT -> Res.string.light
        ThemeMode.DARK -> Res.string.dark
    },
)

@Composable
private fun AutomixPerformanceMode.localizedLabel(): String = stringResource(
    when (this) {
        AutomixPerformanceMode.EFFICIENT -> Res.string.automix_mode_efficient
        AutomixPerformanceMode.BALANCED -> Res.string.automix_mode_balanced
        AutomixPerformanceMode.PERFORMANCE -> Res.string.automix_mode_performance
    },
)

/** Above this, the cache limit slider's subtitle warns rather than reassures. */
private const val CACHE_WARNING_MB = 2048

/**
 * Where the cache limit slider's "Unlimited" stop sits: one 512MB step past
 * [AppSettings.MAX_CACHE_LIMIT_BYTES], so the fixed sizes keep their positions.
 */
private const val CACHE_UNLIMITED_STOP_MB = 10 * 1024 + 512

/** "512 MB", "2 GB", "2.5 GB" — whichever reads more naturally at that size. */
private fun formatCacheSize(mb: Int): String {
    if (mb < 1024) return "$mb MB"
    val gb = mb / 1024f
    return if (gb == gb.toInt().toFloat()) "${gb.toInt()} GB" else "${(gb * 10).roundToInt() / 10f} GB"
}

/** Who you're signed in as, straight from YouTube Music's account menu. */
@Composable
fun AccountCard(
    signedIn: Boolean,
    account: Account?,
    onSignIn: () -> Unit,
    onClick: (() -> Unit)? = null,
    /** Sits inside a [SettingsGroup] that already supplies the card, so draws none of its own. */
    grouped: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (grouped) {
                    Modifier
                } else {
                    Modifier
                        .padding(horizontal = GROUP_INSET)
                        .clip(GroupShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                },
            )
            .then(
                when {
                    signedIn && onClick != null -> Modifier.clickable(onClick = onClick)
                    !signedIn -> Modifier.clickable(onClick = onSignIn)
                    else -> Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (account?.thumbnailUrl != null) {
            AsyncImage(
                model = account.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(52.dp).clip(CircleShape).thumbnailBorder(CircleShape),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outline),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = account?.name
                    ?: stringResource(if (signedIn) Res.string.signed_in else Res.string.not_signed_in),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = account?.email?.takeIf { it.isNotBlank() }
                    ?: stringResource(
                        if (signedIn) Res.string.youtube_music_account else Res.string.tap_to_sign_in_google,
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!signedIn) {
            Spacer(Modifier.width(8.dp))
            Chevron()
        }
    }
}

/** The quality options for one connection, with what each costs in data. */
@Composable
private fun QualitySheet(
    target: QualityTarget,
    selected: AudioQuality,
    onSelect: (AudioQuality) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Row(
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = target.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text = stringResource(Res.string.audio_quality),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(
                        Res.string.audio_quality_connection,
                        target.localizedTitle().lowercase(),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)

        // Best first — the option most people want shouldn't be last.
        AudioQuality.entries.reversed().forEach { quality ->
            val chosen = quality == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(quality)
                    }
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = quality.localizedLabel(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(Res.string.quality_hourly, quality.detail, quality.hourly),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (chosen) {
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = stringResource(Res.string.selected),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

/** CPU budget picker for the background models that prepare Automix. */
@Composable
private fun BitPerfectSheet(
    selected: BitPerfectMode,
    supported: Set<BitPerfectMode>,
    onSelect: (BitPerfectMode) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Row(
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Usb,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text = stringResource(Res.string.bit_perfect_output),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(Res.string.bit_perfect_sheet_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
        BitPerfectMode.entries.forEach { mode ->
            val enabled = mode in supported
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (enabled) 1f else 0.38f)
                    .clickable(enabled = enabled) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(mode)
                    }
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = mode.localizedLabel(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = mode.description(enabled),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (mode == selected) {
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = stringResource(Res.string.selected),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

/**
 * Fades a row the bit-perfect output bypasses, and swallows taps and sideways
 * drags on it while still letting a vertical drag scroll the list.
 */
@Composable
private fun BypassedByBitPerfect(bypassed: Boolean, content: @Composable () -> Unit) {
    val alpha by animateFloatAsState(if (bypassed) 0.38f else 1f, label = "bypassed")
    // A Column, not a Box: a row can be several stacked pieces (a title row
    // and its control), and a Box would draw them over one another.
    Column(
        Modifier
            .alpha(alpha)
            .then(
                if (bypassed) {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume()
                            var sideways: Boolean? = null
                            var travel = Offset.Zero
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                event.changes.forEach { change ->
                                    when {
                                        change.changedToUpIgnoreConsumed() -> change.consume()
                                        change.positionChanged() -> {
                                            travel += change.positionChange()
                                            if (sideways == null && travel.getDistance() > viewConfiguration.touchSlop / 2) {
                                                sideways = abs(travel.x) > abs(travel.y)
                                            }
                                            if (sideways == true) change.consume()
                                        }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        content()
    }
}

@Composable
private fun BitPerfectMode.localizedLabel(): String = stringResource(
    when (this) {
        BitPerfectMode.OFF -> Res.string.off
        BitPerfectMode.USB_ANDROID -> Res.string.bit_perfect_mode_usb_android
        BitPerfectMode.DAP_EXCLUSIVE -> Res.string.bit_perfect_mode_dap_exclusive
        BitPerfectMode.USB_DIRECT -> Res.string.bit_perfect_mode_usb_direct
    },
)

@Composable
private fun BitPerfectMode.description(supported: Boolean): String = stringResource(
    when {
        this == BitPerfectMode.USB_ANDROID && !supported -> Res.string.bit_perfect_requires_android_14
        this == BitPerfectMode.DAP_EXCLUSIVE && !supported -> Res.string.bit_perfect_requires_android_8_1
        this == BitPerfectMode.OFF -> Res.string.bit_perfect_mode_off_subtitle
        this == BitPerfectMode.USB_ANDROID -> Res.string.bit_perfect_mode_usb_android_subtitle
        this == BitPerfectMode.USB_DIRECT -> Res.string.bit_perfect_mode_usb_direct_subtitle
        else -> Res.string.bit_perfect_mode_dap_exclusive_subtitle
    },
)

/**
 * What the exclusive output is doing now, rather than what was asked of it:
 * a mode can be on while the playing track still goes through the mixer.
 */
@Composable
private fun bitPerfectSubtitle(mode: BitPerfectMode, status: BitPerfectUi): String = when {
    mode == BitPerfectMode.OFF || mode !in status.supported -> mode.description(mode in status.supported)
    status.active && status.dacLimited -> stringResource(
        Res.string.bit_perfect_status_dac_limited,
        status.deviceName.orEmpty(),
        oneDecimal(status.sampleRateHz / 1000.0),
        status.outputBits,
    )
    status.active && !status.exact -> stringResource(
        Res.string.bit_perfect_status_inexact,
        status.deviceName.orEmpty(),
    )
    status.active -> stringResource(
        Res.string.bit_perfect_status_active,
        status.deviceName.orEmpty(),
        oneDecimal(status.sampleRateHz / 1000.0),
        status.outputBits,
    )
    status.fallbackReason == "lossy_source" -> stringResource(Res.string.bit_perfect_status_lossy)
    status.fallbackReason == "phone_unsupported" -> stringResource(Res.string.bit_perfect_status_phone_unsupported)
    status.fallbackReason == "usb_permission" -> stringResource(Res.string.bit_perfect_status_usb_permission)
    status.fallbackReason != null -> stringResource(Res.string.bit_perfect_status_unavailable, status.fallbackReason)
    else -> stringResource(Res.string.bit_perfect_status_waiting)
}

/** One decimal place without String.format, which common code doesn't have: 44.1, -12.5. */
private fun oneDecimal(value: Double): String {
    val tenths = (value * 10).roundToInt()
    val sign = if (tenths < 0) "-" else ""
    return "$sign${abs(tenths) / 10}.${abs(tenths) % 10}"
}

@Composable
private fun AutomixPerformanceSheet(
    selected: AutomixPerformanceMode,
    onSelect: (AutomixPerformanceMode) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Row(
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text = stringResource(Res.string.automix_performance),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(Res.string.automix_performance_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)
        AutomixPerformanceMode.entries.forEach { mode ->
            val chosen = mode == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(mode)
                    }
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = mode.localizedLabel(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(
                            when (mode) {
                                AutomixPerformanceMode.EFFICIENT -> Res.string.automix_mode_efficient_subtitle
                                AutomixPerformanceMode.BALANCED -> Res.string.automix_mode_balanced_subtitle
                                AutomixPerformanceMode.PERFORMANCE -> Res.string.automix_mode_performance_subtitle
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (chosen) {
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = stringResource(Res.string.selected),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

/**
 * What to keep when a track is saved, with what each rung costs on disk.
 *
 * Priced per track rather than per hour, the way [QualitySheet] is. That sheet
 * is answering "what will listening cost me this hour", because a stream is
 * spent again on every replay; this one is answering "what will keeping this
 * cost me", and the answer is charged once. Same widget, different question, so
 * the numbers beside the options are in different units on purpose.
 */
@Composable
private fun DownloadQualitySheet(
    selected: DownloadQuality,
    onSelect: (DownloadQuality) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        Row(
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text = stringResource(Res.string.download_quality),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(Res.string.download_quality_dialog_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline)

        // Best first, matching [QualitySheet] — and here the best rung is also
        // the default, so the checkmark starts where the eye does.
        DownloadQuality.entries.reversed().forEach { quality ->
            val chosen = quality == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(quality)
                    }
                    .padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = quality.localizedLabel(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(Res.string.quality_per_track, quality.detail, quality.perTrack),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (chosen) {
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = stringResource(Res.string.selected),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

// ---- Building blocks --------------------------------------------------------

val GroupShape = RoundedCornerShape(14.dp)
val GROUP_INSET = 16.dp
val ROW_INSET = 16.dp
val ICON_SIZE = 22.dp
val ICON_GAP = 14.dp

/** Where a row's text starts — dividers are inset to match, as on iOS. */
val TEXT_INSET = ROW_INSET + ICON_SIZE + ICON_GAP

/**
 * What is typed into the field under the Settings title, and whether anything
 * on the screen has answered to it.
 *
 * A blank query matches everything, so the screen with the field untouched is
 * the screen as it was before there was a field. Rows ask [matches] as they
 * are composed; the empty state at the foot of the list reads [anyMatch] after
 * every group has had its turn, which is why this is made fresh on each pass
 * rather than remembered.
 */
private class SettingsSearch(query: String, val page: SettingsCategory?) {
    // Trimmed, because a trailing space is a typo rather than a search for
    // something ending in one — and on a phone keyboard it is one keystroke
    // away from every word typed.
    private val needle = query.trim()

    /** A search is typed: every group shows its matching rows, whatever page is open. */
    val searching get() = needle.isNotEmpty()

    /** Whether a group on [category] (null: the front page) is drawn now. */
    fun shows(category: SettingsCategory?) = searching || category == page

    var anyMatch = false
        private set

    fun matches(vararg keywords: String?): Boolean {
        val hit = needle.isEmpty() ||
            keywords.any { it?.contains(needle, ignoreCase = true) == true }
        if (hit) anyMatch = true
        return hit
    }
}

/** Collects the rows of one group that survived the search. */
private class SettingsGroupScope(
    private val search: SettingsSearch,
    private val header: String?,
) {
    class Entry(val divided: Boolean, val content: @Composable () -> Unit)

    val entries = mutableListOf<Entry>()

    /**
     * One searchable setting. [keywords] is everything somebody might type
     * looking for it: its title at least, plus whatever its subtitle or the
     * controls under it say that the title doesn't — "Spotify", say, for the
     * canvas link that lives under Animated cover art.
     *
     * [divided] is false for the rows drawn as part of the row above them
     * rather than as settings in their own right, so they keep hugging their
     * parent when both survive the filter.
     */
    fun row(
        vararg keywords: String?,
        divided: Boolean = true,
        /** false drops the row entirely: it drives something this platform's player doesn't have. */
        available: Boolean = true,
        content: @Composable () -> Unit,
    ) {
        if (!available) return
        // The header counts for every row beneath it: searching "playback"
        // should turn up the playback group entire, not nothing at all. A row
        // drawn under its parent comes along with it: "artist signatures"
        // finds the switch, and its server address and status belong to it.
        val hit = search.matches(header, *keywords) || (!divided && parentShown)
        if (divided) parentShown = hit
        if (hit) entries += Entry(divided, content)
    }

    /** Whether the last row with its own divider survived the search. */
    private var parentShown = false
}

/**
 * A [SettingsGroup] whose rows are filtered by the search field, and which
 * takes itself off the screen when none of them are left. Dividers fall
 * between the rows that survived rather than around the gaps left by the ones
 * that didn't, so a filtered card is indistinguishable from a hand-written one.
 */
@Composable
private fun SearchableSettingsGroup(
    search: SettingsSearch,
    /** The page the group lives on; null keeps it on the front page. */
    category: SettingsCategory?,
    header: String? = null,
    footer: String? = null,
    topSpacing: Dp = 26.dp,
    content: @Composable SettingsGroupScope.() -> Unit,
) {
    if (!search.shows(category)) return
    val scope = SettingsGroupScope(search, header)
    scope.content()
    if (scope.entries.isEmpty()) return
    SettingsGroup(header = header, footer = footer, topSpacing = topSpacing) {
        scope.entries.forEachIndexed { index, entry ->
            when {
                index > 0 && entry.divided -> RowDivider()
                // An undivided row is drawn tight to the top because something
                // it belongs to is usually above it. Filtered down to itself it
                // has nothing to sit under, so it is given that room back.
                index == 0 && !entry.divided -> Spacer(Modifier.height(10.dp))
            }
            entry.content()
        }
    }
}

/**
 * One inset card of rows, with an uppercase header above and an optional
 * plain-language [footer] below. Rows are separated by [RowDivider].
 */
@Composable
fun SettingsGroup(
    header: String? = null,
    footer: String? = null,
    /** Room above the card, where there is no [header] to provide it. */
    topSpacing: Dp = 26.dp,
    content: @Composable () -> Unit,
) {
    if (header != null) {
        Text(
            text = header.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                start = GROUP_INSET + 4.dp,
                end = GROUP_INSET,
                top = 26.dp,
                bottom = 8.dp,
            ),
        )
    } else {
        Spacer(Modifier.height(topSpacing))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GROUP_INSET)
            .clip(GroupShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        content()
    }
    if (footer != null) {
        Text(
            text = footer,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(
                start = GROUP_INSET + 4.dp,
                end = GROUP_INSET + 4.dp,
                top = 8.dp,
            ),
        )
    }
}

@Composable
fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = TEXT_INSET),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outline,
    )
}

/**
 * The standard row: glyph, title, optional subtitle, and on the right either
 * [trailing] (a switch, say) or the current [value] followed by a chevron.
 *
 * [iconPainter] is for the handful of rows whose glyph is a drawable rather
 * than a Material icon — the Dolby double-D, which is a mark and not something
 * to approximate with the nearest speaker outline. Exactly one of it and [icon]
 * is expected; the painter wins where both are given.
 */
/**
 * A downloadable model: what is on the device and the one thing to do about it.
 * Deleting turns its feature off ([onDeleted]), or switching it on would fetch it back.
 */
@Composable
private fun ModelRow(title: String, pack: ModelDownloads.Pack, onDeleted: () -> Unit) {
    val state by pack.status.collectAsStateWithLifecycle()
    val subtitle = when (val s = state) {
        ModelDownloads.State.Missing -> stringResource(Res.string.model_missing, pack.megabytes)
        is ModelDownloads.State.Downloading -> stringResource(Res.string.model_downloading, (s.fraction * 100).roundToInt())
        ModelDownloads.State.Ready -> stringResource(Res.string.model_ready, pack.megabytes)
        ModelDownloads.State.Failed -> stringResource(Res.string.model_failed)
    }
    val action: (() -> Unit)? = when (state) {
        ModelDownloads.State.Missing, ModelDownloads.State.Failed -> { { ModelDownloads.download(pack) } }
        ModelDownloads.State.Ready -> { { onDeleted(); ModelDownloads.delete(pack) } }
        is ModelDownloads.State.Downloading -> null
    }
    SettingsRow(
        icon = Icons.Rounded.Download,
        title = title,
        subtitle = subtitle,
        trailing = action?.let {
            {
                TextButton(onClick = it) {
                    Text(
                        stringResource(
                            when (state) {
                                ModelDownloads.State.Ready -> Res.string.delete
                                ModelDownloads.State.Failed -> Res.string.retry
                                else -> Res.string.download
                            },
                        ),
                    )
                }
            }
        },
    )
}

@Composable
fun SettingsRow(
    icon: ImageVector? = null,
    title: String,
    subtitle: String? = null,
    subtitleContent: (@Composable () -> Unit)? = null,
    value: String? = null,
    badge: String? = null,
    enabled: Boolean = true,
    iconPainter: Painter? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    /** A round picture (an account's photo) in place of the icon; the icon stays when it's null. */
    imageUrl: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = 52.dp)
            .padding(horizontal = ROW_INSET, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (imageUrl != null) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.size(ICON_SIZE).clip(androidx.compose.foundation.shape.CircleShape),
            )
        } else if (iconPainter != null) {
            Icon(
                painter = iconPainter,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(ICON_SIZE),
            )
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(ICON_SIZE),
            )
        }
        Spacer(Modifier.width(ICON_GAP))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (badge != null) {
                    Spacer(Modifier.width(8.dp))
                    Badge(badge)
                }
            }
            if (subtitleContent != null) {
                subtitleContent()
            } else if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 5,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        if (trailing != null) {
            trailing()
        } else if (value != null || onClick != null) {
            if (value != null) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Spacer(Modifier.width(4.dp))
            }
            Chevron()
        }
    }
}

/**
 * A toggle that reads as part of the option above it rather than a setting
 * of its own: no icon, no divider, and pulled up close against its parent
 * instead of getting the same breathing room a full [SettingsRow] gets.
 */
@Composable
fun SettingsSubRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    badge: String? = null,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(start = ROW_INSET, end = ROW_INSET, top = 0.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Wraps rather than cuts off: a long title, or a translation of one, is read in full.
                // Not filling keeps a badge beside a short title, and on screen beside a long one.
                Text(
                    text = title,
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (badge != null) {
                    Spacer(Modifier.width(8.dp))
                    Badge(badge)
                }
            }
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 5,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedBorderColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

/** Marks the connection whose ceiling is actually in force right now. */
@Composable
fun Badge(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
fun Chevron() {
    Icon(
        Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        modifier = Modifier.size(20.dp),
    )
}

/** A continuous setting: label and current value on one line, track beneath. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SliderRow(
    icon: ImageVector,
    title: String,
    value: String,
    sliderValue: Float,
    onSliderValue: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    subtitle: String? = null,
) {
    val colors = SliderDefaults.colors(
        thumbColor = MaterialTheme.colorScheme.primary,
        activeTrackColor = MaterialTheme.colorScheme.primary,
        inactiveTrackColor = MaterialTheme.colorScheme.outline,
    )
    Column(Modifier.padding(start = ROW_INSET, end = ROW_INSET, top = 12.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(ICON_SIZE),
            )
            Spacer(Modifier.width(ICON_GAP))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = sliderValue,
            onValueChange = onSliderValue,
            valueRange = valueRange,
            steps = steps,
            colors = colors,
            // Bare track: the step ticks and the end-stop dot are noise when the
            // value is already spelled out on the line above.
            track = { state ->
                SliderDefaults.Track(
                    sliderState = state,
                    colors = colors,
                    drawStopIndicator = null,
                    drawTick = { _, _ -> },
                )
            },
            modifier = Modifier.padding(start = ICON_SIZE + ICON_GAP),
        )
    }
}

/** Sign out: centered, accent-coloured, no glyph — the shape of a real one. */
@Composable
fun DestructiveRow(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 15.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Sliding pill selector, for the handful of settings with two or three states. */
@Composable
fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.outline)
            // Enough of a margin for the track to read as a track. At 2dp the
            // selected pill sat all but flush against the container's own edge,
            // so the two rounded rectangles merged into one shape and the
            // control stopped looking like something with a position in it.
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { index, label ->
            val chosen = index == selectedIndex
            val pill by animateColorAsState(
                targetValue = if (chosen) {
                    MaterialTheme.colorScheme.primary
                } else {
                    Color.Transparent
                },
                animationSpec = tween(160),
                label = "segmentPill",
            )
            val labelColor by animateColorAsState(
                targetValue = if (chosen) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = tween(160),
                label = "segmentLabel",
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(pill)
                    .clickable(enabled = enabled) {
                        if (!chosen) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(index)
                        }
                    }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = labelColor,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The signature server's "Online" line. */
private val SERVER_ONLINE_GREEN = Color(0xFF34C759)

/** The pages settings are grouped into, as Melo groups its own. */
private enum class SettingsCategory(val title: StringResource, val subtitle: StringResource, val icon: ImageVector) {
    APPEARANCE(Res.string.appearance, Res.string.settings_category_appearance_subtitle, Icons.Rounded.Brightness4),
    HOME(Res.string.settings_home, Res.string.settings_category_home_subtitle, Icons.Rounded.GridView),
    PLAYBACK(Res.string.playback, Res.string.settings_category_playback_subtitle, Icons.Rounded.MusicNote),
    STORAGE(Res.string.storage, Res.string.settings_category_storage_subtitle, Icons.Rounded.Storage),
    GENERAL(Res.string.settings_category_general, Res.string.settings_category_general_subtitle, Icons.Rounded.Tune),
    YOUR_DATA(Res.string.your_data, Res.string.settings_category_data_subtitle, Icons.Rounded.FileUpload),
    ADVANCED(Res.string.advanced_options, Res.string.settings_category_advanced_subtitle, Icons.Rounded.BarChart),
}

private val SETTINGS_SECTIONS: List<Pair<StringResource, List<SettingsCategory>>> = listOf(
    Res.string.settings_section_look to listOf(SettingsCategory.APPEARANCE, SettingsCategory.HOME),
    Res.string.settings_section_listening to listOf(SettingsCategory.PLAYBACK, SettingsCategory.STORAGE),
    Res.string.settings_section_app to listOf(SettingsCategory.GENERAL, SettingsCategory.YOUR_DATA),
    Res.string.settings_section_about to listOf(SettingsCategory.ADVANCED),
)

/** Which settings category is open (by name), or null for the front page. */
object SettingsPages {
    val open = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** Back from a category to the front page; false when the front page is already showing. */
    fun closePage(): Boolean {
        if (open.value == null) return false
        open.value = null
        return true
    }
}
