package com.music.laya.ios

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.platform.LocalFocusManager
import com.music.laya.data.settings.ThemeMode
import com.music.laya.ui.components.SearchField
import com.music.laya.ui.components.VoiceSearchButton
import com.music.laya.sharedui.resources.search
import platform.UIKit.shortcutItems
import com.music.laya.sharedui.resources.search_hint
import com.music.laya.sharedui.resources.search_library_hint
import com.music.laya.sharedui.resources.search_addons_hint
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.music.laya.data.YtMusicRepository
import com.music.laya.data.innertube.InnertubeParser
import com.music.laya.data.innertube.PlaybackTracker
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.runtime.snapshotFlow
import com.music.laya.data.model.HEADER_ART_PX
import com.music.laya.data.model.ROW_ART_PX
import com.music.laya.data.model.artworkAt
import com.music.laya.data.lyrics.LyricLine
import kotlinx.coroutines.flow.first
import com.music.laya.data.lyrics.LyricsOverrides
import com.music.laya.data.lyrics.LyricsPicks
import com.music.laya.data.lyrics.LyricsRepository
import com.music.laya.data.lyrics.LyricsSource
import com.music.laya.data.model.HomeShelf
import com.music.laya.data.model.LikeStatus
import com.music.laya.data.model.MoodGenreSection
import com.music.laya.data.model.EntityType
import com.music.laya.data.model.SearchFilter
import com.music.laya.data.model.SearchHistoryEntity
import com.music.laya.data.model.toSong
import com.music.laya.ui.screens.SegmentedControl
import com.music.laya.sharedui.resources.library
import com.music.laya.sharedui.resources.search_source_addons
import com.music.laya.sharedui.resources.search_source_youtube
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.delay
import com.music.laya.data.model.SearchResult
import com.music.laya.data.model.ShelfItem
import com.music.laya.data.model.KeyedMix
import com.music.laya.data.model.Song
import kotlinx.coroutines.withContext
import com.music.laya.platform.ioDispatcher
import com.music.laya.data.model.UiState
import com.music.laya.ui.LyricsProviderState
import com.music.laya.ui.components.BottomTab
import com.music.laya.ui.components.GlassNavBar
import com.music.laya.ui.player.LocalMiniAutoMixArtwork
import com.music.laya.ui.player.rememberMiniAutoMixArtwork
import com.music.laya.ui.components.LocalAppBackdrop
import com.music.laya.ui.components.LocalLiquidGlassEnabled
import com.music.laya.ui.components.backdrop.backdrops.layerBackdrop
import com.music.laya.ui.components.backdrop.backdrops.rememberLayerBackdrop
import com.music.laya.ui.components.floatingtabbar.rememberFloatingTabBarScrollConnection
import com.music.laya.ui.player.LocalPlayerDock
import com.music.laya.ui.player.PLAYER_PULL_FLING_VELOCITY
import com.music.laya.ui.player.PLAYER_SCRIM_ALPHA
import com.music.laya.ui.player.PlayerDock
import com.music.laya.ui.player.PlayerSheetMotion
import com.music.laya.ui.player.PlayerSheetShape
import com.music.laya.ui.theme.LayaTheme
import com.music.laya.ui.utils.guardSheetFromContentTouches
import com.music.laya.ui.player.NowPlayingScreen
import com.music.laya.ui.player.QueueActions
import com.music.laya.ui.screens.DetailScreen
import com.music.laya.ui.screens.ExploreScreen
import com.music.laya.ui.screens.MixesScreen
import com.music.laya.ui.screens.MoodGenrePlaylistsScreen
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.key
import com.music.laya.data.model.BrowseType
import com.music.laya.data.model.DetailPage
import com.music.laya.data.model.MoodGenre
import com.music.laya.data.model.withoutRepeatsOf
import com.music.laya.data.settings.AppSettings
import com.music.laya.data.settings.MusicVideoChoice
import com.music.laya.ui.screens.HomeScreen
import com.music.laya.ui.screens.LibraryGridPage
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.music.laya.ui.screens.LibraryScreen
import com.music.laya.ui.replay.cmp.LibraryReplayEntry
import com.music.laya.ui.replay.cmp.ReplayScreen
import com.music.laya.ui.replay.cmp.ReplayShareSheet
import com.music.laya.ui.replay.cmp.ReplayStories
import com.music.laya.ui.replay.cmp.ReplayStoryPage
import com.music.laya.ui.replay.cmp.cards
import com.music.laya.ui.replay.cmp.rememberReplayState
import com.music.laya.ui.share.LocalImageSharer
import com.music.laya.data.stats.ReplayPeriod
import com.music.laya.ui.screens.LibraryLink
import com.music.laya.ui.screens.SPOTIFY_BROWSE_ID
import com.music.laya.ui.screens.SpotifyLibraryScreen
import com.music.laya.data.model.isUnresolvedSpotify
import com.music.laya.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.laya.sharedui.resources.spotify
import com.music.laya.sharedui.resources.downloads
import com.music.laya.sharedui.resources.spotify_library_subtitle
import com.music.laya.sharedui.resources.spotify_logo
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Download
import org.jetbrains.compose.resources.stringResource
import com.music.laya.ui.screens.SearchScreen
import com.music.laya.ui.screens.EqualizerScreen
import com.music.laya.ui.screens.SettingsScreen
import com.music.laya.ui.screens.SourcesPage
import com.music.laya.ui.screens.ListenTogetherScreen
import com.music.laya.ui.screens.PartyPing
import com.music.laya.data.listentogether.JamInviteLink
import com.music.laya.data.sources.AddonSource
import com.music.laya.data.sources.SourceKind
import com.music.laya.data.sources.SourceRegistry
import com.music.laya.data.sources.SourceResolver
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Job
import com.music.laya.sharedui.resources.search_addons_none
import com.music.laya.ui.onboarding.ConnectionSetupScreen
import com.music.laya.ui.onboarding.OnboardingScreen
import androidx.compose.animation.EnterTransition
import androidx.compose.material.icons.rounded.Settings
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import platform.Foundation.NSProcessInfo
import androidx.compose.material.icons.rounded.History
import com.music.laya.data.LikeState
import com.music.laya.data.model.LibraryPage
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.recognize_title
import com.music.laya.sharedui.resources.radio
import com.music.laya.sharedui.resources.history_empty
import com.music.laya.sharedui.resources.history_removed
import com.music.laya.sharedui.resources.history_remove_failed
import com.music.laya.sharedui.resources.library_empty
import com.music.laya.ui.screens.HistoryScreen
import org.jetbrains.compose.resources.getString
import com.music.laya.sharedui.resources.artist_label
import com.music.laya.sharedui.resources.couldnt_find
import com.music.laya.sharedui.resources.downloaded_songs
import com.music.laya.sharedui.resources.listen_now
import com.music.laya.sharedui.resources.something_went_wrong

private fun ShelfItem.toSong() = videoId?.let {
    Song(it, title, InnertubeParser.artistFromSubtitle(subtitle), thumbnailUrl)
}

private fun List<ShelfItem>.songs() = mapNotNull { it.toSong() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayaIosApp(engine: AudioEngine, onStatusBarLight: (Boolean) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val artistLabel = stringResource(Res.string.artist_label)
    // The process singleton: a widget intent may have built it, queue restored, before any UI existed.
    val player = remember { IosPlayer.shared(engine) }
    var tab by remember { mutableIntStateOf(0) }
    var nowPlayingOpen by remember { mutableStateOf(false) }
    // Pushed pages (one global stack; a tab tap clears it) and the long-press menu.
    var stack by remember { mutableStateOf(emptyList<IosPage>()) }
    var menuSong by remember { mutableStateOf<Song?>(null) }
    // The menu was opened on the account history page: it offers Remove from history.
    var menuFromHistory by remember { mutableStateOf(false) }
    LaunchedEffect(menuSong) { if (menuSong == null) menuFromHistory = false }
    val repeat by AppSettings.repeatMode.collectAsState()
    val shuffle by AppSettings.shuffleEnabled.collectAsState()
    val autoplay by AppSettings.autoplay.collectAsState()
    val onboardingComplete by AppSettings.onboardingComplete.collectAsState()
    val connectionSetupDone by AppSettings.connectionSetupDone.collectAsState()
    // Settings > Connection reopens the first-run screen.
    var connectionOpen by remember { mutableStateOf(false) }
    val swipeNext by AppSettings.swipeToPlayNext.collectAsState()
    val themeMode by AppSettings.themeMode.collectAsState()
    val systemFont by AppSettings.systemFont.collectAsState()
    val syncedLyrics by AppSettings.syncedLyrics.collectAsState()
    val lyricsSourceSet by AppSettings.lyricsSources.collectAsState()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    // MainActivity's SystemBarIcons rule: dark glyphs only on the light theme, never over the player or the onboarding.
    val lightStatusIcons = darkTheme || nowPlayingOpen || !onboardingComplete
    LaunchedEffect(lightStatusIcons) { onStatusBarLight(lightStatusIcons) }
    val focusManager = LocalFocusManager.current
    val playerDock = remember { PlayerDock() }
    val sheetMotion = remember { PlayerSheetMotion(scope, playerDock, { nowPlayingOpen }, { nowPlayingOpen = it }) }
    sheetMotion.windowInfo = LocalWindowInfo.current
    sheetMotion.flingVelocity = with(LocalDensity.current) { PLAYER_PULL_FLING_VELOCITY.toPx() }
    val signedIn by IosAuth.signedIn.collectAsState()
    val account by IosAuth.account.collectAsState()
    var showLogin by remember { mutableStateOf(false) }
    // The source being verified, and its row: closed without a session, the switch goes back off.
    var verifying by remember { mutableStateOf<Pair<com.music.laya.data.sources.lossless.LosslessProvider, String>?>(null) }
    val spotifyConnected = AppSettings.spotifySpdcToken.collectAsState().value.isNotBlank()
    var showSpotifyLogin by remember { mutableStateOf(false) }
    var showSpotifyImport by remember { mutableStateOf(false) }
    var editingSignatureApi by remember { mutableStateOf(false) }
    var editingPartyServer by remember { mutableStateOf(false) }
    val invite by JamInviteLink.pending.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val message by IosPlayerHost.messages.collectAsState()
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); IosPlayerHost.messages.value = null }
    }

    // Home / Explore: same calls MainViewModel makes for the first page.
    var home by remember { mutableStateOf<UiState<List<HomeShelf>>>(UiState.Loading) }
    var explore by remember { mutableStateOf<UiState<List<MoodGenreSection>>>(UiState.Loading) }
    // Mirrors MainViewModel: core feed + supplements + signed-in Recents load in parallel and publish as they land.
    val homeShelves = remember { mutableListOf<HomeShelf>() }
    val homeSeen = remember { mutableSetOf<String>() }
    var homeContinuation by remember { mutableStateOf<String?>(null) }
    var homePaging by remember { mutableStateOf(false) }
    var homePending by remember { mutableIntStateOf(0) }
    var recentsLoading by remember { mutableStateOf(false) }
    // Home's mood chips, as MainViewModel.selectHomeChip: the picked chip's feed loads beside Home's own.
    var homeChips by remember { mutableStateOf<List<MoodGenre>>(emptyList()) }
    var homeChip by remember { mutableStateOf<MoodGenre?>(null) }
    var homeChipShelves by remember { mutableStateOf<UiState<List<HomeShelf>>>(UiState.Loading) }
    var homeChipJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun publishHome(shelves: List<HomeShelf>, prepend: Boolean = false) {
        if (prepend) {
            val titles = shelves.map { it.title.lowercase() }.toSet()
            homeSeen += titles
            homeShelves.removeAll { it.title.lowercase() in titles }
            homeShelves.addAll(0, shelves)
        } else {
            val added = shelves.withoutRepeatsOf(homeShelves).filter { homeSeen.add(it.title.lowercase()) }
            if (added.isEmpty()) return
            homeShelves += added
        }
        home = UiState.Success(homeShelves.toList())
    }
    suspend fun loadHome() = coroutineScope {
        homeShelves.clear(); homeSeen.clear(); homeContinuation = null; homePaging = false
        recentsLoading = signedIn
        homePending = 1 + YtMusicRepository.HOME_SUPPLEMENT_BROWSE_IDS.size
        launch {
            YtMusicRepository.home()
                .onSuccess { homeContinuation = it.continuation; homeChips = it.chips; publishHome(it.shelves) }
                .onFailure { if (home !is UiState.Success) home = UiState.Error(friendly(it)) }
            homePending--
        }
        if (signedIn) launch {
            YtMusicRepository.homeRecentlyPlayed().onSuccess { shelf -> shelf?.let { publishHome(listOf(it), prepend = true) } }
            recentsLoading = false
        }
        YtMusicRepository.HOME_SUPPLEMENT_BROWSE_IDS.forEach { id ->
            launch {
                YtMusicRepository.homeSupplement(id).onSuccess { publishHome(it) }
                homePending--
            }
        }
    }
    fun loadMoreHome() {
        val token = homeContinuation ?: return
        if (homePaging) return
        homePaging = true
        scope.launch {
            YtMusicRepository.moreHome(token).onSuccess { feed ->
                val before = homeShelves.size
                publishHome(feed.shelves)
                // A page with nothing new means the feed looped back on itself; treat as exhausted.
                homeContinuation = feed.continuation.takeIf { homeShelves.size > before }
            }
            homePaging = false
        }
    }
    suspend fun loadExplore() = coroutineScope {
        explore = YtMusicRepository.moodAndGenres().fold({ UiState.Success(it) }, { UiState.Error(friendly(it)) })
        // Category buttons carry no art; resolve it 4 at a time from the shelves they open (as MainViewModel does).
        val limiter = Semaphore(4)
        (explore as? UiState.Success)?.data?.flatMap { it.items }?.forEach { item ->
            launch {
                val art = limiter.withPermit { YtMusicRepository.moodGenreArtwork(item.browseId, item.params).getOrNull() }
                    ?.takeIf { it.isNotEmpty() } ?: return@launch
                val current = (explore as? UiState.Success)?.data ?: return@launch
                explore = UiState.Success(YtMusicRepository.withMoodGenreArtwork(current, item, art))
            }
        }
    }
    LaunchedEffect(Unit) { launch { loadExplore() }; loadHome() }
    // Recents is the account's history: each play YouTube registers makes it stale (MainViewModel's homeStale).
    LaunchedEffect(Unit) {
        PlaybackTracker.registeredPlays.drop(1).collect {
            if (signedIn) YtMusicRepository.homeRecentlyPlayed().onSuccess { shelf -> shelf?.let { publishHome(listOf(it), prepend = true) } }
        }
    }

    // Library: same calls MainViewModel.fetchLibrary makes (liked songs beyond page one are synced into LikeState).
    var library by remember { mutableStateOf<UiState<LibraryPage>>(UiState.Loading) }
    var libraryRefreshing by remember { mutableStateOf(false) }
    var homeRefreshing by remember { mutableStateOf(false) }
    suspend fun loadLibrary() {
        library = YtMusicRepository.library().fold(
            onSuccess = { page ->
                page.likedContinuation?.let { token ->
                    scope.launch { YtMusicRepository.syncLikedMusic(token) { YtMusicRepository.moreSongs(it).getOrNull() } }
                }
                if (page.isEmpty) UiState.Error(getString(Res.string.library_empty)) else UiState.Success(page.copy(likedContinuation = null))
            },
            onFailure = { UiState.Error(it.message ?: getString(Res.string.something_went_wrong)) },
        )
    }
    val sessionVersion by IosAuth.sessionVersion.collectAsState()
    // Radio: the signed-in "Mixed for you" cards, fetched the first time the tab opens
    // and again for a different account (MainViewModel's onMixesShown).
    var mixes by remember { mutableStateOf<UiState<List<KeyedMix>>>(UiState.Loading) }
    var mixesRefreshing by remember { mutableStateOf(false) }
    suspend fun loadMixes() {
        mixes = YtMusicRepository.mixedForYouKeyed().fold({ UiState.Success(it) }, { UiState.Error(friendly(it)) })
    }
    var mixesLoadedFor by remember { mutableStateOf<Int?>(null) }
    // Signed out, Radio's stations come from the moods instead (YtMusicRepository.moodStations).
    var moodStations by remember { mutableStateOf<UiState<List<HomeShelf>>>(UiState.Loading) }
    LaunchedEffect(tab == 2, signedIn) {
        if (tab != 2 || signedIn || moodStations is UiState.Success) return@LaunchedEffect
        moodStations = UiState.Loading
        moodStations = YtMusicRepository.moodStations().fold({ UiState.Success(it) }, { UiState.Error(friendly(it)) })
    }
    LaunchedEffect(tab == 2, signedIn, sessionVersion) {
        if (!signedIn) mixesLoadedFor = null
        else if (tab == 2 && mixesLoadedFor != sessionVersion) {
            mixesLoadedFor = sessionVersion
            mixes = UiState.Loading
            loadMixes()
        }
    }
    // Keyed on the identity too: switching account or profile keeps signedIn true but changes whose library this is.
    LaunchedEffect(signedIn, sessionVersion) {
        if (signedIn) { library = UiState.Loading; loadLibrary(); loadHome() }
        else { library = UiState.Loading; stack = stack.filterNot { it is IosPage.Account || it is IosPage.History } }
    }
    /** As MainViewModel.removeFromHistory: the row goes at once and comes back if YouTube refuses. */
    fun removeFromHistory(songs: List<Song>) {
        val page = stack.lastOrNull { it is IosPage.History } as? IosPage.History ?: return
        val ids = songs.mapTo(HashSet()) { it.videoId }
        val shown = (page.songs as? UiState.Success)?.data ?: return
        val left = shown.filterNot { it.videoId in ids }
        scope.launch {
            val emptied = UiState.Error(getString(Res.string.history_empty))
            stack = stack.map { if (it === page) IosPage.History(if (left.isEmpty()) emptied else UiState.Success(left)) else it }
            val removed = YtMusicRepository.removeFromHistory(ids).isSuccess
            if (!removed) stack = stack.map { if (it is IosPage.History) page else it }
            IosPlayerHost.messages.value =
                getString(if (removed) Res.string.history_removed else Res.string.history_remove_failed)
        }
    }
    fun openHistory() {
        // The last fetch shows at once; the fresh one replaces it.
        val cached = YtMusicRepository.cachedHistory()?.takeIf { it.isNotEmpty() }
        val loading = IosPage.History(cached?.let { UiState.Success(it) } ?: UiState.Loading)
        stack = stack + loading
        scope.launch {
            val songs = YtMusicRepository.history().fold(
                { if (it.isEmpty()) UiState.Error(getString(Res.string.history_empty)) else UiState.Success(it) },
                { if (cached != null) UiState.Success(cached) else UiState.Error(it.message ?: getString(Res.string.something_went_wrong)) },
            )
            stack = stack.map { if (it === loading) IosPage.History(songs) else it }
        }
    }

    // Likes: optimistic via LikeState, rolled back if YouTube refuses (MainViewModel.setLike).
    val likes by LikeState.overrides.collectAsState()
    fun isLiked(id: String) = likes[id] == LikeStatus.LIKE
    fun toggleLike(id: String) {
        val previous = likes[id] ?: LikeStatus.INDIFFERENT
        val next = if (previous == LikeStatus.LIKE) LikeStatus.INDIFFERENT else LikeStatus.LIKE
        LikeState.set(id, next)
        scope.launch { YtMusicRepository.rate(id, next).onFailure { LikeState.set(id, previous) } }
    }
    fun isDisliked(id: String) = likes[id] == LikeStatus.DISLIKE
    fun toggleDislike(id: String) {
        val previous = likes[id] ?: LikeStatus.INDIFFERENT
        val next = if (previous == LikeStatus.DISLIKE) LikeStatus.INDIFFERENT else LikeStatus.DISLIKE
        LikeState.set(id, next)
        scope.launch { YtMusicRepository.rate(id, next).onFailure { LikeState.set(id, previous) } }
        // Android skips ahead when the playing track is the one just disliked.
        if (next == LikeStatus.DISLIKE && player.song?.videoId == id) player.next()
    }

    // Home-screen widgets (IosWidgets), as Android's publishWidgetState and LikedWidgetSongs: what they draw, and
    // their buttons and links, which run here.
    LaunchedEffect(player) {
        snapshotFlow {
            val song = player.song
            WidgetState(
                song?.videoId, song?.title.orEmpty(), song?.artist.orEmpty(), song?.artworkAt(HEADER_ART_PX) ?: song?.thumbnailUrl,
                // What was asked for, not whether audio is out yet: a tap flips the glyph at once (playWhenReady).
                isPlaying = player.isPlaying || player.isLoading,
                hasPrevious = player.hasPrevious, hasNext = player.hasNext,
                isLiked = song != null && isLiked(song.videoId),
                canLike = signedIn && song != null && song.localUri == null,
                shuffleEnabled = shuffle,
            )
        }.distinctUntilChanged().collect { IosWidgets.publish(it) }
    }
    // The lock screen's Like / Favorite, under the widget's rule plus: not a download, not an addon's track —
    // neither has a YouTube rating to set.
    val downloaded by IosDownloads.savedIds.collectAsState()
    fun canLikeOnLockScreen(song: Song?) = signedIn && song != null && song.localUri == null &&
        song.videoId !in downloaded && SourceRegistry.parseTrackKey(song.videoId) == null
    // The colour background behind every page follows the playing song's artwork.
    LaunchedEffect(player.song?.thumbnailUrl) {
        com.music.laya.ui.theme.AmbientArtwork.url.value =
            player.song?.thumbnailUrl.artworkAt(com.music.laya.data.model.ROW_ART_PX)
    }
    LaunchedEffect(player) {
        player.onRemoteLike = { player.song?.takeIf(::canLikeOnLockScreen)?.let { toggleLike(it.videoId) } }
        snapshotFlow { player.song.let { canLikeOnLockScreen(it) to (it != null && isLiked(it.videoId)) } }
            .distinctUntilChanged()
            .collect { (available, liked) -> player.setLockScreenLike(available, liked) }
    }
    LaunchedEffect(Unit) {
        // Only once the library has an answer: signed out is empty, still loading leaves the last row up.
        snapshotFlow { if (!signedIn) emptyList() else (library as? UiState.Success)?.data?.likedSongs?.take(5) }
            .filterNotNull().distinctUntilChanged().collect { songs ->
                IosWidgets.host?.publishLiked(songs.map { it.videoId }, songs.map { it.title }, songs.map { it.artworkAt(ROW_ART_PX) ?: it.thumbnailUrl.orEmpty() })
            }
    }
    // The app icon's long-press menu (Home Screen quick actions), re-titled when the language changes.
    val searchTitle = stringResource(Res.string.search)
    val recognizeTitle = stringResource(Res.string.recognize_title)
    LaunchedEffect(searchTitle, recognizeTitle) {
        platform.UIKit.UIApplication.sharedApplication.shortcutItems = listOf(
            "search" to (searchTitle to "magnifyingglass"),
            "recognize" to (recognizeTitle to "music.mic"),
        ).map { (type, label) ->
            platform.UIKit.UIApplicationShortcutItem(
                type = type,
                localizedTitle = label.first,
                localizedSubtitle = null,
                icon = platform.UIKit.UIApplicationShortcutIcon.iconWithSystemImageName(label.second),
                userInfo = null,
            )
        }
    }
    LaunchedEffect(Unit) {
        RecognitionNotifier.install()
        IosWidgets.ready = true
        try {
            IosWidgets.commands.collect { command ->
                when {
                    command == "toggle" -> player.togglePlayPause()
                    command == "next" -> player.next()
                    command == "previous" -> player.previous()
                    command == "like" -> player.song?.takeIf { signedIn && it.localUri == null }?.let { toggleLike(it.videoId) }
                    command == "shuffle" -> player.setShuffle(!AppSettings.shuffleEnabled.value)
                    command == "open" -> if (player.song != null) nowPlayingOpen = true
                    // The app icon's quick action.
                    command == "search" -> {
                        nowPlayingOpen = false
                        stack = emptyList()
                        tab = 4
                    }
                    // The Control Center control / Shortcuts action: straight to listening.
                    command == "recognize" -> {
                        nowPlayingOpen = false
                        if (stack.lastOrNull() != IosPage.Recognize) stack = stack + IosPage.Recognize
                        com.music.laya.data.recognition.MusicRecognizer.start()
                    }
                    // A recognition result's notification: the page, where the song and history are.
                    command == "recognize_open" -> {
                        nowPlayingOpen = false
                        if (stack.lastOrNull() != IosPage.Recognize) stack = stack + IosPage.Recognize
                    }
                    command.startsWith("play:") -> {
                        val id = command.removePrefix("play:")
                        (library as? UiState.Success)?.data?.likedSongs?.firstOrNull { it.videoId == id }?.let {
                            player.play(listOf(it), 0)
                            nowPlayingOpen = true
                        }
                    }
                }
            }
        } finally {
            IosWidgets.ready = false
        }
    }
    var playlistTarget by remember { mutableStateOf<Song?>(null) }
    var queuePlaylistSongs by remember { mutableStateOf<List<Song>?>(null) }
    var infoTarget by remember { mutableStateOf<Song?>(null) }
    var sleepPicker by remember { mutableStateOf(false) }
    var testSheet by remember { mutableStateOf<String?>(null) } // only set by the LAYA_OPEN=player-output|pipeline hook
    // Replay (Android's MainActivity): the page is a route, the stories and the share sheet draw over everything.
    var replayLandingPage by remember { mutableStateOf(ReplayStoryPage.INTRO) }
    var replayStory by remember { mutableStateOf<ReplayStoryPage?>(null) }
    var showReplayShare by remember { mutableStateOf(false) }
    var replaySharePage by remember { mutableStateOf<ReplayStoryPage?>(null) }
    // The audio/video switch, as the phone's: the playing track's other cut — its music video or its
    // audio-only release — looked up as it starts, and swapped in at the playhead. Pairs a switch has
    // made are remembered, so the way back needs no second lookup. Never in a party: everyone in one
    // hears the same cut.
    val versionPairs = remember { mutableMapOf<String, Song>() }
    var alternateVersion by remember { mutableStateOf<Pair<String, Song>?>(null) }
    // Videos the listener switched to. The switch replaces the queue entry, so coming back to that
    // track later — next, then previous — finds the video: it starts as music again. The one switched
    // to just now is [MusicVideoChoice.watching], playing on, picture up, until the track changes.
    val switchedToVideo = remember { mutableSetOf<String>() }
    val inParty = com.music.laya.data.listentogether.ListenTogether.state.collectAsState().value.inParty
    LaunchedEffect(player.song?.videoId, inParty) {
        val song = player.song
        alternateVersion = null
        MusicVideoChoice.onTrackChanged(song?.videoId)
        // A saved song still offers its music video, streamed; a saved video is never swapped away
        // from the file for a stream of its audio.
        if (song == null || inParty || (song.localUri != null && song.isVideo)) return@LaunchedEffect
        val other = versionPairs[song.videoId] ?: withContext(ioDispatcher) {
            runCatching {
                if (song.isVideo) YtMusicRepository.resolveAudio(song).takeIf { it.videoId != song.videoId }
                else YtMusicRepository.resolveVideo(song)?.takeIf { it.videoId != song.videoId && IosMusicVideo.manifest(it.videoId) != null }
            }.getOrNull()
        }
        if (other != null && player.song?.videoId == song.videoId) {
            alternateVersion = song.videoId to other
            // "Prefer music-only version" plays every video as its audio release; without it, only a
            // video the listener switched to earlier goes back to music when it comes round again.
            val toMusic = AppSettings.preferMusicOnly.value || song.videoId in switchedToVideo
            if (song.isVideo && !other.isVideo && toMusic && MusicVideoChoice.watching.value != song.videoId) {
                player.swapVersion(other) { swapped ->
                    if (swapped) {
                        versionPairs[other.videoId] = song
                        versionPairs[song.videoId] = other
                    }
                }
            }
        }
    }
    val toggleVersion: (() -> Unit)? = alternateVersion
        ?.takeIf { (id, _) -> id == player.song?.videoId }
        ?.let { (_, other) ->
            {
                val from = player.song
                if (other.isVideo) {
                    switchedToVideo += other.videoId
                    MusicVideoChoice.watching.value = other.videoId
                }
                if (from != null) player.swapVersion(other) { swapped ->
                    if (swapped) {
                        versionPairs[other.videoId] = from
                        versionPairs[from.videoId] = other
                    }
                }
            }
        }

    // A track's own rating comes from its menu data; the playing track and the long-pressed one are looked up.
    LaunchedEffect(player.song?.videoId, signedIn) {
        val id = player.song?.videoId ?: return@LaunchedEffect
        if (signedIn) YtMusicRepository.songMenu(id).getOrNull()?.let { LikeState.rememberStated(id, it.likeStatus) }
    }
    LaunchedEffect(menuSong?.videoId, signedIn) {
        val id = menuSong?.videoId ?: return@LaunchedEffect
        if (signedIn) YtMusicRepository.songMenu(id).getOrNull()?.let { LikeState.rememberStated(id, it.likeStatus) }
    }

    fun openDetail(id: String, title: String, subtitle: String = "", thumb: String? = null, type: BrowseType = BrowseType.OTHER) {
        val base = loadingPage(id, title, subtitle, thumb, type)
        stack = stack + IosPage.Detail(base)
        if (id.startsWith(SPOTIFY_PAGE_PREFIX)) {
            scope.launch {
                loadSpotifyPage(id) { change ->
                    val open = stack.any { it is IosPage.Detail && it.page.browseId == id }
                    if (open) stack = stack.map { if (it is IosPage.Detail && it.page.browseId == id) IosPage.Detail(change(it.page)) else it }
                    open
                }
            }
            return
        }
        scope.launch {
            val loaded = loadDetail(base)
            stack = stack.map { if (it is IosPage.Detail && it.page === base) IosPage.Detail(loaded) else it }
            val seen = HashSet<String>()
            var next = loaded.continuation
            while (next != null && seen.add(next)) {
                val more = YtMusicRepository.moreSongs(next).getOrNull() ?: break
                var progressed = false
                stack = stack.map { p ->
                    val cur = (p as? IosPage.Detail)?.page
                    val songs = (cur?.songs as? UiState.Success<List<Song>>)?.data
                    if (cur == null || cur.browseId != base.browseId || songs == null) return@map p
                    val known = songs.mapTo(HashSet()) { it.videoId }
                    val added = more.songs.filter { known.add(it.videoId) }
                    if (added.isEmpty()) return@map p
                    progressed = true
                    IosPage.Detail(cur.copy(songs = UiState.Success(songs + added), continuation = more.continuation))
                }
                if (!progressed) break
                next = more.continuation
            }
        }
    }
    fun openMood(item: MoodGenre) {
        val loading = IosPage.Mood(item, UiState.Loading)
        stack = stack + loading
        scope.launch {
            val shelves = loadMood(item)
            stack = stack.map { if (it === loading) IosPage.Mood(item, shelves) else it }
        }
    }
    fun openShelfItem(item: ShelfItem) {
        item.browseId?.let { openDetail(it, item.title, item.subtitle, item.thumbnailUrl) }
    }
    fun swipe(song: Song) = if (swipeNext) player.playNext(song) else player.addToQueue(song)

    // Search
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(SearchFilter.ALL) }
    var results by remember { mutableStateOf<UiState<List<SearchResult>>?>(null) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var typeahead by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var searchSubmitted by remember { mutableStateOf(false) }
    var searchSource by remember { mutableIntStateOf(0) } // 0 YouTube, 1 Library, 2 Addons
    var addonResults by remember { mutableStateOf<UiState<List<Song>>?>(null) }
    var addonJob by remember { mutableStateOf<Job?>(null) }
    val addonHistory by IosSearchHistory.addonRecent.collectAsState()
    val noAddons = stringResource(Res.string.search_addons_none)
    /** Asks every enabled addon in parallel; a slow or failing one costs only its own rows (Android's runAddonSearch). */
    fun searchAddons() {
        val q = query.trim()
        if (q.isEmpty()) return
        searchSubmitted = true
        suggestions = emptyList(); typeahead = emptyList()
        IosSearchHistory.recordAddon(q)
        addonJob?.cancel()
        val addons = SourceRegistry.activeForAddonSearch()
        if (addons.isEmpty()) { addonResults = UiState.Error(noAddons); return }
        addonResults = UiState.Loading
        addonJob = scope.launch {
            val perAddon = coroutineScope {
                addons.map { addon ->
                    async { withTimeoutOrNull(12_000) { runCatching { addon.search(q, limit = 20) }.getOrDefault(emptyList()) } ?: emptyList() }
                }.map { it.await() }
            }
            // Round-robin, so no single catalogue buries the others.
            addonResults = UiState.Success(buildList {
                for (i in 0 until (perAddon.maxOfOrNull { it.size } ?: 0)) perAddon.forEach { rows -> rows.getOrNull(i)?.let(::add) }
            })
        }
    }
    var searchContinuation by remember { mutableStateOf<String?>(null) }
    var searchLoadingMore by remember { mutableStateOf(false) }
    val searchHistory by IosSearchHistory.recent.collectAsState()
    suspend fun search(anonymous: Boolean = true) {
        if (query.isBlank()) return
        searchSubmitted = true
        suggestions = emptyList(); typeahead = emptyList()
        searchContinuation = null
        results = UiState.Loading
        results = YtMusicRepository.searchPage(query, filter, anonymous).fold(
            { searchContinuation = it.continuation; UiState.Success(it.rows) },
            { UiState.Error(it.message ?: getString(Res.string.something_went_wrong)) },
        )
    }
    fun onQueryChange(value: String) {
        query = value
        searchSubmitted = false
        if (value.isBlank()) { suggestions = emptyList(); typeahead = emptyList(); results = null; addonJob?.cancel(); addonResults = null }
    }
    fun searchFor(term: String) { query = term; scope.launch { search() } }
    // Typing: completions (led by the raw text) and live media, debounced; cancelled by the next keystroke or a submit.
    LaunchedEffect(query, searchSubmitted, searchSource) {
        if (searchSubmitted || searchSource != 0 || query.isBlank()) return@LaunchedEffect
        delay(200)
        val input = query
        coroutineScope {
            launch {
                YtMusicRepository.searchSuggestions(input).getOrNull()?.let { fetched ->
                    if (!searchSubmitted && query == input) {
                        suggestions = listOf(input) + fetched.filterNot { it.equals(input, ignoreCase = true) }
                    }
                }
            }
            launch {
                YtMusicRepository.searchTypeahead(input).getOrNull()?.let { page ->
                    if (!searchSubmitted && query == input) typeahead = page.rows.take(4)
                }
            }
        }
    }
    fun loadMoreSearch() {
        val token = searchContinuation ?: return
        if (searchLoadingMore) return
        searchLoadingMore = true
        scope.launch {
            val f = filter
            YtMusicRepository.searchContinuation(token, f).onSuccess { page ->
                if (f == filter) {
                    val current = (results as? UiState.Success)?.data.orEmpty()
                    results = UiState.Success(current + page.rows)
                    searchContinuation = page.continuation
                }
            }
            searchLoadingMore = false
        }
    }
    fun recordSong(song: Song) = IosSearchHistory.record(
        SearchHistoryEntity(song.videoId, song.title, song.artist, song.thumbnailUrl, EntityType.TRACK),
    )

    // Android's player backfill: a track started from a feed or the queue rarely knows its album and artist pages, so
    // ask once the player is up. The credits and the menu's Open album / Open artist rows go nowhere without them.
    var links by remember { mutableStateOf<Song?>(null) }
    LaunchedEffect(player.song?.videoId, nowPlayingOpen) {
        links = null
        val current = player.song ?: return@LaunchedEffect
        if (nowPlayingOpen && current.needsLinks()) links = YtMusicRepository.trackLinks(current.videoId).getOrNull()
    }
    // Lyrics for the playing song, once its duration is known.
    val song = remember(player.song, links) { player.song?.withLinks(links) }
    var lyrics by remember(song?.videoId) { mutableStateOf<List<LyricLine>?>(null) }
    var lyricsSource by remember(song?.videoId) { mutableStateOf<LyricsSource?>(null) }
    var lyricsChecked by remember(song?.videoId) { mutableStateOf(false) }
    val durationKnown = player.durationMs > 0
    // Per-provider picker state, mirroring MainViewModel: hits are kept so choosing one is instant.
    // A title and artist typed by hand in the lyrics drawer replace the track's tags for every provider.
    val overrideVersion by LyricsOverrides.version.collectAsState()
    var providerStates by remember(song?.videoId, overrideVersion) { mutableStateOf(LyricsSource.entries.associateWith { LyricsProviderState.NOT_FETCHED }) }
    val providerHits = remember(song?.videoId, overrideVersion) { mutableMapOf<LyricsSource, LyricsRepository.Result>() }
    // A provider picked by hand for this track earlier, kept across leaving it and coming back.
    var selectedProvider by remember(song?.videoId, overrideVersion) { mutableStateOf(if (LyricsOverrides[song?.videoId.orEmpty()] != null) null else song?.let { LyricsPicks[it.videoId] }) }
    fun showLyrics(r: LyricsRepository.Result) { lyrics = r.lines; lyricsSource = r.source; lyricsChecked = true }
    fun fetchProvider(s: LyricsSource?) { // null = the automatic lookup across all enabled providers
        val sg = song ?: return
        val all = s == null
        scope.launch {
            val sources = if (all) lyricsSourceSet.takeIf { syncedLyrics }.orEmpty() else setOf(s!!)
            // Switched off (or every source unticked): nothing to look up, as MainViewModel.loadLyrics.
            if (sources.isEmpty()) { lyrics = null; lyricsSource = null; lyricsChecked = true; return@launch }
            val typed = LyricsOverrides[sg.videoId]
            val found = LyricsRepository.lyrics(
                sg.videoId, typed?.title ?: sg.title, typed?.artist ?: sg.artist, player.durationMs, sg.albumName, sources,
                if (all) AppSettings.lyricsSourceOrder.value else listOf(s!!), all && AppSettings.prioritizeSyllableSync.value,
                onSourceStarted = { providerStates = providerStates + (it to LyricsProviderState.FETCHING) },
                onSourceResult = { p, r ->
                    providerStates = providerStates + (p to if (r == null) LyricsProviderState.NOT_FOUND else LyricsProviderState.FOUND)
                    if (r != null) { providerHits[p] = r; if (selectedProvider == p) showLyrics(r) }
                },
                onSourceCancelled = { p ->
                    if (providerStates[p] == LyricsProviderState.FETCHING) providerStates = providerStates + (p to LyricsProviderState.NOT_FETCHED)
                    // A tap during the priority race: honour it with a dedicated request.
                    if (selectedProvider == p) fetchProvider(p)
                },
            )
            if (all) {
                val chosen = selectedProvider?.let(providerHits::get) ?: found
                lyrics = chosen?.lines
                lyricsSource = chosen?.source
                lyricsChecked = true
            }
        }
    }
    LaunchedEffect(song?.videoId, durationKnown, syncedLyrics, lyricsSourceSet, overrideVersion) {
        if (song == null || !durationKnown) return@LaunchedEffect
        // The hand-picked provider alone, as MainViewModel.loadLyrics; the usual race only on a miss.
        val pick = selectedProvider?.takeIf { syncedLyrics && it in lyricsSourceSet }
        if (pick != null) {
            fetchProvider(pick)
            snapshotFlow { providerStates[pick] }.first { it == LyricsProviderState.FOUND || it == LyricsProviderState.NOT_FOUND }
            if (providerStates[pick] == LyricsProviderState.FOUND) return@LaunchedEffect
        }
        fetchProvider(null)
    }
    fun selectProvider(s: LyricsSource) {
        selectedProvider = s
        song?.let { LyricsPicks[it.videoId] = s }
        when (providerStates[s]) {
            LyricsProviderState.FOUND -> providerHits[s]?.let(::showLyrics)
            LyricsProviderState.NOT_FETCHED, null -> fetchProvider(s)
            else -> Unit // FETCHING applies on completion; NOT_FOUND is inert
        }
    }

    // Test hooks: SIMCTL_CHILD_LAYA_ADDON=<url> installs that addon; SIMCTL_CHILD_LAYA_ADDON_PLAY=<query> then
    // plays the first addon hit (what tapping a row in the Addons tab does).
    LaunchedEffect(Unit) {
        val env = NSProcessInfo.processInfo.environment
        if (env.keys.any { it.toString().startsWith("LAYA_") }) { AppSettings.setOnboardingComplete(); AppSettings.connectionSetupDone.value = true } // hooks skip the intro
        if (env["LAYA_NERD"] != null) AppSettings.setShowNerdStats(true)
        (env["LAYA_CROSSFADE"] as? String)?.toIntOrNull()?.let(AppSettings::setCrossfadeSeconds)
        if (env["LAYA_AUTOMIX"] != null) AppSettings.setSmartFadeEnabled(env["LAYA_AUTOMIX"] == "1")
        // LAYA_REORDER=1 moves the first addon down one place; LAYA_UA=<agent> sets the first addon's custom User-Agent.
        SourceRegistry.configs.value.filter { it.kind == SourceKind.ADDON }.let { addons ->
            if (env["LAYA_REORDER"] != null && addons.size > 1) SourceRegistry.reorderAddons(addons.map { it.id }.let { it.drop(1) + it.take(1) })
            (env["LAYA_UA"] as? String)?.let { ua -> addons.firstOrNull()?.let { SourceRegistry.update(it.copy(userAgent = ua)) } }
        }
        // LAYA_ADDON=jiosaavn switches the built-in JioSaavn source on and plays from it.
        if (env["LAYA_ADDON"] == "jiosaavn") SourceRegistry.configs.value.firstOrNull { it.kind == SourceKind.JIOSAAVN }?.let { SourceRegistry.setEnabled(it.id, true) }
        (env["LAYA_ADDON"] as? String)?.takeIf { it != "jiosaavn" }?.let { url ->
            if (SourceRegistry.duplicateOf(url) == null) SourceRegistry.identify(url).getOrNull()?.let(SourceRegistry::add)
        }
        if (env["LAYA_ADDON"] == "jiosaavn") (env["LAYA_ADDON_PLAY"] as? String)?.let { q ->
            SourceRegistry.active().firstOrNull { it.kind == SourceKind.JIOSAAVN }?.search(q, limit = 5)?.let { if (it.isNotEmpty()) player.play(it, 0) }
            return@LaunchedEffect
        }
        (env["LAYA_ADDON_PLAY"] as? String)?.let { q ->
            val wanted = (env["LAYA_ADDON"] as? String)?.let { SourceRegistry.duplicateOf(it)?.id }
            SourceRegistry.active().filterIsInstance<AddonSource>().let { l -> l.firstOrNull { it.configId == wanted } ?: l.firstOrNull() }?.search(q, limit = 20)
                ?.let { if (it.isNotEmpty()) player.play(it, 0) }
        }
    }

    LaunchedEffect(Unit) {
        val env = NSProcessInfo.processInfo.environment
        // LAYA_SEEK_TEST=<seconds,seconds,...> seeks there in turn (12 s apart) once the track plays.
        (env["LAYA_SEEK_TEST"] as? String)?.let { list ->
            while (player.durationMs <= 0 || !player.isPlaying) kotlinx.coroutines.delay(500)
            kotlinx.coroutines.delay(8_000)
            list.split(',').mapNotNull { it.trim().toLongOrNull() }.forEach { s ->
                println("LAYA_SEEK_TEST: seek to ${s}s")
                player.seekTo(s * 1000)
                kotlinx.coroutines.delay(12_000)
            }
        }
        // LAYA_KARAOKE=1 turns neural karaoke on once the track plays (it goes off by itself at the next track).
        if (env["LAYA_KARAOKE"] == "1") {
            while (player.durationMs <= 0 || !player.isPlaying) kotlinx.coroutines.delay(500)
            com.music.laya.playback.Karaoke.setEnabled(true)
        }
    }

    // Test hook: `simctl launch` with SIMCTL_CHILD_LAYA_AUTOPLAY=<query> searches and plays the first hit.
    LaunchedEffect(Unit) {
        val q = NSProcessInfo.processInfo.environment["LAYA_AUTOPLAY"] as? String ?: return@LaunchedEffect
        YtMusicRepository.search(q, SearchFilter.SONGS).getOrNull()
            ?.mapNotNull { (it as? SearchResult.Track)?.song ?: (it as? SearchResult.TopTrack)?.song }
            ?.let { if (it.isNotEmpty()) player.play(it, 0) }
        // LAYA_SEEK_END=<seconds> jumps that far from the end of the first track once it plays, to watch the transition.
        (NSProcessInfo.processInfo.environment["LAYA_SEEK_END"] as? String)?.toLongOrNull()?.let { s ->
            while (player.durationMs <= 0 || !player.isPlaying) kotlinx.coroutines.delay(500)
            // With Automix on, wait until both tracks of the pair are measured, so the jump lands on a planned blend.
            if (AppSettings.smartFadeEnabled.value) {
                val ready = setOf(com.music.laya.data.settings.TrackAnalysisState.ANALYSED, com.music.laya.data.settings.TrackAnalysisState.REFINING)
                while (AppSettings.smartAnalysis.value.let { it.current !in ready || it.next !in ready }) kotlinx.coroutines.delay(2000)
                println("LAYA_SEEK_END: both tracks analysed; jumping")
            }
            player.seekTo(player.durationMs - s * 1000)
        }
    }

    // A tapped invite link opens the Listen Together page, which asks before joining.
    LaunchedEffect(invite) {
        if (invite != null && stack.lastOrNull() !== IosPage.ListenTogether) stack = stack + IosPage.ListenTogether
    }

    // Test hooks: SIMCTL_CHILD_LAYA_DOWNLOAD=<search text> downloads its top song result; LAYA_PLAY_DOWNLOADS=1 plays the Downloads page's first song.
    LaunchedEffect(Unit) {
        val env = NSProcessInfo.processInfo.environment
        (env["LAYA_DOWNLOAD"] as? String)?.let { q ->
            YtMusicRepository.search(q, SearchFilter.SONGS).getOrNull()
                ?.firstNotNullOfOrNull { (it as? SearchResult.Track)?.song ?: (it as? SearchResult.TopTrack)?.song }
                ?.let { println("LAYA_DOWNLOAD ${it.videoId} ${it.title}"); IosDownloads.enqueue(it) }
        }
        if (env["LAYA_PLAY_DOWNLOADS"] != null) {
            kotlinx.coroutines.delay(2_000)
            (IosDownloads.page().songs as? UiState.Success)?.data?.let { if (it.isNotEmpty()) player.play(it, 0) }
        }
    }

    val replayOpen = stack.lastOrNull() === IosPage.Replay || replayStory != null || showReplayShare || (tab == 3 && stack.isEmpty())
    val (replay, setReplayPeriod) = rememberReplayState(replayOpen)
    val replayCards = remember(replay.summary) { replay.summary?.takeUnless { it.isEmpty }?.cards().orEmpty() }
    // Debug only: SIMCTL_CHILD_LAYA_SEED_PLAYS=1 fills the listening record with fake plays (never set in normal use).
    LaunchedEffect(Unit) {
        if (NSProcessInfo.processInfo.environment["LAYA_SEED_PLAYS"] != null) seedFakePlays()
    }

    // Test hook: SIMCTL_CHILD_LAYA_OPEN=player | settings | search | artist:<name> opens that screen.
    LaunchedEffect(Unit) {
        val what = NSProcessInfo.processInfo.environment["LAYA_OPEN"] as? String ?: return@LaunchedEffect
        when {
            what == "player" -> { kotlinx.coroutines.delay(12_000); nowPlayingOpen = true }
            // player-menu | player-sleep | player-info | player-output | player-pipeline: the player with that sheet raised.
            what.startsWith("player-") -> {
                kotlinx.coroutines.delay(12_000); if (!what.endsWith("output") && !what.endsWith("pipeline") && !what.endsWith("share")) nowPlayingOpen = true; kotlinx.coroutines.delay(2_000)
                when (what.removePrefix("player-")) {
                    "menu" -> menuSong = player.song
                    "sleep" -> sleepPicker = true
                    "info" -> infoTarget = player.song
                    "output" -> testSheet = "output"
                    "pipeline" -> testSheet = "pipeline"
                    "share" -> testSheet = "lyrics"
                }
            }
            what == "settings" -> stack = stack + IosPage.Settings
            // replay | replay:weekly|monthly|yearly|lifetime | replay-story:<PAGE> | replay-share[:<PAGE>]
            what.startsWith("replay") -> {
                val arg = what.substringAfter(':', "")
                if (what.startsWith("replay:")) {
                    kotlinx.coroutines.delay(1_000)
                    setReplayPeriod(when (arg) { "weekly" -> ReplayPeriod.THIS_WEEK; "monthly" -> ReplayPeriod.THIS_MONTH; "lifetime" -> ReplayPeriod.ALL_TIME; else -> ReplayPeriod.THIS_YEAR })
                }
                stack = stack + IosPage.Replay
                if (what.startsWith("replay-")) {
                    kotlinx.coroutines.delay(3_000)
                    val page = ReplayStoryPage.entries.firstOrNull { it.name.equals(arg, true) }
                    if (what.startsWith("replay-story")) replayStory = page ?: ReplayStoryPage.INTRO
                    else { replaySharePage = page; showReplayShare = true }
                }
            }
            what == "downloads" -> stack = stack + IosPage.Detail(IosDownloads.page())
            what == "search" -> tab = 4
            what == "library" -> tab = 3
            what == "sources" -> stack = stack + IosPage.Sources
            what == "party" -> stack = stack + IosPage.ListenTogether
            what.startsWith("artist:") -> YtMusicRepository.search(what.removePrefix("artist:"), SearchFilter.ARTISTS).getOrNull()
                ?.firstNotNullOfOrNull { (it as? SearchResult.Browse)?.item }
                ?.let { openDetail(it.browseId, it.title, it.subtitle, it.thumbnailUrl, it.type) }
        }
    }

    val homeList = rememberLazyListState()
    val exploreList = rememberLazyListState()
    val libraryList = rememberLazyListState()
    val searchList = rememberLazyListState()
    val homePull = rememberPullToRefreshState()
    val explorePull = rememberPullToRefreshState()
    val libraryPull = rememberPullToRefreshState()
    val mixesList = rememberLazyListState()
    val mixesPull = rememberPullToRefreshState()
    val tabs = remember {
        listOf(
            BottomTab("Home", Icons.Filled.Home),
            BottomTab("Explore", Icons.Filled.Explore),
            BottomTab("Radio", Icons.Filled.Radio),
            BottomTab("Library", Icons.Filled.LibraryMusic),
            BottomTab("Search", Icons.Filled.Search),
        )
    }
    val navBarScroll = rememberFloatingTabBarScrollConnection()
    var barHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current

    LayaTheme(darkTheme = darkTheme, systemFont = systemFont) {
        // The glass samples this layer; opaque like Android's, so it has something to blur.
        val windowBackground = MaterialTheme.colorScheme.background
        // Melo's colour background behind every page (drawn in its own layer below), inside the layer
        // the glass samples. iOS's icons all draw the gradient logo.
        val ambient = com.music.laya.ui.theme.rememberAmbientBackground(com.music.laya.ui.theme.ambientIdleColors(clearIcon = false))
        val appBackdrop = rememberLayerBackdrop(onDraw = remember(windowBackground) { { drawRect(windowBackground); drawContent() } })
        CompositionLocalProvider(LocalLiquidGlassEnabled provides true, LocalAppBackdrop provides appBackdrop, LocalImageSharer provides IosImageSharer, com.music.laya.ui.share.LocalVideoSharer provides IosVideoSharer) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                // In landscape the notch and Dynamic Island sit on a side edge; keep pages, tab bar and mini player clear of it.
                BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                    val noPadding = PaddingValues(bottom = barHeight)
                    Box(Modifier.fillMaxSize().layerBackdrop(appBackdrop).nestedScroll(navBarScroll)) {
                        // In a layer of its own, so its drift redraws only itself, not the pages over it.
                        com.music.laya.ui.theme.AmbientBackgroundLayer(ambient, Modifier.matchParentSize())
                        // A detail page draws its own header up under the status bar (as Android's edge to edge does), so only the other pages are inset here.
                        // Pages that draw behind the status bar themselves (Android's edge-to-edge detail and Replay).
                        val onDetail = stack.lastOrNull() is IosPage.Detail || stack.lastOrNull() === IosPage.Replay
                        Box(Modifier.fillMaxSize().then(if (onDetail) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars))) {
                            val top = stack.lastOrNull()
                            when (if (top == null) tab else -1) {
                            -1 -> {
                                when (top) {
                                    is IosPage.Detail -> key(top) {
                                        var activeShelf by remember { mutableStateOf<HomeShelf?>(null) }
                                        // The Downloads page is rebuilt as songs are saved or deleted.
                                        val downloaded by IosDownloads.savedIds.collectAsState()
                                        val loaded = if (top.page.browseId == DOWNLOADS_BROWSE_ID) remember(downloaded) { IosDownloads.page() } else top.page
                                        // The release's save and the artist's subscribe star, as Android's toggleLibrary /
                                        // toggleSubscription: flipped at once, put back if YouTube refuses, and the Library
                                        // reloaded once it takes, since its Albums / Subscriptions shelves are now out of date.
                                        var saved by remember { mutableStateOf(loaded.library?.saved) }
                                        var subscribed by remember { mutableStateOf(loaded.subscription?.subscribed) }
                                        val page = loaded.copy(
                                            library = loaded.library?.let { it.copy(saved = saved ?: it.saved) },
                                            subscription = loaded.subscription?.let { it.copy(subscribed = subscribed ?: it.subscribed) },
                                        )
                                        fun toggle(target: Boolean, show: (Boolean) -> Unit, write: suspend () -> Result<Unit>) {
                                            show(target)
                                            scope.launch { if (write().isSuccess) loadLibrary() else show(!target) }
                                        }
                                        DetailScreen(
                                            page = page,
                                            // Both are the account's, so a guest isn't shown the buttons.
                                            onToggleLibrary = page.library?.takeIf { signedIn }?.let { lib ->
                                                { toggle(!lib.saved, { saved = it }) { YtMusicRepository.setSaved(lib.playlistId, !lib.saved) } }
                                            },
                                            onToggleSubscription = page.subscription?.takeIf { signedIn }?.let { sub ->
                                                { toggle(!sub.subscribed, { subscribed = it }) { YtMusicRepository.setSubscribed(sub.channelId, !sub.subscribed) } }
                                            },
                                            currentSong = song,
                                            isPlaying = player.isPlaying,
                                            onSongClick = { songs, i ->
                                                // A Spotify page lists songs not (or never) found on YouTube Music; play the rest in order.
                                                val picked = songs.getOrNull(i)
                                                if (picked?.isUnresolvedSpotify != true) {
                                                    val playable = songs.filterNot { it.isUnresolvedSpotify }
                                                    player.play(playable, playable.indexOf(picked).coerceAtLeast(0))
                                                }
                                            },
                                            onSongLongPress = { menuSong = it },
                                            onSongSwipe = ::swipe,
                                            onShuffle = { songs ->
                                                if (songs.isNotEmpty()) {
                                                    AppSettings.setShuffleEnabled(true)
                                                    player.play(songs, songs.indices.random())
                                                }
                                            },
                                            onSectionItemClick = { item ->
                                                item.browseId?.let { openDetail(it, item.title, item.subtitle, item.thumbnailUrl, BrowseType.ALBUM) }
                                            },
                                            onArtistClick = { id, name -> openDetail(id, name, artistLabel, null, BrowseType.ARTIST) },
                                            onAddSuggested = {}, // needs sign-in
                                            contentPadding = noPadding,
                                            activeShelf = activeShelf,
                                            onActiveShelfChange = { activeShelf = it },
                                        )
                                    }
                                    is IosPage.Mood -> MoodGenrePlaylistsScreen(
                                        title = top.item.title,
                                        state = top.shelves,
                                        listState = rememberLazyListState(),
                                        onItemClick = { item ->
                                            item.toSong()?.let { player.play(listOf(it), 0) } // AutoPlay carries on as the radio
                                                ?: openShelfItem(item)
                                        },
                                        onRetry = { stack = stack.dropLast(1); openMood(top.item) },
                                        contentPadding = PaddingValues(top = 56.dp, bottom = barHeight),
                                    )
                                    IosPage.Replay -> ReplayScreen(
                                        state = replay,
                                        holder = account?.name.orEmpty(),
                                        onPeriodChange = setReplayPeriod,
                                        onOpenStory = { replayStory = it },
                                        // Android starts a station off the tapped track; AutoPlay carries on as the radio here.
                                        onPlaySong = { player.play(listOf(it), 0) },
                                        onOpenArtist = { id, name ->
                                            if (id != null) openDetail(id, name, artistLabel, null, BrowseType.ARTIST)
                                            else scope.launch {
                                                YtMusicRepository.search(name, SearchFilter.ARTISTS).getOrNull()
                                                    ?.firstNotNullOfOrNull { (it as? SearchResult.Browse)?.item }
                                                    ?.let { openDetail(it.browseId, it.title, it.subtitle, it.thumbnailUrl, it.type) }
                                            }
                                        },
                                        onOpenAlbum = { id, title, artist, art ->
                                            if (id != null) openDetail(id, title, artist.orEmpty(), art, BrowseType.ALBUM)
                                        },
                                        onShare = { replaySharePage = null; showReplayShare = true },
                                        contentPadding = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 64.dp, bottom = barHeight),
                                        landingPage = replayLandingPage,
                                    )
                                    IosPage.Settings -> SettingsScreen(
                                        windowWidth = this@BoxWithConstraints.maxWidth,
                                        signedIn = signedIn,
                                        account = account,
                                        onSignIn = { showLogin = true },
                                        onSignOut = { scope.launch { IosAuth.signOut() } },
                                        contentPadding = PaddingValues(top = 56.dp, bottom = barHeight),
                                        // Opens the account page; Last.fm / Spotify / Discord live behind it on Android (5e).
                                        onEqualizer = { stack = stack + IosPage.Equalizer },
                                        onOpenReplay = { replayLandingPage = ReplayStoryPage.INTRO; stack = stack + IosPage.Replay },
                                        onSources = { stack = stack + IosPage.Sources },
                                        onListenTogether = { stack = stack + IosPage.ListenTogether },
                                        onConnection = { connectionOpen = true },
                                        onAccountScrobbling = { stack = stack + IosPage.Account },
                                        onSpotifyCanvasAuth = { stack = stack + IosPage.Account },
                                        onEditSignatureApi = { editingSignatureApi = true },
                                    )
                                    IosPage.Spotify -> SpotifyLibraryScreen(
                                        onOpenPlaylist = { openDetail(SPOTIFY_PAGE_PREFIX + it.id, it.name, it.owner ?: "Spotify", it.imageUrl, BrowseType.PLAYLIST) },
                                        onOpenLogin = { showSpotifyLogin = true },
                                        contentPadding = PaddingValues(top = 56.dp, bottom = barHeight),
                                    )
                                    IosPage.ListenTogether -> ListenTogetherScreen(
                                        signedIn = signedIn,
                                        inviteCode = invite?.code,
                                        inviteServer = invite?.serverUrl,
                                        onInviteHandled = JamInviteLink::handled,
                                        onSignIn = { showLogin = true },
                                        contentPadding = PaddingValues(top = 56.dp, bottom = barHeight),
                                        onEditServer = { editingPartyServer = true },
                                    )
                                    IosPage.Sources -> SourcesPage(
                                        contentPadding = PaddingValues(top = 56.dp, bottom = barHeight),
                                        onVerify = { provider, configId -> verifying = provider to configId },
                                    )
                                    IosPage.Equalizer -> EqualizerScreen(
                                        contentPadding = PaddingValues(top = 56.dp, bottom = barHeight),
                                    )
                                    IosPage.Account -> IosAccountPage(
                                        signedIn = signedIn,
                                        account = account,
                                        onSignIn = { showLogin = true },
                                        // Removes the login in use; the next one takes over.
                                        onSignOut = { scope.launch { IosAuth.activeAccountId.value?.let { IosAuth.remove(it) } } },
                                        onSpotify = { if (spotifyConnected) stack = stack + IosPage.Spotify else showSpotifyLogin = true },
                                        onSpotifyDisconnect = { scope.launch { IosSpotify.signOut() } },
                                        contentPadding = PaddingValues(top = 56.dp, bottom = barHeight),
                                    )
                                    is IosPage.History -> HistoryScreen(
                                        state = top.songs,
                                        listState = rememberLazyListState(),
                                        currentSong = song,
                                        isPlaying = player.isPlaying,
                                        onSongClick = { songs, i -> player.play(songs, i) },
                                        onSongLongPress = { menuSong = it; menuFromHistory = true },
                                        onSongSwipe = ::swipe,
                                        onRetry = { stack = stack.dropLast(1); openHistory() },
                                        contentPadding = PaddingValues(top = 56.dp, bottom = barHeight),
                                    )
                                    IosPage.Recognize -> com.music.laya.ui.screens.RecognitionScreen(
                                        // The microphone prompt, if one is needed, is asked by the recorder itself.
                                        onListen = { com.music.laya.data.recognition.MusicRecognizer.start() },
                                        onPlay = { s -> player.play(listOf(s), 0); nowPlayingOpen = true },
                                        contentPadding = PaddingValues(top = 56.dp, bottom = barHeight),
                                        // Control Center controls arrived in iOS 18 (LayaWidgets' RecognizeControl).
                                        shortcut = com.music.laya.ui.screens.RecognitionShortcut.CONTROL_CENTER.takeIf {
                                            (platform.UIKit.UIDevice.currentDevice.systemVersion.substringBefore('.').toIntOrNull() ?: 0) >= 18
                                        },
                                    )
                                    is IosPage.ShowAll -> LibraryGridPage(
                                        shelf = top.shelf,
                                        gridState = rememberLazyGridState(),
                                        onItemClick = { it.toSong()?.let { s -> player.play(listOf(s), 0) } ?: openShelfItem(it) },
                                        onItemLongPress = { it.toSong()?.let { s -> menuSong = s } },
                                        contentPadding = PaddingValues(top = 56.dp, bottom = barHeight),
                                    )
                                    null -> Unit
                                }
                            }
                            0 -> HomeScreen(
                                state = home,
                                listState = homeList,
                                onItemClick = { item, shelfTitle ->
                                    // The tapped card plus the rest of its shelf's tracks as the queue.
                                    val shelf = (home as? UiState.Success)?.data?.firstOrNull { it.title == shelfTitle }
                                    val tracks = shelf?.items?.songs().orEmpty()
                                    val tapped = item.toSong()
                                    when {
                                        tapped == null -> openShelfItem(item)
                                        else -> player.play(tracks.ifEmpty { listOf(tapped) },
                                            tracks.indexOfFirst { it.videoId == tapped.videoId }.coerceAtLeast(0))
                                    }
                                },
                                onItemLongPress = { it.toSong()?.let { s -> menuSong = s } },
                                onRetry = { scope.launch { home = UiState.Loading; loadHome() } },
                                refreshing = homeRefreshing,
                                onRefresh = { scope.launch { homeRefreshing = true; loadHome(); homeRefreshing = false } },
                                pullState = homePull,
                                contentPadding = noPadding,
                                title = stringResource(Res.string.listen_now),
                                signedIn = signedIn,
                                onSignIn = { showLogin = true },
                                currentSong = song,
                                isPlaying = player.isPlaying,
                                onLoadMore = ::loadMoreHome,
                                loadingMore = homePaging || homePending > 0,
                                recentlyPlayedLoading = recentsLoading,
                                dials = com.music.laya.ui.home.HomeDialInputs(
                                    chips = homeChips,
                                    selectedChip = homeChip,
                                    onSelectChip = { picked ->
                                        homeChip = picked
                                        homeChipJob?.cancel()
                                        if (picked != null) {
                                            homeChipShelves = UiState.Loading
                                            homeChipJob = scope.launch {
                                                YtMusicRepository.home(picked.params)
                                                    .onSuccess { homeChipShelves = UiState.Success(it.shelves) }
                                                    .onFailure { homeChipShelves = UiState.Error(friendly(it)) }
                                            }
                                        }
                                    },
                                    chipShelves = homeChipShelves,
                                    library = (library as? UiState.Success)?.data,
                                    onHistory = if (signedIn) ({ openHistory() }) else null,
                                ),
                            )
                            1 -> ExploreScreen(
                                state = explore,
                                listState = exploreList,
                                onCategoryClick = ::openMood,
                                onRetry = { scope.launch { explore = UiState.Loading; loadExplore() } },
                                refreshing = false,
                                onRefresh = { scope.launch { loadExplore() } },
                                pullState = explorePull,
                                contentPadding = noPadding,
                            )
                            2 -> MixesScreen(
                                title = stringResource(Res.string.radio),
                                state = mixes,
                                signedIn = signedIn,
                                listState = mixesList,
                                // A mix opens as the playlist it is, as its card does on Home.
                                onItemClick = ::openShelfItem,
                                onRetry = { scope.launch { mixes = UiState.Loading; loadMixes() } },
                                onSignIn = { showLogin = true },
                                moodStations = moodStations,
                                refreshing = mixesRefreshing,
                                onRefresh = { scope.launch { mixesRefreshing = true; loadMixes(); mixesRefreshing = false } },
                                pullState = mixesPull,
                                contentPadding = noPadding,
                            )
                            3 -> LibraryScreen(
                                signedIn = signedIn,
                                state = library,
                                listState = libraryList,
                                onShelfItemClick = {
                                    if (it.browseId == SPOTIFY_BROWSE_ID) stack = stack + IosPage.Spotify
                                    else if (it.browseId == DOWNLOADS_BROWSE_ID) stack = stack + IosPage.Detail(IosDownloads.page())
                                    else it.toSong()?.let { s -> player.play(listOf(s), 0) } ?: openShelfItem(it)
                                },
                                onShelfItemLongPress = { it.toSong()?.let { s -> menuSong = s } },
                                onNewPlaylist = {},
                                onShowAll = { stack = stack + IosPage.ShowAll(it) },
                                replay = {
                                    LibraryReplayEntry(
                                        cards = replayCards,
                                        loading = replay.loading,
                                        holder = account?.name.orEmpty(),
                                        memberSince = replay.memberSince,
                                        onOpenReplay = { page -> replayLandingPage = page; stack = stack + IosPage.Replay },
                                    )
                                },
                                onSignIn = { showLogin = true },
                                onRetry = { scope.launch { library = UiState.Loading; loadLibrary() } },
                                refreshing = libraryRefreshing,
                                onRefresh = { scope.launch { libraryRefreshing = true; loadLibrary(); libraryRefreshing = false } },
                                pullState = libraryPull,
                                contentPadding = noPadding,
                                onImportSpotifyPlaylist = { if (signedIn) showSpotifyImport = true else showLogin = true },
                                links = listOfNotNull(
                                    LibraryLink(
                                        item = ShelfItem(
                                            title = stringResource(Res.string.downloads),
                                            subtitle = stringResource(Res.string.downloaded_songs),
                                            thumbnailUrl = null,
                                            videoId = null,
                                            browseId = DOWNLOADS_BROWSE_ID,
                                        ),
                                        icon = Icons.Rounded.Download,
                                    ),
                                    // Only while signed in to Spotify; it opens that account's playlists rather than a browse page.
                                    LibraryLink(
                                        item = ShelfItem(
                                            title = stringResource(Res.string.spotify),
                                            subtitle = stringResource(Res.string.spotify_library_subtitle),
                                            thumbnailUrl = null,
                                            videoId = null,
                                            browseId = SPOTIFY_BROWSE_ID,
                                        ),
                                        icon = Icons.Rounded.Cloud,
                                        logo = Res.drawable.spotify_logo,
                                    ).takeIf { spotifyConnected },
                                ),
                                deviceItems = emptyList(),
                            )
                            else -> SearchScreen(
                                query = query,
                                onQueryChange = ::onQueryChange,
                                filter = filter,
                                currentSong = song,
                                isPlaying = player.isPlaying,
                                onFilterChange = { filter = it; scope.launch { search() } },
                                results = results,
                                loadingMore = searchLoadingMore,
                                onLoadMore = ::loadMoreSearch,
                                listState = searchList,
                                scrollResetTrigger = 0,
                                focusRequested = false,
                                onFocusHandled = {},
                                onSongClick = { songs, i ->
                                    focusManager.clearFocus()
                                    songs.getOrNull(i)?.let(::recordSong)
                                    player.play(songs, i)
                                },
                                onSongLongPress = { menuSong = it },
                                onSongSwipe = ::swipe,
                                onTopResultPlay = { focusManager.clearFocus(); recordSong(it); player.play(listOf(it), 0) },
                                onTopResultPlaylist = { recordSong(it); menuSong = it },
                                onBrowseClick = {
                                    focusManager.clearFocus()
                                    IosSearchHistory.record(SearchHistoryEntity(
                                        it.browseId, it.title, it.subtitle, it.thumbnailUrl,
                                        when (it.type) {
                                            BrowseType.ALBUM -> EntityType.ALBUM
                                            BrowseType.ARTIST -> EntityType.ARTIST
                                            BrowseType.PLAYLIST -> EntityType.PLAYLIST
                                            else -> EntityType.TRACK
                                        },
                                    ))
                                    openDetail(it.browseId, it.title, it.subtitle, it.thumbnailUrl, it.type)
                                },
                                history = searchHistory,
                                suggestions = suggestions,
                                typeaheadResults = typeahead,
                                onSubmit = { if (searchSource == 2) searchAddons() else scope.launch { search(anonymous = false) } },
                                onSuggestionClick = ::searchFor,
                                onHistoryClick = { e ->
                                    focusManager.clearFocus()
                                    val s = e.toSong()
                                    when {
                                        s != null -> player.play(listOf(s), 0)
                                        e.id.startsWith("q:") -> searchFor(e.title)
                                        else -> openDetail(e.id, e.title, e.subtitle, e.artworkUrl)
                                    }
                                },
                                onHistoryRemove = IosSearchHistory::remove,
                                onHistoryClear = IosSearchHistory::clear,
                                onTypeaheadLongPress = { menuSong = it },
                                sourceSwitcher = {
                                    SegmentedControl(
                                        options = listOf(
                                            stringResource(Res.string.search_source_youtube),
                                            stringResource(Res.string.library),
                                            stringResource(Res.string.search_source_addons),
                                        ),
                                        selectedIndex = searchSource,
                                        onSelect = {
                                            searchSource = it
                                            suggestions = emptyList(); typeahead = emptyList()
                                            if (it == 0 && query.isNotBlank()) scope.launch { search() }
                                            if (it == 2 && query.isNotBlank()) searchAddons()
                                        },
                                    )
                                },
                                // No Local Music folder on iOS yet: it answers "nothing", as Android does with none.
                                searchingLibrary = searchSource == 1,
                                libraryResults = if (query.isBlank()) null else UiState.Success(emptyList()),
                                searchingAddons = searchSource == 2,
                                addonResults = addonResults,
                                addonHistory = addonHistory,
                                onAddonHistoryClick = { query = it; searchAddons() },
                                onAddonHistoryRemove = IosSearchHistory::removeAddon,
                                onAddonHistoryClear = IosSearchHistory::clearAddons,
                                contentPadding = noPadding,
                                // The field lives in the top row beside the avatar (below), as in Android's top bar.
                                showField = false,
                                topPadding = 60.dp,
                            )
                        }
                            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = barHeight))
                            if (stack.isEmpty()) {
                                Row(
                                    Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (tab == 4) {
                                        SearchField(
                                            query = query,
                                            onQueryChange = ::onQueryChange,
                                            onSubmit = { if (searchSource == 2) searchAddons() else scope.launch { search(anonymous = false) } },
                                            placeholder = stringResource(
                                                when (searchSource) {
                                                    1 -> Res.string.search_library_hint
                                                    2 -> Res.string.search_addons_hint
                                                    else -> Res.string.search_hint
                                                },
                                            ),
                                            modifier = Modifier.weight(1f),
                                            trailing = {
                                                VoiceSearchButton(
                                                    onPartial = ::onQueryChange,
                                                    onResult = { spoken ->
                                                        onQueryChange(spoken)
                                                        if (searchSource == 2) searchAddons() else scope.launch { search(anonymous = false) }
                                                    },
                                                )
                                                IconButton(onClick = { stack = stack + IosPage.Recognize }) {
                                                    Icon(
                                                        com.music.laya.ui.screens.RecognitionIcon,
                                                        contentDescription = stringResource(Res.string.recognize_title),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            },
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    } else Spacer(Modifier.weight(1f))
                                    IosTopPill(
                                        account = account,
                                        onHistory = if (tab == 3 && signedIn) ({ openHistory() }) else null,
                                        onAccount = { stack = stack + IosPage.Settings },
                                    )
                                }
                            } else {
                                IconButton(
                                    // A settings category closes before Settings itself does.
                                    onClick = {
                                        val onSettings = stack.lastOrNull() === IosPage.Settings
                                        if (!(onSettings && com.music.laya.ui.screens.SettingsPages.closePage())) stack = stack.dropLast(1)
                                    },
                                    modifier = Modifier.align(Alignment.TopStart).then(if (onDetail) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier).padding(8.dp)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f), CircleShape),
                                ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                                if (stack.last() === IosPage.ListenTogether) {
                                    PartyPing(Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 20.dp))
                                }
                                if (stack.last() === IosPage.Replay) { // Android's Replay keeps the account in its top bar
                                    Box(Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.statusBars).padding(top = 8.dp, end = 8.dp)) {
                                        IosTopPill(account = account, onHistory = null, onAccount = { stack = stack + IosPage.Settings })
                                    }
                                }
                            }
                        }
                    }
                    // AutoMix's artwork transition in the docked mini player, owned here where the queue is known.
                    val miniAutoMixArtwork = rememberMiniAutoMixArtwork(song, player.queue, player.index)
                    CompositionLocalProvider(LocalMiniAutoMixArtwork provides miniAutoMixArtwork) {
                    GlassNavBar(
                        tabs = tabs,
                        selectedIndex = tab,
                        onTabSelected = { focusManager.clearFocus(); tab = it; stack = emptyList() },
                        scrollConnection = navBarScroll,
                        song = song,
                        isPlaying = player.isPlaying,
                        isLoading = player.isLoading,
                        onPlayPause = player::togglePlayPause,
                        onNext = player::next,
                        onPrevious = player::previous,
                        onExpand = sheetMotion::open,
                        dock = playerDock,
                        pull = sheetMotion,
                        modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged {
                            barHeight = with(density) { it.height.toDp() }
                        },
                    )
                    }

                    AnimatedVisibility(
                        visible = !onboardingComplete,
                        enter = EnterTransition.None,
                        exit = slideOutVertically { it },
                    ) {
                        OnboardingScreen(
                            signedIn = signedIn,
                            initialName = "",
                            onNameChosen = {}, // Phase 6: Listen Together nickname
                            onSignIn = { showLogin = true },
                            onFinish = AppSettings::setOnboardingComplete,
                        )
                    }

                    // Before the welcome on a first run (it draws over it), and from Settings > Connection.
                    AnimatedVisibility(
                        visible = !connectionSetupDone || connectionOpen,
                        enter = EnterTransition.None,
                        exit = slideOutVertically { it },
                    ) {
                        val wgScope by AppSettings.proxyScope.collectAsState()
                        val wgConf by AppSettings.wireGuardConf.collectAsState()
                        val wgCustom by AppSettings.customProxy.collectAsState()
                        ConnectionSetupScreen(
                            initialScope = wgScope,
                            initialConf = wgConf,
                            initialCustomProxy = wgCustom,
                            tunnelUp = if (wgConf.isBlank()) null else IosConnection.native?.tunnelUp(),
                            onPickFile = { done ->
                                IosConnection.native?.pickConf(object : ConfSink {
                                    override fun deliver(text: String?) = done(text)
                                }) ?: done(null)
                            },
                            readClipboard = IosConnection::clipboardText,
                            language = IosConnection.language(),
                            onApply = { newScope, conf, custom, lang, restart ->
                                AppSettings.setConnection(newScope, conf, custom)
                                IosConnection.setLanguage(lang)
                                connectionOpen = false
                                if (restart) IosConnection.exitSoon()
                            },
                        )
                    }

                    menuSong?.let { held ->
                        val pinnedOriginals by IosOriginalVersion.pinned.collectAsState()
                        // As Android's menu: a row from search, recents or a feed is looked up as the menu opens.
                        var menuLinks by remember(held.videoId) { mutableStateOf<Song?>(null) }
                        LaunchedEffect(held.videoId) {
                            if (held.needsLinks()) menuLinks = YtMusicRepository.trackLinks(held.videoId).getOrNull()
                        }
                        val m = remember(held, menuLinks) { held.withLinks(menuLinks) }
                        IosSongMenu(
                            song = m,
                            onDismiss = { menuSong = null },
                            onPlayNext = { player.playNext(m) },
                            onAddToQueue = { player.addToQueue(m) },
                            // Pushed over whatever is under the player, which closes so the page is seen.
                            onOpenAlbum = { sheetMotion.close(); openDetail(it, m.albumName ?: m.title, m.artist, m.thumbnailUrl, BrowseType.ALBUM) },
                            onOpenArtist = { sheetMotion.close(); openDetail(it, m.artist, artistLabel, null, BrowseType.ARTIST) },
                            liked = if (signedIn) isLiked(m.videoId) else null,
                            onToggleLike = { toggleLike(m.videoId) },
                            disliked = if (signedIn) isDisliked(m.videoId) else null,
                            onToggleDislike = { toggleDislike(m.videoId) },
                            onAddToPlaylist = if (signedIn) ({ playlistTarget = m }) else null,
                            onSongInfo = { infoTarget = m },
                            onRemoveFromHistory = if (menuFromHistory && YtMusicRepository.canRemoveFromHistory(m.videoId)) {
                                { removeFromHistory(listOf(m)) }
                            } else null,
                            // Android: sleep timer and Copy log are the player menu's own rows.
                            sleepStatus = player.sleepMinutes?.let { "$it min" } ?: if (player.sleepAfterTrack) "End of track" else null,
                            onSleepTimer = if (nowPlayingOpen) ({ sleepPicker = true }) else null,
                            onRevertToOriginal = if (nowPlayingOpen && m.videoId == song?.videoId && player.playingFromSource &&
                                m.videoId !in pinnedOriginals && IosDownloads.fileUrl(m.videoId) == null
                            ) ({ player.revertToOriginal() }) else null,
                            onUpgradeQuality = if (nowPlayingOpen && m.videoId == song?.videoId && IosDownloads.fileUrl(m.videoId) == null &&
                                (m.videoId in pinnedOriginals || (!player.playingFromSource && SourceResolver.canSubstituteForYouTube()))
                            ) ({ player.upgradeQuality() }) else null,
                            upgradeInProgress = player.upgrading,
                            onCopyLog = if (nowPlayingOpen) ({
                                scope.launch { IosPlayerHost.showMessage("Copied ${copyTrackLog(m)} log lines") }
                            }) else null,
                        )
                    }
                    playlistTarget?.let { IosPlaylistPicker(it, onDismiss = { playlistTarget = null }, notify = IosPlayerHost::showMessage) }
                    queuePlaylistSongs?.let { IosPlaylistPicker(it, onDismiss = { queuePlaylistSongs = null }, notify = IosPlayerHost::showMessage) }
                    infoTarget?.let { IosSongInfoDialog(it, onDismiss = { infoTarget = null }) }
                    if (sleepPicker) IosSleepTimerDialog(player, onDismiss = { sleepPicker = false })
                    testSheet?.let { which ->
                        val haze = remember { dev.chrisbanes.haze.HazeState() }
                        if (which == "lyrics") com.music.laya.ui.player.LyricsShareSheetContent(haze, request = com.music.laya.ui.player.LyricsShareRequest(
                            song = Song(videoId = "dQw4w9WgXcQ", title = "Never Gonna Give You Up", artist = "Rick Astley", thumbnailUrl = null, fromAutoplay = false),
                            artworkUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
                            lines = listOf(
                                com.music.laya.ui.player.LyricsShareLine("Never gonna give you up", null),
                                com.music.laya.ui.player.LyricsShareLine("Never gonna let you down", "Nunca te voy a abandonar"),
                                com.music.laya.ui.player.LyricsShareLine("", null, isGap = true),
                                com.music.laya.ui.player.LyricsShareLine("Never gonna run around and desert you", null),
                            ),
                        ), onDismiss = { testSheet = null })
                        else if (which == "output") com.music.laya.ui.player.AudioOutputSheet(haze, null, { testSheet = null }, { testSheet = "pipeline" }, {})
                        else IosAudioPipeline(haze) { testSheet = null }
                    }

                    if (nowPlayingOpen && song != null) {
                        val sheetState = remember {
                            SheetState(
                                skipPartiallyExpanded = true,
                                positionalThreshold = { with(density) { 56.dp.toPx() } },
                                velocityThreshold = { with(density) { 125.dp.toPx() } },
                                initialValue = if (sheetMotion.holding) SheetValue.Expanded else SheetValue.Hidden,
                                confirmValueChange = { value ->
                                    if (value == SheetValue.Hidden) { sheetMotion.close(); false } else true
                                },
                                skipHiddenState = false,
                            )
                        }
                        DisposableEffect(sheetState) {
                            sheetMotion.sheet = sheetState
                            playerDock.sheetOffset = sheetMotion::position
                            onDispose {
                                playerDock.sheetOffset = null
                                sheetMotion.onSheetGone()
                            }
                        }
                        ModalBottomSheet(
                            onDismissRequest = { nowPlayingOpen = false },
                            sheetState = sheetState,
                            scrimColor = Color.Transparent,
                            shape = PlayerSheetShape,
                            containerColor = Color.Transparent,
                            dragHandle = null,
                            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
                            sheetMaxWidth = Dp.Unspecified,
                        ) {
                            Box(
                                Modifier
                                    .offset { IntOffset(0, sheetMotion.contentOffsetPx()) }
                                    .drawBehind {
                                        val open = playerDock.openFraction()
                                        if (open > 0f && !(open >= 1f && playerDock.attached)) {
                                            val top = sheetMotion.position().takeUnless { it.isNaN() } ?: 0f
                                            drawRect(
                                                Color.Black.copy(alpha = PLAYER_SCRIM_ALPHA * open),
                                                Offset(0f, -top.toInt().toFloat()),
                                                Size(size.width, size.height),
                                            )
                                        }
                                    }
                                    .guardSheetFromContentTouches(sheetState)
                                    .onSizeChanged {
                                        playerDock.sheetTravel = it.height.toFloat()
                                        sheetMotion.laidOut = true
                                    },
                            ) {
                                CompositionLocalProvider(LocalPlayerDock provides playerDock) {
                                    BoxWithConstraints(Modifier.fillMaxSize()) {
                                        NowPlayingScreen(
                                        song = song,
                                        isPlaying = player.isPlaying,
                                        isLoading = player.isLoading,
                                        position = player.position,
                                        durationMs = player.durationMs,
                                        audioVersionSwitching = player.versionSwitching,
                                        onToggleVideo = toggleVersion,
                                        qualityUpgraded = false,
                                        queue = player.queue,
                                        queueIndex = player.index,
                                        hasPrevious = player.hasPrevious,
                                        hasNext = player.hasNext,
                                        repeatMode = repeat,
                                        shuffleEnabled = shuffle,
                                        autoplayEnabled = autoplay,
                                        signedIn = signedIn,
                                        accountName = account?.name,
                                        likeStatus = if (isLiked(song.videoId)) LikeStatus.LIKE else LikeStatus.INDIFFERENT,
                                        onToggleLike = { toggleLike(song.videoId) },
                                        onPlayPause = player::togglePlayPause,
                                        onNext = player::next,
                                        onPrevious = player::previous,
                                        onBlockedControl = {},
                                        onSeek = player::seekTo,
                                        onSeekFraction = player::seekFraction,
                                        onToggleShuffle = { player.setShuffle(!shuffle) },
                                        onCycleRepeat = player::cycleRepeat,
                                        onToggleAutoplay = { player.setAutoplay(!autoplay) },
                                        onJumpTo = player::jumpTo,
                                        onRemoveFromQueue = player::removeAt,
                                        onMoveInQueue = player::move,
                                        onClearQueue = player::clearUserQueue,
                                        queueActions = remember(player, signedIn) {
                                            QueueActions(
                                                remove = { player.removeEntries(it) },
                                                undo = { player.undoRemoval(it) },
                                                moveToUserQueue = { player.moveToUserQueue(it) },
                                                addToPlaylist = if (signedIn) ({ queuePlaylistSongs = it }) else null,
                                            )
                                        },
                                        onOpenMenu = { menuSong = song },
                                        onOpenAlbum = { id ->
                                            sheetMotion.close()
                                            openDetail(id, song.albumName.orEmpty(), song.artist, song.thumbnailUrl, BrowseType.ALBUM)
                                        },
                                        // As Android: YouTube doesn't link every credited artist (on a two-artist track only the
                                        // first), so the rest go by name, opening only an exact match rather than a stranger.
                                        onOpenArtist = { id, name ->
                                            sheetMotion.close()
                                            val known = id ?: song.artistId?.takeIf { name == song.artist }
                                            if (known != null) openDetail(known, name, artistLabel, null, BrowseType.ARTIST)
                                            else scope.launch {
                                                YtMusicRepository.findArtistPageId(name).getOrNull()
                                                    ?.let { openDetail(it, name, artistLabel, null, BrowseType.ARTIST) }
                                                    ?: IosPlayerHost.showMessage(Res.string.couldnt_find, name)
                                            }
                                        },
                                        onOpenPlaybackSource = {},
                                        onListenTogether = {
                                            sheetMotion.close()
                                            if (stack.lastOrNull() !== IosPage.ListenTogether) stack = stack + IosPage.ListenTogether
                                        },
                                        lyrics = lyrics,
                                        lyricsSource = lyricsSource,
                                        lyricsProviderStates = providerStates,
                                        onSelectLyricsProvider = ::selectProvider,
                                        lyricsUnavailable = lyricsChecked && lyrics == null,
                                        lyricsOffsetOpen = false,
                                        onDismissLyricsOffset = {},
                                        windowWidth = maxWidth,
                                        windowHeight = maxHeight,
                        )
                                    }
                                }
                            }
                        }
                    }
                    // Replay's stories cover the window (over the player too); the share sheet rises over them.
                    replayStory?.let { start ->
                        replay.summary?.takeUnless { it.isEmpty }?.let { summary ->
                            ReplayStories(
                                summary = summary,
                                start = start,
                                onClose = { replayStory = null },
                                onShare = { card -> replaySharePage = card; showReplayShare = true },
                                paused = showReplayShare,
                            )
                        }
                    }
                    if (showReplayShare) {
                        replay.summary?.takeUnless { it.isEmpty }?.let { summary ->
                            ModalBottomSheet(
                                onDismissRequest = { showReplayShare = false },
                                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                                containerColor = MaterialTheme.colorScheme.background,
                            ) {
                                ReplayShareSheet(
                                    summary = summary,
                                    holder = account?.name.orEmpty(),
                                    memberSince = replay.memberSince,
                                    page = replaySharePage,
                                    onDismiss = { showReplayShare = false },
                                )
                            }
                        }
                    }
                    if (showLogin) IosLoginScreen(onClose = { showLogin = false })
                    verifying?.let { (provider, configId) ->
                        IosLosslessVerifyScreen(provider, onClose = {
                            if (!provider.session.verified.value) SourceRegistry.setEnabled(configId, false)
                            verifying = null
                        })
                    }
                    if (showSpotifyLogin) IosSpotifyLoginScreen(onClose = { showSpotifyLogin = false })
                    if (showSpotifyImport) IosSpotifyImportDialog(
                        onImported = { id, name, count ->
                            IosPlayerHost.showMessage(name)
                            openDetail(id, name, "$count songs", null, BrowseType.PLAYLIST)
                        },
                        onDismiss = { showSpotifyImport = false },
                    )
                    if (editingPartyServer) IosPartyServerEditor(onDismiss = { editingPartyServer = false })
                    if (editingSignatureApi) IosSignatureApiEditor(onDismiss = { editingSignatureApi = false })
                }
            }
        }
    }
}

/** Missing an album or artist page that [YtMusicRepository.trackLinks] can supply; a saved file has none to find. */
private fun Song.needsLinks() = localUri == null && videoId.isNotBlank() && (albumId == null || artistId == null)

/** Fills in the pages [extra] (this track's trackLinks answer) knows and this row doesn't. */
private fun Song.withLinks(extra: Song?): Song =
    if (extra == null || extra.videoId != videoId) this
    else copy(artistId = artistId ?: extra.artistId, albumId = albumId ?: extra.albumId, albumName = albumName ?: extra.albumName)
