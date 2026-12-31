package com.music.laya.ui.screens

import com.music.laya.ui.components.contextClick
import com.music.laya.ui.AppUi
import com.music.laya.sharedui.resources.*
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.foundation.Image
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import com.music.laya.ui.components.longPressMenuClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import com.music.laya.ui.components.ShelfRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.laya.data.arrangedForHome
import com.music.laya.data.spotify.SpotifyAccount
import com.music.laya.data.spotify.SpotifyHomeFeed
import com.music.laya.ui.rememberIsForeground
import com.music.laya.data.spotify.withLayaSections
import com.music.laya.sharedui.resources.home_spotify_charts
import com.music.laya.sharedui.resources.home_your_playlists
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Storage
import com.music.laya.ui.icons.LayaIcons
import coil3.compose.AsyncImage
import com.music.laya.data.model.CARD_ART_PX
import com.music.laya.data.model.HEADER_ART_PX
import com.music.laya.data.model.HomeShelf
import com.music.laya.data.model.playAllTracks
import com.music.laya.data.model.ROW_ART_PX
import com.music.laya.data.model.ShelfItem
import com.music.laya.data.model.Song
import com.music.laya.data.model.UiState
import com.music.laya.data.model.artworkAt
import com.music.laya.data.settings.LibraryViewType
import com.music.laya.ui.components.HERO_CARD_RATIO
import com.music.laya.ui.components.MessageState
import com.music.laya.ui.components.PAGE_GUTTER
import com.music.laya.ui.components.RowMoreButton
import com.music.laya.ui.components.PlayingAccent
import com.music.laya.ui.components.PullToRefresh
import com.music.laya.ui.components.LayaMark
import com.music.laya.ui.home.HomeDialInputs
import com.music.laya.ui.components.TopBarContentGap
import com.music.laya.ui.components.TopBarContentHeight
import com.music.laya.ui.home.SPEED_DIAL_KEY
import com.music.laya.ui.home.ARTIST_DIAL_KEY
import com.music.laya.ui.home.showsArtistPage
import com.music.laya.ui.home.rememberDialFling
import com.music.laya.sharedui.resources.home_for_you
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.music.laya.ui.home.homeDialItems
import com.music.laya.ui.home.rememberHomeDials
import com.music.laya.data.home.HomeDialRounds
import com.music.laya.data.settings.AppSettings
import com.music.laya.ui.components.SHELF_CARD_WIDTH
import com.music.laya.ui.components.SearchPlayingBars
import com.music.laya.ui.components.SignInBanner
import com.music.laya.ui.components.feedMoreSkeleton
import com.music.laya.ui.components.feedSkeleton
import com.music.laya.ui.components.recentlyPlayedSkeleton
import com.music.laya.ui.components.heroCardWidth
import com.music.laya.ui.components.thumbnailBorder
import com.music.laya.ui.components.trackColumnWidth
import com.music.laya.ui.player.MeshGradientBackground
import com.music.laya.ui.player.MeshPalette

/** How far the Listen now heading and feed sit above the shared top inset. */
private val HOME_TITLE_LIFT = 28.dp

private const val RECENTS_TITLE = "Recents"
private const val RECENT_TRACKS_PER_COLUMN = 4

private fun List<ShelfItem>.playingItemMatcher(song: Song?): (ShelfItem) -> Boolean {
    song ?: return { false }
    // The card that was played, when the shelf holds it, and only that one —
    // see [com.music.laya.data.model.playingRowMatcher], which rows use.
    if (any { it.videoId == song.videoId }) return { it.videoId == song.videoId }
    val byName = firstOrNull { it.videoId != null && it.title == song.title && it.subtitle == song.artist }
        ?: return { false }
    return { it == byName }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: UiState<List<HomeShelf>>,
    listState: LazyListState,
    /** The tapped item and the recommendation shelf it came from. */
    onItemClick: (ShelfItem, String) -> Unit,
    onRetry: () -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    pullState: PullToRefreshState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues,
    /** The page's heading, or null for none — the desktop's pages carry no heading. */
    title: String?,
    signedIn: Boolean = true,
    onSignIn: (() -> Unit)? = null,
    /**
     * Holding a card rather than tapping it. Every card on the feed answers,
     * whichever kind it is: the caller reads the item the same way it does for
     * a tap, so a track card opens the track menu and a card that points at a
     * collection opens the album / playlist one.
     */
    onItemLongPress: ((ShelfItem) -> Unit)? = null,
    // Explore doesn't page — only Home has a continuation worth following.
    onLoadMore: (() -> Unit)? = null,
    loadingMore: Boolean = false,
    recentlyPlayedLoading: Boolean = false,
    /**
     * Whether the feed's first shelf gets the big full-bleed cards. The phone
     * leads with them; on a window as wide as a desktop's they are posters, so
     * there every shelf is the ordinary row.
     */
    leadHero: Boolean = true,
    currentSong: Song? = null,
    isPlaying: Boolean = false,
    /** Home's dials and mood chips (ported from Melo); null draws Home without them. */
    dials: HomeDialInputs? = null,
    /** Home's own feed, not Explore's: its sections follow Customize Home, with the Customize pill at its end. */
    customizable: Boolean = false,
    /** The library's playlists (YouTube's and Laya's), for Home's Your playlists row; Spotify's are added here. */
    libraryPlaylists: List<ShelfItem> = emptyList(),
    /** Opens the Spotify sign-in, for an inactive Spotify row tapped in Customize Home. */
    onSpotifySignIn: () -> Unit = {},
    /** A shelf's "Play all": its tracks and its title. Null leaves the button off. */
    onPlayAll: ((List<ShelfItem>, String) -> Unit)? = null,
    /** Opens Preview, the feed of previews; null leaves its card off Home. */
    onPreview: (() -> Unit)? = null,
    /** Whether what is under the status bar is light, for its icons' colour; null once Home has left the screen. */
    onTopIsLight: ((Boolean?) -> Unit)? = null,
) {
    val recentsViewType by AppUi.host.homeRecentsViewType.collectAsStateWithLifecycle()
    val speedDialOn by AppSettings.homeSpeedDial.collectAsStateWithLifecycle()
    val chip = dials?.selectedChip
    // A picked mood chip swaps the feed for that mood's; the dials deal from it too.
    val sectionOrder by AppSettings.homeSectionOrder.collectAsStateWithLifecycle()
    val hiddenSections by AppSettings.homeHiddenSections.collectAsStateWithLifecycle()
    var customizing by remember { mutableStateOf(false) }
    // Laya's own rows join the feed: the account's playlists, Spotify's charts, and Spotify's Home when signed in.
    val spotifyPlaylists by SpotifyAccount.playlists.collectAsStateWithLifecycle()
    val spotifyConnected by SpotifyAccount.connected.collectAsStateWithLifecycle()
    val spotifyCharts by SpotifyHomeFeed.charts.collectAsStateWithLifecycle()
    val spotifyHome by SpotifyHomeFeed.sections.collectAsStateWithLifecycle()
    if (customizable) {
        // Coming back to the app asks too: it can sit in the background for days without Home being made again.
        val foreground = rememberIsForeground()
        LaunchedEffect(spotifyConnected, foreground) { if (foreground) SpotifyHomeFeed.refresh(spotifyConnected) }
    }
    // Preview's reel is found while Home is read, so a tap on it opens on a video at once.
    if (onPreview != null) LaunchedEffect(state) { PreviewFeed.warm((state as? UiState.Success)?.data.orEmpty()) }
    val yourPlaylistsTitle = stringResource(Res.string.home_your_playlists)
    val chartsTitle = stringResource(Res.string.home_spotify_charts)
    val fullFeed = (state as? UiState.Success)?.data?.let { shelves ->
        if (customizable) {
            shelves.withLayaSections(libraryPlaylists, spotifyPlaylists, spotifyCharts, spotifyHome, yourPlaylistsTitle, chartsTitle)
        } else shelves
    }
    val feed = when {
        chip != null -> dials.chipShelves
        customizable && fullFeed != null -> UiState.Success(fullFeed.arrangedForHome(sectionOrder, hiddenSections))
        else -> state
    }
    val dealt = if (dials != null && speedDialOn) {
        rememberHomeDials(
            shelves = (state as? UiState.Success)?.data.orEmpty(),
            chipShelves = if (chip != null) (dials.chipShelves as? UiState.Success)?.data.orEmpty() else null,
            library = dials.library,
            settled = state is UiState.Success && !refreshing && !recentlyPlayedLoading,
        )
    } else null

    // With the dials, each page carries its own title as it starts: the logo over the Speed Dial,
    // "Artists" over the Artists page, "For you" over the feed. They scroll away with the page.
    val pageTitles = dials != null && title != null
    val withArtists by AppSettings.homeArtistDial.collectAsStateWithLifecycle()
    val showArtists = dials != null && dealt != null && showsArtistPage(dials, dealt, withArtists)
    val hasChips = dials != null && dials.chips.isNotEmpty()
    val showDial = dealt != null && (dealt.speedDial.isNotEmpty() || feed is UiState.Loading || refreshing)
    // Where the Speed Dial sits with the list at its top, under the title and the chips. Remembered,
    // as those aren't laid out while the pages below settle back onto it.
    var dialTop by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(listState) {
        snapshotFlow {
            val items = listState.layoutInfo.visibleItemsInfo
            val first = items.firstOrNull()?.takeIf { it.index == 0 }
            val dial = items.firstOrNull { it.key == SPEED_DIAL_KEY }
            if (first != null && dial != null) dial.offset - first.offset else null
        }.collect { if (it != null) dialTop = it }
    }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val pageKeys = buildList { if (showDial) add(SPEED_DIAL_KEY); if (showArtists) add(ARTIST_DIAL_KEY) }
    val dialFling = rememberDialFling(
        listState = listState,
        pageKeys = pageKeys,
        restOffsetPx = { key -> if (key == SPEED_DIAL_KEY) dialTop else 0 },
        // The titles bring their own space above them; without them the feed keeps a little.
        nextOffsetPx = { if (pageTitles) 0 else with(density) { 8.dp.roundToPx() } },
    )
    // The feed's first item: what follows the title, the banner, the chips and the dial pages.
    val feedIndex = listOf(pageTitles, !signedIn && onSignIn != null, hasChips, dealt != null, showArtists).count { it }

    PullToRefresh(
        refreshing = refreshing,
        onRefresh = {
            if (dials != null) HomeDialRounds.nextRound()
            onRefresh()
            // Spotify's rows aren't part of YouTube's feed: they are asked again with it.
            if (customizable) scope.launch { SpotifyHomeFeed.refresh(spotifyConnected, force = true) }
        },
        state = pullState,
        modifier = modifier,
    ) {
        // A page's title sits in the top bar's own row, level with the profile picture: the content
        // padding is the bar's inset + height + gap, so the row starts at the inset.
        val titleTop = (contentPadding.calculateTopPadding() - if (pageTitles) TopBarContentGap + TopBarContentHeight else HOME_TITLE_LIFT)
            .coerceAtLeast(0.dp)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
                .then(if (onTopIsLight != null) Modifier.reportTopTone(listState, titleTop, onTopIsLight) else Modifier),
            flingBehavior = if (pageKeys.isNotEmpty()) dialFling else androidx.compose.foundation.gestures.ScrollableDefaults.flingBehavior(),
            contentPadding = when {
                // Up to the top edge: the titles hold the bar's space, and artwork runs under it.
                pageTitles -> PaddingValues(bottom = contentPadding.calculateBottomPadding())
                // The heading sits higher than the other tabs' first row: pull the
                // whole feed up by [HOME_TITLE_LIFT] with it.
                title != null -> PaddingValues(
                    top = titleTop,
                    bottom = contentPadding.calculateBottomPadding(),
                )
                else -> contentPadding
            },
        ) {
            val startsOnFeed = !showDial && !showArtists
            if (pageTitles) {
                item(key = HOME_TITLE_KEY) {
                    HomePageTitle(
                        // With no dial page over it the feed is what Home opens on.
                        name = if (startsOnFeed) stringResource(Res.string.home_for_you) else null,
                        homeTitle = title.orEmpty(),
                        refreshing = refreshing,
                        pullFraction = { pullState.distanceFraction },
                        top = titleTop,
                    )
                }
            }
            if (title != null && !pageTitles) {
                item { HomeTitle(title, refreshing, { pullState.distanceFraction }) }
            }
            if (!signedIn && onSignIn != null) {
                item {
                    SignInBanner(onSignIn = onSignIn, modifier = Modifier.padding(bottom = 8.dp))
                }
            }
            if (dials != null) {
                homeDialItems(
                    inputs = dials,
                    dials = dealt,
                    loading = feed is UiState.Loading || refreshing,
                    onOpen = { onItemClick(it, "") },
                    onMore = onItemLongPress,
                    // Full-width tiles on the feed's 16dp gutters; squeezing a page into one
                    // screen shrank them and centred them between wide side gaps.
                    maxGridHeight = null,
                    onScrollToFeed = { scope.launch { listState.animateScrollToItem(feedIndex) } },
                    withArtists = withArtists,
                    artistsTitle = {
                        if (pageTitles) {
                            HomePageTitle(stringResource(Res.string.artists), title.orEmpty(), refreshing, { pullState.distanceFraction }, titleTop)
                        }
                    },
                )
            }
            if (pageTitles && !startsOnFeed) {
                item(key = HOME_FEED_TITLE_KEY) {
                    HomePageTitle(stringResource(Res.string.home_for_you), title.orEmpty(), refreshing, { pullState.distanceFraction }, titleTop)
                }
            }
            when (val state = feed) {
                is UiState.Loading -> {
                    if (recentlyPlayedLoading) {
                        recentlyPlayedSkeleton(listLayout = recentsViewType == LibraryViewType.LIST)
                        // Recents owns the leading layout while its request is
                        // pending, so the feed behind it starts with ordinary
                        // shelf placeholders rather than another hero card.
                        feedSkeleton(firstIsHero = false)
                    } else {
                        feedSkeleton(firstIsHero = leadHero)
                    }
                }
                is UiState.Error -> item {
                    MessageState(state.message, actionLabel = stringResource(Res.string.retry), onAction = onRetry)
                }
                is UiState.Success -> {
                    if (recentlyPlayedLoading) {
                        recentlyPlayedSkeleton(listLayout = recentsViewType == LibraryViewType.LIST)
                    }
                    // The loading skeleton already owns the hero slot. Until
                    // Recently Played lands, every real shelf must retain its
                    // compact-card layout instead of briefly becoming a hero.
                    if (onPreview != null && chip == null) {
                        val previews = previewSongs(state.data).filterNot { com.music.laya.data.aifilter.AiSongs.isAi(it.videoId) }
                        if (previews.isNotEmpty()) item(key = "home_preview") { PreviewCard(previews, onPreview) }
                    }
                    itemsIndexedShelves(
                        shelves = state.data,
                        onItemClick = onItemClick,
                        onPlayAll = onPlayAll,
                        onItemLongPress = onItemLongPress,
                        currentSong = currentSong,
                        isPlaying = isPlaying,
                        firstIsHero = leadHero && !recentlyPlayedLoading,
                        recentsViewType = recentsViewType,
                        onRecentsViewTypeToggle = {
                            AppUi.host.setHomeRecentsViewType(
                                if (recentsViewType == LibraryViewType.LIST) {
                                    LibraryViewType.GRID
                                } else {
                                    LibraryViewType.LIST
                                },
                            )
                        },
                    )
                    if (loadingMore) feedMoreSkeleton()
                    if (customizable && chip == null) {
                        item(key = "home_customize") { HomeCustomizePill(onClick = { customizing = true }) }
                    }
                }
            }
        }
    }
    if (customizing) {
        HomeCustomizeSheet(
            shelves = fullFeed.orEmpty(),
            spotifyConnected = spotifyConnected,
            onSpotifySignIn = onSpotifySignIn,
            onDismiss = { customizing = false },
        )
    }

    if (onLoadMore != null && state is UiState.Success) {
        val loadMore by rememberUpdatedState(onLoadMore)
        // Re-checked on every layout change, rather than on the rising edge of
        // "the tail is in view". A page that appends only a shelf or two leaves
        // the list still near its end, so an edge-triggered effect would never
        // fire a second time: the feed dead-ended at the bottom with no
        // skeleton and no request in flight to explain it. Restarting on
        // [loadingMore] re-checks the moment a page settles, so the next one is
        // asked for while the tail is still on screen to show it loading.
        LaunchedEffect(listState, loadingMore) {
            snapshotFlow {
                val layout = listState.layoutInfo
                (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) to layout.totalItemsCount
            }.collect { (lastVisible, total) ->
                if (!loadingMore && total > 0 && lastVisible >= total - 3) loadMore()
            }
        }
    }
}

/**
 * Recents mirrors the artist page's top-tracks pager. Any other lead shelf keeps
 * Apple's full-bleed treatment, while the remaining shelves use square cards.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.itemsIndexedShelves(
    shelves: List<HomeShelf>,
    onItemClick: (ShelfItem, String) -> Unit,
    onPlayAll: ((List<ShelfItem>, String) -> Unit)?,
    onItemLongPress: ((ShelfItem) -> Unit)?,
    currentSong: Song?,
    isPlaying: Boolean,
    firstIsHero: Boolean = true,
    recentsViewType: LibraryViewType,
    onRecentsViewTypeToggle: () -> Unit,
) {
    shelves.forEachIndexed { index, shelf ->
        item(key = shelf.title + index) {
            val openItem: (ShelfItem) -> Unit = { item -> onItemClick(item, shelf.title) }
            val tracks = remember(shelf) { shelf.playAllTracks() }
            val playAll: (() -> Unit)? = onPlayAll?.takeIf { tracks.isNotEmpty() }?.let { play -> { play(tracks, shelf.title) } }
            if (shelf.title.equals(RECENTS_TITLE, ignoreCase = true)) {
                RecentShelf(
                    shelf = shelf,
                    onItemClick = openItem,
                    onPlayAll = playAll,
                    onItemLongPress = onItemLongPress,
                    currentSong = currentSong,
                    isPlaying = isPlaying,
                    viewType = recentsViewType,
                    onViewTypeToggle = onRecentsViewTypeToggle,
                )
            } else if (index == 0 && firstIsHero) {
                HeroShelf(
                    shelf = shelf,
                    onItemClick = openItem,
                    onPlayAll = playAll,
                    onItemLongPress = onItemLongPress,
                    currentSong = currentSong,
                    isPlaying = isPlaying,
                )
            } else {
                Shelf(
                    shelf = shelf,
                    onItemClick = openItem,
                    onPlayAll = playAll,
                    onItemLongPress = onItemLongPress,
                    currentSong = currentSong,
                    isPlaying = isPlaying,
                )
            }
        }
    }
}

/** The same four-rows-per-page treatment used by an artist's Top songs. */
@Composable
private fun RecentShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onItemLongPress: ((ShelfItem) -> Unit)?,
    currentSong: Song?,
    isPlaying: Boolean,
    viewType: LibraryViewType,
    onViewTypeToggle: () -> Unit,
    onPlayAll: (() -> Unit)?,
) {
    Column(Modifier.padding(bottom = 26.dp)) {
        RecentSectionHeader(
            title = shelf.title,
            subtitle = shelf.subtitle,
            viewType = viewType,
            onViewTypeToggle = onViewTypeToggle,
            onPlayAll = onPlayAll,
        )
        val isCurrentItem = shelf.items.playingItemMatcher(currentSong)
        if (viewType == LibraryViewType.LIST) {
            BoxWithConstraints {
                val columnWidth = trackColumnWidth(maxWidth)
                ShelfRow(
                    contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(shelf.items.chunked(RECENT_TRACKS_PER_COLUMN)) { column ->
                        Column(Modifier.width(columnWidth)) {
                            column.forEach { item ->
                                RecentTrackRow(
                                    item = item,
                                    onClick = { onItemClick(item) },
                                    onLongPress = onItemLongPress?.let { { it(item) } },
                                    isCurrent = isCurrentItem(item),
                                    isPlaying = isCurrentItem(item) && isPlaying,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            BoxWithConstraints {
                val cardWidth = heroCardWidth(maxWidth)
                ShelfRow(
                    contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(shelf.items) { item ->
                        HeroCard(
                            item = item,
                            onClick = { onItemClick(item) },
                            onLongPress = onItemLongPress?.let { { it(item) } },
                            modifier = Modifier.width(cardWidth),
                            isCurrent = isCurrentItem(item),
                            isPlaying = isCurrentItem(item) && isPlaying,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentSectionHeader(
    title: String,
    subtitle: String,
    viewType: LibraryViewType,
    onViewTypeToggle: () -> Unit,
    onPlayAll: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .padding(horizontal = PAGE_GUTTER, vertical = 10.dp)
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onPlayAll != null) PlayAllPill(onPlayAll)
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClick = onViewTypeToggle),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (viewType == LibraryViewType.LIST) {
                    LayaIcons.GridView
                } else {
                    LayaIcons.ListView
                },
                contentDescription = stringResource(
                    if (viewType == LibraryViewType.LIST) {
                        Res.string.switch_to_grid_view
                    } else {
                        Res.string.switch_to_list_view
                    },
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
private fun RecentTrackRow(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    isCurrent: Boolean,
    isPlaying: Boolean,
) {
    CompactTrackRow(
        title = item.title,
        subtitle = item.subtitle,
        thumbnailUrl = item.thumbnailUrl,
        onClick = onClick,
        onLongPress = onLongPress,
        isCurrent = isCurrent,
        isPlaying = isPlaying,
    )
}

/**
 * One row of Recents' four-to-a-column pager. Public so the desktop artist page
 * can list its top songs the same way.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactTrackRow(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp)) {
            AsyncImage(
                model = thumbnailUrl.artworkAt(ROW_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .thumbnailBorder(RoundedCornerShape(7.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) PlayingAccent else MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onLongPress != null) {
            RowMoreButton(onClick = onLongPress)
        }
    }
}

/**
 * Listen now's large heading, with the wordmark stacked above it.
 *
 * Only the home tab carries it — the top bar no longer shows the logo, so this
 * is where the app's mark lives. Its height is taken from the heading's own
 * font size rather than a fixed dp, so the two keep their proportion under the
 * system font scale.
 */
@Composable
private fun HomeTitle(title: String, refreshing: Boolean, pullFraction: () -> Float, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.displayLarge
    val logoHeight = with(LocalDensity.current) { (style.fontSize * LOGO_TO_FONT).toDp() }
    Column(modifier = modifier.padding(horizontal = PAGE_GUTTER, vertical = 8.dp)) {
        // The mark is the feed's pull-to-refresh indicator; the top bar draws no puck over Home.
        LayaMark(
            refreshing = refreshing,
            pullFraction = pullFraction,
            height = logoHeight,
            color = MaterialTheme.colorScheme.onBackground,
            shineColor = MaterialTheme.colorScheme.background.copy(alpha = 0.55f),
            modifier = Modifier.padding(bottom = 14.dp),
        )
        Text(
            text = title,
            style = style,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

private const val HOME_TITLE_KEY = "home_title"
private const val HOME_FEED_TITLE_KEY = "home_feed_title"

/**
 * The title one of Home's pages starts with, in the top bar's row under [top]: the logo alone
 * over the Speed Dial (null [name]), the page's name with the logo small beside it elsewhere.
 * The logo is the pull-to-refresh indicator in either.
 */
@Composable
private fun HomePageTitle(
    name: String?,
    homeTitle: String,
    refreshing: Boolean,
    pullFraction: () -> Float,
    top: Dp,
) {
    val color = MaterialTheme.colorScheme.onBackground
    val shine = MaterialTheme.colorScheme.background.copy(alpha = 0.55f)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = top, bottom = 4.dp)
            .height(TopBarContentHeight)
            .padding(horizontal = PAGE_GUTTER),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (name == null) {
            LayaMark(
                refreshing, pullFraction, 40.dp, color, shine,
                Modifier.semantics { heading(); contentDescription = homeTitle },
            )
        } else {
            Text(
                text = name,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                color = color,
                maxLines = 1,
                modifier = Modifier.semantics { heading() },
            )
            LayaMark(refreshing, pullFraction, 20.dp, color.copy(alpha = 0.6f), shine)
        }
    }
}

/**
 * Tells [onTone] whether the [height] strip at the top of the list is light, so the status bar's
 * icons can stand out from the artwork passing under them. The strip is redrawn a few pixels wide
 * and averaged: four times a second while the list scrolls, twice once it stops, then not at all.
 */
// ponytail: only the vertical scroll is watched; a shelf swiped sideways under the status bar keeps the last answer.
@Composable
private fun Modifier.reportTopTone(listState: LazyListState, height: Dp, onTone: (Boolean?) -> Unit): Modifier {
    val strip = rememberGraphicsLayer()
    var wanted by remember { mutableIntStateOf(0) }
    val drawn = remember { intArrayOf(0) }
    val background = MaterialTheme.colorScheme.background
    val report by rememberUpdatedState(onTone)
    LaunchedEffect(listState, background) {
        suspend fun measure() {
            wanted++
            // One frame to draw the strip, one for it to be done.
            repeat(2) { withFrameNanos { } }
            if (drawn[0] != wanted) return
            val pixels = runCatching { strip.toImageBitmap().toPixelMap() }.getOrNull() ?: return
            var sum = 0f
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                sum += pixels[x, y].compositeOver(background).luminance()
            }
            // Where black and white text contrast equally, by WCAG's formula.
            report(sum / (pixels.width * pixels.height) > 0.18f)
        }
        snapshotFlow { listState.isScrollInProgress }.collectLatest { scrolling ->
            measure()
            while (scrolling) {
                delay(250)
                measure()
            }
            // Covers still loading when it stopped.
            delay(800)
            measure()
        }
    }
    DisposableEffect(Unit) { onDispose { report(null) } }
    return drawWithContent {
        drawContent()
        val stripPx = height.toPx()
        if (wanted != drawn[0] && stripPx > 0f && size.width > 0f) {
            drawn[0] = wanted
            val toStrip = Offset(TONE_STRIP.width / size.width, TONE_STRIP.height / stripPx)
            strip.record(TONE_STRIP) {
                scale(toStrip.x, toStrip.y, Offset.Zero) { this@drawWithContent.drawContent() }
            }
        }
    }
}

private val TONE_STRIP = IntSize(24, 4)

/** The wordmark's height against the heading's font size. */
private const val LOGO_TO_FONT = 0.9f


/**
 * Shared by the home feed, Explore and Library so headings line up across tabs.
 *
 * [onShowAll] is only ever set on Library, whose rows stop at five cards
 * rather than running the shelf's whole length — see [LibraryGridShelf].
 * [onPlayAll] is only ever set on Home, for a shelf with tracks to queue.
 */
@Composable
internal fun SectionHeader(
    title: String,
    subtitle: String = "",
    onShowAll: (() -> Unit)? = null,
    onPlayAll: (() -> Unit)? = null,
) {
    val displayTitle = localizeShelfTitle(title)
    val displaySubtitle = localizeShelfSubtitle(subtitle)
    Row(
        modifier = Modifier
            .padding(horizontal = PAGE_GUTTER, vertical = 10.dp)
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (displaySubtitle.isNotBlank()) {
                Text(
                    text = displaySubtitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onPlayAll != null) PlayAllPill(onPlayAll)
        if (onShowAll != null) {
            Text(
                text = stringResource(Res.string.show_all),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable(onClick = onShowAll)
                    .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
            )
        }
    }
}

/** "Play all" at the end of a Home shelf's heading: the Customize pill's glass, with no blur or shadow to draw per shelf. */
@Composable
private fun PlayAllPill(onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .padding(start = 12.dp)
            .clip(CircleShape)
            .background(ink.copy(alpha = 0.14f))
            .border(
                0.8.dp,
                Brush.verticalGradient(listOf(ink.copy(alpha = 0.55f), ink.copy(alpha = 0.10f))),
                CircleShape,
            )
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = LayaIcons.Play,
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(Res.string.play_all),
            style = MaterialTheme.typography.titleSmall,
            color = ink,
            maxLines = 1,
        )
    }
}

@Composable
internal fun localizeShelfTitle(title: String): String {
    val trimmed = title.trim()
    return when {
        trimmed.equals("Recents", ignoreCase = true) ||
            trimmed.equals("Recently played", ignoreCase = true) ||
            trimmed.equals("Gần đây", ignoreCase = true) ||
            trimmed.equals("最近", ignoreCase = true) ->
            stringResource(Res.string.shelf_recents)
        trimmed.equals("Playlists", ignoreCase = true) ||
            trimmed.equals("Danh sách phát", ignoreCase = true) ||
            trimmed.equals("再生リスト", ignoreCase = true) ->
            stringResource(Res.string.playlists)
        trimmed.equals("Albums", ignoreCase = true) ||
            trimmed.equals("Album", ignoreCase = true) ||
            trimmed.equals("アルバム", ignoreCase = true) ->
            stringResource(Res.string.albums)
        trimmed.equals("Artists", ignoreCase = true) ||
            trimmed.equals("Nghệ sĩ", ignoreCase = true) ||
            trimmed.equals("アーティスト", ignoreCase = true) ->
            stringResource(Res.string.artists)
        trimmed.equals("Subscriptions", ignoreCase = true) ||
            trimmed.equals("Đã đăng ký", ignoreCase = true) ||
            trimmed.equals("登録チャンネル", ignoreCase = true) ->
            stringResource(Res.string.subscriptions)
        trimmed.equals("Trending community playlists", ignoreCase = true) ||
            trimmed.equals("Danh sách phát cộng đồng thịnh hành", ignoreCase = true) ||
            trimmed.equals("Danh sách phát thịnh hành trong cộng đồng người dùng", ignoreCase = true) ||
            trimmed.equals("急上昇のコミュニティ再生リスト", ignoreCase = true) ->
            stringResource(Res.string.shelf_trending_community_playlists)
        trimmed.equals("Featured playlists for you", ignoreCase = true) ||
            trimmed.equals("Danh sách phát đề xuất cho bạn", ignoreCase = true) ||
            trimmed.equals("Danh sách phát nổi bật dành cho bạn", ignoreCase = true) ||
            trimmed.equals("おすすめの再生リスト", ignoreCase = true) ->
            stringResource(Res.string.shelf_featured_playlists_for_you)
        trimmed.equals("Quick picks", ignoreCase = true) ||
            trimmed.equals("Lựa chọn nhanh", ignoreCase = true) ||
            trimmed.equals("Chọn nhanh đài phát", ignoreCase = true) ||
            trimmed.equals("クイック ミックス", ignoreCase = true) ->
            stringResource(Res.string.shelf_quick_picks)
        trimmed.equals("Listen again", ignoreCase = true) ||
            trimmed.equals("Nghe lại", ignoreCase = true) ||
            trimmed.equals("もう一度聴く", ignoreCase = true) ->
            stringResource(Res.string.shelf_listen_again)
        trimmed.equals("Mixed for you", ignoreCase = true) ||
            trimmed.equals("Dành riêng cho bạn", ignoreCase = true) ||
            trimmed.equals("ミックス", ignoreCase = true) ->
            stringResource(Res.string.shelf_mixed_for_you)
        trimmed.startsWith("Similar to", ignoreCase = true) -> {
            val rest = trimmed.substring(10).trim()
            stringResource(Res.string.shelf_similar_to, rest)
        }
        trimmed.startsWith("Tương tự như", ignoreCase = true) -> {
            val rest = trimmed.substring(12).trim()
            stringResource(Res.string.shelf_similar_to, rest)
        }
        trimmed.equals("Forgotten favorites", ignoreCase = true) ||
            trimmed.equals("Giai điệu quen thuộc", ignoreCase = true) ||
            trimmed.equals("よく聴いたお気に入りの曲", ignoreCase = true) ->
            stringResource(Res.string.shelf_forgotten_favorites)
        trimmed.equals("Recommended music videos", ignoreCase = true) ||
            trimmed.equals("Video âm nhạc đề xuất", ignoreCase = true) ||
            trimmed.equals("おすすめのミュージック ビデオ", ignoreCase = true) ->
            stringResource(Res.string.shelf_recommended_music_videos)
        trimmed.equals("From your library", ignoreCase = true) ||
            trimmed.equals("Từ thư viện của bạn", ignoreCase = true) ||
            trimmed.equals("ライブラリから", ignoreCase = true) ->
            stringResource(Res.string.shelf_from_your_library)
        trimmed.equals("Charts", ignoreCase = true) ||
            trimmed.equals("Bảng xếp hạng", ignoreCase = true) ||
            trimmed.equals("チャート", ignoreCase = true) ->
            stringResource(Res.string.shelf_charts)
        trimmed.equals("New releases", ignoreCase = true) ||
            trimmed.equals("Bản phát hành mới", ignoreCase = true) ||
            trimmed.equals("最新リリース", ignoreCase = true) ->
            stringResource(Res.string.shelf_new_releases)
        trimmed.equals("Top music videos", ignoreCase = true) ||
            trimmed.equals("Video âm nhạc hàng đầu", ignoreCase = true) ||
            trimmed.equals("人気のミュージック ビデオ", ignoreCase = true) ->
            stringResource(Res.string.shelf_top_music_videos)
        trimmed.equals("For you", ignoreCase = true) ||
            trimmed.equals("Dành cho bạn", ignoreCase = true) ||
            trimmed.equals("あなたへのおすすめ", ignoreCase = true) ->
            stringResource(Res.string.shelf_for_you)
        trimmed.equals("Hits today", ignoreCase = true) ||
            trimmed.equals("Today's Hits", ignoreCase = true) ||
            trimmed.equals("Bản hit hôm nay", ignoreCase = true) ||
            trimmed.equals("今日のヒット曲", ignoreCase = true) ->
            stringResource(Res.string.shelf_hits_today)
        trimmed.equals("Artists on the rise", ignoreCase = true) ||
            trimmed.equals("Nghệ sĩ đang lên", ignoreCase = true) ->
            stringResource(Res.string.shelf_artists_on_the_rise)
        trimmed.equals("Concerts", ignoreCase = true) ||
            trimmed.equals("Buổi hòa nhạc", ignoreCase = true) ||
            trimmed.equals("コンサート", ignoreCase = true) ->
            stringResource(Res.string.shelf_concerts)
        trimmed.startsWith("Shorts", ignoreCase = true) ||
            trimmed.equals("Shorts nổi bật", ignoreCase = true) ||
            trimmed.equals("ショート", ignoreCase = true) ->
            stringResource(Res.string.shelf_shorts)
        trimmed.equals("Trending", ignoreCase = true) ||
            trimmed.equals("Thịnh hành", ignoreCase = true) ||
            trimmed.equals("急上昇", ignoreCase = true) ->
            stringResource(Res.string.shelf_trending)
        else -> title
    }
}
@Composable
internal fun localizeShelfSubtitle(subtitle: String): String {
    val trimmed = subtitle.trim()
    return when {
        trimmed.equals("TOP TUNES RIGHT NOW", ignoreCase = true) ||
            trimmed.equals("Top tunes right now", ignoreCase = true) ||
            trimmed.equals("Giai điệu hàng đầu hiện nay", ignoreCase = true) ||
            trimmed.equals("注目の曲", ignoreCase = true) ->
            stringResource(Res.string.shelf_top_tunes_right_now)
        trimmed.equals("From the community", ignoreCase = true) ||
            trimmed.equals("Từ cộng đồng", ignoreCase = true) ||
            trimmed.equals("コミュニティより", ignoreCase = true) ->
            stringResource(Res.string.shelf_from_the_community)
        trimmed.equals("YouTube Charts", ignoreCase = true) ||
            trimmed.equals("Bảng xếp hạng YouTube", ignoreCase = true) ||
            trimmed.equals("YouTube チャート", ignoreCase = true) ->
            stringResource(Res.string.shelf_youtube_charts)
        else -> subtitle
    }
}

@Composable
internal fun localizeCardSubtitle(subtitle: String): String {
    if (subtitle.isBlank()) return subtitle
    val delimiter = " • "
    val parts = subtitle.split(delimiter)
    val songLabel = stringResource(Res.string.shelf_song_item)
    val singleLabel = stringResource(Res.string.shelf_single)
    val chartLabel = stringResource(Res.string.shelf_chart)
    val playlistLabel = stringResource(Res.string.playlist)
    val localizedParts = parts.map { part ->
        val trimmed = part.trim()
        val lower = trimmed.lowercase()
        when {
            trimmed.equals("Song", ignoreCase = true) || trimmed.equals("Titre", ignoreCase = true) ||
                trimmed.equals("Bài hát", ignoreCase = true) || trimmed.equals("曲", ignoreCase = true) -> songLabel
            trimmed.equals("Single", ignoreCase = true) || trimmed.equals("Đĩa đơn", ignoreCase = true) ||
                trimmed.equals("シングル", ignoreCase = true) -> singleLabel
            trimmed.equals("Chart", ignoreCase = true) || trimmed.equals("Bảng xếp hạng", ignoreCase = true) ||
                trimmed.equals("チャート", ignoreCase = true) -> chartLabel
            trimmed.equals("Playlist", ignoreCase = true) || trimmed.equals("Danh sách phát", ignoreCase = true) ||
                trimmed.equals("再生リスト", ignoreCase = true) -> playlistLabel
            lower.endsWith(" views") || lower.endsWith(" view") || lower.endsWith(" lượt xem") ||
                lower.endsWith(" 回視聴") || lower.endsWith("回視聴") -> {
                val count = trimmed.substringBeforeLast(' ', "").trim()
                if (count.any { it.isDigit() }) stringResource(Res.string.card_views_format, count) else part
            }
            lower.endsWith(" plays") || lower.endsWith(" play") || lower.endsWith(" lượt phát") ||
                lower.endsWith(" 回再生") || lower.endsWith("回再生") -> {
                val count = trimmed.substringBeforeLast(' ', "").trim()
                if (count.any { it.isDigit() }) stringResource(Res.string.card_plays_format, count) else part
            }
            lower.endsWith(" songs") || lower.endsWith(" song") || lower.endsWith(" bài hát") ||
                lower.endsWith(" 曲") || lower.endsWith("曲") -> {
                val count = trimmed.substringBeforeLast(' ', "").trim()
                if (count.any { it.isDigit() }) stringResource(Res.string.card_songs_format, count) else part
            }
            else -> part
        }
    }
    return localizedParts.joinToString(delimiter)
}

@Composable
private fun HeroShelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onPlayAll: (() -> Unit)? = null,
    onItemLongPress: ((ShelfItem) -> Unit)? = null,
    currentSong: Song? = null,
    isPlaying: Boolean = false,
) {
    Column(Modifier.padding(bottom = 26.dp)) {
        SectionHeader(shelf.title, shelf.subtitle, onPlayAll = onPlayAll)
        val isCurrentItem = shelf.items.playingItemMatcher(currentSong)
        // Measured rather than taken as a share of the parent, because the card
        // has a ceiling as well as a fraction — see [heroCardWidth]. A fixed
        // width is also the only one of the two the aspect ratio below can turn
        // into a height, so the card keeps its shape however it was arrived at.
        BoxWithConstraints {
            val cardWidth = heroCardWidth(maxWidth)
            ShelfRow(
                state = rememberLazyListState(),
                contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(shelf.items) { item ->
                    HeroCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongPress = onItemLongPress?.let { { it(item) } },
                        modifier = Modifier.width(cardWidth),
                        isCurrent = isCurrentItem(item),
                        isPlaying = isCurrentItem(item) && isPlaying,
                        source = if (shelf.sourceBadges) com.music.laya.ui.components.playlistSourceLogo(item.browseId) else null,
                    )
                }
            }
        }
    }
}

/** Big card: artwork with the caption laid over a scrim, as on Listen Now. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeroCard(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    source: org.jetbrains.compose.resources.DrawableResource? = null,
) {
    Box(
        modifier = modifier
            .aspectRatio(HERO_CARD_RATIO)
            .clip(RoundedCornerShape(18.dp))
            .thumbnailBorder(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress),
    ) {
        AsyncImage(
            model = item.thumbnailUrl.artworkAt(HEADER_ART_PX),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                    ),
                )
                .padding(start = 16.dp, end = 16.dp, top = 34.dp, bottom = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = if (isCurrent) PlayingAccent else Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                source?.let {
                    Spacer(Modifier.width(6.dp))
                    com.music.laya.ui.components.SourceBadge(it, tint = Color.White.copy(alpha = 0.85f))
                }
            }
            if (item.subtitle.isNotBlank()) {
                val displaySubtitle = localizeCardSubtitle(item.subtitle)
                Text(
                    text = displaySubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * [leadingCard] rides at the head of the row, ahead of the content — the
 * Library tab's "New playlist" tile, which belongs among the playlists rather
 * than in a bar somewhere above them. [onItemLongPress] opens the album /
 * playlist menu, and is null only where a card points at something with no
 * track list behind it to act on.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Shelf(
    shelf: HomeShelf,
    onItemClick: (ShelfItem) -> Unit,
    onPlayAll: (() -> Unit)? = null,
    onItemLongPress: ((ShelfItem) -> Unit)? = null,
    leadingCard: (@Composable () -> Unit)? = null,
    currentSong: Song? = null,
    isPlaying: Boolean = false,
) {
    Column(Modifier.padding(bottom = 26.dp)) {
        SectionHeader(shelf.title, shelf.subtitle, onPlayAll = onPlayAll)
        val isCurrentItem = shelf.items.playingItemMatcher(currentSong)
        ShelfRow(
            contentPadding = PaddingValues(horizontal = PAGE_GUTTER),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            leadingCard?.let { card -> item(key = "leading") { card() } }
            items(shelf.items) { item ->
                ShelfCard(
                    item = item,
                    onClick = { onItemClick(item) },
                    onLongPress = onItemLongPress?.let { { it(item) } },
                    isCurrent = isCurrentItem(item),
                    isPlaying = isCurrentItem(item) && isPlaying,
                    source = if (shelf.sourceBadges) com.music.laya.ui.components.playlistSourceLogo(item.browseId) else null,
                )
            }
        }
    }
}

/**
 * A card that isn't a thing yet — the dashed "New playlist" tile at the head
 * of the Library's playlist row, sized to sit in line with the covers beside
 * it rather than as a button bolted above them.
 */
@Composable
internal fun NewShelfCard(
    icon: ImageVector,
    label: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier.width(SHELF_CARD_WIDTH),
    /** A full-colour mark drawn in place of [icon], for a card that stands for a brand. */
    logo: DrawableResource? = null,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (logo != null) {
                // The mark is a disc with the bars cut out, so tinting it
                // leaves the bars clear: white on dark, black on light.
                Icon(
                    painter = painterResource(logo),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(44.dp),
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A device-folder card: mesh gradient in the folder's colours with its glyph
 * on top. One composable for local music, WebDAV and SMB rather than three
 * copies of the same box.
 */
@Composable
private fun ServiceCard(colors: List<Color>, trackKey: String, icon: ImageVector) {
    val palette = remember { MeshPalette(colors) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        MeshGradientBackground(
            palette = palette,
            trackKey = trackKey,
            continuous = true,
            blurRadius = 24.dp,
        )
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(40.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShelfCard(
    item: ShelfItem,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier.width(SHELF_CARD_WIDTH),
    /** Set on a Library playlist card that's in [AppSettings.pinnedPlaylists][com.music.laya.data.settings.AppSettings.pinnedPlaylists]. */
    isPinned: Boolean = false,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    /** The service a Library playlist lives on — see [com.music.laya.ui.components.playlistSourceLogo]. */
    source: org.jetbrains.compose.resources.DrawableResource? = null,
) {
    Column(
        modifier = modifier
            .longPressMenuClickable(onClick = onClick, onLongClick = onLongPress)
            .contextClick(onLongPress),
    ) {
        when (item.browseId) {
            "local:downloads" -> {
                val palette = remember { MeshPalette(listOf(Color(0xFF1E3C72), Color(0xFF2A5298))) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    MeshGradientBackground(
                        palette = palette,
                        trackKey = "local:downloads",
                        continuous = true,
                        blurRadius = 24.dp,
                    )
                    Icon(
                        imageVector = LayaIcons.Download,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
            "local:all" -> ServiceCard(
                colors = listOf(Color(0xFF134E5E), Color(0xFF71B280)),
                trackKey = "local:all",
                icon = Icons.Rounded.LibraryMusic,
            )
            "local:cache" -> ServiceCard(
                colors = listOf(Color(0xFF42275A), Color(0xFF734B6D)),
                trackKey = "local:cache",
                icon = Icons.Rounded.Cached,
            )
            "local:webdav" -> ServiceCard(
                colors = listOf(Color(0xFF3A1C71), Color(0xFFD76D77)),
                trackKey = "local:webdav",
                icon = Icons.Rounded.Folder,
            )
            "local:smb" -> ServiceCard(
                colors = listOf(Color(0xFF0F2027), Color(0xFF2C5364)),
                trackKey = "local:smb",
                icon = Icons.Rounded.Storage,
            )
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .thumbnailBorder(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    AsyncImage(
                        model = item.thumbnailUrl.artworkAt(CARD_ART_PX),
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (isCurrent && isPlaying) SearchPlayingBars(Modifier.align(Alignment.Center))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isPinned) {
                Icon(
                    imageVector = LayaIcons.Pin,
                    contentDescription = stringResource(Res.string.pinned),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrent) PlayingAccent else MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            source?.let {
                Spacer(Modifier.width(6.dp))
                com.music.laya.ui.components.SourceBadge(it)
            }
        }
        val displaySubtitle = localizeCardSubtitle(item.subtitle)
        Text(
            text = displaySubtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
