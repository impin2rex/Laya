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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Test the draft route before committing it. */
@Composable
internal fun DesktopNetworkDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var endpoint by remember { mutableStateOf(DesktopNetwork.configured) }
    val valid = endpoint.isBlank() || YouTubeProxy.parse(endpoint) != null
    var report by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(DesktopStrings["network_connection"]) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(DesktopStrings["network_proxy_help"])
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = {
                        endpoint = it
                        report = null
                        saveFailed = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !testing,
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
                    enabled = !testing && valid,
                    onClick = {
                        testing = true
                        report = null
                        scope.launch {
                            try {
                                report = DesktopNetwork.diagnose(endpoint)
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
