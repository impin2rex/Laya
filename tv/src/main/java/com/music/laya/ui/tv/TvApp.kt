package com.music.laya.ui.tv

import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.media3.session.MediaController
import com.music.laya.R
import com.music.laya.data.model.BrowseType
import com.music.laya.data.settings.TvSettings
import com.music.laya.playback.PlayerDeepLink
import com.music.laya.playback.PlayerState
import com.music.laya.ui.MainViewModel
import com.music.laya.ui.tv.components.LocalTvChrome
import com.music.laya.ui.tv.components.TvArtwork
import com.music.laya.ui.tv.components.TvChrome
import com.music.laya.ui.tv.components.TvTabIcon
import com.music.laya.ui.tv.components.TvTabPill
import com.music.laya.ui.tv.components.rememberDominantCardColor
import com.music.laya.ui.tv.components.tvClick
import com.music.laya.ui.tv.components.tvLift
import com.music.laya.ui.tv.dialogs.TvAccountDialog
import com.music.laya.ui.tv.dialogs.TvUpdateDialog
import com.music.laya.ui.tv.player.TvNowPlayingScreen
import com.music.laya.ui.tv.screens.TvDetailScreen
import com.music.laya.ui.tv.screens.TvExploreScreen
import com.music.laya.ui.tv.screens.TvRadioScreen
import com.music.laya.ui.tv.screens.TvHomeScreen
import com.music.laya.ui.tv.screens.TvLibraryScreen
import com.music.laya.ui.tv.screens.TvSearchScreen
import com.music.laya.ui.tv.screens.TvSettingsScreen
import com.music.laya.ui.tv.theme.TvGlass
import com.music.laya.ui.tv.theme.TvThemeColors
import kotlinx.coroutines.delay

/** The tabs of the top bar. Now Playing is a tab too, but it opens the player rather than a page. */
enum class TvDestination(@StringRes val label: Int) {
    HOME(R.string.home),
    EXPLORE(R.string.explore),
    RADIO(R.string.radio),
    LIBRARY(R.string.library),
    SEARCH(R.string.search),
    SETTINGS(R.string.settings),
}

/** A pushed album, playlist or artist page. */
data class TvDetailRoute(
    val browseId: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val type: BrowseType,
)

typealias TvOpenDetail = (browseId: String, title: String, subtitle: String, thumbnailUrl: String?, type: BrowseType) -> Unit

@Composable
fun TvApp(
    viewModel: MainViewModel,
    mediaController: MediaController?,
    playerState: PlayerState,
    modifier: Modifier = Modifier,
) {
    val setupVersionCompleted by TvSettings.tvSetupVersionCompleted.collectAsState()
    var isRunningSetup by remember(setupVersionCompleted) { mutableStateOf(setupVersionCompleted == 0) }
    var isNowPlayingOpen by remember { mutableStateOf(false) }
    // The home screen's Now Playing card (PlayerDeepLink), as on the phone: spent
    // by being served, and only when there is a track to show.
    val openPlayerRequested by PlayerDeepLink.pending.collectAsState()
    LaunchedEffect(openPlayerRequested, playerState.song != null) {
        if (openPlayerRequested && playerState.song != null) {
            isNowPlayingOpen = true
            PlayerDeepLink.handled()
        }
    }
    val googleAccounts by viewModel.googleAccounts.collectAsState()
    val activeAccountId by viewModel.activeAccountId.collectAsState()
    val activeProfileId by viewModel.activeProfileId.collectAsState()

    val initialProfileLocked = remember {
        val profId = viewModel.activeProfileId.value
            ?: viewModel.googleAccounts.value.firstOrNull { it.accountId == viewModel.activeAccountId.value }
                ?.let { acc ->
                    if (acc.profiles.isNotEmpty()) {
                        acc.profiles.firstOrNull { !it.isBrandAccount }?.profileId
                            ?: acc.profiles.firstOrNull()?.profileId
                    } else {
                        "default:${acc.accountId}"
                    }
                }
            ?: viewModel.googleAccounts.value.firstOrNull()?.let { acc ->
                if (acc.profiles.isNotEmpty()) {
                    acc.profiles.firstOrNull { !it.isBrandAccount }?.profileId
                        ?: acc.profiles.firstOrNull()?.profileId
                } else {
                    "default:${acc.accountId}"
                }
            }
        profId != null && TvSettings.isProfileLocked(profId)
    }

    var sessionAuthenticated by remember { mutableStateOf(!initialProfileLocked) }
    var showAccountDialog by remember { mutableStateOf(initialProfileLocked) }

    val currentActiveProfileId = remember(googleAccounts, activeAccountId, activeProfileId) {
        if (activeProfileId != null) {
            activeProfileId
        } else {
            val account = googleAccounts.firstOrNull { it.accountId == activeAccountId }
                ?: googleAccounts.firstOrNull()
            if (account != null) {
                if (account.profiles.isNotEmpty()) {
                    account.profiles.firstOrNull { !it.isBrandAccount }?.profileId
                        ?: account.profiles.firstOrNull()?.profileId
                } else {
                    "default:${account.accountId}"
                }
            } else {
                null
            }
        }
    }
    val isCurrentProfileLocked = currentActiveProfileId != null && TvSettings.isProfileLocked(currentActiveProfileId)

    LaunchedEffect(isCurrentProfileLocked) {
        if (isCurrentProfileLocked && !sessionAuthenticated) {
            showAccountDialog = true
        }
    }

    // Offered once per launch, and not over first-time setup. Settings'
    // "Software Update" row reopens it after it is dismissed.
    val update by viewModel.updateAvailable.collectAsState()
    var updateDismissed by remember { mutableStateOf(false) }

    val spatialAudio by TvSettings.spatialAudioEnabled.collectAsState()
    LaunchedEffect(spatialAudio) {
        com.music.laya.ui.tv.audio.TvSpatialAudioEngine.setEnabled(spatialAudio)
    }

    val signedIn by viewModel.signedIn.collectAsState()
    LaunchedEffect(signedIn) {
        if (!signedIn) {
            TvSettings.wipeAllPins()
        }
    }


    Box(modifier = modifier.fillMaxSize()) {
        val playingArt = playerState.song?.thumbnailUrl
        LaunchedEffect(playingArt) { com.music.laya.ui.theme.AmbientArtwork.url.value = playingArt }
        // Canvas and Melo's colour background, drawn once into a cached layer: redrawing these full-screen
        // gradients every frame took a low-end TV GPU from ~8 ms to ~22 ms a frame. Hence no drift either.
        val ambient = com.music.laya.ui.theme.rememberAmbientBackground(
            com.music.laya.ui.theme.ambientIdleColors(clearIcon = false),
            drift = false,
        )
        Spacer(
            Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .tvCanvas(playingArt)
                .drawBehind { ambient?.invoke(this) },
        )
        AnimatedContent(
            targetState = isRunningSetup,
            transitionSpec = { fadeIn(tween(220)).togetherWith(fadeOut(tween(160))) },
            label = "tvAppView",
            modifier = Modifier.fillMaxSize(),
        ) { setup ->
            if (setup) {
                com.music.laya.ui.tv.onboarding.TvSetupScreen(
                    viewModel = viewModel,
                    onComplete = { isRunningSetup = false },
                )
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    // The pages stay alive under the player, so closing it comes
                    // back to the same tab, scroll position and focused card.
                    TvMainShell(
                        viewModel = viewModel,
                        mediaController = mediaController,
                        playerState = playerState,
                        covered = isNowPlayingOpen,
                        onOpenNowPlaying = { isNowPlayingOpen = true },
                        onOpenAccount = {
                            sessionAuthenticated = false
                            showAccountDialog = true
                        },
                        onRunSetupAgain = { isRunningSetup = true },
                    )
                    AnimatedVisibility(
                        visible = isNowPlayingOpen,
                        enter = scaleIn(initialScale = 0.94f, animationSpec = tween(260)) + fadeIn(tween(220)),
                        exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.97f, animationSpec = tween(180)),
                    ) {
                        // The player places its own focus (scrubber or stage).
                        Box(modifier = Modifier.fillMaxSize().focusGroup()) {
                            TvNowPlayingScreen(
                                viewModel = viewModel,
                                mediaController = mediaController,
                                playerState = playerState,
                                onBack = { isNowPlayingOpen = false },
                            )
                        }
                    }
                }
            }
        }

        if (showAccountDialog && !isRunningSetup) {
            TvAccountDialog(
                viewModel = viewModel,
                onDismiss = {
                    sessionAuthenticated = true
                    showAccountDialog = false
                },
                allowPhoneSignIn = false,
            )
        }

        // A Listen Together invite the TV was opened with: the party dialog, at its preview-and-confirm step.
        val incomingInvite by com.music.laya.data.listentogether.JamInviteLink.pending.collectAsState()
        var partyInvite by remember { mutableStateOf<com.music.laya.data.listentogether.ParsedJamInvite?>(null) }
        LaunchedEffect(incomingInvite) {
            incomingInvite?.let { partyInvite = it; com.music.laya.data.listentogether.JamInviteLink.handled() }
        }
        partyInvite?.takeIf { !isRunningSetup && !showAccountDialog }?.let { invite ->
            com.music.laya.ui.tv.dialogs.TvListenTogetherDialog(invite = invite, onDismiss = { partyInvite = null })
        }

        val pendingUpdate = update
        if (pendingUpdate != null && !updateDismissed && !isRunningSetup && !showAccountDialog) {
            TvUpdateDialog(update = pendingUpdate, onDismiss = { updateDismissed = true })
        }
        if (!isRunningSetup) com.music.laya.ui.screens.ConnectPairingDialog()
        com.music.laya.ui.components.ColdStartSplash()
    }
}

/**
 * The screen-filling background: a soft top-to-bottom gradient with a wash of the
 * playing song's artwork colour across the top, as Apple Music tints its canvas.
 * Drawn behind everything in one pass; the tint animates in the draw phase.
 */
@Composable
private fun Modifier.tvCanvas(artworkUrl: String?): Modifier {
    val palette = TvThemeColors.current
    val tintSource = rememberDominantCardColor(
        artworkUrl = if (palette.tintsCanvas) artworkUrl else null,
        defaultColor = palette.canvasTop,
    )
    val tint = animateColorAsState(tintSource, tween(900), label = "canvasTint")
    val top = palette.canvasTop
    val bottom = palette.canvasBottom
    return drawBehind {
        drawRect(Brush.verticalGradient(listOf(top, bottom)))
        if (palette.tintsCanvas) {
            drawRect(
                Brush.radialGradient(
                    colors = listOf(tint.value.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(size.width * 0.5f, -size.height * 0.15f),
                    radius = size.width * 0.75f,
                ),
            )
        }
    }
}

@Composable
private fun TvMainShell(
    viewModel: MainViewModel,
    mediaController: MediaController?,
    playerState: PlayerState,
    covered: Boolean,
    onOpenNowPlaying: () -> Unit,
    onOpenAccount: () -> Unit,
    onRunSetupAgain: () -> Unit,
) {
    val chrome = remember { TvChrome() }
    // What had focus when the player opened over this shell; it gets it back on close.
    var focusBeforePlayer by remember { mutableStateOf<FocusRequester?>(null) }
    val openNowPlaying: () -> Unit = {
        focusBeforePlayer = chrome.lastFocused
        onOpenNowPlaying()
    }
    val stateHolder = rememberSaveableStateHolder()
    var destination by remember { mutableStateOf(TvDestination.HOME) }
    val detailStack = remember { mutableStateListOf<TvDetailRoute>() }
    val tabFocus = remember { FocusRequester() }
    var barHasFocus by remember { mutableStateOf(false) }
    // The card each pushed page was opened from, so Back can hand focus back to it.
    val returnFocus = remember { mutableListOf<FocusRequester?>() }

    val signedIn by viewModel.signedIn.collectAsState()
    val activeProfileId by viewModel.activeProfileId.collectAsState()
    LaunchedEffect(signedIn, activeProfileId) {
        if (!signedIn) {
            if (detailStack.isNotEmpty()) {
                detailStack.clear()
                returnFocus.clear()
                viewModel.clearDetail()
            }
            chrome.contentScrolled = false
            destination = TvDestination.HOME
        } else if (detailStack.isNotEmpty()) {
            detailStack.clear()
            returnFocus.clear()
            viewModel.clearDetail()
        }
    }

    val select: (TvDestination) -> Unit = { next ->
        if (detailStack.isNotEmpty()) {
            detailStack.clear()
            returnFocus.clear()
            viewModel.clearDetail()
        }
        if (next != destination) {
            chrome.contentScrolled = false
            destination = next
        }
    }
    val openDetail: TvOpenDetail = { browseId, title, subtitle, thumb, type ->
        returnFocus.add(chrome.lastFocused)
        detailStack.add(TvDetailRoute(browseId, title, subtitle, thumb, type))
    }
    val activeDetail = detailStack.lastOrNull()
    val contentFocus = remember { FocusRequester() }
    val detailFocus = remember { FocusRequester() }
    var pendingReturn by remember { mutableStateOf<FocusRequester?>(null) }
    val popDetail: () -> Unit = {
        stateHolder.removeState(tvDetailKey(detailStack))
        detailStack.removeAt(detailStack.lastIndex)
        pendingReturn = returnFocus.removeLastOrNull()
        chrome.epoch++
        viewModel.closeDetail()
    }
    // Leaving the last pushed page: put focus back on the card that opened it.
    var hadDetail by remember { mutableStateOf(false) }
    LaunchedEffect(activeDetail == null) {
        if (activeDetail != null) {
            hadDetail = true
            barHasFocus = false
        } else if (hadDetail) {
            hadDetail = false
            delay(16)
            val back = pendingReturn
            pendingReturn = null
            if (back == null || !runCatching { back.requestFocus() }.getOrDefault(false)) {
                runCatching { contentFocus.requestFocus() }
            }
        }
    }

    // tvOS Back: pop a pushed page; otherwise go back up to the tab bar; from
    // there, back to Home; from Home's tab, leave the app.
    BackHandler(enabled = !covered && (activeDetail != null || !barHasFocus || destination != TvDestination.HOME)) {
        when {
            activeDetail != null -> popDetail()
            !barHasFocus -> {
                chrome.scrollToTopRequests++
                runCatching { tabFocus.requestFocus() }
            }
            else -> select(TvDestination.HOME)
        }
    }

    LaunchedEffect(Unit) {
        delay(60)
        runCatching { tabFocus.requestFocus() }
    }
    // The tab bar only ever sits over a page at its top: taking focus sends the
    // page home, rather than leaving the bar floating over scrolled content.
    LaunchedEffect(barHasFocus) {
        if (barHasFocus) chrome.scrollToTopRequests++
    }
    var wasCovered by remember { mutableStateOf(false) }
    LaunchedEffect(covered) {
        if (covered) {
            wasCovered = true
        } else if (wasCovered) {
            wasCovered = false
            delay(40)
            val back = focusBeforePlayer
            focusBeforePlayer = null
            if (back == null || !runCatching { back.requestFocus() }.getOrDefault(false)) {
                runCatching { tabFocus.requestFocus() }
            }
        }
    }

    // The bar floats over pushed pages too, stepping aside as they scroll.
    val barVisible = !chrome.contentScrolled || barHasFocus
    val barProgress by animateFloatAsState(if (barVisible) 1f else 0f, tween(260), label = "barProgress")

    CompositionLocalProvider(LocalTvChrome provides chrome) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (covered) 0f else 1f }
                .focusProperties { onEnter = { if (covered) cancelFocusChange() } }
                .focusGroup(),
        ) {
            // The tab's page stays composed under a pushed page — not drawn, and
            // fenced off from focus — so Back lands on the card that pushed it.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (activeDetail == null) 1f else 0f }
                    .focusProperties { onEnter = { if (detailStack.isNotEmpty()) cancelFocusChange() } }
                    .focusGroup(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        // Down from the tab bar enters the page at its top, never at
                        // a row remembered from further down.
                        .focusRequester(contentFocus)
                        .focusGroup(),
                ) {
                    stateHolder.SaveableStateProvider(destination.name) {
                        when (destination) {
                            TvDestination.HOME -> TvHomeScreen(
                                viewModel = viewModel,
                                mediaController = mediaController,
                                onNavigateToDetail = openDetail,
                                onNavigateToNowPlaying = openNowPlaying,
                            )
                            TvDestination.EXPLORE -> TvExploreScreen(
                                viewModel = viewModel,
                                mediaController = mediaController,
                                onNavigateToDetail = openDetail,
                                onNavigateToNowPlaying = openNowPlaying,
                            )
                            TvDestination.RADIO -> TvRadioScreen(
                                viewModel = viewModel,
                                mediaController = mediaController,
                                onNavigateToDetail = openDetail,
                                onNavigateToNowPlaying = openNowPlaying,
                            )
                            TvDestination.LIBRARY -> TvLibraryScreen(
                                viewModel = viewModel,
                                mediaController = mediaController,
                                playerState = playerState,
                                onNavigateToDetail = openDetail,
                                onNavigateToNowPlaying = openNowPlaying,
                                onOpenAccount = onOpenAccount,
                            )
                            TvDestination.SEARCH -> TvSearchScreen(
                                viewModel = viewModel,
                                mediaController = mediaController,
                                onNavigateToDetail = openDetail,
                                onNavigateToNowPlaying = openNowPlaying,
                            )
                            TvDestination.SETTINGS -> TvSettingsScreen(
                                viewModel = viewModel,
                                onOpenAccount = onOpenAccount,
                                onRunSetupAgain = onRunSetupAgain,
                            )
                        }
                    }
                }
            }

            if (activeDetail != null) {
                androidx.compose.runtime.key(activeDetail) {
                    // A page under another one keeps its scroll and rows while covered,
                    // so Back lands where it was left (#106); dropped as it is popped.
                    stateHolder.SaveableStateProvider(tvDetailKey(detailStack)) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(detailFocus)
                            .focusGroup(),
                    ) {
                    TvDetailScreen(
                        browseId = activeDetail.browseId,
                        initialTitle = activeDetail.title,
                        initialSubtitle = activeDetail.subtitle,
                        initialThumbnailUrl = activeDetail.thumbnailUrl,
                        type = activeDetail.type,
                        viewModel = viewModel,
                        mediaController = mediaController,
                        playerState = playerState,
                        onNavigateToDetail = openDetail,
                        onNavigateToNowPlaying = openNowPlaying,
                        onBack = popDetail,
                    )
                    }
                    }
                }
            }

            TvTopBar(
                destination = destination,
                viewModel = viewModel,
                tabFocus = tabFocus,
                // Down from the bar goes into whatever page is on top.
                contentFocus = if (activeDetail != null) detailFocus else contentFocus,
                onSelect = select,
                onOpenNowPlaying = openNowPlaying,
                onOpenAccount = onOpenAccount,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(10f)
                    .graphicsLayer {
                        alpha = barProgress
                        translationY = -(1f - barProgress) * 72.dp.toPx()
                    }
                    .onFocusChanged { barHasFocus = it.hasFocus },
            )
        }
    }
}

/**
 * The Apple Music tvOS tab bar: a translucent capsule centred at the top holding
 * the five tabs and, at its end, Search and Settings. Home, Explore, Radio and Library
 * switch as focus lands on them, the way tvOS tabs do; the rest act on select.
 */
@Composable
private fun TvTopBar(
    destination: TvDestination,
    viewModel: MainViewModel,
    tabFocus: FocusRequester,
    contentFocus: FocusRequester,
    onSelect: (TvDestination) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val googleAccounts by viewModel.googleAccounts.collectAsState()
    val activeAccountId by viewModel.activeAccountId.collectAsState()
    val activeProfileId by viewModel.activeProfileId.collectAsState()
    val account by viewModel.account.collectAsState()
    val signedIn by viewModel.signedIn.collectAsState()

    val avatarUrl = remember(googleAccounts, activeAccountId, activeProfileId, account) {
        googleAccounts.firstOrNull { it.accountId == activeAccountId }
            ?.profiles?.firstOrNull { it.profileId == activeProfileId }
            ?.avatar
            ?: account?.thumbnailUrl
    }

    // Pages fill the screen from its top edge so they can scroll under this bar,
    // which puts them outside a plain "below" search from a tab. Point Down at them.
    val downToContent = Modifier.focusProperties { down = contentFocus }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 18.dp, start = 38.dp, end = 38.dp),
    ) {
        // The mark only, as the phone's Home heading shows it.
        Icon(
            painter = painterResource(R.drawable.ic_logo),
            contentDescription = stringResource(R.string.app_name),
            tint = TvGlass.TextPrimary,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .height(21.dp)
                .aspectRatio(219.55f / 281.52f),
        )
        // Signed in to Spotify alone, its photo stands in, as on the phone.
        val spotifyConnected = com.music.laya.data.settings.AppSettings.spotifySpdcToken.collectAsState().value.isNotBlank()
        val spotifyPhoto = com.music.laya.data.spotify.SpotifyAccount.profile.collectAsState().value?.imageUrl
            ?.takeIf { spotifyConnected }
        TvAvatarButton(
            imageUrl = if (signedIn) avatarUrl ?: spotifyPhoto else spotifyPhoto,
            onClick = onOpenAccount,
            modifier = Modifier.align(Alignment.CenterEnd).then(downToContent),
        )
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .clip(CircleShape)
                .background(TvGlass.Bar)
                .padding(4.dp)
                .focusRestorer(tabFocus)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(TvDestination.HOME, TvDestination.EXPLORE, TvDestination.RADIO, TvDestination.LIBRARY).forEach { tab ->
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                LaunchedEffect(focused) {
                    if (focused && destination != tab) {
                        delay(140)
                        onSelect(tab)
                    }
                }
                TvTabPill(
                    label = stringResource(tab.label),
                    selected = destination == tab,
                    interactionSource = interaction,
                    onClick = { onSelect(tab) },
                    modifier = downToContent.then(if (destination == tab) Modifier.focusRequester(tabFocus) else Modifier),
                )
            }
            TvTabPill(
                label = stringResource(R.string.tv_now_playing),
                selected = false,
                modifier = downToContent,
                onClick = onOpenNowPlaying,
            )
            TvTabIcon(
                icon = Icons.Rounded.Search,
                contentDescription = stringResource(R.string.search),
                selected = destination == TvDestination.SEARCH,
                onClick = { onSelect(TvDestination.SEARCH) },
                modifier = downToContent.then(if (destination == TvDestination.SEARCH) Modifier.focusRequester(tabFocus) else Modifier),
            )
            TvTabIcon(
                icon = Icons.Rounded.Settings,
                contentDescription = stringResource(R.string.settings),
                selected = destination == TvDestination.SETTINGS,
                onClick = { onSelect(TvDestination.SETTINGS) },
                modifier = downToContent.then(if (destination == TvDestination.SETTINGS) Modifier.focusRequester(tabFocus) else Modifier),
            )
        }
    }
}

/** The account's picture at the bar's leading edge; opens Account. */
@Composable
private fun TvAvatarButton(
    imageUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(32.dp)
            .tvLift(interaction, CircleShape, focusedScale = 1.15f, elevation = 8.dp)
            .tvClick(interaction, onClick = onClick)
            .background(TvGlass.Fill),
        contentAlignment = Alignment.Center,
    ) {
        if (imageUrl.isNullOrBlank()) {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = stringResource(R.string.tv_account),
                tint = TvGlass.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
        } else {
            TvArtwork(url = imageUrl, px = 256, shape = CircleShape, modifier = Modifier.fillMaxSize())
        }
    }
}

/** The Laya mark, for the few places that show the app itself. */
@Composable
fun TvAppMark(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 96.dp) {
    Box(
        modifier = modifier
            .size(size)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(size * 0.225f))
            .background(
                Brush.linearGradient(listOf(Color(0xFFFF5468), Color(0xFFE3173A))),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_logo),
            contentDescription = stringResource(R.string.app_name),
            tint = Color.White,
            modifier = Modifier.size(size * 0.52f),
        )
    }
}

/** What the top pushed page's saved state is held under: its depth and what it shows. */
private fun tvDetailKey(stack: List<TvDetailRoute>): String =
    "detail:${stack.lastIndex}:${stack.lastOrNull()?.browseId}"
