package com.music.laya.desktop

import com.music.laya.connect.ConnectCrypto
import com.music.laya.connect.ConnectError
import com.music.laya.connect.ConnectHandshake
import com.music.laya.connect.ConnectIdentity
import com.music.laya.connect.ConnectKeys
import com.music.laya.connect.ConnectLink
import com.music.laya.connect.ConnectMessage
import com.music.laya.connect.ConnectProtocol
import com.music.laya.connect.ConnectRefused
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
import com.music.laya.data.model.Song
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.server.application.install
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import io.ktor.client.engine.cio.CIO as ClientCIO
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.cio.CIO as ServerCIO
import io.ktor.server.websocket.WebSockets as ServerWebSockets

/**
 * Laya Connect on the desktop: other Laya devices on the same network (a TV,
 * a phone) as speakers this computer can send its music to, and as remotes
 * that can send theirs here. The wire and pairing are `:shared`'s
 * [ConnectProtocol] and [ConnectHandshake], the same ones Android runs.
 *
 * - **Dialling** happens while the output drawer is open: a short mDNS browse
 *   (JmDNS), then a link to each paired device found, or a pairing to a new
 *   one the listener clicks.
 * - **Listening** (a WebSocket server, advertised over mDNS) is off by
 *   default, because the first listen asks the OS firewall; Settings → Account
 *   & integrations → Laya Connect turns it on, so a phone can send music here
 *   without this computer having found it first.
 *
 * The player itself lives in the window's composition: it registers a
 * [Player] here while it is up. As a speaker this computer obeys Load and
 * Control and publishes State and Queue; as a remote (the music sent to
 * another device) its own transport buttons are forwarded there.
 * ponytail: as a remote the window keeps showing its own paused queue, not
 * the other device's track; mirror State into the player when that matters.
 */
internal object DesktopConnect {

    /** What the window's player exposes to Connect. Called on the main (Swing) thread. */
    interface Player {
        fun snapshot(): Snapshot
        fun load(songs: List<Song>, index: Int, positionMs: Long, play: Boolean)
        fun play()
        fun pause()
        fun seekTo(positionMs: Long)
        fun next()
        fun previous()
        /** Moves to [index] in [Snapshot.queue]. */
        fun jump(index: Int)
        fun setVolume(fraction: Float)
        /** off, all, one. */
        fun setRepeat(mode: String)
        fun setShuffle(on: Boolean)
    }

    data class Snapshot(
        val song: Song?,
        val playing: Boolean,
        val buffering: Boolean,
        val positionMs: Long,
        val durationMs: Long,
        val volume: Float,
        val queue: List<Song>,
        val index: Int,
        val repeat: String,
        val shuffle: Boolean,
    )

    data class Peer(
        val id: String,
        val name: String,
        val platform: String,
        val form: String,
        val state: State? = null,
        val queue: Queue? = null,
    )

    data class Nearby(
        val id: String,
        val name: String,
        val form: String,
        val host: String,
        val port: Int,
        val paired: Boolean,
    )

    private const val PUBLISH_TICK_MS = 250L
    private const val IDLE_TICK_MS = 2_000L
    private const val DRIFT_MS = 250L
    private const val DISCOVER_MS = 20_000L
    private const val IDLE_MS = 10 * 60_000L
    private const val JMDNS_TYPE = "${ConnectProtocol.SERVICE_TYPE}.local."

    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    val peers: StateFlow<List<Peer>> = _peers.asStateFlow()

    private val _nearby = MutableStateFlow<List<Nearby>>(emptyList())
    val nearby: StateFlow<List<Nearby>> = _nearby.asStateFlow()

    private val _pairing = MutableStateFlow<PairingRequest?>(null)
    val pairing: StateFlow<PairingRequest?> = _pairing.asStateFlow()

    private val _paired = MutableStateFlow<List<PairedDevice>>(emptyList())
    val paired: StateFlow<List<PairedDevice>> = _paired.asStateFlow()

    private val _enabled = MutableStateFlow(false)
    /** Whether this computer listens and can be found. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _speakerPeer = MutableStateFlow<String?>(null)
    /** The device the music was sent to, while this computer is its remote. */
    val speakerPeer: StateFlow<String?> = _speakerPeer.asStateFlow()

    /** Set by the window while its player is up. */
    @Volatile
    var player: Player? = null

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> DesktopTrackLog.log("connect: ${e.message}") },
    )
    private val persistence = DesktopPersistence()
    private val store = Store(persistence)
    private val links = ConcurrentHashMap<String, ConnectLink>()
    private val dialling = ConcurrentHashMap<String, Job>()
    private val busyAt = ConcurrentHashMap<String, Long>()
    private var pairingDecision: CompletableDeferred<Boolean>? = null

    private var server: EmbeddedServer<*, *>? = null
    private var port = 0
    private var jmdns: JmDNS? = null
    private var advertised: ServiceInfo? = null
    private var browsing: ServiceListener? = null
    private var browseStop: Job? = null
    private var publisher: Job? = null
    private var lastSent: State? = null
    private var lastSentAt = 0L
    private var lastQueueIds: List<String>? = null

    private val client by lazy {
        HttpClient(ClientCIO) {
            engine { endpoint.connectTimeout = 5_000 }
            install(ClientWebSockets) { pingIntervalMillis = 15_000 }
        }
    }

    private val name: String
        get() = store.customName ?: runCatching { InetAddress.getLocalHost().hostName.substringBefore('.') }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: "Laya desktop"

    /** Called once at startup. */
    fun init() {
        _paired.value = store.paired()
        if (store.enabled) start()
    }

    fun setEnabled(on: Boolean) {
        store.enabled = on
        if (on) start() else stop()
    }

    fun forget(id: String) {
        store.forget(id)
        _paired.value = store.paired()
        links[id]?.let { link -> scope.launch { link.close("forgotten") } }
    }

    fun acceptPairing() {
        pairingDecision?.complete(true)
    }

    fun declinePairing() {
        pairingDecision?.complete(false)
    }

    fun cancelPairing() {
        dialling.values.forEach { it.cancel() }
        _pairing.value = null
    }

    // ---- This computer as the remote --------------------------------------------------

    /** The output drawer's row: a linked device becomes the speaker; a found one is dialled first. */
    fun selectPeer(id: String) {
        if (links[id] == null) {
            val found = _nearby.value.firstOrNull { it.id == id } ?: return
            dial(found, pairing = !found.paired, thenPlay = true)
            return
        }
        if (_speakerPeer.value == id) return
        leavePeer(resumeHere = false)
        val p = player ?: return
        val snap = p.snapshot()
        val (tracks, index) = window(snap)
        if (tracks.isEmpty() || index < 0) {
            DesktopPlayerHost.showMessage(DesktopStrings["d_connect_not_portable", "That device can't play this track"])
            return
        }
        val sent = links[id]?.send(
            Load(tracks, index, snap.positionMs, playing = snap.playing, repeat = snap.repeat, shuffle = snap.shuffle),
        ) == true
        if (!sent) return
        p.pause()
        _speakerPeer.value = id
    }

    /**
     * Takes the music back from the other device: paused there, and picked up
     * here at its place when this queue has the track it was on.
     */
    fun leavePeer(resumeHere: Boolean = true) {
        val id = _speakerPeer.value ?: return
        _speakerPeer.value = null
        links[id]?.let {
            it.send(Control("pause"))
            it.send(Release(stop = true))
        }
        val state = _peers.value.firstOrNull { it.id == id }?.state ?: return
        val p = player ?: return
        val trackId = state.track?.id
        val snap = p.snapshot()
        val at = snap.queue.indexOfFirst { it.videoId == trackId }
        // Still on that song here (paused when it was handed over): seek in the open stream, no
        // reload, so it neither starts again nor searches out its upgrade a second time. The engine
        // keeps a seek made while a jumped-to track is still opening.
        if (at >= 0 && snap.song?.videoId != trackId) p.jump(at)
        if (at >= 0) p.seekTo(state.positionMs)
        if (resumeHere && state.playing) p.play() else p.pause()
    }

    /**
     * The window's transport while the music is on another device: forwarded
     * there. True when it was, so the window leaves its own player alone.
     */
    fun forward(action: String, positionMs: Long? = null, volume: Float? = null): Boolean {
        val id = _speakerPeer.value ?: return false
        val link = links[id] ?: return false.also { _speakerPeer.value = null }
        link.send(Control(action, positionMs = positionMs, volume = volume))
        return true
    }

    // ---- Discovery and dialling ---------------------------------------------------------

    fun discover() {
        browseStop?.cancel()
        browseStop = scope.launch {
            val dns = dns() ?: return@launch
            if (browsing == null) {
                _nearby.value = emptyList()
                val listener = object : ServiceListener {
                    override fun serviceAdded(event: ServiceEvent) {
                        // Resolution answers in serviceResolved.
                        dns.requestServiceInfo(event.type, event.name, 3_000)
                    }

                    override fun serviceRemoved(event: ServiceEvent) {
                        _nearby.update { list -> list.filterNot { it.name == event.name } }
                    }

                    override fun serviceResolved(event: ServiceEvent) = found(event.info)
                }
                browsing = listener
                dns.addServiceListener(JMDNS_TYPE, listener)
            }
            delay(DISCOVER_MS)
            browsing?.let { dns.removeServiceListener(JMDNS_TYPE, it) }
            browsing = null
            if (!_enabled.value) closeDns()
        }
    }

    private fun found(info: ServiceInfo) {
        val id = info.getPropertyString("id") ?: return
        if (id == store.deviceId) return
        // ponytail: IPv4 only, as on Android.
        val host = info.inet4Addresses.firstOrNull()?.hostAddress ?: return
        val device = Nearby(
            id = id,
            name = info.name,
            form = info.getPropertyString("form") ?: "phone",
            host = host,
            port = info.port,
            paired = store.find(id) != null,
        )
        if (links[id] != null) return
        _nearby.update { list -> list.filterNot { it.id == id } + device }
        if (device.paired) dial(device, pairing = false, thenPlay = false)
    }

    private fun dial(found: Nearby, pairing: Boolean, thenPlay: Boolean) {
        if (dialling[found.id]?.isActive == true) return
        dialling[found.id] = scope.launch {
            val result = runCatching {
                val ws = client.webSocketSession(host = found.host, port = found.port, path = ConnectProtocol.PATH)
                runCatching {
                    ConnectHandshake.dial(ws, identity(), store, System::currentTimeMillis, pairing) { _pairing.value = it }
                }.onFailure { ws.cancel() }.getOrThrow()
            }
            dialling.remove(found.id)
            val link = result.getOrElse { e ->
                DesktopTrackLog.log("connect: dial ${found.name}: ${e.message}")
                if (thenPlay && e !is CancellationException) {
                    DesktopPlayerHost.showMessage(DesktopStrings["d_connect_failed", "Couldn't reach %s"].replace("%s", found.name))
                }
                if ((e as? ConnectRefused)?.code == "unpaired") {
                    forget(found.id)
                    _nearby.update { list -> list.map { if (it.id == found.id) it.copy(paired = false) else it } }
                }
                return@launch
            }
            _paired.value = store.paired()
            runLink(link) { if (thenPlay) onMain { selectPeer(link.id) } }
        }
    }

    // ---- Listening ----------------------------------------------------------------------

    private fun start() {
        if (server != null) return
        _enabled.value = true
        scope.launch {
            val candidates = listOf(ConnectProtocol.DEFAULT_PORT).filter(::portFree) + 0
            val started = candidates.firstNotNullOfOrNull { candidate ->
                runCatching {
                    embeddedServer(ServerCIO, port = candidate, host = "0.0.0.0") {
                        install(ServerWebSockets) {
                            pingPeriod = 10.seconds
                            timeout = 25.seconds
                            maxFrameSize = 2L * 1024 * 1024
                        }
                        routing {
                            webSocket(ConnectProtocol.PATH) {
                                runCatching {
                                    val link = ConnectHandshake.accept(this, identity(), store, System::currentTimeMillis, ::askUser)
                                        ?: return@runCatching
                                    _paired.value = store.paired()
                                    runLink(link)
                                }.onFailure { if (it is CancellationException) throw it }
                            }
                        }
                    }.also { it.start(wait = false) }
                }.getOrNull()
            }
            if (started == null) {
                _enabled.value = false
                return@launch
            }
            server = started
            port = started.engine.resolvedConnectors().firstOrNull()?.port ?: ConnectProtocol.DEFAULT_PORT
            val dns = dns() ?: return@launch
            val info = ServiceInfo.create(
                JMDNS_TYPE,
                name,
                port,
                0,
                0,
                mapOf(
                    "id" to store.deviceId,
                    "v" to ConnectProtocol.VERSION.toString(),
                    "platform" to platform(),
                    "form" to "desktop",
                ),
            )
            runCatching { dns.registerService(info) }.onSuccess { advertised = info }
        }
    }

    private fun stop() {
        _enabled.value = false
        val s = server
        server = null
        port = 0
        scope.launch {
            advertised?.let { info -> jmdns?.let { runCatching { it.unregisterService(info) } } }
            advertised = null
            if (browsing == null) closeDns()
            // Links this computer dialled stay: they are the listener's own doing, from the drawer.
            links.values.filterNot { it.dialled }.forEach { it.close("off") }
            s?.stop(500, 1500)
        }
    }

    private fun portFree(port: Int): Boolean = runCatching {
        java.net.ServerSocket().use { it.bind(java.net.InetSocketAddress(port)) }
    }.isSuccess

    /** One JmDNS, bound to this computer's LAN address: the loopback one finds nothing. IO thread. */
    @Synchronized
    private fun dns(): JmDNS? {
        jmdns?.let { return it }
        val address = NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { runCatching { it.isUp && !it.isLoopback && !it.isVirtual }.getOrDefault(false) }
            .flatMap { it.inetAddresses.asSequence() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            ?: return null
        return runCatching { JmDNS.create(address, name) }.getOrNull()?.also { jmdns = it }
    }

    @Synchronized
    private fun closeDns() {
        val dns = jmdns ?: return
        jmdns = null
        runCatching { dns.close() }
    }

    private suspend fun askUser(request: PairingRequest): Boolean {
        val decision = CompletableDeferred<Boolean>()
        synchronized(this) {
            if (pairingDecision != null) return false
            pairingDecision = decision
        }
        return try {
            _pairing.value = request
            decision.await()
        } finally {
            _pairing.value = null
            synchronized(this) { pairingDecision = null }
        }
    }

    // ---- Links --------------------------------------------------------------------------

    private suspend fun runLink(link: ConnectLink, onRegistered: () -> Unit = {}) {
        if (!register(link)) {
            link.close("duplicate")
            return
        }
        onRegistered()
        try {
            link.serve { message -> onMain { dispatch(link.id, message) } }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        } finally {
            withContext(NonCancellable) {
                if (links.remove(link.id, link)) onMain { removePeer(link.id) }
            }
        }
    }

    /** Both ends keep the link the smaller id dialled when two cross; see Android's LanConnect. */
    @Synchronized
    private fun register(link: ConnectLink): Boolean {
        val me = store.deviceId
        val old = links[link.id]
        if (old != null && old !== link) {
            val oldDialler = if (old.dialled) me else old.id
            val newDialler = if (link.dialled) me else link.id
            if (oldDialler != newDialler && oldDialler < newDialler) return false
            scope.launch { old.close("replaced") }
        }
        links[link.id] = link
        onMain { addPeer(link.peer) }
        return true
    }

    private fun addPeer(hello: Hello) {
        val name = store.find(hello.id)?.name ?: hello.name
        _peers.update { list -> list.filterNot { it.id == hello.id } + Peer(hello.id, name, hello.platform, hello.form) }
        _nearby.update { list -> list.filterNot { it.id == hello.id } }
        busyAt[hello.id] = System.currentTimeMillis()
        links[hello.id]?.send(Control("sync"))
        startPublishing()
    }

    private fun removePeer(id: String) {
        _peers.update { list -> list.filterNot { it.id == id } }
        busyAt.remove(id)
        // Out of reach: the music stays where it is, and this computer stops being its remote.
        if (_speakerPeer.value == id) _speakerPeer.value = null
        if (_peers.value.isEmpty()) {
            publisher?.cancel()
            publisher = null
        }
    }

    private fun dispatch(from: String, message: ConnectMessage) {
        when (message) {
            is State -> {
                _peers.update { list -> list.map { if (it.id == from) it.copy(state = message) else it } }
                // The other device let go of the music by itself.
                if (_speakerPeer.value == from && !message.active) _speakerPeer.value = null
            }
            is Queue -> _peers.update { list -> list.map { if (it.id == from) it.copy(queue = message) else it } }
            is Load -> receiveLoad(from, message)
            is Control -> receiveControl(message)
            // The other device took the music back from this computer.
            is Release -> if (_speakerPeer.value != from) player?.pause()
            is DeviceInfo -> {
                store.rename(from, message.name)
                _paired.value = store.paired()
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
        p.setRepeat(load.repeat)
        p.load(songs, load.index.coerceIn(songs.indices), load.positionMs.coerceAtLeast(0L), load.playing)
        _peers.value.firstOrNull { it.id == from }?.name?.let { name ->
            DesktopPlayerHost.showMessage(DesktopStrings["d_connect_now_playing_here", "Now playing from %s"].replace("%s", name))
        }
        publish(force = true)
    }

    private fun receiveControl(control: Control) {
        val p = player ?: return
        when (control.action) {
            "play" -> p.play()
            "pause", "stop" -> p.pause()
            "seek" -> control.positionMs?.let { p.seekTo(it.coerceAtLeast(0L)) }
            "next" -> p.next()
            "previous" -> p.previous()
            "volume" -> control.volume?.let { p.setVolume(it.coerceIn(0f, 1f)) }
            "repeat" -> control.repeat?.let(p::setRepeat)
            "shuffle" -> control.shuffle?.let(p::setShuffle)
            "jump" -> {
                val queue = p.snapshot().queue
                val wanted = control.index?.let { windowStart + it }
                val at = wanted?.takeIf { queue.getOrNull(it)?.videoId == control.id }
                    ?: queue.indexOfFirst { it.videoId == control.id }.takeIf { it >= 0 }
                if (at != null) {
                    p.jump(at)
                    p.play()
                }
            }
        }
        scope.launch {
            delay(150)
            onMain { publish(force = true) }
        }
    }

    // ---- Publishing this computer's playback -----------------------------------------------

    /** Where the last Queue sent starts in the player's queue. */
    private var windowStart = 0

    private fun startPublishing() {
        if (publisher?.isActive == true) return
        lastSent = null
        lastQueueIds = null
        publisher = scope.launch {
            var tick = 0
            while (isActive) {
                var playing = false
                onMainAndWait {
                    playing = player?.snapshot()?.playing == true
                    publish(force = false, queue = !playing || tick++ % 4 == 0)
                    closeIdleLinks(playing)
                }
                delay(if (playing) PUBLISH_TICK_MS else IDLE_TICK_MS)
            }
        }
    }

    private fun closeIdleLinks(playingHere: Boolean) {
        val now = System.currentTimeMillis()
        for (link in links.values) {
            if (!link.dialled) continue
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
        val snap = player?.snapshot() ?: return
        val remote = _speakerPeer.value != null
        val now = System.currentTimeMillis()
        val state = State(
            active = !remote && snap.song != null,
            playing = !remote && snap.playing,
            buffering = snap.buffering,
            track = snap.song?.toConnect(),
            positionMs = snap.positionMs.coerceAtLeast(0L),
            durationMs = snap.durationMs.coerceAtLeast(0L),
            volume = snap.volume,
            repeat = snap.repeat,
            shuffle = snap.shuffle,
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
        if (!queue && !force) return
        if (remote || snap.queue.isEmpty() || snap.index < 0) return
        val start = (snap.index - ConnectProtocol.QUEUE_BEHIND).coerceAtLeast(0)
        val end = (snap.index + ConnectProtocol.QUEUE_AHEAD).coerceAtMost(snap.queue.lastIndex)
        val items = snap.queue.subList(start, end + 1)
        val ids = items.map { it.videoId } + "@${snap.index - start}"
        if (ids != lastQueueIds || force) {
            lastQueueIds = ids
            windowStart = start
            val window = Queue(items.map { it.toConnect() }, snap.index - start)
            links.values.forEach { it.send(window) }
        }
    }

    /** The queue around the playing track that another device can play, and the playing one's place in it. */
    private fun window(snap: Snapshot): Pair<List<com.music.laya.connect.ConnectTrack>, Int> {
        if (snap.queue.isEmpty() || snap.index !in snap.queue.indices) return emptyList<com.music.laya.connect.ConnectTrack>() to -1
        val start = (snap.index - ConnectProtocol.QUEUE_BEHIND).coerceAtLeast(0)
        val end = (snap.index + ConnectProtocol.QUEUE_AHEAD).coerceAtMost(snap.queue.lastIndex)
        val tracks = ArrayList<com.music.laya.connect.ConnectTrack>()
        var index = -1
        for (i in start..end) {
            val song = snap.queue[i]
            if (!isPortable(song.videoId)) continue
            if (i == snap.index) index = tracks.size
            tracks += song.toConnect()
        }
        return tracks to index
    }

    // ---- Helpers --------------------------------------------------------------------------

    private fun identity() = ConnectIdentity(
        id = store.deviceId,
        name = name,
        platform = platform(),
        form = "desktop",
        app = "desktop",
    )

    private fun platform(): String {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        return when {
            os.contains("win") -> "windows"
            os.contains("mac") -> "macos"
            else -> "linux"
        }
    }

    private fun onMain(block: () -> Unit) = javax.swing.SwingUtilities.invokeLater(block)

    private fun onMainAndWait(block: () -> Unit) {
        if (javax.swing.SwingUtilities.isEventDispatchThread()) block() else javax.swing.SwingUtilities.invokeAndWait(block)
    }

    /**
     * Who this computer is, and the keys it shares. The keys go in the OS keyring
     * where there is one (Linux's Secret Service), and in the app's preferences
     * otherwise, as the YouTube session does.
     * ponytail: preferences are plain on macOS and Windows; use the Keychain or DPAPI there too.
     */
    private class Store(private val persistence: DesktopPersistence) : ConnectKeys {
        private val keyring = mapOf("application" to "laya", "account" to "connect-paired")

        val deviceId: String = persistence.string(KEY_ID).ifBlank {
            ConnectCrypto.randomId().also { persistence.saveString(KEY_ID, it) }
        }

        var enabled: Boolean
            get() = persistence.string(KEY_ENABLED) == "true"
            set(value) = persistence.saveString(KEY_ENABLED, value.toString())

        val customName: String? get() = persistence.string(KEY_NAME).takeIf { it.isNotBlank() }

        @Synchronized
        fun paired(): List<PairedDevice> {
            val raw = DesktopSecretStore.lookup(keyring)?.toString(Charsets.UTF_8)
                ?: DesktopPreferenceChunks.read(persistence.preferences, KEY_PAIRED)
                ?: return emptyList()
            return runCatching { ConnectProtocol.json.decodeFromString(ListSerializer(PairedDevice.serializer()), raw) }
                .getOrDefault(emptyList())
        }

        fun find(id: String) = paired().firstOrNull { it.id == id }

        override fun keyOf(id: String): ByteArray? =
            find(id)?.let { runCatching { kotlin.io.encoding.Base64.decode(it.key) }.getOrNull() }

        @Synchronized
        override fun remember(device: PairedDevice) = save(paired().filterNot { it.id == device.id } + device)

        @Synchronized
        fun rename(id: String, name: String) = save(paired().map { if (it.id == id) it.copy(name = name) else it })

        @Synchronized
        fun forget(id: String) = save(paired().filterNot { it.id == id })

        private fun save(list: List<PairedDevice>) {
            val raw = ConnectProtocol.json.encodeToString(ListSerializer(PairedDevice.serializer()), list)
            if (DesktopSecretStore.store("Laya Connect paired devices", keyring, raw.toByteArray(Charsets.UTF_8))) {
                DesktopPreferenceChunks.write(persistence.preferences, KEY_PAIRED, "")
            } else {
                DesktopPreferenceChunks.write(persistence.preferences, KEY_PAIRED, raw)
            }
        }

        companion object {
            const val KEY_ID = "connect_device_id"
            const val KEY_ENABLED = "connect_enabled"
            const val KEY_NAME = "connect_name"
            const val KEY_PAIRED = "connect_paired"
        }
    }
}
