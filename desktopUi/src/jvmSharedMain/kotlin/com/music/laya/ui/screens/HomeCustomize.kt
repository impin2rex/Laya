package com.music.laya.ui.screens

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.ScrollState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.music.laya.data.SPOTIFY_CHARTS_SECTION
import com.music.laya.data.SPOTIFY_HOME_SECTION
import com.music.laya.data.SPOTIFY_SECTIONS
import com.music.laya.data.YOUR_PLAYLISTS_SECTION
import com.music.laya.data.homeKey
import com.music.laya.data.homeSectionKeys
import com.music.laya.data.mergedHomeOrder
import com.music.laya.data.model.HomeShelf
import com.music.laya.data.settings.AppSettings
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.done
import com.music.laya.sharedui.resources.drag_to_reorder
import com.music.laya.sharedui.resources.home_customize
import com.music.laya.sharedui.resources.home_customize_body
import com.music.laya.sharedui.resources.home_customize_button
import com.music.laya.sharedui.resources.home_customize_hidden
import com.music.laya.sharedui.resources.home_customize_hidden_empty
import com.music.laya.sharedui.resources.home_customize_reset
import com.music.laya.sharedui.resources.home_customize_shown
import com.music.laya.sharedui.resources.home_customize_shown_empty
import com.music.laya.sharedui.resources.home_source_library
import com.music.laya.sharedui.resources.home_source_spotify
import com.music.laya.sharedui.resources.home_source_youtube
import com.music.laya.sharedui.resources.home_spotify_charts
import com.music.laya.sharedui.resources.home_spotify_for_you
import com.music.laya.sharedui.resources.home_spotify_sign_in
import com.music.laya.sharedui.resources.home_your_playlists
import org.jetbrains.compose.resources.stringResource

private val CustomizeGroupShape = RoundedCornerShape(26.dp)
private val CustomizeThumbShape = RoundedCornerShape(10.dp)
private val CustomizeRemoveRed = Color(0xFFFF3B30)
private val CustomizeAddGreen = Color(0xFF34C759)
private val CustomizeRowHeight = 62.dp

/**
 * The capsule at the end of Home's feed that opens [HomeCustomizeSheet] (Melo's ForYouCustomizePill): theme-coloured type on
 * a frosted glass capsule with a soft glow around it.
 */
@Composable
internal fun HomeCustomizePill(onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface // dark text in light mode, white in dark
    Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .height(48.dp)
                .shadow(22.dp, CircleShape, ambientColor = ink.copy(alpha = 0.45f), spotColor = ink.copy(alpha = 0.45f))
                .clip(CircleShape)
                .background(ink.copy(alpha = 0.14f))
                .border(
                    0.8.dp,
                    Brush.verticalGradient(listOf(ink.copy(alpha = 0.55f), ink.copy(alpha = 0.10f))),
                    CircleShape,
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(Res.string.home_customize_button),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = ink,
                maxLines = 1,
            )
        }
    }
}

/** One row of the sheet: a section, where it comes from, and a picture of it. */
private class SectionEntry(
    val key: String,
    val title: String,
    val source: String,
    val imageUrl: String?,
    val icon: ImageVector,
    /** False for a Spotify row while Spotify is signed out: listed, but it can't reach Home. */
    val available: Boolean,
)

/**
 * Customize Home, laid out as Melo's Customize For You: the shown sections in an inset group, dragged by their
 * handles into order and taken off with the red button; the hidden ones under them, put back with the green one.
 * Each change is kept at once, so the feed behind the sheet follows along. The Spotify rows start under Hidden and go back
 * there on sign-out. Signed out their + is grey and inert, and tapping the row opens the Spotify sign-in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeCustomizeSheet(
    shelves: List<HomeShelf>,
    spotifyConnected: Boolean,
    onSpotifySignIn: () -> Unit,
    onDismiss: () -> Unit,
) {
    val order by AppSettings.homeSectionOrder.collectAsStateWithLifecycle()
    val hidden by AppSettings.homeHiddenSections.collectAsStateWithLifecycle()
    val youtube = stringResource(Res.string.home_source_youtube)
    val library = stringResource(Res.string.home_source_library)
    val spotify = stringResource(Res.string.home_source_spotify)
    val signInHint = stringResource(Res.string.home_spotify_sign_in)
    val layaTitles = mapOf(
        YOUR_PLAYLISTS_SECTION to stringResource(Res.string.home_your_playlists),
        SPOTIFY_CHARTS_SECTION to stringResource(Res.string.home_spotify_charts),
        SPOTIFY_HOME_SECTION to stringResource(Res.string.home_spotify_for_you),
    )
    val byKey = shelves.groupBy { it.homeKey }
    val entries = shelves.homeSectionKeys(order).map { key ->
        val shelf = byKey[key]?.firstOrNull()
        val available = spotifyConnected || key !in SPOTIFY_SECTIONS
        SectionEntry(
            key = key,
            title = layaTitles[key] ?: shelf?.title ?: key,
            source = when {
                !available -> signInHint
                key in SPOTIFY_SECTIONS -> spotify
                key == YOUR_PLAYLISTS_SECTION || shelf?.title.equals("Recents", ignoreCase = true) -> library
                else -> youtube
            },
            imageUrl = shelf?.items?.firstNotNullOfOrNull { it.thumbnailUrl },
            icon = when (key) {
                YOUR_PLAYLISTS_SECTION -> Icons.AutoMirrored.Rounded.QueueMusic
                SPOTIFY_CHARTS_SECTION -> Icons.Rounded.ShowChart
                SPOTIFY_HOME_SECTION -> Icons.Rounded.AutoAwesome
                else -> Icons.Rounded.ViewAgenda
            },
            available = available,
        )
    }
    val shown = entries.filter { it.available && it.key !in hidden }
    val hiddenEntries = entries.filterNot { it.available && it.key !in hidden }
    fun save(newShown: List<SectionEntry>, newHidden: Set<String>) {
        val keys = newShown.map { it.key } + entries.map { it.key }.filterNot { k -> newShown.any { it.key == k } }
        AppSettings.setHomeSections(mergedHomeOrder(keys, order), newHidden)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.home_customize),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.done), fontWeight = FontWeight.SemiBold) }
        }
        val scroll = rememberScrollState()
        var viewport by remember { mutableStateOf<Rect?>(null) }
        Column(
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { viewport = it.boundsInWindow() }
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
        ) {
            Text(
                stringResource(Res.string.home_customize_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 20.dp),
            )

            CustomizeGroupCaption(stringResource(Res.string.home_customize_shown))
            CustomizeSectionGroup {
                if (shown.isEmpty()) {
                    CustomizeEmptyRow(stringResource(Res.string.home_customize_shown_empty))
                } else {
                    DragReorderColumn(
                        items = shown,
                        key = { it.key },
                        scroll = scroll,
                        viewport = { viewport },
                        onSettle = { save(it, hidden) },
                    ) { index, entry, dragging, handle ->
                        CustomizeSectionRow(
                            entry = entry,
                            divider = index > 0,
                            lifted = dragging,
                            toggle = {
                                CustomizeToggleButton(CustomizeRemoveRed, plus = false) { save(shown - entry, hidden + entry.key) }
                            },
                            trailing = {
                                Box(handle.size(44.dp), contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Rounded.DragHandle,
                                        stringResource(Res.string.drag_to_reorder),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            CustomizeGroupCaption(stringResource(Res.string.home_customize_hidden))
            CustomizeSectionGroup {
                if (hiddenEntries.isEmpty()) {
                    CustomizeEmptyRow(stringResource(Res.string.home_customize_hidden_empty))
                } else {
                    hiddenEntries.forEachIndexed { index, entry ->
                        key(entry.key) {
                            CustomizeSectionRow(
                                entry = entry,
                                divider = index > 0,
                                lifted = false,
                                dimmed = !entry.available,
                                // Signed out, the row itself goes to the Spotify sign-in; its + stays grey and does nothing.
                                onClick = if (entry.available) null else { { onDismiss(); onSpotifySignIn() } },
                                toggle = {
                                    CustomizeToggleButton(CustomizeAddGreen, plus = true, enabled = entry.available) {
                                        save(shown + entry, hidden - entry.key)
                                    }
                                },
                                trailing = { Spacer(Modifier.width(12.dp)) },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            CustomizeSectionGroup {
                Text(
                    stringResource(Res.string.home_customize_reset),
                    color = CustomizeRemoveRed,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { AppSettings.setHomeSections(emptyList(), SPOTIFY_SECTIONS) }
                        .padding(vertical = 15.dp),
                )
            }
        }
    }
}

@Composable
private fun CustomizeGroupCaption(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, bottom = 7.dp),
    )
}

@Composable
private fun CustomizeSectionGroup(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = CustomizeGroupShape,
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column { content() }
    }
}

@Composable
private fun CustomizeEmptyRow(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    )
}

@Composable
private fun CustomizeSectionRow(
    entry: SectionEntry,
    divider: Boolean,
    lifted: Boolean,
    toggle: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    dimmed: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .then(if (lifted) Modifier.background(colors.surfaceContainerHighest, CustomizeGroupShape) else Modifier),
    ) {
        if (divider && !lifted) {
            HorizontalDivider(
                Modifier.padding(start = 16.dp + 24.dp + 12.dp + 40.dp + 12.dp),
                color = colors.onSurface.copy(alpha = 0.12f),
            )
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = CustomizeRowHeight).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            toggle()
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CustomizeThumbShape)
                    .background(colors.primary.copy(alpha = 0.16f))
                    .graphicsLayer { alpha = if (dimmed) 0.5f else 1f },
                contentAlignment = Alignment.Center,
            ) {
                if (entry.imageUrl != null) {
                    AsyncImage(
                        model = entry.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(40.dp),
                    )
                } else {
                    Icon(entry.icon, null, tint = colors.primary, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    entry.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurface.copy(alpha = if (dimmed) 0.5f else 1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    entry.source,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            trailing()
        }
    }
}

/** The round red "remove" or green "add" control at the start of a row. */
@Composable
private fun CustomizeToggleButton(color: Color, plus: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(if (enabled) color else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Box(Modifier.width(11.dp).height(2.dp).background(Color.White, CircleShape))
        if (plus) Box(Modifier.width(2.dp).height(11.dp).background(Color.White, CircleShape))
    }
}

/**
 * A column whose rows are dragged by a handle into a new order (Melo's ReorderableColumn, without the library). The
 * order is local while a drag runs and handed to [onSettle] when it ends. Rows are all the same height, so the
 * dragged row trades places with a neighbour once it has come more than half a row past it. Held within a row of
 * [viewport]'s top or bottom edge, the row scrolls [scroll] along with it, so a long list can be crossed in one drag.
 */
@Composable
private fun <T> DragReorderColumn(
    items: List<T>,
    key: (T) -> Any,
    scroll: ScrollState,
    viewport: () -> Rect?,
    onSettle: (List<T>) -> Unit,
    row: @Composable (index: Int, item: T, dragging: Boolean, handle: Modifier) -> Unit,
) {
    // Keyed on the order, not the list: the sheet recomposes mid-drag and a fresh but equal list mustn't reset it.
    var live by remember(items.map(key)) { mutableStateOf(items) }
    var dragged by remember { mutableStateOf<Any?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var rowPx by remember { mutableFloatStateOf(0f) }
    var pointerY by remember { mutableFloatStateOf(Float.NaN) }
    val maxStep = with(LocalDensity.current) { 14.dp.toPx() }

    fun swapPastHalf(id: Any) {
        if (rowPx <= 0f) return
        while (true) {
            val at = live.indexOfFirst { key(it) == id }
            if (offset > rowPx / 2 && at in 0 until live.lastIndex) {
                live = live.toMutableList().apply { add(at + 1, removeAt(at)) }
                offset -= rowPx
            } else if (offset < -rowPx / 2 && at > 0) {
                live = live.toMutableList().apply { add(at - 1, removeAt(at)) }
                offset += rowPx
            } else {
                return
            }
        }
    }

    // Edge auto-scroll: every frame while a row is held near the top or bottom of the visible area.
    LaunchedEffect(dragged) {
        val id = dragged ?: return@LaunchedEffect
        while (true) {
            withFrameNanos {}
            val area = viewport() ?: continue
            if (pointerY.isNaN() || rowPx <= 0f) continue
            val step = when {
                pointerY < area.top + rowPx -> -maxStep * ((area.top + rowPx - pointerY) / rowPx)
                pointerY > area.bottom - rowPx -> maxStep * ((pointerY - (area.bottom - rowPx)) / rowPx)
                else -> 0f
            }.coerceIn(-maxStep, maxStep)
            if (step == 0f) continue
            val moved = scroll.scrollBy(step)
            if (moved != 0f) {
                // The content slid under a still finger: the held row follows the finger, not the content.
                offset += moved
                swapPastHalf(id)
            }
        }
    }

    Column(verticalArrangement = Arrangement.Top) {
        live.forEachIndexed { index, item ->
            val id = key(item)
            key(id) {
                val dragging = dragged == id
                var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                Box(
                    Modifier
                        .zIndex(if (dragging) 1f else 0f)
                        .onSizeChanged { rowPx = it.height.toFloat() }
                        .graphicsLayer { translationY = if (dragging) offset else 0f },
                ) {
                    row(
                        index,
                        item,
                        dragging,
                        Modifier
                            .onGloballyPositioned { handleCoords = it }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        dragged = id
                                        offset = 0f
                                        pointerY = handleCoords?.takeIf { it.isAttached }?.localToWindow(start)?.y ?: Float.NaN
                                    },
                                    onDrag = { change, delta ->
                                        change.consume()
                                        offset += delta.y
                                        pointerY = handleCoords?.takeIf { it.isAttached }?.localToWindow(change.position)?.y ?: pointerY
                                        swapPastHalf(id)
                                    },
                                    onDragEnd = { dragged = null; offset = 0f; pointerY = Float.NaN; onSettle(live) },
                                    onDragCancel = { dragged = null; offset = 0f; pointerY = Float.NaN; live = items },
                                )
                            },
                    )
                }
            }
        }
    }
}
