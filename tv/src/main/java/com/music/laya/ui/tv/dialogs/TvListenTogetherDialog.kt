package com.music.laya.ui.tv.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.music.laya.R
import com.music.laya.data.listentogether.JamInviteLink
import com.music.laya.data.listentogether.ListenTogether
import com.music.laya.data.listentogether.ParsedJamInvite
import com.music.laya.data.listentogether.PartyMember
import com.music.laya.data.listentogether.PartyPreview
import com.music.laya.ui.tv.auth.TvQrCodeView
import com.music.laya.ui.tv.components.TvDialog
import com.music.laya.ui.tv.components.TvDialogButton
import com.music.laya.ui.tv.components.TvListRow
import com.music.laya.ui.tv.components.TvTextField
import com.music.laya.ui.tv.components.tvInitialFocus
import com.music.laya.ui.tv.theme.TvGlass
import com.music.laya.ui.tv.theme.TvType
import kotlinx.coroutines.launch

private sealed interface PartyStep {
    data object Home : PartyStep
    data object Create : PartyStep
    data object JoinCode : PartyStep
    data class Confirm(val preview: PartyPreview, val server: String?) : PartyStep
    /** An invite naming another server than this device's: consent first. Blank [server] is the official one. */
    data class ServerSwitch(val code: String, val server: String) : PartyStep
}

/**
 * Listen Together on TV: the same party engine as the phone (it runs in the shared playback service), behind
 * D-pad dialogs. A remote can't share a link, so the invite is a QR code and the code itself, for phones to scan
 * or type. [invite] is a link the TV was opened with; it goes through the same preview and confirm as a typed code.
 */
@Composable
fun TvListenTogetherDialog(invite: ParsedJamInvite? = null, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val state by ListenTogether.state.collectAsState()
    val customServer by ListenTogether.customServerUrl.collectAsState()
    var step by remember { mutableStateOf<PartyStep>(PartyStep.Home) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var nickname by remember { mutableStateOf(ListenTogether.nickname()) }
    var code by remember { mutableStateOf("") }
    var maxMembers by remember { mutableIntStateOf(5) }
    var kicking by remember { mutableStateOf<PartyMember?>(null) }
    val canUse = ListenTogether.canJoin() && ListenTogether.hasServer

    // Same as the phone screen: the socket opens while this is looked at, not on every cold start.
    LaunchedEffect(Unit) { ListenTogether.ensureConnected() }
    DisposableEffect(Unit) {
        ListenTogether.setScreenActive(true)
        onDispose { ListenTogether.setScreenActive(false) }
    }

    fun openPreview(partyCode: String, server: String?) {
        busy = true
        failure = null
        scope.launch {
            ListenTogether.previewParty(partyCode, server)
                .onSuccess { step = PartyStep.Confirm(it, server) }
                .onFailure { failure = it.message }
            busy = false
        }
    }

    LaunchedEffect(invite) {
        val link = invite ?: return@LaunchedEffect
        if (!ListenTogether.canJoin() || state.code.equals(link.code, ignoreCase = true)) return@LaunchedEffect
        val active = (ListenTogether.activePartyServerBase() ?: ListenTogether.effectiveIdleServerBase()).trim().trimEnd('/')
        val target = link.serverUrl?.trim()?.trimEnd('/')
        when {
            !target.isNullOrBlank() && !target.equals(active, ignoreCase = true) -> step = PartyStep.ServerSwitch(link.code, target)
            target.isNullOrBlank() && customServer.isNotBlank() -> step = PartyStep.ServerSwitch(link.code, "")
            else -> openPreview(link.code, target)
        }
    }

    val back: () -> Unit = {
        failure = null
        if (step == PartyStep.Home) onDismiss() else step = PartyStep.Home
    }

    kicking?.let { member ->
        TvDialog(title = member.displayName, onDismissRequest = { kicking = null }) {
            TvDialogButton(
                text = stringResource(R.string.listen_together_remove),
                destructive = true,
                initialFocus = true,
                onClick = { ListenTogether.kick(member.memberId); kicking = null },
            )
            Spacer(Modifier.height(6.dp))
            TvDialogButton(text = stringResource(R.string.cancel), onClick = { kicking = null })
        }
        return
    }

    when (val open = step) {
        is PartyStep.ServerSwitch -> {
            val official = open.server.isBlank()
            TvDialog(
                title = stringResource(
                    if (official) R.string.listen_together_official_server_dialog_title
                    else R.string.listen_together_custom_server_dialog_title,
                ),
                message = if (official) stringResource(R.string.listen_together_official_server_dialog_message, open.code)
                else stringResource(R.string.listen_together_custom_server_dialog_message, open.server, open.code),
                onDismissRequest = back,
            ) {
                TvDialogButton(
                    text = stringResource(R.string.listen_together_custom_server_switch_and_join),
                    initialFocus = true,
                    enabled = !busy,
                    onClick = { openPreview(open.code, open.server.ifBlank { null }) },
                )
                Spacer(Modifier.height(6.dp))
                TvDialogButton(text = stringResource(R.string.cancel), onClick = back)
                Failure(failure)
            }
        }

        is PartyStep.Confirm -> {
            val preview = open.preview
            TvDialog(
                title = if (preview.hostName.isNotBlank()) stringResource(R.string.listen_together_join_question, preview.hostName)
                else stringResource(R.string.listen_together_join_question_unnamed),
                message = if (preview.isFull) stringResource(R.string.listen_together_full)
                else stringResource(R.string.listen_together_listening, preview.memberCount, preview.maxMembers),
                onDismissRequest = back,
            ) {
                NicknameField(nickname) { nickname = it }
                Spacer(Modifier.height(16.dp))
                TvDialogButton(
                    text = stringResource(if (busy) R.string.listen_together_joining else R.string.listen_together_join_action),
                    enabled = !busy && !preview.isFull,
                    initialFocus = true,
                    onClick = {
                        busy = true
                        failure = null
                        scope.launch {
                            // As on the phone: a server named on the invite, or already being in a party, makes it
                            // a switch, which keeps this device where it was if the new party turns it away.
                            failure = if (open.server != null || state.inParty) {
                                val target = ListenTogether.resolveSwitchTarget(open.server, customServer)
                                when (val r = ListenTogether.switchPartyWithRecovery(target, preview.code, nickname)) {
                                    is ListenTogether.SwitchPartyResult.Success -> null
                                    is ListenTogether.SwitchPartyResult.TargetFailedRecovered -> r.targetError
                                    is ListenTogether.SwitchPartyResult.TargetFailedNoParty -> r.targetError
                                }
                            } else {
                                ListenTogether.joinParty(preview.code, nickname).exceptionOrNull()?.message
                            }
                            busy = false
                            if (failure == null) {
                                code = ""
                                step = PartyStep.Home
                            }
                        }
                    },
                )
                Spacer(Modifier.height(6.dp))
                TvDialogButton(text = stringResource(R.string.listen_together_not_now), onClick = back)
                Failure(failure)
            }
        }

        PartyStep.Create -> TvDialog(
            title = stringResource(R.string.listen_together_create),
            message = stringResource(R.string.listen_together_create_subtitle),
            onDismissRequest = back,
        ) {
            NicknameField(nickname, Modifier.tvInitialFocus()) { nickname = it }
            Spacer(Modifier.height(12.dp))
            TvListRow(
                title = stringResource(R.string.listen_together_party_size),
                subtitle = stringResource(R.string.listen_together_party_size_subtitle),
                value = maxMembers.toString(),
                onClick = { maxMembers = if (maxMembers >= 10) 2 else maxMembers + 1 },
            )
            Spacer(Modifier.height(16.dp))
            TvDialogButton(
                text = stringResource(if (busy) R.string.listen_together_creating else R.string.listen_together_create_action),
                enabled = !busy && canUse,
                onClick = {
                    busy = true
                    failure = null
                    scope.launch {
                        failure = ListenTogether.createParty(nickname, maxMembers).exceptionOrNull()?.message
                        busy = false
                        if (failure == null) step = PartyStep.Home
                    }
                },
            )
            Spacer(Modifier.height(6.dp))
            TvDialogButton(text = stringResource(R.string.cancel), onClick = back)
            Failure(failure)
        }

        PartyStep.JoinCode -> TvDialog(
            title = stringResource(R.string.listen_together_join),
            message = stringResource(R.string.listen_together_code_hint),
            onDismissRequest = back,
        ) {
            TvTextField(
                value = code,
                onValueChange = {
                    code = it.filter(Char::isLetterOrDigit).uppercase().take(ListenTogether.CODE_LENGTH)
                    failure = null
                },
                placeholder = stringResource(R.string.listen_together_code),
                capitalization = KeyboardCapitalization.Characters,
                onImeAction = { if (code.length == ListenTogether.CODE_LENGTH) openPreview(code, null) },
                modifier = Modifier.tvInitialFocus(),
            )
            Spacer(Modifier.height(16.dp))
            TvDialogButton(
                text = stringResource(R.string.listen_together_join_action),
                enabled = !busy && canUse && code.length == ListenTogether.CODE_LENGTH,
                onClick = { openPreview(code, null) },
            )
            Spacer(Modifier.height(6.dp))
            TvDialogButton(text = stringResource(R.string.cancel), onClick = back)
            Failure(failure)
        }

        PartyStep.Home -> if (!state.inParty) {
            TvDialog(
                title = stringResource(R.string.listen_together),
                message = stringResource(
                    if (ListenTogether.canJoin()) R.string.listen_together_landing_subtitle else R.string.listen_together_sign_in_footer,
                ),
                onDismissRequest = back,
            ) {
                TvDialogButton(
                    text = stringResource(R.string.listen_together_create_action),
                    enabled = canUse && !busy,
                    initialFocus = true,
                    onClick = { failure = null; step = PartyStep.Create },
                )
                Spacer(Modifier.height(6.dp))
                TvDialogButton(
                    text = stringResource(R.string.listen_together_join_existing),
                    enabled = canUse && !busy,
                    onClick = { failure = null; step = PartyStep.JoinCode },
                )
                Failure(failure ?: state.error)
            }
        } else {
            InParty(
                state = state,
                failure = failure ?: state.error,
                onKick = { kicking = it },
                onLeave = { scope.launch { ListenTogether.leaveParty() } },
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun InParty(
    state: ListenTogether.State,
    failure: String?,
    onKick: (PartyMember) -> Unit,
    onLeave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val partyCode = state.code.orEmpty()
    val isHost = state.you?.isHost == true
    val server = ListenTogether.activePartyServerBase()
    val link = JamInviteLink.url(partyCode, server?.takeIf { it != ListenTogether.defaultServer })
    val connection = when {
        state.connection != ListenTogether.Connection.LIVE -> stringResource(R.string.listen_together_reconnecting)
        !state.clockSynced -> stringResource(R.string.listen_together_syncing_clock)
        else -> stringResource(R.string.listen_together_in_sync, state.roundTripMs.toInt())
    }
    // Two columns so the QR never scrolls: a D-pad only scrolls to what it can focus, and the QR isn't focusable.
    TvDialog(
        title = stringResource(R.string.listen_together),
        message = stringResource(R.string.listen_together_listening, state.members.size, state.maxMembers) + " · " + connection,
        width = 820.dp,
        onDismissRequest = onDismiss,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column(modifier = Modifier.width(220.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TvQrCodeView(content = link, size = 200.dp)
                Spacer(Modifier.height(14.dp))
                Text(stringResource(R.string.listen_together_code), style = TvType.Caption, color = TvGlass.TextSecondary)
                Text(partyCode, style = TvType.Title, color = TvGlass.TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.listen_together_scan_qr_subtitle),
                    style = TvType.Callout,
                    color = TvGlass.TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }
            Column(
                modifier = Modifier.weight(1f).heightIn(max = 470.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val track = state.playback.track
                TvListRow(
                    title = track?.title ?: stringResource(R.string.listen_together_nothing_playing),
                    subtitle = track?.artist?.takeIf { it.isNotBlank() },
                    value = stringResource(R.string.listen_together_now_playing),
                    enabled = false,
                    onClick = {},
                )
                for (member in state.members) {
                    val isYou = member.memberId == state.you?.memberId
                    val canKick = isHost && !isYou
                    TvListRow(
                        title = member.displayName.ifBlank { "—" },
                        subtitle = stringResource(R.string.listen_together_away).takeIf { !member.connected },
                        value = when {
                            isYou -> stringResource(R.string.listen_together_you)
                            member.isHost -> stringResource(R.string.listen_together_host)
                            canKick -> stringResource(R.string.listen_together_remove)
                            else -> null
                        },
                        enabled = canKick,
                        onClick = { onKick(member) },
                    )
                }
                if (isHost) {
                    TvListRow(
                        title = stringResource(R.string.listen_together_party_size),
                        value = state.maxMembers.toString(),
                        onClick = {
                            val floor = maxOf(2, state.members.size)
                            ListenTogether.setMaxMembers(if (state.maxMembers >= 10) floor else state.maxMembers + 1)
                        },
                    )
                    TvListRow(
                        title = stringResource(R.string.listen_together_host_only),
                        subtitle = stringResource(R.string.listen_together_host_only_subtitle),
                        value = stringResource(if (state.hostOnlyControl) R.string.tv_on else R.string.off),
                        onClick = { ListenTogether.setHostOnlyControl(!state.hostOnlyControl) },
                    )
                }
                Spacer(Modifier.height(10.dp))
                TvDialogButton(text = stringResource(R.string.listen_together_leave), destructive = true, onClick = onLeave)
                Spacer(Modifier.height(6.dp))
                TvDialogButton(text = stringResource(R.string.tv_ok), initialFocus = true, onClick = onDismiss)
                Failure(failure)
            }
        }
    }
}

@Composable
private fun NicknameField(value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    TvTextField(
        value = value,
        onValueChange = {
            val name = it.take(80)
            onChange(name)
            ListenTogether.setNickname(name)
        },
        placeholder = stringResource(R.string.listen_together_nickname_hint),
        modifier = modifier,
    )
}

@Composable
private fun Failure(message: String?) {
    if (message.isNullOrBlank()) return
    Spacer(Modifier.height(12.dp))
    Text(
        text = message,
        style = TvType.Callout,
        color = TvGlass.Destructive,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}
