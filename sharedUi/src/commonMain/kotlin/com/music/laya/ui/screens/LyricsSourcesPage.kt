package com.music.laya.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.laya.data.settings.AppSettings
import com.music.laya.sharedui.resources.*
import com.music.laya.ui.components.PillTextField
import com.music.laya.ui.components.ReorderableSourceList
import org.jetbrains.compose.resources.stringResource

/**
 * Which lyric databases are asked, in what order, and whether a line-synced answer is held back
 * for a word-synced one further down: the page counterpart of Android's LyricsSourcesDialog.
 * Rows drag to reorder by their handle, with the same [ReorderableSourceList] as Android.
 */
@Composable
fun LyricsSourcesPage(contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    val selected by AppSettings.lyricsSources.collectAsStateWithLifecycle()
    val order by AppSettings.lyricsSourceOrder.collectAsStateWithLifecycle()
    val prioritizeSyllableSync by AppSettings.prioritizeSyllableSync.collectAsStateWithLifecycle()
    val paxSenixApiKey by AppSettings.paxSenixApiKey.collectAsStateWithLifecycle()
    var editingKey by remember { mutableStateOf(false) }

    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(contentPadding)) {
        Text(
            text = stringResource(Res.string.lyrics_sources),
            style = MaterialTheme.typography.displayLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp),
        )
        SettingsGroup(footer = stringResource(Res.string.lyrics_sources_order), topSpacing = 0.dp) {
            ReorderableSourceList(
                order = order,
                selected = selected,
                onReorder = AppSettings::setLyricsSourceOrder,
                onToggle = { source ->
                    val checked = source in selected
                    // The last one ticked stays ticked: an empty set reads as lyrics switched off.
                    if (checked && selected.size <= 1) return@ReorderableSourceList
                    AppSettings.setLyricsSources(if (checked) selected - source else selected + source)
                },
                // Capped so it scrolls (and edge-scrolls under a drag) inside the card, not with the page.
                maxHeight = 520.dp,
                rowMinHeight = 52.dp,
                divider = { HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline) },
            )
        }
        SettingsGroup {
            SettingsRow(
                icon = Icons.Rounded.GraphicEq,
                title = stringResource(Res.string.prioritize_syllable_lyrics),
                subtitle = stringResource(Res.string.prioritize_syllable_lyrics_subtitle),
                onClick = { AppSettings.setPrioritizeSyllableSync(!prioritizeSyllableSync) },
                trailing = {
                    Switch(
                        checked = prioritizeSyllableSync,
                        onCheckedChange = AppSettings::setPrioritizeSyllableSync,
                        colors = switchColors(),
                    )
                },
            )
            RowDivider()
            SettingsRow(
                icon = Icons.Rounded.Key,
                title = stringResource(Res.string.paxsenix_api_key),
                subtitle = paxSenixKeyStatus(
                    stringResource(
                        if (paxSenixApiKey.isBlank()) Res.string.paxsenix_api_key_missing else Res.string.paxsenix_api_key_configured,
                    ),
                ),
                onClick = { editingKey = true },
            )
            RowDivider()
            SettingsRow(
                icon = Icons.Rounded.RestartAlt,
                title = stringResource(Res.string.reset_to_default),
                onClick = AppSettings::resetLyricsSourceSettings,
                trailing = {},
            )
        }
        Spacer(Modifier.height(32.dp))
    }

    if (editingKey) {
        var input by remember { mutableStateOf(paxSenixApiKey) }
        AlertDialog(
            onDismissRequest = { editingKey = false },
            title = { Text(stringResource(Res.string.paxsenix_api_key)) },
            text = { PillTextField(value = input, onValueChange = { input = it }, placeholder = "", isPassword = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)) },
            confirmButton = {
                TextButton(onClick = { AppSettings.setPaxSenixApiKey(input); editingKey = false }) {
                    Text(stringResource(Res.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingKey = false }) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
}

@Composable
private fun switchColors() = SwitchDefaults.colors(
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    checkedBorderColor = MaterialTheme.colorScheme.primary,
)

/**
 * The status half of "PaxSenix API key — optional, not configured", for the line under the key's
 * own title. Translations separate the two with an em dash, an en dash or a colon.
 */
private fun paxSenixKeyStatus(label: String): String {
    val split = Regex("\\s[—–]\\s|:\\s").find(label) ?: return label
    return label.substring(split.range.last + 1).trim().replaceFirstChar { it.uppercase() }
}
