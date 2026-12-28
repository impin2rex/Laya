package com.music.laya.connect

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.music.laya.BuildConfig
import com.music.laya.R
import com.music.laya.data.listentogether.ListenTogether
import com.music.laya.data.settings.AppSettings
import com.music.laya.playback.PlaybackService
import com.music.laya.playback.QueueShuffle
import com.music.laya.playback.cast.CastController
import com.music.laya.playback.cast.RemoteSpeaker
import com.music.laya.playback.playSongs
import com.music.laya.playback.toSong
import com.music.laya.playback.toggleAutoplay
import com.music.laya.playback.toggleShuffle
import com.music.laya.wear.WearBridge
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
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.music.laya.data.DebugLog as Log
import io.ktor.client.engine.cio.CIO as ClientCIO
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets
import io.ktor.server.cio.CIO as ServerCIO
import io.ktor.server.websocket.WebSockets as ServerWebSockets

/**
 * Laya Connect on Android (phone and TV): other Laya devices on the same
 * network, as speakers this one can send its music to and as remotes that can
 * send theirs here. See [ConnectProtocol] for the wire, [ConnectHandshake] for
 * pairing, [PeerSpeaker] for this device driving another.
 *
 * Adapted from BitChord Connect's LanConnect (GPL-3.0), which only listens.
 * This one also dials, so a phone can reach a TV or another phone:
 *
 * - **Listening** is a WebSocket server, advertised over mDNS as
 *   [ConnectProtocol.SERVICE_TYPE], while the setting is on (by default only
 *   on a TV). It costs an idle socket and an mDNS record.
 * - **Dialling** happens only while the output drawer is open: a short mDNS
 *   browse, then a link to each paired device found, or a pairing to a new one
 *   the listener taps. A link this device dialled is let go once nothing has
 *   played on either side for [IDLE_MS], so a phone in a pocket doesn't keep a
 *   socket (and its pings) open for nothing.
 *
 * Main thread for everything a listener can see; the sockets run on IO.
 */
object LanConnect {
    private const val TAG = "LayaConnect"

    /** How often the playhead is compared with what the other device was last told, while playing. */
    private const val PUBLISH_TICK_MS = 250L

    /** The same, while nothing plays here: events still publish at once. */
    private const val IDLE_TICK_MS = 2_000L

    /** How far the other device's idea of the playhead may stray before it is corrected. */
    private const val DRIFT_MS = 250L

    /** How long after another device is found playing before this one follows it. */
    private const val FOLLOW_DELAY_MS = 400L

    /** How long one opening of the output drawer browses the network. */
    private const val DISCOVER_MS = 20_000L

    /** A link this device dialled, with nothing playing on either side for this long, is closed. */
    private const val IDLE_MS = 10 * 60_000L

    /** A device connected right now. */
    data class Peer(
        val id: String,
        val name: String,
        val platform: String,
        val form: String,
        /** What it last said it is playing; null until it says. */
        val state: State? = null,
        /** elapsedRealtime when [state] arrived, to run its playhead on from. */
        val stateAt: Long = 0L,
        val queue: Queue? = null,
    )

    /** A device found on the network that this one isn't linked to: paired or not. */
    data class Nearby(
        val id: String,
        val name: String,
        val platform: String,
        val form: String,
        val host: String,
        val port: Int,
        val paired: Boolean,
    )

    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    val peers: StateFlow<List<Peer>> = _peers.asStateFlow()

    private val _nearby = MutableStateFlow<List<Nearby>>(emptyList())
    /** Found by the last browse and not linked: what the output drawer offers to pair with. */
    val nearby: StateFlow<List<Nearby>> = _nearby.asStateFlow()

    private val _pairing = MutableStateFlow<PairingRequest?>(null)
    /** A pairing in progress: incoming ones wait on [acceptPairing] or [declinePairing]. */
    val pairing: StateFlow<PairingRequest?> = _pairing.asStateFlow()

    private val _paired = MutableStateFlow<List<PairedDevice>>(emptyList())
    val paired: StateFlow<List<PairedDevice>> = _paired.asStateFlow()

    private val _available = MutableStateFlow(false)
    /** False where there is no secure storage for keys: Connect is off and its settings are hidden. */
    val available: StateFlow<Boolean> = _available.asStateFlow()

    private val _enabled = MutableStateFlow(false)
    /** Whether this device listens and can be found. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name.asStateFlow()

    /** The device the music is on, while this one is its remote; null while it plays here. */
    private val _speakerPeer = MutableStateFlow<String?>(null)
    val speakerPeer: StateFlow<String?> = _speakerPeer.asStateFlow()

    private val _speakerVolume = MutableStateFlow<Float?>(null)
    /** That device's volume, 0..1, while it is the speaker. */
    val speakerVolume: StateFlow<Float?> = _speakerVolume.asStateFlow()

    private lateinit var app: Context
    private var store: ConnectStore? = null
    private var isTv = false

    // Logged rather than thrown: nothing Connect does is worth the app.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.w(TAG, "connect: ${e.message}", e) },
    )
    private val main = Handler(Looper.getMainLooper())

    private var server: EmbeddedServer<*, *>? = null
    private var port = 0
    private var nsdListener: NsdManager.RegistrationListener? = null
    private val links = ConcurrentHashMap<String, ConnectLink>()
    private var pairingDecision: CompletableDeferred<Boolean>? = null
    private val dialling = ConcurrentHashMap<String, Job>()

    /** elapsedRealtime something last played on either side of each dialled link. */
    private val busyAt = ConcurrentHashMap<String, Long>()

    private var speaker: PeerSpeaker? = null

    /**
     * The dialler's client. CIO rather than the app's OkHttp because the
     * manifest refuses cleartext and OkHttp honours that for ws:// too. Nothing
     * here needs TLS: every frame after the handshake is sealed with the
     * pairing key (AES-GCM), and the handshake carries only public values.
     */
    private val client by lazy {
        HttpClient(ClientCIO) {
            engine { endpoint.connectTimeout = 5_000 }
            install(ClientWebSockets) { pingIntervalMillis = 15_000 }
        }
    }

    /** Off the main thread: opening the encrypted store is slow. */
    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        isTv = ConnectStore.isTv(app)
        store = ConnectStore.open(app)
        val s = store
        if (s == null) {
            Log.w(TAG, "no secure storage for pairing keys; Connect stays off")
            return
        }
        _available.value = true
        _name.value = s.customName ?: ConnectStore.systemName(app)
        _paired.value = s.paired()
        if (s.enabled) start()
    }

    // ---- Settings ---------------------------------------------------------------

    fun setEnabled(on: Boolean) {
        val s = store ?: return
        s.enabled = on
        if (on) start() else stop()
    }

    fun rename(name: String?) {
        val s = store ?: return
        s.customName = name
        _name.value = s.customName ?: ConnectStore.systemName(app)
        links.values.forEach { it.send(DeviceInfo(_name.value)) }
        // The advertised name follows: other devices list this one by it before pairing.
        if (_enabled.value) {
            unregisterNsd()
            registerNsd()
        }
    }

    fun forget(id: String) {
        val s = store ?: return
        s.forget(id)
        _paired.value = s.paired()
        links[id]?.let { link -> scope.launch { link.close("forgotten") } }
    }

    fun acceptPairing() = decidePairing(true)

    fun declinePairing() = decidePairing(false)

    /** The dialler giving up on a pairing it started. */
    fun cancelPairing() {
        dialling.values.forEach { it.cancel() }
        _pairing.value = null
    }

    private fun decidePairing(accept: Boolean) {
        pairingDecision?.complete(accept)
    }

    // ---- The speaker: this device driving another ------------------------------------

    /** Built by the playback service alongside the Cast and watch speakers. */
    fun createSpeaker(
        localPlayer: () -> ExoPlayer?,
        onChanged: () -> Unit,
    ): RemoteSpeaker = PeerSpeaker(
        localPlayer = localPlayer,
        send = { peer, message -> links[peer]?.send(message) == true },
        notPortable = { peer ->
            val name = _peers.value.firstOrNull { it.id == peer }?.name ?: "Laya"
            toast(app.getString(R.string.connect_track_not_portable, name))
        },
        onChanged = {
            val active = speaker?.takeIf { it.active }
            _speakerPeer.value = active?.peerId
            _speakerVolume.value = active?.let { it.deviceVolume / 100f }
            onChanged()
        },
    ).also { speaker = it }

    fun releaseSpeaker() {
        speaker?.takeIf { it.active }?.stop(resumeHere = false)
        speaker = null
        _speakerPeer.value = null
        _speakerVolume.value = null
    }

    /**
     * The output drawer's row for another device. Main thread. A linked one
     * becomes the speaker; a found one is dialled first (paired, or paired now).
     */
    fun selectPeer(id: String) {
        if (links[id] == null) {
            val found = _nearby.value.firstOrNull { it.id == id } ?: return
            dial(found, pairing = !found.paired, thenPlay = true)
            return
        }
        if (speaker?.peerId == id && speaker?.active == true) return
        // One speaker at a time: a receiver lets go first, and the other
        // device picks the queue up from where this one's player is.
        if (CastController.state.value.casting) CastController.disconnect(resumeHere = false)
        if (WearBridge.watchOutput.value.active) WearBridge.leaveWatchOutput()
        val s = speaker
        if (s == null) {
            // The playback service isn't up (nothing has played yet): wake it
            // and try again once its speaker exists.
            withController { main.post { speaker?.start(id) } }
            return
        }
        s.start(id)
    }

    /**
     * Another device playing music of its own while this one is idle: this one
     * becomes its remote by itself, showing its track and queue, with nothing
     * sent to it. A moment late, so the queue that follows the report has
     * arrived too. Never on a TV: it is a speaker, not anyone's remote.
     */
    private fun followPeerSoon(id: String) {
        if (isTv) return
        main.postDelayed({ followPeer(id) }, FOLLOW_DELAY_MS)
    }

    private fun followPeer(id: String) {
        val peer = _peers.value.firstOrNull { it.id == id } ?: return
        val state = peer.state?.takeIf { it.active && it.playing } ?: return
        if (speaker?.active == true) return
        if (CastController.state.value.casting || WearBridge.watchOutput.value.active) return
        if (ListenTogether.state.value.inParty) return
        val s = speaker
        if (s == null) {
            // Nothing has played here yet: wake the playback service, and
            // follow once its speaker exists, if the other device still plays.
            withController {
                main.post {
                    val now = _peers.value.firstOrNull { it.id == id }
                    val st = now?.state?.takeIf { it.active && it.playing } ?: return@post
                    if (speaker?.active != true) speaker?.attach(id, st, now.queue)
                }
            }
            return
        }
        s.attach(id, state, peer.queue)
    }

    /** Take the music back from the other device onto this one. */
    fun leavePeer(resumeHere: Boolean = true) {
        speaker?.takeIf { it.active }?.stop(resumeHere)
    }

    fun setPeerVolume(fraction: Float) {
        speaker?.takeIf { it.active }?.setVolume(fraction)
    }

    // ---- Discovery and dialling -------------------------------------------------------

    private var discovery: NsdManager.DiscoveryListener? = null
    private val stopDiscovery = Runnable { stopDiscovering() }
    private val resolveQueue = Channel<NsdServiceInfo>(Channel.UNLIMITED)
    private var resolver: Job? = null

    /** The output drawer opening: browse the network for a while. Main thread. */
    fun discover() {
        if (!::app.isInitialized || store == null) return
        main.removeCallbacks(stopDiscovery)
        main.postDelayed(stopDiscovery, DISCOVER_MS)
        if (discovery != null) return
        val nsd = app.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        // A fresh browse: what was found last time may have moved or gone.
        _nearby.value = emptyList()
        if (resolver == null) resolver = scope.launch { for (info in resolveQueue) resolve(nsd, info) }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                resolveQueue.trySend(info)
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                main.post { _nearby.update { list -> list.filterNot { it.name == info.serviceName } } }
            }

            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "mDNS browse failed: $errorCode")
                main.post { if (discovery === this) discovery = null }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        discovery = listener
        runCatching { nsd.discoverServices(ConnectProtocol.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { discovery = null; Log.w(TAG, "mDNS browse: ${it.message}") }
    }

    private fun stopDiscovering() {
        val listener = discovery ?: return
        discovery = null
        val nsd = app.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        runCatching { nsd.stopServiceDiscovery(listener) }
    }

    /** One at a time: before API 34 a second resolve while one runs fails outright. */
    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, info: NsdServiceInfo) {
        val resolved = withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine<NsdServiceInfo?> { cont ->
                runCatching {
                    nsd.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            if (cont.isActive) cont.resume(info)
                        }

                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        } ?: return
        val attrs = resolved.attributes
        val id = attrs["id"]?.decodeToString() ?: return
        val s = store ?: return
        if (id == s.deviceId) return
        // ponytail: IPv4 only; an IPv6-only network needs the scoped address bracketed into the URL.
        val host = addressOf(resolved)?.hostAddress ?: return
        val found = Nearby(
            id = id,
            name = resolved.serviceName,
            platform = attrs["platform"]?.decodeToString() ?: "android",
            form = attrs["form"]?.decodeToString() ?: "phone",
            host = host,
            port = resolved.port,
            paired = s.find(id) != null,
        )
        withContext(Dispatchers.Main) {
            _nearby.update { list -> list.filterNot { it.id == id } + found }
            if (found.paired && links[id] == null) dial(found, pairing = false, thenPlay = false)
        }
    }

    @Suppress("DEPRECATION")
    private fun addressOf(info: NsdServiceInfo): InetAddress? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            info.hostAddresses.firstOrNull { it is Inet4Address }
        } else {
            info.host?.takeIf { it is Inet4Address }
        }

    /** Main thread. [thenPlay]: the listener tapped it, so the music goes there once linked. */
    private fun dial(found: Nearby, pairing: Boolean, thenPlay: Boolean) {
        val s = store ?: return
        if (dialling[found.id]?.isActive == true) return
        dialling[found.id] = scope.launch {
            val result = runCatching {
                val ws = client.webSocketSession(host = found.host, port = found.port, path = ConnectProtocol.PATH)
                runCatching {
                    ConnectHandshake.dial(ws, identity(s), s, System::currentTimeMillis, pairing) { request ->
                        _pairing.value = request
                    }
                }.onFailure { ws.cancel() }.getOrThrow()
            }
            dialling.remove(found.id)
            val link = result.getOrElse { e ->
                Log.d(TAG, "dial ${found.name}: ${e.message}")
                if (thenPlay && e !is kotlinx.coroutines.CancellationException) {
                    toast(app.getString(R.string.connect_failed, found.name))
                }
                if ((e as? ConnectRefused)?.code == "unpaired") {
                    // It forgot this device: offered as new, and the stale key goes.
                    withContext(Dispatchers.Main) {
                        forget(found.id)
                        _nearby.update { list -> list.map { if (it.id == found.id) it.copy(paired = false) else it } }
                    }
                }
                return@launch
            }
            _paired.value = s.paired()
            runLink(link) { if (thenPlay) selectPeer(link.id) }
        }
    }

    // ---- Server ---------------------------------------------------------------------

    private fun start() {
        if (server != null) return
        _enabled.value = true
        scope.launch {
            // The default port only if nothing holds it — another Laya on
            // this device, say the installed build beside a dev one. CIO binds
            // in a coroutine of its own after start() returns, so a taken port
            // never reaches the runCatching below: it crashed the app instead
            // of falling back to a port of the system's choosing.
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
                                val s = store ?: return@webSocket
                                // A device scanning the network says hello and hangs up;
                                // a dropped link mid-handshake is not worth a stack trace.
                                runCatching {
                                    val link = ConnectHandshake.accept(this, identity(s), s, System::currentTimeMillis, ::askUser)
                                        ?: return@runCatching
                                    _paired.value = s.paired()
                                    runLink(link)
                                }.onFailure {
                                    if (it is kotlinx.coroutines.CancellationException) throw it
                                    Log.d(TAG, "session ended: ${it.message}")
                                }
                            }
                        }
                    }.also { it.start(wait = false) }
                }.onFailure { Log.w(TAG, "port $candidate: ${it.message}") }.getOrNull()
            }
            if (started == null) {
                _enabled.value = false
                return@launch
            }
            server = started
            port = started.engine.resolvedConnectors().firstOrNull()?.port ?: ConnectProtocol.DEFAULT_PORT
            Log.i(TAG, "listening on $port")
            withContext(Dispatchers.Main) { registerNsd() }
        }
    }

    /** Whether [port] can be listened on right now. */
    private fun portFree(port: Int): Boolean = runCatching {
        java.net.ServerSocket().use { it.bind(java.net.InetSocketAddress(port)) }
    }.isSuccess

    private fun stop() {
        _enabled.value = false
        unregisterNsd()
        // Links this device dialled stay: they're the listener's own doing, from the drawer.
        links.values.filterNot { it.dialled }.forEach { link -> scope.launch { link.close("off") } }
        val s = server
        server = null
        port = 0
        scope.launch { s?.stop(500, 1500) }
    }

    private fun registerNsd() {
        if (nsdListener != null || port == 0) return
        val nsd = app.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = _name.value.ifBlank { "Laya" }
            serviceType = ConnectProtocol.SERVICE_TYPE
            setPort(this@LanConnect.port)
            setAttribute("id", store?.deviceId)
            setAttribute("v", ConnectProtocol.VERSION.toString())
            setAttribute("platform", "android")
            setAttribute("form", form())
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                Log.i(TAG, "advertised as ${info.serviceName}")
            }

            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) {
                Log.w(TAG, "mDNS registration failed: $error")
                main.post { if (nsdListener === this) nsdListener = null }
            }

            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }
        nsdListener = listener
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { nsdListener = null; Log.w(TAG, "mDNS: ${it.message}") }
    }

    private fun unregisterNsd() {
        val listener = nsdListener ?: return
        nsdListener = null
        val nsd = app.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        runCatching { nsd.unregisterService(listener) }
    }

    /** The listener's half of pairing: one at a time, shown until answered or the handshake gives up. */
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

    // ---- One link -------------------------------------------------------------------

    /** Registers [link] and serves it until it ends, on the calling coroutine; [onRegistered] runs on main once it's kept. */
    private suspend fun runLink(link: ConnectLink, onRegistered: () -> Unit = {}) {
        val kept = withContext(Dispatchers.Main) { register(link).also { if (it) onRegistered() } }
        if (!kept) {
            link.close("duplicate")
            return
        }
        try {
            link.serve { message -> main.post { dispatch(link.id, message) } }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.d(TAG, "link ended: ${e.message}")
        } finally {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) {
                if (links.remove(link.id, link)) removePeer(link.id)
            }
        }
    }

    /**
     * Two devices that dial each other at once end up with two links. Both
     * keep the one the device with the smaller id dialled, so they agree
     * without saying anything. A later link from the same dialler replaces an
     * older one, which is a reconnection. Main thread.
     */
    private fun register(link: ConnectLink): Boolean {
        val me = store?.deviceId ?: return false
        val old = links[link.id]
        if (old != null && old !== link) {
            val oldDialler = if (old.dialled) me else old.id
            val newDialler = if (link.dialled) me else link.id
            if (oldDialler != newDialler && oldDialler < newDialler) return false
            links[link.id] = link
            scope.launch { old.close("replaced") }
        } else {
            links[link.id] = link
        }
        addPeer(link.peer)
        return true
    }

    // ---- Messages --------------------------------------------------------------------

    private fun addPeer(hello: Hello) {
        val name = store?.find(hello.id)?.name ?: hello.name
        _peers.update { list -> list.filterNot { it.id == hello.id } + Peer(hello.id, name, hello.platform, hello.form) }
        _nearby.update { list -> list.filterNot { it.id == hello.id } }
        busyAt[hello.id] = SystemClock.elapsedRealtime()
        // The other device reports its state only when it changes (or every
        // 15 s): asked now, so this one can follow what plays there at once.
        links[hello.id]?.send(Control("sync"))
        startPublishing()
    }

    private fun removePeer(id: String) {
        _peers.update { list -> list.filterNot { it.id == id } }
        busyAt.remove(id)
        if (speaker?.peerId == id && speaker?.active == true) speaker?.onPeerGone()
        if (_peers.value.isEmpty()) stopPublishing()
    }

    private fun updatePeer(id: String, change: (Peer) -> Peer) {
        _peers.update { list -> list.map { if (it.id == id) change(it) else it } }
    }

    private fun dispatch(from: String, message: ConnectMessage) {
        when (message) {
            is State -> {
                val before = _peers.value.firstOrNull { it.id == from }?.state
                updatePeer(from) { it.copy(state = message, stateAt = SystemClock.elapsedRealtime()) }
                speaker?.takeIf { it.peerId == from }?.onState(message)
                // Just found playing, or just started: follow it. Only on the
                // change, so taking the music back here isn't undone by the
                // other device's next report.
                val wasPlaying = before?.active == true && before.playing
                if (message.active && message.playing && !wasPlaying) followPeerSoon(from)
            }
            is Queue -> {
                updatePeer(from) { it.copy(queue = message) }
                speaker?.takeIf { it.peerId == from }?.onQueue(message)
            }
            is Load -> receiveLoad(from, message)
            is Control -> receiveControl(message)
            is Release -> {
                // The other device took the music back from this one.
                if (speaker?.peerId != from || speaker?.active != true) withController { it.pause() }
            }
            is DeviceInfo -> {
                store?.rename(from, message.name)
                _paired.value = store?.paired().orEmpty()
                updatePeer(from) { it.copy(name = message.name) }
            }
            is ConnectError -> speaker?.takeIf { it.peerId == from }?.onError(message)
            is Ping -> links[from]?.send(Pong(message.at))
            else -> Unit
        }
    }

    /** Another device handing its music to this one. */
    private fun receiveLoad(from: String, load: Load) {
        if (speaker?.active == true) speaker?.stop(resumeHere = false)
        if (CastController.state.value.casting) CastController.disconnect(resumeHere = false)
        if (WearBridge.watchOutput.value.active) WearBridge.leaveWatchOutput()
        val songs = load.tracks.map { it.toSong() }
        if (songs.isEmpty()) return
        val name = _peers.value.firstOrNull { it.id == from }?.name
        withController { c ->
            scope.launch(Dispatchers.Main) {
                c.repeatMode = Repeat.toPlayer(load.repeat)
                val index = load.index.coerceIn(songs.indices)
                // Handed back the song this device still holds (paused when it handed it over):
                // carry on in that stream rather than resolve, and upgrade, the same song again.
                val held = c.currentMediaItem?.mediaId == songs[index].videoId &&
                    c.playbackState != Player.STATE_IDLE && c.playerError == null
                if (!held) c.playSongs(songs, index)
                c.seekTo(c.currentMediaItemIndex, load.positionMs.coerceAtLeast(0L))
                if (load.playing) c.play() else c.pause()
                publishNow()
                if (name != null) toast(app.getString(R.string.connect_now_playing_here, name))
            }
        }
    }

    /** Another device acting as this one's remote. */
    private fun receiveControl(control: Control) {
        if (control.action == "volume") {
            control.volume?.let(::setLocalVolume)
            publishNow()
            return
        }
        if (control.action == "autoplay") {
            // Through the service, as this device's own toggle goes: it adds or
            // drops the suggested tracks along with the setting.
            val on = control.autoplay ?: return
            if (AppSettings.autoplay.value != on) withController { it.toggleAutoplay() }
            return
        }
        withController { c ->
            when (control.action) {
                "play" -> {
                    if (c.playbackState == Player.STATE_IDLE) c.prepare()
                    if (c.playbackState == Player.STATE_ENDED) c.seekTo(0L)
                    c.play()
                }
                "pause", "stop" -> c.pause()
                "seek" -> control.positionMs?.let { c.seekTo(it.coerceAtLeast(0L)) }
                "next" -> c.seekToNextMediaItem()
                "previous" -> c.seekToPrevious()
                "repeat" -> c.repeatMode = Repeat.toPlayer(control.repeat)
                "shuffle" -> control.shuffle?.let { on ->
                    if (QueueShuffle.enabled.value != on) c.toggleShuffle()
                }
                "jump" -> {
                    val wanted = control.index?.let { windowStart + it }
                    val at = when {
                        wanted != null && wanted in 0 until c.mediaItemCount &&
                            c.getMediaItemAt(wanted).mediaId == control.id -> wanted
                        else -> (0 until c.mediaItemCount).firstOrNull { c.getMediaItemAt(it).mediaId == control.id }
                    }
                    if (at != null) {
                        c.seekTo(at, 0L)
                        c.play()
                    }
                }
            }
            main.postDelayed(::publishNow, 150)
        }
    }

    // ---- Publishing this device's playback -------------------------------------------------

    private var controller: MediaController? = null
    private var connecting = false
    private val waiting = mutableListOf<(MediaController) -> Unit>()
    private var publisher: Job? = null
    private var lastSent: State? = null
    private var lastSentAt = 0L
    private var lastQueueIds: List<String>? = null

    /** Where the last [Queue] sent starts in the player's queue. */
    private var windowStart = 0

    /** The session's own controller, connecting (and so starting the service) if it has to. Main thread. */
    private fun withController(block: (MediaController) -> Unit) {
        controller?.takeIf { it.isConnected }?.let { return block(it) }
        waiting += block
        if (connecting) return
        connecting = true
        scope.launch(Dispatchers.Main) {
            val c = runCatching {
                MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java)))
                    .setApplicationLooper(Looper.getMainLooper())
                    .buildAsync()
                    .await()
            }.getOrNull()
            connecting = false
            controller = c
            c?.addListener(playerEvents)
            val pending = waiting.toList()
            waiting.clear()
            if (c != null) pending.forEach { it(c) }
        }
    }

    /**
     * Anything that moves the playhead other than time passing — a seek, a
     * track change, an automix or crossfade handing over to the next track
     * part-way in — is sent the moment it happens, so the other device's bar
     * jumps with this one's instead of a tick later.
     */
    private val playerEvents = object : Player.Listener {
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) = publishSoon()

        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) = publishSoon()
        override fun onIsPlayingChanged(isPlaying: Boolean) = publishSoon()
        override fun onPlaybackStateChanged(playbackState: Int) = publishSoon()
    }

    private var publishQueued = false

    /** Coalesces a burst of player events (a transition fires several) into one frame. */
    private fun publishSoon() {
        if (publishQueued || links.isEmpty()) return
        publishQueued = true
        main.postDelayed({
            publishQueued = false
            publish(force = true)
        }, 40)
    }

    private var autoplayWatch: Job? = null

    private fun startPublishing() {
        if (publisher?.isActive == true) return
        lastSent = null
        lastQueueIds = null
        withController { }
        publisher = scope.launch(Dispatchers.Main) {
            var tick = 0
            while (isActive) {
                // The playhead four times a second while playing, the queue
                // (which only changes on an event) once a second; both slower
                // while nothing plays here, since events publish at once.
                val playing = controller?.isPlaying == true
                publish(force = false, queue = !playing || tick++ % 4 == 0)
                closeIdleLinks(playing)
                delay(if (playing) PUBLISH_TICK_MS else IDLE_TICK_MS)
            }
        }
        autoplayWatch?.cancel()
        autoplayWatch = scope.launch(Dispatchers.Main) {
            // Changed here (the player, the notification, a setting): the other
            // device follows. The first value is where things stand, not a change.
            var first = true
            AppSettings.autoplay.collect { on ->
                if (first) {
                    first = false
                } else {
                    links.values.forEach { it.send(Control("autoplay", autoplay = on)) }
                }
            }
        }
    }

    private fun stopPublishing() {
        publisher?.cancel()
        publisher = null
        autoplayWatch?.cancel()
        autoplayWatch = null
        if (speaker?.active != true) {
            controller?.removeListener(playerEvents)
            controller?.release()
            controller = null
        }
    }

    /** Lets go of links this device dialled once neither side has played for [IDLE_MS]. Main thread. */
    private fun closeIdleLinks(playingHere: Boolean) {
        val now = SystemClock.elapsedRealtime()
        for (link in links.values) {
            if (!link.dialled) continue
            val peer = _peers.value.firstOrNull { it.id == link.id }
            val busy = playingHere ||
                (speaker?.active == true && speaker?.peerId == link.id) ||
                peer?.state?.let { it.active && it.playing } == true
            if (busy) {
                busyAt[link.id] = now
            } else if (now - (busyAt[link.id] ?: now) > IDLE_MS) {
                busyAt.remove(link.id)
                scope.launch { link.close("idle") }
            }
        }
    }

    private fun publishNow() = publish(force = true)

    private fun publish(force: Boolean, queue: Boolean = true) {
        val c = controller?.takeIf { it.isConnected } ?: return
        if (links.isEmpty()) return
        val remote = speaker?.active == true || CastController.state.value.casting || WearBridge.watchOutput.value.active
        val item = c.currentMediaItem
        val now = SystemClock.elapsedRealtime()
        val state = State(
            active = !remote && item != null,
            playing = !remote && c.playWhenReady && c.playbackState != Player.STATE_ENDED,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            ended = c.playbackState == Player.STATE_ENDED,
            track = item?.toSong()?.toConnect(),
            positionMs = c.currentPosition.coerceAtLeast(0L),
            durationMs = c.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L,
            volume = localVolume(),
            repeat = Repeat.fromPlayer(c.repeatMode),
            shuffle = QueueShuffle.enabled.value,
            rate = c.playbackParameters.speed,
        )
        val previous = lastSent
        val expected = previous?.let {
            if (it.playing && !it.buffering) it.positionMs + ((now - lastSentAt) * it.rate).toLong() else it.positionMs
        }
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

        // The queue, when its window moved or changed.
        if (!queue && !force) return
        val count = c.mediaItemCount
        val current = c.currentMediaItemIndex
        if (count == 0 || current < 0 || remote) {
            if (lastQueueIds != emptyList<String>() && !remote) {
                lastQueueIds = emptyList()
                links.values.forEach { it.send(Queue(emptyList(), 0)) }
            }
            return
        }
        val start = (current - ConnectProtocol.QUEUE_BEHIND).coerceAtLeast(0)
        val end = (current + ConnectProtocol.QUEUE_AHEAD).coerceAtMost(count - 1)
        val items = (start..end).map { c.getMediaItemAt(it) }
        val ids = items.map { it.mediaId } + "@${current - start}"
        if (ids != lastQueueIds || force) {
            lastQueueIds = ids
            windowStart = start
            val window = Queue(items.map { it.toSong().toConnect() }, current - start)
            links.values.forEach { it.send(window) }
        }
    }

    private fun localVolume(): Float {
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 1f
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    }

    private fun setLocalVolume(fraction: Float) {
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (fraction.coerceIn(0f, 1f) * max).let(Math::round), 0)
    }

    // ---- Helpers -------------------------------------------------------------------------

    private fun identity(s: ConnectStore) = ConnectIdentity(
        id = s.deviceId,
        name = _name.value,
        platform = "android",
        form = form(),
        app = BuildConfig.VERSION_NAME,
    )

    private fun form(): String = when {
        isTv -> "tv"
        app.resources.configuration.smallestScreenWidthDp >= 600 -> "tablet"
        else -> "phone"
    }

    internal fun toast(message: String) {
        main.post { Toast.makeText(app, message, Toast.LENGTH_SHORT).show() }
    }
}

/** Repeat modes on the wire, in Media3's terms. */
internal object Repeat {
    fun fromPlayer(mode: Int): String = when (mode) {
        Player.REPEAT_MODE_ALL -> "all"
        Player.REPEAT_MODE_ONE -> "one"
        else -> "off"
    }

    fun toPlayer(mode: String?): Int = when (mode) {
        "all" -> Player.REPEAT_MODE_ALL
        "one" -> Player.REPEAT_MODE_ONE
        else -> Player.REPEAT_MODE_OFF
    }
}
