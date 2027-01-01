package com.music.laya.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.laya.data.settings.NavBarSize
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.explore
import com.music.laya.sharedui.resources.ic_preview
import com.music.laya.sharedui.resources.library
import com.music.laya.sharedui.resources.preview
import com.music.laya.sharedui.resources.radio
import com.music.laya.sharedui.resources.search
import com.music.laya.sharedui.resources.settings_home
import com.music.laya.ui.components.BottomTab
import com.music.laya.ui.components.GLASS_EDGE_WIDTH
import com.music.laya.ui.components.PILL_INSET
import com.music.laya.ui.components.TAB_ICON_LABEL_GAP
import com.music.laya.ui.components.TAB_VERTICAL_PADDING
import com.music.laya.ui.components.barEdgeColor
import com.music.laya.ui.components.floatingtabbar.FloatingTabBar
import com.music.laya.ui.components.floatingtabbar.FloatingTabBarDefaults
import com.music.laya.ui.components.floatingtabbar.FloatingTabBarInlineBehavior
import com.music.laya.ui.components.floatingtabbar.rememberFloatingTabBarScrollConnection
import com.music.laya.ui.icons.LayaIcons
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/**
 * The navigation bar as the settings above it leave it: the real bar's layout and fold, with
 * flat surfaces. Not its glass, which samples the very page this is drawn on.
 *
 * On [NavBarSize.AUTO] it folds and opens once, to show what a scroll does, then rests. A tap
 * folds or opens it, where the bar can fold ([canShrink]).
 */
@Composable
internal fun NavBarPreview(
    showLabels: Boolean,
    size: NavBarSize,
    canShrink: Boolean,
    showPreview: Boolean,
    showExplore: Boolean,
    showRadio: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val tabs = listOfNotNull(
        BottomTab(stringResource(Res.string.settings_home), LayaIcons.Home),
        BottomTab(stringResource(Res.string.preview), vectorResource(Res.drawable.ic_preview)).takeIf { showPreview },
        BottomTab(stringResource(Res.string.explore), LayaIcons.TabExplore).takeIf { showExplore },
        BottomTab(stringResource(Res.string.radio), LayaIcons.TabRadio).takeIf { showRadio },
        BottomTab(stringResource(Res.string.library), LayaIcons.TabLibrary),
        BottomTab(stringResource(Res.string.search), LayaIcons.TabSearch),
    )
    // Folded from here alone: no page scrolls it.
    val fold = rememberFloatingTabBarScrollConnection(
        initialIsInline = canShrink && size == NavBarSize.SHRUNK,
        inlineBehavior = FloatingTabBarInlineBehavior.Never,
    )
    LaunchedEffect(fold, size, canShrink) {
        // Picked while it was folding: to where this size rests first.
        if (canShrink && size == NavBarSize.SHRUNK) fold.inline() else fold.expand()
        if (canShrink && size == NavBarSize.AUTO) {
            delay(700)
            fold.inline()
            delay(1_400)
            fold.expand()
        }
    }
    val pill = RoundedCornerShape(percent = 50)
    val edge = barEdgeColor()
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(scheme.primary.copy(alpha = 0.12f))
            // As tall as the open bar with its labels, so the page under it holds still; taller under a large system font.
            .heightIn(min = 168.dp)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.BottomCenter,
    ) {
        FloatingTabBar(
            selectedTabKey = 0,
            scrollConnection = fold,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            tabBarContentModifier = { Modifier.border(GLASS_EDGE_WIDTH, edge, pill) },
            inlineAccessory = { accessory, _ -> SamplePlayer(true, accessory.border(GLASS_EDGE_WIDTH, edge, pill)) },
            expandedAccessory = { accessory, _ ->
                SamplePlayer(false, accessory.fillMaxWidth().border(GLASS_EDGE_WIDTH, edge, pill))
            },
            colors = FloatingTabBarDefaults.colors(
                backgroundColor = scheme.surface,
                accessoryBackgroundColor = scheme.surface,
                indicatorColor = scheme.primary.copy(alpha = 0.14f),
            ),
            elevations = FloatingTabBarDefaults.elevations(inlineElevation = 0.dp, expandedElevation = 0.dp),
            sizes = FloatingTabBarDefaults.sizes(
                tabBarContentPadding = PaddingValues(PILL_INSET),
                tabExpandedContentPadding = PaddingValues(vertical = TAB_VERTICAL_PADDING),
            ),
            contentKey = listOf(tabs, showLabels, scheme.primary, scheme.onSurfaceVariant),
            mergeStandaloneWhenExpanded = true,
        ) {
            tabs.forEachIndexed { index, tab ->
                val tint = if (index == 0) scheme.primary else scheme.onSurfaceVariant
                val icon = @Composable { Icon(tab.icon, null, tint = tint, modifier = Modifier.size(25.dp)) }
                val title = @Composable {
                    if (showLabels) Text(
                        tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = TAB_ICON_LABEL_GAP),
                    )
                }
                if (index == tabs.lastIndex) standaloneTab(key = index, icon = icon, onClick = {}, title = title)
                else tab(key = index, title = title, icon = icon, onClick = {})
            }
        }
        // Over the bar, so its tabs take no touches: a picture of the bar, not a second one.
        Box(
            Modifier.matchParentSize().clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { if (canShrink && size != NavBarSize.EXPANDED) { if (fold.isInline) fold.expand() else fold.inline() } },
        )
    }
}

/** Stands in for the now playing controls: a cover, a title, a play glyph. */
@Composable
private fun SamplePlayer(inline: Boolean, modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    val art = if (inline) 28.dp else 36.dp
    Box(modifier, contentAlignment = Alignment.Center) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (inline) 8.dp else 12.dp, vertical = if (inline) 4.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(art).clip(if (inline) CircleShape else RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
            )
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) { Line(ink, if (inline) 56.dp else 110.dp) }
            Icon(Icons.Rounded.PlayArrow, null, tint = ink, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun Line(ink: Color, width: Dp) =
    Box(Modifier.width(width).height(8.dp).clip(CircleShape).background(ink.copy(alpha = 0.25f)))
