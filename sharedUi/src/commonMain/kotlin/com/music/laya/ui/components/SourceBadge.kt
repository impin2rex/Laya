package com.music.laya.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.music.laya.data.spotify.SPOTIFY_PAGE_PREFIX
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.ic_logo
import com.music.laya.sharedui.resources.ic_youtube_music
import com.music.laya.sharedui.resources.spotify_logo
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/**
 * Which service a playlist lives on, read off its page id as Melo's `playlistKindOf` does: Spotify's, one kept by
 * Laya itself on this device, or YouTube Music's. Null for the device folders, which aren't playlists.
 */
fun playlistSourceLogo(browseId: String?): DrawableResource? = when {
    browseId == null -> null
    browseId.startsWith(SPOTIFY_PAGE_PREFIX) -> Res.drawable.spotify_logo
    browseId.startsWith("local:playlist:") || browseId.startsWith("desktop-playlist:") -> Res.drawable.ic_logo
    browseId.startsWith("local:") -> null
    else -> Res.drawable.ic_youtube_music
}

/** The service's mark, small and in the text's secondary colour, beside a playlist's title (Melo's SourceBadge). */
@Composable
fun SourceBadge(
    logo: DrawableResource,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) = Icon(
    painter = painterResource(logo),
    contentDescription = null,
    tint = tint,
    modifier = modifier.size(size),
)
