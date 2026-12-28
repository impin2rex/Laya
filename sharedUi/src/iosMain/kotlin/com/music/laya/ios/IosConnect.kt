package com.music.laya.ios

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.music.laya.connect.ConnectCrypto
import com.music.laya.connect.ConnectError
import com.music.laya.connect.ConnectHandshake
import com.music.laya.connect.ConnectIdentity
import com.music.laya.connect.ConnectKeys
import com.music.laya.connect.ConnectLink
import com.music.laya.connect.ConnectMessage
import com.music.laya.connect.ConnectProtocol
import com.music.laya.connect.ConnectRefused
import com.music.laya.connect.ConnectTrack
import com.music.laya.connect.Control
import com.music.laya.connect.DeviceInfo
import com.music.laya.connect.Hello
import com.music.laya.connect.Load
import com.music.laya.connect.PairedDevice
import com.music.laya.connect.PairingRequest
import com.music.laya.connect.Ping
import com.music.laya.connect.Pong
import com.music.laya.connect.Queue
import com.music.laya.connect.Release
import com.music.laya.connect.State
import com.music.laya.connect.isPortable
import com.music.laya.connect.toConnect
import com.music.laya.connect.toSong
import com.music.laya.data.settings.AppSettings
import com.music.laya.sharedui.resources.Res
import com.music.laya.sharedui.resources.cancel
import com.music.laya.sharedui.resources.connect_failed
import com.music.laya.sharedui.resources.connect_now_playing_here
import com.music.laya.sharedui.resources.connect_pair_outgoing
import com.music.laya.sharedui.resources.connect_pair_title
import com.music.laya.ui.player.ConnectOutputUi
import com.music.laya.ui.player.RepeatModes
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import org.jetbrains.compose.resources.stringResource
import platform.Foundation.NSDate
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIDevice
import platform.UIKit.UIUserInterfaceIdiomPad

/** Bonjour browsing for Laya Connect, in Swift (iosApp/iosApp/ConnectDiscoveryNative.swift). Main thread. */
interface ConnectDiscoveryNative {
    fun setListener(listener: ConnectDiscoveryListener?)

    /** True while the output drawer looks for devices; false stops browsing. */
    fun browse(active: Boolean)
}

interface ConnectDiscoveryListener {
    /** A Laya device resolved: [host] is its .local name, which the system resolves over mDNS. */
    fun onFound(id: String, name: String, form: String, host: String, port: Int)
    fun onLost(name: String)
}

/**
 * Laya Connect on iOS: other Laya devices on the same Wi-Fi (a TV, a computer,
 * a phone) as speakers this one can send its music to, and as remotes that can
 * send theirs here, over the same wire and pairing as Android and the desktop.
 *
 * iOS only dials: an app can't keep a listening socket alive in the
 * background, so this device is found by no one and finds the others while
 * the output drawer is open. A link it dialled works both ways all the same,
 * so the device it links to can hand music here while the app is open.
 *
 * As the remote (the music sent away), [IosPlayer]'s own transport is
 * forwarded through [forward]. ponytail: the player keeps showing its own
 * paused queue rather than the other device's track; mirror State into it
 * when that matters.
 */
object IosConnect : ConnectDiscoveryListener {

    data class Peer(val id: String, val name: String, val form: String, val state: State? = null)

    data class Nearby(val id: String, val name: String, val form: String, val host: String, val port: Int, val paired: Boolean)

    private const val PUBLISH_TICK_MS = 250L
    private const val IDLE_TICK_MS = 2_000L
    private const val DRIFT_MS = 250L
    private const val DISCOVER_MS = 20_000L
    private const val IDLE_MS = 10 * 60_000L

    /** Set by Swift at launch. */
    var discovery: ConnectDiscoveryNative? = null
        set(value) {
            field = value
            value?.setListener(this)
        }

    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    private val _nearby = MutableStateFlow<List<Nearby>>(emptyList())
    private val _pairing = MutableStateFlow<PairingRequest?>(null)
    val pairing: StateFlow<PairingRequest?> = _pairing.asStateFlow()
    private val _speakerPeer = MutableStateFlow<String?>(null)
    val speakerPeer: StateFlow<String?> = _speakerPeer.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> println("LayaConnect: ${e.message}") })
    private val links = mutableMapOf<String, ConnectLink>()
    private val dialling = mutableMapOf<String, Job>()
    private val busyAt = mutableMapOf<String, Long>()
    private var browseStop: Job? = null
    private var publisher: Job? = null
    private var lastSent: State? = null
    private var lastSentAt = 0L
    private var lastQueueIds: List<String>? = null
    private var windowStart = 0

    private val client by lazy {
        com.music.laya.platform.ktorClient { install(WebSockets) { pingIntervalMillis = 15_000 } }
    }

    val outputs: StateFlow<List<ConnectOutputUi>> by lazy {
        combine(_peers, _nearby, _speakerPeer) { peers, nearby, speaker ->
            peers.map { peer ->
                ConnectOutputUi(
                    id = peer.id,
                    name = peer.name,
                    form = peer.form,
                    active = peer.id == speaker,
                    playing = peer.state?.takeIf { it.active && it.playing && peer.id != speaker }?.track?.title,
                )
            } + nearby.map { ConnectOutputUi(id = it.id, name = it.name, form = it.form, active = false, paired = it.paired) }
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())
    }

    private val player: IosPlayer? get() = IosPlayer.current

    // ---- Discovery ------------------------------------------------------------------------

    fun discover() {
        val native = discovery ?: return
        browseStop?.cancel()
        _nearby.value = emptyList()
        native.browse(true)
        browseStop = scope.launch {
            delay(DISCOVER_MS)
            native.browse(false)
        }
    }

    override fun onFound(id: String, name: String, form: String, host: String, port: Int) {
        if (id == Store.deviceId || links[id] != null || host.isBlank()) return
        val device = Nearby(id, name, form, host.trimEnd('.'), port, paired = Store.find(id) != null)
        _nearby.update { list -> list.filterNot { it.id == id } + device }
        if (device.paired) dial(device, pairing = false, thenPlay = false)
    }

    override fun onLost(name: String) {
        _nearby.update { list -> list.filterNot { it.name == name } }
    }

    // ---- This device as the remote ------------------------------------------------------------

    fun selectPeer(id: String) {
        if (links[id] == null) {
            val found = _nearby.value.firstOrNull { it.id == id } ?: return
            dial(found, pairing = !found.paired, thenPlay = true)
            return
        }
        if (_speakerPeer.value == id) return
        leavePeer(resumeHere = false)
        val p = player ?: return
        val (tracks, index) = window(p)
        if (tracks.isEmpty() || index < 0) return
        val sent = links[id]?.send(
            Load(tracks, index, p.position.positionMs, playing = p.isPlaying, repeat = repeatName(), shuffle = AppSettings.shuffleEnabled.value),
        ) == true
        if (!sent) return
        p.setPlaying(false)
        _speakerPeer.value = id
    }

    /** Takes the music back: paused there, picked up here at its place when this queue has the track. */
    fun leavePeer(resumeHere: Boolean = true) {
        val id = _speakerPeer.value ?: return
        _speakerPeer.value = null
        links[id]?.let {
            it.send(Control("pause"))
            it.send(Release(stop = true))
        }
        val state = _peers.value.firstOrNull { it.id == id }?.state ?: return
        val p = player ?: return
        val at = p.queue.indexOfFirst { it.videoId == state.track?.id }
        if (at >= 0 && at != p.index) p.jumpTo(at)
        p.seekTo(state.positionMs)
        p.setPlaying(resumeHere && state.playing)
    }

    /** [IosPlayer]'s own transport while the music is elsewhere: sent there. True when it was. */
    fun forward(action: String, positionMs: Long? = null): Boolean {
        val id = _speakerPeer.value ?: return false
        val link = links[id] ?: return false.also { _speakerPeer.value = null }
        val resolved = if (action == "toggle") {
            if (_peers.value.firstOrNull { it.id == id }?.state?.playing == true) "pause" else "play"
        } else {
            action
        }
        link.send(Control(resolved, positionMs = positionMs))
        return true
    }

    /** A queue row tapped while the music is elsewhere: that track there, found by id in the queue it was sent. */
    fun forwardJump(id: String) {
        val link = _speakerPeer.value?.let { links[it] } ?: return
        link.send(Control("jump", id = id))
    }

    fun cancelPairing() {
        dialling.values.forEach { it.cancel() }
        _pairing.value = null
    }

    // ---- Dialling ---------------------------------------------------------------------------

    private fun dial(found: Nearby, pairing: Boolean, thenPlay: Boolean) {
        if (dialling[found.id]?.isActive == true) return
        dialling[found.id] = scope.launch {
            val result = runCatching {
                withContext(Dispatchers.Default) {
                    val ws = client.webSocketSession(host = found.host, port = found.port, path = ConnectProtocol.PATH)
                    runCatching {
                        ConnectHandshake.dial(ws, identity(), Store, ::nowMs, pairing) { request ->
                            scope.launch { _pairing.value = request }
                        }
                    }.onFailure { ws.cancel() }.getOrThrow()
                }
            }
            dialling.remove(found.id)
            val link = result.getOrElse { e ->
                println("LayaConnect: dial ${found.name}: ${e.message}")
                if ((e as? ConnectRefused)?.code == "unpaired") {
                    Store.forget(found.id)
                    _nearby.update { list -> list.map { if (it.id == found.id) it.copy(paired = false) else it } }
                }
                if (thenPlay && e !is CancellationException) IosPlayerHost.showMessage(Res.string.connect_failed, found.name)
                return@launch
            }
            if (!register(link)) {
                link.close("duplicate")
                return@launch
            }
            if (thenPlay) selectPeer(link.id)
            try {
                withContext(Dispatchers.Default) {
                    link.serve { message -> withContext(Dispatchers.Main) { dispatch(link.id, message) } }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            } finally {
                withContext(NonCancellable) {
                    if (links[link.id] === link) {
                        links.remove(link.id)
                        removePeer(link.id)
                    }
                }
            }
        }
    }

    /** As on Android: a link dialled by this device replaces an older one to the same peer. */
    private fun register(link: ConnectLink): Boolean {
        links[link.id]?.takeIf { it !== link }?.let { old -> scope.launch { old.close("replaced") } }
        links[link.id] = link
        addPeer(link.peer)
        return true
    }

    private fun addPeer(hello: Hello) {
        val name = Store.find(hello.id)?.name ?: hello.name
        _peers.update { list -> list.filterNot { it.id == hello.id } + Peer(hello.id, name, hello.form) }
        _nearby.update { list -> list.filterNot { it.id == hello.id } }
        busyAt[hello.id] = nowMs()
        links[hello.id]?.send(Control("sync"))
        startPublishing()
    }

    private fun removePeer(id: String) {
        _peers.update { list -> list.filterNot { it.id == id } }
        busyAt.remove(id)
        if (_speakerPeer.value == id) _speakerPeer.value = null
        if (_peers.value.isEmpty()) {
            publisher?.cancel()
            publisher = null
        }
    }

    // ---- Messages -----------------------------------------------------------------------------

    private fun dispatch(from: String, message: ConnectMessage) {
        when (message) {
            is State -> {
                _peers.update { list -> list.map { if (it.id == from) it.copy(state = message) else it } }
                if (_speakerPeer.value == from && !message.active) _speakerPeer.value = null
            }
            is Load -> receiveLoad(from, message)
            is Control -> receiveControl(message)
            is Release -> if (_speakerPeer.value != from) player?.setPlaying(false)
            is DeviceInfo -> {
                Store.rename(from, message.name)
                _peers.update { list -> list.map { if (it.id == from) it.copy(name = message.name) else it } }
            }
            is ConnectError -> if (message.code == "unplayable" && _speakerPeer.value == from) leavePeer(resumeHere = true)
            is Ping -> links[from]?.send(Pong(message.at))
            else -> Unit
        }
    }

    private fun receiveLoad(from: String, load: Load) {
        val p = player ?: return
        _speakerPeer.value = null
        val songs = load.tracks.map { it.toSong() }
        if (songs.isEmpty()) return
        AppSettings.setRepeatMode(repeatOf(load.repeat))
        p.connectLoad(songs, load.index.coerceIn(songs.indices), load.positionMs.coerceAtLeast(0L), load.playing)
        _peers.value.firstOrNull { it.id == from }?.name?.let { IosPlayerHost.showMessage(Res.string.connect_now_playing_here, it) }
        publish(force = true)
    }

    private fun receiveControl(control: Control) {
        val p = player ?: return
        when (control.action) {
            "play" -> p.setPlaying(true)
            "pause", "stop" -> p.setPlaying(false)
            "seek" -> control.positionMs?.let { p.seekTo(it.coerceAtLeast(0L)) }
            "next" -> p.next()
            "previous" -> p.previous()
            "repeat" -> AppSettings.setRepeatMode(repeatOf(control.repeat))
            "shuffle" -> control.shuffle?.let { if (it != AppSettings.shuffleEnabled.value) p.setShuffle(it) }
            "jump" -> {
                val wanted = control.index?.let { windowStart + it }
                val at = wanted?.takeIf { p.queue.getOrNull(it)?.videoId == control.id }
                    ?: p.queue.indexOfFirst { it.videoId == control.id }.takeIf { it >= 0 }
                if (at != null) {
                    p.jumpTo(at)
                    p.setPlaying(true)
                }
            }
            // ponytail: "volume" is ignored; iOS sets the system volume only through its own UI.
        }
        scope.launch {
            delay(150)
            publish(force = true)
        }
    }

    // ---- Publishing -----------------------------------------------------------------------------

    private fun startPublishing() {
        if (publisher?.isActive == true) return
        lastSent = null
        lastQueueIds = null
        publisher = scope.launch {
            var tick = 0
            while (isActive) {
                val playing = player?.isPlaying == true
                publish(force = false, queue = !playing || tick++ % 4 == 0)
                closeIdleLinks(playing)
                delay(if (playing) PUBLISH_TICK_MS else IDLE_TICK_MS)
            }
        }
    }

    private fun closeIdleLinks(playingHere: Boolean) {
        val now = nowMs()
        for (link in links.values.toList()) {
            val peer = _peers.value.firstOrNull { it.id == link.id }
            val busy = playingHere || _speakerPeer.value == link.id || peer?.state?.let { it.active && it.playing } == true
            if (busy) {
                busyAt[link.id] = now
            } else if (now - (busyAt[link.id] ?: now) > IDLE_MS) {
                busyAt.remove(link.id)
                scope.launch { link.close("idle") }
            }
        }
    }

    private fun publish(force: Boolean, queue: Boolean = true) {
        if (links.isEmpty()) return
        val p = player ?: return
        val remote = _speakerPeer.value != null
        val song = p.song
        val now = nowMs()
        val state = State(
            active = !remote && song != null,
            playing = !remote && p.isPlaying,
            buffering = p.isLoading,
            track = song?.toConnect(),
            positionMs = p.position.positionMs.coerceAtLeast(0L),
            durationMs = p.durationMs.coerceAtLeast(0L),
            repeat = repeatName(),
            shuffle = AppSettings.shuffleEnabled.value,
        )
        val previous = lastSent
        val expected = previous?.let { if (it.playing && !it.buffering) it.positionMs + (now - lastSentAt) else it.positionMs }
        val changed = previous == null ||
            previous.copy(positionMs = 0, durationMs = 0) != state.copy(positionMs = 0, durationMs = 0) ||
            kotlin.math.abs((expected ?: 0) - state.positionMs) > DRIFT_MS ||
            previous.durationMs != state.durationMs ||
            now - lastSentAt > 15_000
        if (force || changed) {
            lastSent = state
            lastSentAt = now
            links.values.forEach { it.send(state) }
        }
        if ((!queue && !force) || remote || p.queue.isEmpty() || p.index < 0) return
        val start = (p.index - ConnectProtocol.QUEUE_BEHIND).coerceAtLeast(0)
        val end = (p.index + ConnectProtocol.QUEUE_AHEAD).coerceAtMost(p.queue.lastIndex)
        val items = p.queue.subList(start, end + 1)
        val ids = items.map { it.videoId } + "@${p.index - start}"
        if (ids != lastQueueIds || force) {
            lastQueueIds = ids
            windowStart = start
            val window = Queue(items.map { it.toConnect() }, p.index - start)
            links.values.forEach { it.send(window) }
        }
    }

    private fun window(p: IosPlayer): Pair<List<ConnectTrack>, Int> {
        if (p.index !in p.queue.indices) return emptyList<ConnectTrack>() to -1
        val start = (p.index - ConnectProtocol.QUEUE_BEHIND).coerceAtLeast(0)
        val end = (p.index + ConnectProtocol.QUEUE_AHEAD).coerceAtMost(p.queue.lastIndex)
        val tracks = ArrayList<ConnectTrack>()
        var index = -1
        for (i in start..end) {
            val song = p.queue[i]
            if (!isPortable(song.videoId)) continue
            if (i == p.index) index = tracks.size
            tracks += song.toConnect()
        }
        return tracks to index
    }

    // ---- Helpers ---------------------------------------------------------------------------------

    private fun repeatName(): String = when (AppSettings.repeatMode.value) {
        RepeatModes.ALL -> "all"
        RepeatModes.ONE -> "one"
        else -> "off"
    }

    private fun repeatOf(mode: String?): Int = when (mode) {
        "all" -> RepeatModes.ALL
        "one" -> RepeatModes.ONE
        else -> RepeatModes.OFF
    }

    private fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

    private fun identity() = ConnectIdentity(
        id = Store.deviceId,
        name = UIDevice.currentDevice.name,
        platform = "ios",
        form = if (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad) "tablet" else "phone",
        app = "ios",
    )

    /** The device id in user defaults; the paired devices, keys and all, in the Keychain. */
    private object Store : ConnectKeys {
        private const val KEY_ID = "laya_connect_device_id"
        private const val KEY_PAIRED = "laya_connect_paired"

        val deviceId: String by lazy {
            val defaults = NSUserDefaults.standardUserDefaults
            defaults.stringForKey(KEY_ID) ?: ConnectCrypto.randomId().also { defaults.setObject(it, KEY_ID) }
        }

        fun paired(): List<PairedDevice> = Keychain.get(KEY_PAIRED)
            ?.let { runCatching { ConnectProtocol.json.decodeFromString(ListSerializer(PairedDevice.serializer()), it) }.getOrNull() }
            .orEmpty()

        fun find(id: String) = paired().firstOrNull { it.id == id }

        override fun keyOf(id: String): ByteArray? =
            find(id)?.let { runCatching { kotlin.io.encoding.Base64.decode(it.key) }.getOrNull() }

        override fun remember(device: PairedDevice) = save(paired().filterNot { it.id == device.id } + device)

        fun rename(id: String, name: String) = save(paired().map { if (it.id == id) it.copy(name = name) else it })

        fun forget(id: String) = save(paired().filterNot { it.id == id })

        private fun save(list: List<PairedDevice>) =
            Keychain.set(KEY_PAIRED, ConnectProtocol.json.encodeToString(ListSerializer(PairedDevice.serializer()), list))
    }
}

/** The code to compare while another device's user accepts this one; iOS only ever asks. */
@Composable
internal fun IosConnectPairingDialog() {
    val request by IosConnect.pairing.collectAsState()
    val pairing = request ?: return
    AlertDialog(
        onDismissRequest = IosConnect::cancelPairing,
        title = { Text(stringResource(Res.string.connect_pair_title, pairing.name)) },
        text = {
            Column {
                Text(stringResource(Res.string.connect_pair_outgoing, pairing.name))
                Spacer(Modifier.height(16.dp))
                Text(
                    pairing.code.chunked(3).joinToString(" "),
                    style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.SemiBold),
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = IosConnect::cancelPairing) { Text(stringResource(Res.string.cancel)) } },
    )
}
