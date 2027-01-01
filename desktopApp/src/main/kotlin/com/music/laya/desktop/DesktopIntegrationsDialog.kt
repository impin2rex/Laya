package com.music.laya.desktop

import com.music.laya.data.settings.AppSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.laya.data.NerdStats
import com.music.laya.data.model.Song
import com.music.laya.ui.icons.LayaIcons
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Everything the account integrations can be told, on one panel.
 *
 * Android splits this across an Account screen and a Discord screen; a desktop
 * Settings sheet has no navigation stack to push onto, so it goes behind one
 * row the way the lyrics sources do. The content, the order and the wording are
 * Android's.
 */
@Composable
internal fun DesktopIntegrationsDialog(
    song: Song?,
    spotify: DesktopSpotifyConnection,
    onOpenLastfm: () -> Unit,
    onOpenListenBrainz: () -> Unit,
    onDismiss: () -> Unit,
) {
    var choosing by remember { mutableStateOf<DiscordChoice?>(null) }
    var editing by remember { mutableStateOf<DiscordField?>(null) }

    DesktopDialogPanel(onDismiss = onDismiss, maxWidth = 460) {
        Column(
            desktopPanelBody(cardMax = 620.dp).verticalScroll(rememberScrollState()),
        ) {
            Text(
                DesktopStrings["account_integrations", "Account & integrations"],
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.padding(start = panelInset(20.dp), end = panelInset(20.dp), top = 18.dp, bottom = 12.dp),
            )
            SpotifySection(spotify)
            DiscordSection(song, onChoose = { choosing = it }, onEdit = { editing = it })
            ScrobblingSection(onOpenLastfm, onOpenListenBrainz)
            ConnectSection()
        }
        DesktopCardRule()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = panelInset(16.dp), vertical = 10.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onDismiss) { Text(DesktopStrings["done", "Done"], color = DesktopAccent) }
        }
    }

    choosing?.let { choice ->
        DesktopChoiceDialog(
            title = choice.title,
            message = choice.message,
            options = choice.options,
            selected = choice.selected(),
            onSelect = { choice.onSelect(it); choosing = null },
            onDismiss = { choosing = null },
        )
    }
    editing?.let { field ->
        DesktopTextValueDialog(
            title = field.title,
            message = field.message,
            initial = field.initial(),
            placeholder = field.placeholder,
            onSave = { field.onSave(it); editing = null },
            onDismiss = { editing = null },
        )
    }
}

/** The Spotify account, as the app holds it: the `sp_dc` cookie its sign-in leaves, and how to get or drop one. */
internal class DesktopSpotifyConnection(
    val connected: Boolean,
    /** Whether the sign-in window can be shown; it needs JavaFX. */
    val canSignIn: Boolean,
    val signingIn: Boolean,
    val error: String?,
    /** Opens the sign-in window, or closes the one already open. */
    val onSignIn: () -> Unit,
    /** The account's playlists, as the Library's Spotify card opens them. */
    val onOpenPlaylists: () -> Unit,
    val onDisconnect: () -> Unit,
)

/** Android's Spotify group: sign in, then the account's playlists and Canvas. */
@Composable
private fun SpotifySection(spotify: DesktopSpotifyConnection) {
    PanelGroup(
        header = "Spotify",
        footer = spotify.error
            ?: "Sign in to open your Spotify playlists and show Spotify Canvas behind your tracks. Playback uses YouTube Music.",
    ) {
        PanelActionRow(
            title = "Spotify",
            subtitle = when {
                spotify.connected -> DesktopStrings["connected", "Connected"]
                spotify.signingIn -> "Finish signing in in the Spotify window. Click to cancel"
                spotify.canSignIn -> "Click to sign in"
                else -> "Sign-in needs JavaFX, which this build does not have"
            },
            destructive = false,
            onClick = {
                when {
                    spotify.connected -> spotify.onOpenPlaylists()
                    spotify.canSignIn -> spotify.onSignIn()
                }
            },
        )
        if (spotify.connected) {
            DesktopCardRule()
            val likeSync by AppSettings.spotifyLikeSync.collectAsState()
            PanelSwitchRow(
                title = DesktopStrings["spotify_like_sync", "Sync likes with Spotify"],
                subtitle = DesktopStrings["spotify_like_sync_summary", "♡ also saves to and removes from Spotify Liked Songs"],
                checked = likeSync,
                onCheckedChange = AppSettings::setSpotifyLikeSync,
            )
            DesktopCardRule()
            PanelActionRow(
                title = DesktopStrings["d_your_playlists", "Your playlists"],
                subtitle = DesktopStrings["spotify_library_subtitle", "Your playlists and Liked Songs"],
                destructive = false,
                onClick = spotify.onOpenPlaylists,
            )
            DesktopCardRule()
            PanelActionRow(
                title = DesktopStrings["spotify_disconnect", "Disconnect"],
                subtitle = DesktopStrings["d_spotify_sign_out_subtitle", "Signs out of Spotify; Canvas stops until you sign in again"],
                destructive = true,
                onClick = spotify.onDisconnect,
            )
        }
    }
}

@Composable
private fun DiscordSection(
    song: Song?,
    onChoose: (DiscordChoice) -> Unit,
    onEdit: (DiscordField) -> Unit,
) {
    val local by DesktopDiscordRpc.localClient.collectAsState()
    val rpcEnabled by DesktopDiscordRpc.enabled.collectAsState()
    val useDetails by DesktopDiscordSettings.useDetails.collectAsState()
    val advanced by DesktopDiscordSettings.advancedMode.collectAsState()
    val activityType by DesktopDiscordSettings.activityType.collectAsState()
    val activityName by DesktopDiscordSettings.activityName.collectAsState()
    val button1Text by DesktopDiscordSettings.button1Text.collectAsState()
    val button1Visible by DesktopDiscordSettings.button1Visible.collectAsState()
    val button2Text by DesktopDiscordSettings.button2Text.collectAsState()
    val button2Visible by DesktopDiscordSettings.button2Visible.collectAsState()
    val showAudioQuality by DesktopDiscordSettings.showAudioQuality.collectAsState()
    val nerdStats by NerdStats.current.collectAsState()
    LaunchedEffect(Unit) { DesktopDiscordRpc.refreshLocalClient() }

    val connected = local

    PanelGroup(
        header = DesktopStrings["rich_presence", "Rich presence"],
        footer = DesktopStrings[
            "discord_presence_footer",
            "The card updates when the track, position or playback state changes. " +
                "It clears when playback stops.",
        ] + " " + DesktopStrings[
            "discord_account_note",
            "It shows on the account that is active in the Discord app. " +
                "With several accounts signed in, switch accounts in Discord to change which one shows it.",
        ] + " " + DesktopStrings[
            "discord_activity_sharing_note",
            "Activity sharing must be turned on in Discord's Activity Privacy settings.",
        ],
    ) {
        PanelSwitchRow(
            title = DesktopStrings["show_what_playing", "Show what I am playing"],
            subtitle = when {
                !connected -> "Needs the Discord app running on this computer"
                else -> "Sharing through the Discord app on this computer"
            },
            checked = rpcEnabled && connected,
            enabled = connected,
            onCheckedChange = DesktopDiscordRpc::setEnabled,
        )
        DesktopCardRule()
        PanelSwitchRow(
            title = DesktopStrings["lead_with_song", "Lead with the song"],
            subtitle = DesktopStrings["lead_with_song_subtitle", "Puts the title on the bold line instead of the artist"],
            checked = useDetails,
            enabled = connected && rpcEnabled,
            onCheckedChange = DesktopDiscordSettings::setUseDetails,
        )
        DesktopCardRule()
        PanelSwitchRow(
            title = DesktopStrings["customize_card", "Customize the card"],
            subtitle = DesktopStrings["customize_card_subtitle", "Activity and both buttons"],
            checked = advanced,
            enabled = connected && rpcEnabled,
            onCheckedChange = DesktopDiscordSettings::setAdvancedMode,
        )
        DesktopCardRule()
        PanelSwitchRow(
            title = DesktopStrings["show_audio_quality", "Show audio quality"],
            subtitle = DesktopStrings["show_audio_quality_subtitle", "Hi-Res, lossless and Dolby specs on the presence card"],
            checked = showAudioQuality,
            enabled = connected && rpcEnabled,
            onCheckedChange = DesktopDiscordSettings::setShowAudioQuality,
        )
    }

    if (connected && rpcEnabled && advanced) {
        PanelGroup(header = DesktopStrings["presence", "Presence"]) {
            PanelValueRow("Activity", DesktopDiscordSettings.activityLabel(activityType)) {
                onChoose(
                    DiscordChoice(
                        title = DesktopStrings["activity", "Activity"],
                        message = DesktopStrings["activity_dialog_message", "The verb shown above the card."],
                        options = DesktopDiscordSettings.activities,
                        selected = { activityType },
                        onSelect = DesktopDiscordSettings::setActivityType,
                    ),
                )
            }
            DesktopCardRule()
            PanelValueRow("Name", activityName.ifEmpty { DesktopDiscordSettings.APP_NAME }) {
                onEdit(
                    DiscordField(
                        title = DesktopStrings["name", "Name"],
                        message = DesktopStrings.format(
                            "d_what_follows_the_verb_on_the_profile",
                            DesktopDiscordSettings.APP_NAME,
                            fallback = "What follows the verb on the profile. " +
                                "Leave it empty to use %1\$s.",
                        ),
                        placeholder = DesktopDiscordSettings.APP_NAME,
                        initial = { activityName },
                        onSave = DesktopDiscordSettings::setActivityName,
                    ),
                )
            }
        }

        PanelGroup(
            header = DesktopStrings["buttons", "Buttons"],
            footer = DesktopStrings[
                "discord_buttons_footer",
                "{song_name}, {artist_name} and {album_name} are replaced with the track. " +
                    "The first button opens the song on YouTube Music and the second opens this project.",
            ],
        ) {
            PanelSwitchRow(
                title = DesktopStrings["first_button", "First button"],
                subtitle = button1Text.ifEmpty { DesktopDiscordSettings.DEFAULT_BUTTON_1 },
                checked = button1Visible,
                onCheckedChange = DesktopDiscordSettings::setButton1Visible,
                onClick = {
                    onEdit(
                        DiscordField(
                            title = DesktopStrings["first_button", "First button"],
                            message = DesktopStrings["discord_button_variables", "{song_name}, {artist_name} and {album_name} are replaced with the current track."],
                            placeholder = DesktopDiscordSettings.DEFAULT_BUTTON_1,
                            initial = { button1Text },
                            onSave = DesktopDiscordSettings::setButton1Text,
                        ),
                    )
                },
            )
            DesktopCardRule()
            PanelSwitchRow(
                title = DesktopStrings["second_button", "Second button"],
                subtitle = button2Text.ifEmpty { DesktopDiscordSettings.DEFAULT_BUTTON_2 },
                checked = button2Visible,
                onCheckedChange = DesktopDiscordSettings::setButton2Visible,
                onClick = {
                    onEdit(
                        DiscordField(
                            title = DesktopStrings["second_button", "Second button"],
                            message = DesktopStrings["discord_button_variables", "{song_name}, {artist_name} and {album_name} are replaced with the current track."],
                            placeholder = DesktopDiscordSettings.DEFAULT_BUTTON_2,
                            initial = { button2Text },
                            onSave = DesktopDiscordSettings::setButton2Text,
                        ),
                    )
                },
            )
        }
    }

    PanelGroup(
        header = DesktopStrings["preview", "Preview"],
        boxed = true,
        footer = if (song == null) "Play something to fill in the preview." else null,
    ) {
        RichPresencePreview(
            song = song,
            heading = activityName.ifEmpty { DesktopDiscordSettings.APP_NAME },
            verb = DesktopDiscordSettings.activityVerb(activityType),
            useDetails = useDetails,
            audioQuality = desktopAudioQualityLine(nerdStats).takeIf { showAudioQuality },
            button1Text = button1Text,
            button1Visible = button1Visible,
            button2Text = button2Text,
            button2Visible = button2Visible,
        )
    }
}

@Composable
private fun ScrobblingSection(onOpenLastfm: () -> Unit, onOpenListenBrainz: () -> Unit) {
    val lastfmEnabled by DesktopScrobbleSettings.lastfmEnabled.collectAsState()
    val lastfmUser by DesktopScrobbleSettings.lastfmUsername.collectAsState()
    val lastfmSession by DesktopScrobbleSettings.lastfmSessionKey.collectAsState()
    val lbEnabled by DesktopScrobbleSettings.listenBrainzEnabled.collectAsState()
    val lbToken by DesktopScrobbleSettings.listenBrainzToken.collectAsState()
    val signedIn = lastfmSession.isNotBlank()

    PanelGroup(
        header = DesktopStrings["scrobbling", "Scrobbling"],
        footer = DesktopStrings["scrobbling_footer", "Scrobble your listens to Last.fm and ListenBrainz."],
    ) {
        PanelSwitchRow(
            title = "ListenBrainz",
            subtitle = if (lbEnabled && lbToken.isNotBlank()) "Connected" else "Enter a token to enable",
            checked = lbEnabled,
            onCheckedChange = { checked ->
                if (checked && lbToken.isBlank()) onOpenListenBrainz()
                else DesktopScrobbleSettings.setListenBrainzEnabled(checked)
            },
            onClick = onOpenListenBrainz,
        )
        if (lbEnabled && lbToken.isNotBlank()) {
            DesktopCardRule()
            val primaryOnly by DesktopScrobbleSettings.listenBrainzPrimaryArtistOnly.collectAsState()
            PanelSwitchRow(
                title = DesktopStrings["scrobble_primary_artist_only", "Only scrobble primary artist"],
                subtitle = DesktopStrings["scrobble_primary_artist_only_subtitle", "Use the first artist when a track credits multiple artists"],
                checked = primaryOnly,
                onCheckedChange = DesktopScrobbleSettings::setListenBrainzPrimaryArtistOnly,
            )
        }
        DesktopCardRule()
        PanelSwitchRow(
            title = "Last.fm",
            // No API-key gate: a build without baked-in credentials asks for the
            // listener's own key and secret in the sign-in dialog instead.
            subtitle = when {
                signedIn -> "Signed in as $lastfmUser"
                else -> "Tap to sign in"
            },
            checked = lastfmEnabled,
            onCheckedChange = { checked ->
                if (checked && !signedIn) onOpenLastfm() else DesktopScrobbleSettings.setLastfmEnabled(checked)
            },
            onClick = { if (signedIn) DesktopScrobbleSettings.signOutOfLastfm() else onOpenLastfm() },
        )
        if (lastfmEnabled && signedIn) {
            val scrobble by DesktopScrobbleSettings.lastfmScrobble.collectAsState()
            val nowPlaying by DesktopScrobbleSettings.lastfmNowPlaying.collectAsState()
            val primaryOnly by DesktopScrobbleSettings.lastfmPrimaryArtistOnly.collectAsState()
            DesktopCardRule()
            PanelSwitchRow(
                title = DesktopStrings["scrobble_tracks", "Scrobble tracks"],
                subtitle = DesktopStrings["scrobble_tracks_subtitle", "Log plays to your Last.fm timeline"],
                checked = scrobble,
                onCheckedChange = DesktopScrobbleSettings::setLastfmScrobble,
            )
            DesktopCardRule()
            PanelSwitchRow(
                title = DesktopStrings["scrobble_primary_artist_only", "Only scrobble primary artist"],
                subtitle = DesktopStrings["scrobble_primary_artist_only_subtitle", "Use the first artist when a track credits multiple artists"],
                checked = primaryOnly,
                onCheckedChange = DesktopScrobbleSettings::setLastfmPrimaryArtistOnly,
            )
            DesktopCardRule()
            PanelSwitchRow(
                title = DesktopStrings["now_playing", "Now playing"],
                subtitle = DesktopStrings["lastfm_now_playing_subtitle", "Update Last.fm with what you are listening to"],
                checked = nowPlaying,
                onCheckedChange = DesktopScrobbleSettings::setLastfmNowPlaying,
            )
        }
    }

    if (lastfmEnabled && signedIn) {
        val minDuration by DesktopScrobbleSettings.minDuration.collectAsState()
        val delayPercent by DesktopScrobbleSettings.delayPercent.collectAsState()
        val delaySeconds by DesktopScrobbleSettings.delaySeconds.collectAsState()
        PanelGroup(header = DesktopStrings["scrobble_timing", "Scrobble timing"]) {
            PanelSliderRow(
                DesktopStrings["min_song_duration", "Minimum song duration"],
                DesktopStrings["min_song_duration_subtitle", "Shorter songs will not scrobble"],
                "${minDuration}s",
                minDuration.toFloat(),
                15f..120f,
                20,
            ) { DesktopScrobbleSettings.setMinDuration(it.roundToInt()) }
            DesktopCardRule()
            PanelSliderRow(
                DesktopStrings["scrobble_delay", "Scrobble delay"],
                DesktopStrings["scrobble_delay_subtitle", "How far into a song to scrobble it"],
                "${(delayPercent * 100).roundToInt()}%",
                delayPercent,
                0.1f..1.0f,
                8,
            ) { DesktopScrobbleSettings.setDelayPercent(it) }
            DesktopCardRule()
            PanelSliderRow(
                DesktopStrings["max_delay", "Maximum delay"],
                DesktopStrings["max_delay_subtitle", "Maximum scrobble delay in seconds"],
                "${delaySeconds}s",
                delaySeconds.toFloat(),
                30f..300f,
                26,
            ) { DesktopScrobbleSettings.setDelaySeconds(it.roundToInt()) }
        }
    }
}

/** What Discord will draw, so the switches above can be judged without leaving. */
@Composable
private fun RichPresencePreview(
    song: Song?,
    heading: String,
    verb: String,
    useDetails: Boolean,
    audioQuality: String?,
    button1Text: String,
    button1Visible: Boolean,
    button2Text: String,
    button2Visible: Boolean,
) {
    val title = song?.title ?: DesktopStrings["widget_preview_title", "Song title"]
    val artist = song?.artist ?: DesktopStrings["widget_preview_artist", "Artist"]
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(
            "$verb $heading".uppercase(Locale.ROOT),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.W700,
            color = Color.White,
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Top) {
            val shape = RoundedCornerShape(6.dp)
            if (song?.thumbnailUrl != null) {
                DesktopArtwork(song.thumbnailUrl, Modifier.size(84.dp).clip(shape), px = 240)
            } else {
                Box(Modifier.size(84.dp).clip(shape).background(DesktopDivider))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                // Discord bolds whichever line the display type names, which is
                // the whole point of "Lead with the song".
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                    fontWeight = if (useDetails) FontWeight.W700 else FontWeight.W400,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    artist,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                    fontWeight = if (useDetails) FontWeight.W400 else FontWeight.W700,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                audioQuality?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = DesktopSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (button1Visible || button2Visible) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (button1Visible) {
                    PreviewButton(
                        DesktopDiscordSettings.resolveVariables(
                            button1Text.ifEmpty { DesktopDiscordSettings.DEFAULT_BUTTON_1 },
                            title, artist, song?.albumName,
                        ),
                    )
                }
                if (button2Visible) {
                    PreviewButton(
                        DesktopDiscordSettings.resolveVariables(
                            button2Text.ifEmpty { DesktopDiscordSettings.DEFAULT_BUTTON_2 },
                            title, artist, song?.albumName,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewButton(label: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private class DiscordChoice(
    val title: String,
    val message: String,
    val options: List<DesktopDiscordSettings.Choice>,
    val selected: () -> String,
    val onSelect: (String) -> Unit,
)

private class DiscordField(
    val title: String,
    val message: String,
    val placeholder: String,
    val initial: () -> String,
    val onSave: (String) -> Unit,
)

/** Laya Connect: whether this computer can be found by Laya on a phone or TV, and the devices it trusts. */
@Composable
private fun ConnectSection() {
    val enabled by DesktopConnect.enabled.collectAsState()
    val paired by DesktopConnect.paired.collectAsState()
    PanelGroup(
        header = "Laya Connect",
        footer = DesktopStrings[
            "d_connect_footer",
            "Turning this on may ask your firewall to let Laya accept connections on your local network.",
        ],
    ) {
        PanelSwitchRow(
            title = DesktopStrings["d_connect_listen", "Let other devices find this computer"],
            subtitle = DesktopStrings["d_connect_listen_subtitle", "Laya on a phone or TV on this Wi-Fi can play here"],
            checked = enabled,
            onCheckedChange = DesktopConnect::setEnabled,
        )
        paired.forEach { device ->
            PanelActionRow(
                title = device.name,
                subtitle = DesktopStrings["d_connect_forget", "Forget this device"],
                destructive = false,
                onClick = { DesktopConnect.forget(device.id) },
            )
        }
    }
}

/**
 * A pairing in progress. Asked (another device dialled this one): accept or
 * decline. Asking: only the code to compare, and a way to give up.
 */
@Composable
internal fun DesktopConnectPairingDialog() {
    val request by DesktopConnect.pairing.collectAsState()
    val pairing = request ?: return
    val dismiss = { if (pairing.incoming) DesktopConnect.declinePairing() else DesktopConnect.cancelPairing() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(DesktopStrings["d_connect_pair_title", "Pair with %s?"].replace("%s", pairing.name)) },
        text = {
            Column {
                Text(
                    if (pairing.incoming) {
                        DesktopStrings["d_connect_pair_incoming", "Pair only if %s shows the same code."]
                    } else {
                        DesktopStrings["d_connect_pair_outgoing", "Accept this code on %s."]
                    }.replace("%s", pairing.name),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    pairing.code.chunked(3).joinToString(" "),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        },
        confirmButton = {
            if (pairing.incoming) {
                TextButton(onClick = DesktopConnect::acceptPairing) {
                    Text(DesktopStrings["d_connect_pair_accept", "Pair"], color = DesktopAccent)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss) {
                Text(
                    if (pairing.incoming) DesktopStrings["d_connect_pair_decline", "Decline"] else DesktopStrings["cancel", "Cancel"],
                    color = DesktopSecondary,
                )
            }
        },
    )
}

@Composable
private fun PanelGroup(
    header: String? = null,
    footer: String? = null,
    /** Keeps its box on a page too — the preview, which is a picture of a card. */
    boxed: Boolean = false,
    content: @Composable () -> Unit,
) {
    val page = LocalDesktopPanelIsPage.current
    Column(Modifier.fillMaxWidth().padding(horizontal = panelInset(16.dp))) {
        header?.let {
            Text(
                it.uppercase(Locale.ROOT),
                style = MaterialTheme.typography.labelSmall,
                color = DesktopSecondary,
                modifier = Modifier.padding(start = panelInset(6.dp), top = 14.dp, bottom = 6.dp),
            )
        }
        Column(
            if (page && !boxed) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().desktopCardInset(RoundedCornerShape(12.dp)),
        ) { content() }
        footer?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = DesktopSecondary,
                modifier = Modifier.padding(start = panelInset(6.dp), end = panelInset(6.dp), top = 6.dp),
            )
        }
    }
}

@Composable
private fun PanelSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .desktopRowClickable(enabled = enabled) { onClick?.invoke() ?: onCheckedChange(!checked) }
            .padding(horizontal = panelInset(14.dp), vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) Color.White else DesktopSecondary)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = DesktopSecondary)
            }
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled, colors = desktopSwitchColors())
    }
}

@Composable
private fun PanelValueRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().desktopRowClickable(onClick = onClick).padding(horizontal = panelInset(14.dp), vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, modifier = Modifier.weight(1f))
        Text(value, color = DesktopSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PanelActionRow(title: String, subtitle: String, destructive: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().desktopRowClickable(onClick = onClick).padding(horizontal = panelInset(14.dp), vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (destructive) DesktopDestructive else Color.White)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = DesktopSecondary)
        }
    }
}

@Composable
private fun PanelSliderRow(
    title: String,
    subtitle: String,
    readout: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = panelInset(14.dp), vertical = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = DesktopSecondary)
            }
            Text(readout, color = DesktopSecondary, style = MaterialTheme.typography.bodySmall)
        }
        DesktopBareSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            modifier = Modifier.fillMaxWidth().height(26.dp),
        )
    }
}

/** One-of-several, the shape Android's `ChoiceAlert` has. */
@Composable
internal fun DesktopChoiceDialog(
    title: String,
    message: String,
    options: List<DesktopDiscordSettings.Choice>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    DesktopDialogPanel(onDismiss = onDismiss, maxWidth = 380, popup = true) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text(
                message,
                modifier = Modifier.padding(top = 5.dp),
                style = MaterialTheme.typography.bodySmall,
                color = DesktopSecondary,
            )
        }
        options.forEach { option ->
            DesktopCardRule()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(option.id) }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(option.label, color = Color.White)
                    Text(option.detail, style = MaterialTheme.typography.bodySmall, color = DesktopSecondary)
                }
                if (option.id == selected) {
                    Icon(LayaIcons.Check, DesktopStrings["selected", "Selected"], tint = DesktopAccent, modifier = Modifier.size(18.dp))
                }
            }
        }
        DesktopCardRule()
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text(DesktopStrings["cancel", "Cancel"], color = DesktopSecondary) }
        }
    }
}
