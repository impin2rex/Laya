package com.music.laya.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.laya.R
import com.music.laya.connect.LanConnect

/**
 * Settings → Laya Connect: whether this device can be found by other Laya
 * devices on the network, and the ones it trusts, each of which can be
 * forgotten. Hidden where the Keystore can't hold pairing keys.
 */
@Composable
internal fun ConnectSettingsRow() {
    val available by LanConnect.available.collectAsStateWithLifecycle()
    if (!available) return
    val enabled by LanConnect.enabled.collectAsStateWithLifecycle()
    val paired by LanConnect.paired.collectAsStateWithLifecycle()
    Column {
        SettingsRow(
            icon = Icons.Rounded.Devices,
            title = stringResource(R.string.connect_setting_title),
            subtitle = stringResource(R.string.connect_setting_subtitle),
            trailing = {
                Switch(
                    checked = enabled,
                    onCheckedChange = LanConnect::setEnabled,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        checkedBorderColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            },
            onClick = { LanConnect.setEnabled(!enabled) },
        )
        paired.forEach { device ->
            SettingsRow(
                icon = if (device.form == "tv") Icons.Rounded.Tv else Icons.Rounded.PhoneAndroid,
                title = device.name,
                trailing = {
                    TextButton(onClick = { LanConnect.forget(device.id) }) {
                        Text(stringResource(R.string.connect_forget))
                    }
                },
            )
        }
    }
}

/**
 * A pairing in progress, on whichever side this device is. The listener
 * (asked) accepts or declines; the dialler only shows the code to compare, and
 * can give up. Both show the same six digits, large.
 */
@Composable
fun ConnectPairingDialog() {
    val request by LanConnect.pairing.collectAsStateWithLifecycle()
    val pairing = request ?: return
    AlertDialog(
        onDismissRequest = { if (pairing.incoming) LanConnect.declinePairing() else LanConnect.cancelPairing() },
        title = { Text(stringResource(R.string.connect_pair_title, pairing.name)) },
        text = {
            Column {
                Text(
                    stringResource(
                        if (pairing.incoming) R.string.connect_pair_incoming else R.string.connect_pair_outgoing,
                        pairing.name,
                    ),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = pairing.code.chunked(3).joinToString(" "),
                    style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp),
                )
            }
        },
        confirmButton = {
            if (pairing.incoming) {
                TextButton(onClick = LanConnect::acceptPairing) { Text(stringResource(R.string.connect_pair_accept)) }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (pairing.incoming) LanConnect.declinePairing() else LanConnect.cancelPairing() }) {
                Text(stringResource(if (pairing.incoming) R.string.connect_pair_decline else R.string.cancel))
            }
        },
    )
}
