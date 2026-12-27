package com.music.laya.desktop

import com.music.laya.data.discord.DiscordApplication
import com.music.laya.data.model.Song
import com.music.laya.data.model.artworkAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import kotlinx.serialization.json.JsonObject
import java.util.Locale

/**
 * Publishes what is playing to Discord as a Rich Presence activity.
 *
 * Through the local socket only: a Discord client running on this machine
 * listens on a named pipe, and an application sets a presence through it with
 * nothing but its own application id — no token, no login. That is Discord's
 * official Rich Presence mechanism. With no local Discord there is no presence.
 */
internal object DesktopDiscordRpc {

    /**
     * Every pipe write and probe, one at a time and in the order they were
     * asked for. Concurrent pushes could leave an older track up after a newer
     * one, or open two sockets at once and leak one; and none of it may run on
     * the UI thread, where a Discord that has stopped reading its pipe would
     * stall a frame. [ipc], [lastKey] and [lastProbeAt] are only touched from
     * here.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var ipc: DesktopDiscordIpc? = null
    private var lastKey: String? = null
    private var lastProbeAt = 0L

    private val _localClient = MutableStateFlow(false)

    /** Whether a Discord on this machine is answering. */
    val localClient: StateFlow<Boolean> = _localClient

    /** Looks for a local Discord. Cheap, and the answer changes when one starts. */
    fun refreshLocalClient() {
        scope.launch {
            lastProbeAt = System.currentTimeMillis()
            val found = DesktopDiscordIpc.connect(DiscordApplication.ID)
            if (found != null) {
                ipc?.close()
                ipc = found
                _localClient.value = true
                DesktopTrackLog.log("discord: local client on ${found.label}")
            } else {
                _localClient.value = ipc != null
                DesktopTrackLog.log("discord: no local client answering")
            }
        }
    }

    /**
     * Looks for a local Discord from the push path, so a client started or
     * restarted mid-session is picked up without reopening settings.
     *
     * A miss holds off the next look for [PROBE_BACKOFF_MS] unless [force]d:
     * with presence on and no Discord running, every play, pause and track
     * change would otherwise scan every pipe again.
     */
    private fun reconnect(reason: String, force: Boolean = false): DesktopDiscordIpc? {
        val now = System.currentTimeMillis()
        if (!force && now - lastProbeAt < PROBE_BACKOFF_MS) return null
        lastProbeAt = now
        val found = DesktopDiscordIpc.connect(DiscordApplication.ID) ?: return null
        ipc = found
        _localClient.value = true
        DesktopTrackLog.log("discord: reconnect ($reason) on ${found.label}")
        return found
    }

    /** Sends over [local]; on failure closes and forgets it, so the next push looks again. */
    private fun pushLocal(local: DesktopDiscordIpc, activity: JsonObject): Boolean {
        val failure = runCatching { local.setActivity(activity) }.exceptionOrNull() ?: return true
        DesktopTrackLog.log("discord: local push failed: ${failure.message}")
        // A client that has quit takes its socket with it.
        runCatching { local.close() }
        if (ipc === local) ipc = null
        _localClient.value = false
        return false
    }

    private val _enabled = MutableStateFlow(DesktopPersistence().boolean(KEY_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled

    init {
        // Presence no longer signs in as the account, so a token saved by an
        // older version is wiped rather than left on disk.
        DesktopPersistence().run {
            if (string(KEY_LEGACY_TOKEN, "").isNotEmpty()) {
                saveString(KEY_LEGACY_TOKEN, "")
                saveString(KEY_LEGACY_USERNAME, "")
            }
        }
    }

    fun setEnabled(value: Boolean) {
        DesktopPersistence().saveBoolean(KEY_ENABLED, value)
        _enabled.value = value
        if (!value) clear()
    }

    /**
     * Pushes the current track, or takes the presence down.
     *
     * Discord counts the progress bar down on its own clock from the start and
     * end instants, so a presence set once stays correct for the rest of the
     * track and only a real change is worth sending — which is what [lastKey]
     * decides. Playback speed is divided out of both instants: at 1.5x the
     * wall-clock time left is not the media time left, and a presence that
     * ignored that would finish its countdown mid-song.
     */
    fun onPlaybackStateChanged(state: DesktopPlaybackState, speed: Float) {
        if (!_enabled.value) return
        val song = state.song
        if (song == null || state.error != null) {
            clear()
            return
        }
        // A pause clears it: Discord counts the bar down on its own clock and would run it on
        // through a stopped song. Loading (a new track, or a seek waiting on audio) is not a
        // pause: the card stays, and the push once it plays moves it to the new place. Clearing
        // there made Discord drop the card and redraw it seconds later.
        if (!state.isPlaying) {
            if (!state.isLoading && !state.awaitingAudio) clear()
            return
        }
        // Read off the state handed in rather than NerdStats.current: the effect
        // that fills that in runs after this one in the same frame, so it would
        // still hold the previous track's format.
        val quality = qualityLine(state)
        val key = "${song.videoId}|${state.durationMs}|$speed|$quality|${state.seeks}"
        val position = state.positionMs
        val duration = state.durationMs.takeIf { it > 0 } ?: 0L
        scope.launch {
            // Only marked sent once a push lands, so a failed one is tried again
            // on the next change instead of being skipped as a duplicate.
            if (key == lastKey) return@launch
            val now = System.currentTimeMillis()
            val elapsed = (position / speed).toLong()
            val remaining = ((duration - position).coerceAtLeast(0L) / speed).toLong()
            val title = if (speed != 1.0f) {
                "${song.title} [${String.format(Locale.ROOT, "%.2fx", speed)}]"
            } else {
                song.title
            }
            val activity = ipcActivity(song, title, now - elapsed, now + remaining, quality)
            val held = ipc
            val local = held ?: reconnect("track")
            if (local != null) {
                if (pushLocal(local, activity)) {
                    lastKey = key
                    return@launch
                }
                // A socket that had been working died under us: Discord may
                // have restarted, so look once more straight away.
                if (held != null) {
                    val retry = reconnect("retry", force = true)
                    if (retry != null && pushLocal(retry, activity)) {
                        lastKey = key
                        return@launch
                    }
                }
            }
        }
    }

    fun clear() {
        scope.launch {
            lastKey = null
            runCatching { ipc?.setActivity(null) }
        }
    }

    /**
     * The activity as the local socket wants it.
     *
     * In the shape SET_ACTIVITY takes. Artwork goes over as a plain URL: the
     * client resolves an http asset by itself.
     */
    private fun ipcActivity(
        song: Song,
        title: String,
        startMs: Long,
        endMs: Long,
        quality: String?,
    ): JsonObject = buildJsonObject {
        put("type", DesktopDiscordSettings.activityNumber(DesktopDiscordSettings.activityType.value))
        DesktopDiscordSettings.activityName.value.takeIf(String::isNotBlank)?.let { put("name", it) }
        put("details", title)
        put("state", song.artist)
        // Which line Discord bolds, and repeats beside the name in a member
        // list — the whole point of "Lead with the song".
        put("status_display_type", if (DesktopDiscordSettings.useDetails.value) 1 else 2)
        putJsonObject("timestamps") {
            put("start", startMs)
            put("end", endMs)
        }
        putJsonObject("assets") {
            song.artworkAt(ART_PX)?.takeIf { it.startsWith("http") }?.let { put("large_image", it) }
            quality?.let { put("large_text", it) }
        }
        val labels = buttonLabels(song)
        if (labels.isNotEmpty()) {
            putJsonArray("buttons") {
                labels.forEach { (label, url) ->
                    add(buildJsonObject { put("label", label); put("url", url) })
                }
            }
        }
    }

    /** Measured premium line, or null when the toggle is off or the stream is lossy. */
    private fun qualityLine(state: DesktopPlaybackState): String? {
        if (!DesktopDiscordSettings.showAudioQuality.value) return null
        return desktopAudioQualityLine(state.streamFormat?.nerdSnapshot(state.streamSourceId))
    }

    /** The buttons as configured: text with its variables filled in, and hidden ones dropped. */
    private fun buttonLabels(song: Song): List<Pair<String, String>> = buildList {
        val settings = DesktopDiscordSettings
        if (settings.button1Visible.value) {
            val text = settings.button1Text.value.ifEmpty { DesktopDiscordSettings.DEFAULT_BUTTON_1 }
            add(settings.resolveVariables(text, song.title, song.artist, song.albumName) to watchUrl(song))
        }
        if (settings.button2Visible.value) {
            val text = settings.button2Text.value.ifEmpty { DesktopDiscordSettings.DEFAULT_BUTTON_2 }
            add(settings.resolveVariables(text, song.title, song.artist, song.albumName) to PROJECT_URL)
        }
    }

    private fun watchUrl(song: Song) = "https://music.youtube.com/watch?v=${song.videoId}"

    private const val KEY_LEGACY_TOKEN = "discord_token"
    private const val KEY_LEGACY_USERNAME = "discord_username"
    private const val KEY_ENABLED = "discord_rpc_enabled"

    /** How long a scan that found no local Discord holds off the next one. */
    private const val PROBE_BACKOFF_MS = 10_000L
    private const val PROJECT_URL = "https://github.com/impin2rex/Laya"
    private const val ART_PX = 480
}
