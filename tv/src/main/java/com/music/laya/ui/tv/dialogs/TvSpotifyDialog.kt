package com.music.laya.ui.tv.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.music.laya.R
import com.music.laya.auth.SpotifyLoginScreen
import com.music.laya.auth.clearSpotifyWebSession
import com.music.laya.data.settings.AppSettings
import com.music.laya.data.spotify.SpotifyAccount
import com.music.laya.ui.tv.components.TvButton
import com.music.laya.ui.tv.components.TvDialog
import com.music.laya.ui.tv.components.TvDialogButton
import com.music.laya.ui.tv.components.TvTextField
import com.music.laya.ui.tv.theme.TvGlass
import com.music.laya.ui.tv.theme.TvType

/**
 * The phone's Spotify account page for a television: sign in (on the TV's own browser page, or by pasting the
 * `sp_dc` cookie from a signed-in browser), then like sync and the Canvas order. Signed in, the account's playlists
 * join Library and Spotify Canvas joins the motion artwork, both off the same cookie as on the phone.
 */
@Composable
fun TvSpotifyDialog(onDismiss: () -> Unit) {
    val token by AppSettings.spotifySpdcToken.collectAsState()
    val profile by SpotifyAccount.profile.collectAsState()
    val likeSync by AppSettings.spotifyLikeSync.collectAsState()
    val spotifyFirst by AppSettings.prioritizeSpotifyCanvas.collectAsState()
    var signingIn by remember { mutableStateOf(false) }
    var cookie by remember { mutableStateOf("") }

    if (signingIn) {
        TvSpotifySignIn(
            onBack = { signingIn = false },
            onConnected = { AppSettings.setSpotifySpdcToken(it); signingIn = false },
        )
        return
    }

    val connected = token.isNotBlank()
    TvDialog(
        title = stringResource(R.string.spotify),
        message = if (connected) {
            profile?.displayName ?: stringResource(R.string.connected)
        } else {
            stringResource(R.string.spotify_connect_subtitle)
        },
        onDismissRequest = onDismiss,
    ) {
        if (connected) {
            TvDialogButton(
                text = stringResource(R.string.spotify_like_sync) + ": " + onOffLabel(likeSync),
                onClick = { AppSettings.setSpotifyLikeSync(!likeSync) },
                initialFocus = true,
            )
            Spacer(Modifier.height(6.dp))
            TvDialogButton(
                text = stringResource(R.string.prioritize_spotify_canvas) + ": " + onOffLabel(spotifyFirst),
                onClick = { AppSettings.setPrioritizeSpotifyCanvas(!spotifyFirst) },
            )
            Spacer(Modifier.height(6.dp))
            TvDialogButton(
                text = stringResource(R.string.spotify_disconnect),
                destructive = true,
                onClick = {
                    clearSpotifyWebSession()
                    AppSettings.setSpotifySpdcToken("")
                },
            )
        } else {
            TvDialogButton(
                text = stringResource(R.string.tv_spotify_sign_in_here),
                onClick = { signingIn = true },
                initialFocus = true,
            )
            Spacer(Modifier.height(16.dp))
            TvTextField(
                value = cookie,
                onValueChange = { cookie = it },
                placeholder = stringResource(R.string.tv_spotify_paste_cookie),
                capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None,
            )
            Spacer(Modifier.height(6.dp))
            TvDialogButton(
                text = stringResource(R.string.tv_spotify_connect),
                enabled = cookie.isNotBlank(),
                // A whole cookie header pastes as well as the bare value.
                onClick = {
                    val value = cookie.split(";").map { it.trim() }
                        .firstOrNull { it.startsWith("sp_dc=") }?.substringAfter("=") ?: cookie.trim()
                    AppSettings.setSpotifySpdcToken(value)
                },
            )
        }
        Spacer(Modifier.height(6.dp))
        TvDialogButton(text = stringResource(R.string.done), onClick = onDismiss)
    }
}

@Composable
private fun onOffLabel(on: Boolean) = stringResource(if (on) R.string.tv_on else R.string.off)

/** Spotify's own sign-in page, full screen under a Cancel button, as [TvGoogleSignIn] hosts Google's. */
@Composable
private fun TvSpotifySignIn(onBack: () -> Unit, onConnected: (String) -> Unit) {
    // The page owns the D-pad while it has focus, so Up can't be counted on to reach Cancel.
    // Back does: the first press comes up to Cancel, a second leaves sign-in.
    val cancelFocus = remember { FocusRequester() }
    var headerHasFocus by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = { if (headerHasFocus) onBack() else runCatching { cancelFocus.requestFocus() } },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(Modifier.fillMaxSize().background(Color(0xFF121212))) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 14.dp)
                    .onFocusChanged { headerHasFocus = it.hasFocus },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.spotify_sign_in), style = TvType.Headline, color = TvGlass.TextPrimary)
                    Text(stringResource(R.string.tv_press_back_hint), style = TvType.Caption, color = TvGlass.TextTertiary)
                }
                TvButton(text = stringResource(R.string.cancel), onClick = onBack, modifier = Modifier.focusRequester(cancelFocus))
                Spacer(Modifier.width(10.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SpotifyLoginScreen(onConnected = onConnected, focusPageOnLoad = true)
            }
        }
    }
}
