package com.music.laya.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.laya.data.net.ProxyScope
import com.music.laya.data.net.WireGuardConfig
import com.music.laya.sharedui.resources.*
import com.music.laya.ui.player.MeshGradientBackground
import com.music.laya.ui.player.MESH_CYCLE_MILLIS
import com.music.laya.ui.player.WelcomeMeshPalettes
import com.music.laya.ui.player.cyclingMeshPalette
import org.jetbrains.compose.resources.stringResource

/**
 * "Set up your connection first": where the proxy applies, and the WireGuard profile (or a plain proxy) behind it.
 * Shown before the welcome on a first run and again from Settings.
 *
 * Stateless about the platform: the caller supplies the file picker and the clipboard, and what [onApply] does
 * (saving, and closing the app when the tunnel has to be started afresh).
 */
@Composable
fun ConnectionSetupScreen(
    initialScope: ProxyScope,
    initialConf: String,
    initialCustomProxy: String,
    /** Whether the tunnel for the saved profile is up now; null when there is no tunnel to ask about. */
    tunnelUp: Boolean?,
    /** Opens the platform's file picker; the callback gets the file's text, or null if it was cancelled or unreadable. */
    onPickFile: ((String?) -> Unit) -> Unit,
    readClipboard: () -> String?,
    /** `"ko"` / `"en"` of the running app, or null to hide the language buttons. */
    language: String?,
    onApply: (scope: ProxyScope, conf: String, customProxy: String, language: String?, restart: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var scope by remember { mutableStateOf(initialScope) }
    var conf by rememberSaveable { mutableStateOf(initialConf) }
    var custom by rememberSaveable { mutableStateOf(initialCustomProxy) }
    var lang by rememberSaveable { mutableStateOf(language) }
    var moreOpen by rememberSaveable { mutableStateOf(initialCustomProxy.isNotBlank()) }
    var error by remember { mutableStateOf<String?>(null) }

    val parsed = remember(conf) { WireGuardConfig.parseOrNull(conf) }
    val badImport = stringResource(Res.string.connection_import_bad, "%1\$s")
    val emptyClipboard = stringResource(Res.string.connection_import_clipboard_empty)
    val needProfile = stringResource(Res.string.connection_need_profile)

    fun importText(text: String?) {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) { error = emptyClipboard; return }
        try {
            WireGuardConfig.parse(t)
            conf = t
            error = null
            // A profile was just handed over: that is the reason to be on this screen, so switch the proxy on.
            if (scope == ProxyScope.NONE) scope = ProxyScope.EVERYTHING
        } catch (e: WireGuardConfig.Companion.ParseException) {
            error = badImport.replace("%1\$s", e.message.orEmpty())
        }
    }

    val hasRoute = parsed != null || custom.isNotBlank()
    val changed = scope != initialScope || conf != initialConf || custom != initialCustomProxy
    // The tunnel and every network session are built once, at launch: a change to either needs the app opened again.
    val restart = (changed && (scope != ProxyScope.NONE || initialScope != ProxyScope.NONE)) || lang != language

    val palette = cyclingMeshPalette(WelcomeMeshPalettes)
    Box(modifier.fillMaxSize().background(Color.Black)) {
        MeshGradientBackground(
            palette = palette,
            trackKey = 0,
            continuous = true,
            driftMillis = 6_000,
            colorFadeMillis = MESH_CYCLE_MILLIS,
        )
        Box(
            Modifier.fillMaxSize().background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.25f),
                    1f to Color.Black.copy(alpha = 0.6f),
                ),
            ),
        )
        Box(Modifier.fillMaxSize().systemBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp),
            ) {
                Spacer(Modifier.height(48.dp))
                Title(stringResource(Res.string.connection_title))
                Spacer(Modifier.height(14.dp))
                Text(
                    stringResource(Res.string.connection_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.78f),
                )

                Spacer(Modifier.height(28.dp))
                Text(
                    stringResource(Res.string.connection_scope_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScopePill(stringResource(Res.string.connection_scope_everything), scope == ProxyScope.EVERYTHING, Modifier.weight(1f)) { scope = ProxyScope.EVERYTHING }
                    ScopePill(stringResource(Res.string.connection_scope_lists), scope == ProxyScope.LISTS, Modifier.weight(1f)) { scope = ProxyScope.LISTS }
                    ScopePill(stringResource(Res.string.connection_scope_none), scope == ProxyScope.NONE, Modifier.weight(1f)) { scope = ProxyScope.NONE }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(
                        when (scope) {
                            ProxyScope.EVERYTHING -> Res.string.connection_scope_everything_hint
                            ProxyScope.LISTS -> Res.string.connection_scope_lists_hint
                            ProxyScope.NONE -> Res.string.connection_scope_none_hint
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.padding(horizontal = 4.dp),
                )

                Spacer(Modifier.height(24.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.White.copy(alpha = 0.10f))
                        .padding(18.dp),
                ) {
                    Text(
                        stringResource(Res.string.connection_profile_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        parsed?.summary ?: stringResource(Res.string.connection_profile_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.65f),
                    )
                    if (tunnelUp != null && parsed != null && conf == initialConf) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(if (tunnelUp) Res.string.connection_tunnel_up else Res.string.connection_tunnel_down),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (tunnelUp) Color(0xFF7BE0A4) else Color(0xFFFFB4A8),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) {
                            PillButton(stringResource(Res.string.connection_from_file), onClick = { onPickFile { importText(it) } }, primary = false)
                        }
                        Box(Modifier.weight(1f)) {
                            PillButton(stringResource(Res.string.connection_from_clipboard), onClick = { importText(readClipboard()) }, primary = false)
                        }
                    }
                    if (conf.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(Res.string.connection_profile_remove),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.clip(CircleShape).clickable { conf = ""; error = null }.padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }

                if (moreOpen) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        stringResource(Res.string.connection_custom_proxy),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(8.dp))
                    BasicTextField(
                        value = custom,
                        onValueChange = { custom = it.trim() },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                        cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(Res.string.connection_custom_proxy_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.55f),
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                error?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFFFB4A8))
                }

                Spacer(Modifier.height(28.dp))
                PillButton(
                    label = stringResource(if (restart) Res.string.connection_apply else Res.string.connection_apply_continue),
                    primary = true,
                    onClick = {
                        if (scope != ProxyScope.NONE && !hasRoute) { error = needProfile; return@PillButton }
                        onApply(scope, conf, custom, lang, restart)
                    },
                )
                if (restart) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(Res.string.connection_reopen_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                Spacer(Modifier.height(20.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    FooterLink(stringResource(Res.string.connection_more_options), selected = moreOpen) { moreOpen = !moreOpen }
                    Spacer(Modifier.weight(1f))
                    if (lang != null) {
                        FooterLink(stringResource(Res.string.connection_language_ko), selected = lang == "ko") { lang = "ko" }
                        FooterLink(stringResource(Res.string.connection_language_en), selected = lang == "en") { lang = "en" }
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun ScopePill(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(46.dp)
            .clip(CircleShape)
            .background(if (selected) Color.White else Color.White.copy(alpha = 0.16f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 15.sp,
            fontWeight = FontWeight.W700,
            color = if (selected) Color.Black else Color.White,
            maxLines = 1,
        )
    }
}

@Composable
private fun FooterLink(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = if (selected) FontWeight.W700 else FontWeight.Normal,
        color = Color.White.copy(alpha = if (selected) 1f else 0.6f),
        modifier = Modifier.clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
    )
}
