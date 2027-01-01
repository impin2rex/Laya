package com.music.laya.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.music.laya.ui.icons.LayaIcons

/**
 * Where playback is sent. Android routes through `AudioManager`; here the choice is a mixer.
 *
 * Enumerated when the dialog opens rather than held: devices come and go with what is plugged in.
 */
@Composable
internal fun DesktopAudioOutputDialog(onDismiss: () -> Unit) {
    val selected by DesktopAudioDevices.selected.collectAsState()
    val changes by DesktopAudioDevices.changes.collectAsState()
    val devices = remember(changes) { DesktopAudioDevices.available() }
    // Laya Connect: other devices on this Wi-Fi. Opening the dialog starts a short search.
    val peers by DesktopPlayerHost.connectOutputs.collectAsState()
    val speaker by DesktopConnect.speakerPeer.collectAsState()
    LaunchedEffect(Unit) { DesktopPlayerHost.refreshConnectOutputs() }
    val pickLocal = { id: String ->
        DesktopAudioDevices.select(id)
        // Picking an output of this computer brings the music back here.
        DesktopConnect.leavePeer(resumeHere = true)
        onDismiss()
    }
    DesktopDialogPanel(onDismiss = onDismiss, maxWidth = 440) {
        Column(Modifier.padding(horizontal = panelInset(22.dp), vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                DesktopStrings["audio_output", "Audio output"],
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                DesktopStrings["d_audio_output_subtitle", "Changes take effect immediately."],
                color = DesktopSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(10.dp))
            OutputRow(
                name = DesktopStrings["d_system_default", "System default"],
                description = "",
                chosen = speaker == null && selected == DesktopAudioDevices.SYSTEM_DEFAULT,
            ) { pickLocal(DesktopAudioDevices.SYSTEM_DEFAULT) }
            devices.forEach { device ->
                OutputRow(device.name, device.description, chosen = speaker == null && selected == device.id) {
                    pickLocal(device.id)
                }
            }
            peers.forEach { peer ->
                val playing = peer.playing
                val description = when {
                    !peer.paired -> DesktopStrings["d_connect_output_pair", "Click to pair"]
                    playing != null -> DesktopStrings["d_connect_output_playing", "Playing %s"].replace("%s", playing)
                    else -> "Laya Connect"
                }
                OutputRow(peer.name, description, chosen = peer.active) {
                    DesktopPlayerHost.selectConnectOutput(peer.id)
                    if (peer.paired) onDismiss()
                }
            }
        }
    }
}

@Composable
private fun OutputRow(name: String, description: String, chosen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .desktopRowClickable(onClick = onClick)
            .padding(horizontal = panelInset(12.dp), vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (description.isNotBlank()) {
                Text(
                    description,
                    color = DesktopSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (chosen) {
            Spacer(Modifier.width(10.dp))
            Icon(LayaIcons.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}
