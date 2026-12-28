package com.music.laya.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.awt.FileDialog
import java.awt.Frame
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val connectionTitleKey = if (wireGuardBundled) "network_connection_wireguard" else "network_connection"

private fun chooseWireGuardProfile(): Path? {
    val dialog = FileDialog(null as Frame?, DesktopStrings["network_wireguard"], FileDialog.LOAD)
    return try {
        dialog.setFilenameFilter { _, name -> name.endsWith(".conf", ignoreCase = true) }
        dialog.isVisible = true
        dialog.files.singleOrNull()?.toPath()
    } finally {
        dialog.dispose()
    }
}

/** The HTTP proxy is a saved preference. WireGuard connects immediately for this session only. */
@Composable
internal fun DesktopNetworkDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var endpoint by remember { mutableStateOf(DesktopNetwork.configured) }
    val valid = endpoint.isBlank() || YouTubeProxy.parse(endpoint) != null
    val wireGuard = DesktopNetwork.wireGuard
    val tunnel by wireGuard.status.collectAsState()
    val active = tunnel != TunnelState.Off
    val connected = tunnel is TunnelState.Connected
    var report by remember(tunnel) { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(DesktopStrings[connectionTitleKey]) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (tunnel == TunnelState.Required || (!wireGuardBundled && active)) {
                    Text(DesktopStrings["network_wireguard_required"], color = MaterialTheme.colorScheme.error)
                }
                if (wireGuardBundled) {
                    Text("WireGuard", style = MaterialTheme.typography.titleMedium)
                    Text(DesktopStrings["network_wireguard_help"])
                    when (tunnel) {
                        TunnelState.Off, TunnelState.Required -> Unit
                        TunnelState.Starting -> Text(DesktopStrings["testing"])
                        is TunnelState.Connected -> Text(DesktopStrings["connected"], color = MaterialTheme.colorScheme.primary)
                        TunnelState.InvalidProfile, TunnelState.Failed -> {
                            val key = if (tunnel == TunnelState.InvalidProfile) "network_wireguard_invalid" else "network_wireguard_failed"
                            Text(DesktopStrings[key], color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (!connected && tunnel != TunnelState.Starting) {
                        TextButton(
                            enabled = !testing,
                            onClick = { chooseWireGuardProfile()?.let(wireGuard::connect) },
                        ) { Text(DesktopStrings["network_wireguard"]) }
                    }
                }
                if (active) {
                    TextButton(onClick = wireGuard::disconnect) { Text(DesktopStrings["disconnect"]) }
                }
                Text(DesktopStrings["network_proxy_help"])
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = {
                        endpoint = it
                        report = null
                        saveFailed = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !testing && !active,
                    singleLine = true,
                    label = { Text("HTTP CONNECT") },
                    placeholder = { Text("proxy.example:8080") },
                    isError = !valid,
                )
                if (!valid) Text(DesktopStrings["network_proxy_error"], color = MaterialTheme.colorScheme.error)
                if (endpoint.trim() != DesktopNetwork.atStartup) Text(DesktopStrings["network_restart"])
                if (saveFailed) Text(DesktopStrings["network_save_failed"], color = MaterialTheme.colorScheme.error)
                Text(DesktopStrings["network_diagnostics"])
                TextButton(
                    enabled = !testing && (connected || (!active && valid)),
                    onClick = {
                        testing = true
                        report = null
                        scope.launch {
                            try {
                                report = DesktopNetwork.diagnose(if (connected) "" else endpoint)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                report = diagnosticFailure(failure)
                            } finally {
                                testing = false
                            }
                        }
                    },
                ) { Text(DesktopStrings[if (testing) "testing" else "test"]) }
                report?.let { result ->
                    SelectionContainer { Text(result, fontFamily = FontFamily.Monospace) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid && !testing,
                onClick = {
                    if (DesktopNetwork.saveProxy(endpoint)) onDismiss() else saveFailed = true
                },
            ) { Text(DesktopStrings["save"]) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(DesktopStrings["close"]) } },
    )
}
