package com.music.laya.ui.tv.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.laya.R
import com.music.laya.data.SPOTIFY_CHARTS_SECTION
import com.music.laya.data.SPOTIFY_HOME_SECTION
import com.music.laya.data.SPOTIFY_SECTIONS
import com.music.laya.data.YOUR_PLAYLISTS_SECTION
import com.music.laya.data.homeKey
import com.music.laya.data.homeSectionKeys
import com.music.laya.data.mergedHomeOrder
import com.music.laya.data.model.HomeShelf
import com.music.laya.data.settings.AppSettings
import com.music.laya.ui.tv.components.TvButton
import com.music.laya.ui.tv.components.TvDialog
import com.music.laya.ui.tv.components.TvDialogButton
import com.music.laya.ui.tv.components.TvListRow
import com.music.laya.ui.tv.components.tvInitialFocus

/** The button at the end of Home's feed that opens [TvHomeCustomizeDialog]. */
@Composable
internal fun TvHomeCustomizeButton(onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 19.dp), contentAlignment = Alignment.Center) {
        TvButton(text = stringResource(R.string.home_customize_button), icon = Icons.Rounded.Tune, onClick = onClick)
    }
}

/**
 * Customize Home for a remote: the phone's sheet with the drag handles swapped for up and down buttons. Select a
 * section to show or hide it; every change is kept at once, as on the phone. Signed out of Spotify, its rows are
 * listed inactive, and selecting one opens the Spotify sign-in instead.
 */
@Composable
internal fun TvHomeCustomizeDialog(
    shelves: List<HomeShelf>,
    spotifyConnected: Boolean,
    onSpotifySignIn: () -> Unit,
    onDismiss: () -> Unit,
) {
    val order by AppSettings.homeSectionOrder.collectAsState()
    val hidden by AppSettings.homeHiddenSections.collectAsState()
    val sections = shelves.homeSectionKeys(order)
    val labels = shelves.associate { it.homeKey to it.title } + mapOf(
        YOUR_PLAYLISTS_SECTION to stringResource(R.string.home_your_playlists),
        SPOTIFY_CHARTS_SECTION to stringResource(R.string.home_spotify_charts),
        SPOTIFY_HOME_SECTION to stringResource(R.string.home_spotify_for_you),
    )
    fun move(index: Int, by: Int) {
        val moved = sections.toMutableList().apply { add(index + by, removeAt(index)) }
        AppSettings.setHomeSections(mergedHomeOrder(moved, order), hidden)
    }

    TvDialog(
        title = stringResource(R.string.home_customize),
        message = stringResource(R.string.home_customize_body),
        width = 576.dp,
        onDismissRequest = onDismiss,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            itemsIndexed(sections, key = { _, key -> key }) { index, key ->
                val usable = spotifyConnected || key !in SPOTIFY_SECTIONS
                val shown = key !in hidden
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvListRow(
                        title = labels[key] ?: key,
                        value = if (usable) {
                            stringResource(if (shown) R.string.tv_home_section_shown else R.string.tv_home_section_hidden)
                        } else null,
                        subtitle = if (usable) null else stringResource(R.string.home_spotify_sign_in),
                        modifier = Modifier.weight(1f).then(if (index == 0) Modifier.tvInitialFocus() else Modifier),
                        onClick = {
                            if (!usable) {
                                onDismiss()
                                onSpotifySignIn()
                            } else {
                                AppSettings.setHomeSections(
                                    mergedHomeOrder(sections, order),
                                    if (shown) hidden + key else hidden - key,
                                )
                            }
                        },
                    )
                    TvButton(text = "", icon = Icons.Rounded.ArrowUpward, enabled = index > 0, onClick = { move(index, -1) })
                    TvButton(
                        text = "",
                        icon = Icons.Rounded.ArrowDownward,
                        enabled = index < sections.lastIndex,
                        onClick = { move(index, 1) },
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        TvDialogButton(
            text = stringResource(R.string.home_customize_reset),
            onClick = { AppSettings.setHomeSections(emptyList(), SPOTIFY_SECTIONS) },
        )
        Spacer(Modifier.height(6.dp))
        TvDialogButton(text = stringResource(R.string.done), onClick = onDismiss)
    }
}
