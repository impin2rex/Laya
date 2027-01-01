package com.music.laya.connect

import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlin.io.encoding.Base64
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/** Who this device is on the wire. */
data class ConnectIdentity(
    val id: String,
    val name: String,
    val platform: String,
    val form: String,
    val app: String,
)

/** A device this one paired with, and the key the two of them share. */
@Serializable
data class PairedDevice(
    val id: String,
    val name: String,
    val platform: String,
    val form: String,
    /** Base64 of [ConnectCrypto.pairingKey]. */
    val key: String,
    val pairedAt: Long,
)

/** The pairing keys, kept by each platform in its own secure store. */
interface ConnectKeys {
    fun keyOf(id: String): ByteArray?
    fun remember(device: PairedDevice)
}

/** Another device pairing with this one; both screens show [code]. */
data class PairingRequest(
    val name: String,
    val platform: String,
    val form: String,
    val code: String,
    /** True on the listener, which accepts or declines; false on the dialler, which only shows the code. */
    val incoming: Boolean,
)

/** The other side said no: [code] is a [ConnectError.code], or "protocol". */
class ConnectRefused(val code: String) : Exception(code)

/**
 * One authenticated link to another Laya device, whichever side dialled.
 * Built only by [ConnectHandshake], so holding one means both sides proved
 * they hold the pairing key.
 */
class ConnectLink internal constructor(
    /** The other device, as it introduced itself. */
    val peer: Hello,
    /** Whether this device dialled: the one that keeps a link when two cross. */
    val dialled: Boolean,
    private val ws: WebSocketSession,
    private val channel: ConnectCrypto.Channel,
) {
    val id: String get() = peer.id
    private val outbox = Channel<ConnectMessage>(Channel.UNLIMITED)

    /** Queued; false once the link has ended. */
    fun send(message: ConnectMessage): Boolean = outbox.trySend(message).isSuccess

    suspend fun close(reason: String) {
        outbox.close()
        runCatching { ws.close(CloseReason(CloseReason.Codes.NORMAL, reason)) }
    }

    /** Runs until the socket ends, handing every message that opens to [onMessage]. */
    suspend fun serve(onMessage: suspend (ConnectMessage) -> Unit) = coroutineScope {
        val writer = launch {
            for (message in outbox) {
                val sealed = channel.seal(ConnectProtocol.encode(message).encodeToByteArray())
                runCatching { ws.send(Frame.Binary(true, sealed)) }.onFailure { return@launch }
            }
        }
        try {
            for (frame in ws.incoming) {
                if (frame !is Frame.Binary) continue
                // A frame this key doesn't open is a peer that no longer has it.
                val plain = channel.open(frame.readBytes()) ?: break
                ConnectProtocol.decode(plain.decodeToString())?.let { onMessage(it) }
            }
        } finally {
            outbox.close()
            writer.cancel()
        }
    }
}

/** Both halves of the handshake. See [ConnectProtocol] for the wire. */
object ConnectHandshake {
    /** How long one handshake frame may take, pairing's wait for the listener aside. */
    private const val STEP_MS = 10_000L

    /** How long the listener's user has to compare the codes. */
    const val PAIRING_MS = 90_000L

    /**
     * The listener's half. [ask] shows the code and answers whether the user
     * accepted; it is only called for a device this one has no key for.
     * Null (and the socket closed) when the dialler isn't let in.
     */
    suspend fun accept(
        ws: WebSocketSession,
        me: ConnectIdentity,
        keys: ConnectKeys,
        now: () -> Long,
        ask: suspend (PairingRequest) -> Boolean,
    ): ConnectLink? = try {
        acceptOrThrow(ws, me, keys, now, ask)
    } catch (_: TimeoutCancellationException) {
        ws.refuse(null, "timeout")
    } catch (_: ClosedReceiveChannelException) {
        // A dialler that hung up mid-handshake: a scan, or a pairing it gave up on.
        null
    }

    private suspend fun acceptOrThrow(
        ws: WebSocketSession,
        me: ConnectIdentity,
        keys: ConnectKeys,
        now: () -> Long,
        ask: suspend (PairingRequest) -> Boolean,
    ): ConnectLink? {
        val hello = ws.receiveText() as? Hello ?: return ws.refuse(null, "hello")
        if (hello.v != ConnectProtocol.VERSION) {
            return ws.refuse(ConnectError("version", "Laya speaks Connect v${ConnectProtocol.VERSION}"), "version")
        }
        val clientNonce = Base64.decode(hello.nonce)
        val serverNonce = ConnectCrypto.nonce()
        val known = keys.keyOf(hello.id)
        ws.sendText(me.hello(serverNonce, known = known != null))

        // A paired dialler opens with its sealed Ready, which proves it holds
        // the key; a new one opens with a PairOffer, and says Ready (sealed)
        // only after this side's user accepted and this side said it first.
        return when (val next = withTimeout(STEP_MS) { ws.incoming.receive() }) {
            is Frame.Binary -> {
                val key = known ?: return ws.refuse(ConnectError("unpaired"), "unpaired")
                val channel = listenerChannel(key, clientNonce, serverNonce)
                channel.open(next.readBytes())?.let { ConnectProtocol.decode(it.decodeToString()) } as? Ready
                    // The dialler's key isn't ours any more (it forgot us, or we it).
                    ?: return ws.refuse(ConnectError("unpaired"), "unpaired")
                ws.sendSealed(channel, Ready(me.name))
                ConnectLink(hello, dialled = false, ws, channel)
            }
            is Frame.Text -> {
                val offer = ConnectProtocol.decode(next.readText()) as? PairOffer ?: return ws.refuse(null, "pair")
                val own = ConnectCrypto.generateKeyPair()
                val ownPub = own.publicRaw
                val clientPub = Base64.decode(offer.pub)
                val shared = runCatching { ConnectCrypto.agree(own, clientPub) }.getOrNull()
                    ?: return ws.refuse(null, "key")
                ws.sendText(PairOffer(Base64.encode(ownPub)))
                val transcript = ConnectCrypto.transcript(hello.id, me.id, clientNonce, serverNonce, clientPub, ownPub)
                val request = PairingRequest(hello.name, hello.platform, hello.form, ConnectCrypto.pairingCode(shared, transcript), incoming = true)
                val accepted = withTimeoutOrNull(PAIRING_MS) { ask(request) } == true
                if (!accepted) return ws.refuse(ConnectError("declined"), "declined")
                val key = ConnectCrypto.pairingKey(shared, transcript)
                val channel = listenerChannel(key, clientNonce, serverNonce)
                ws.sendSealed(channel, Ready(me.name))
                // The dialler answers with its own sealed Ready once it has the key.
                val ready = (withTimeout(STEP_MS) { ws.incoming.receive() } as? Frame.Binary)
                    ?.let { channel.open(it.readBytes()) }
                    ?.let { ConnectProtocol.decode(it.decodeToString()) } as? Ready
                    ?: return ws.refuse(null, "ready")
                keys.remember(hello.paired(key, now()))
                ConnectLink(hello, dialled = false, ws, channel)
            }
            else -> ws.refuse(null, "hello")
        }
    }

    /**
     * The dialler's half. [pairing] allows pairing a device this one has no
     * key for; [showCode] is told the code to show while the listener's user
     * compares it, then null. Throws [ConnectRefused] when not let in.
     */
    suspend fun dial(
        ws: WebSocketSession,
        me: ConnectIdentity,
        keys: ConnectKeys,
        now: () -> Long,
        pairing: Boolean,
        showCode: (PairingRequest?) -> Unit,
    ): ConnectLink = try {
        dialOrThrow(ws, me, keys, now, pairing, showCode)
    } catch (_: TimeoutCancellationException) {
        throw ConnectRefused("timeout")
    } catch (_: ClosedReceiveChannelException) {
        throw ConnectRefused("gone")
    }

    private suspend fun dialOrThrow(
        ws: WebSocketSession,
        me: ConnectIdentity,
        keys: ConnectKeys,
        now: () -> Long,
        pairing: Boolean,
        showCode: (PairingRequest?) -> Unit,
    ): ConnectLink {
        val clientNonce = ConnectCrypto.nonce()
        ws.sendText(me.hello(clientNonce, known = null))
        val peer = when (val reply = ws.receiveText()) {
            is Hello -> reply
            is ConnectError -> throw ConnectRefused(reply.code)
            else -> throw ConnectRefused("protocol")
        }
        if (peer.v != ConnectProtocol.VERSION) throw ConnectRefused("version")
        val serverNonce = Base64.decode(peer.nonce)

        val known = keys.keyOf(peer.id)
        if (known != null && peer.known == true) {
            val channel = diallerChannel(known, clientNonce, serverNonce)
            ws.sendSealed(channel, Ready(me.name))
            expectReady(ws, channel)
            return ConnectLink(peer, dialled = true, ws, channel)
        }
        if (!pairing) throw ConnectRefused("unpaired")

        val own = ConnectCrypto.generateKeyPair()
        val ownPub = own.publicRaw
        ws.sendText(PairOffer(Base64.encode(ownPub)))
        val offer = when (val reply = ws.receiveText()) {
            is PairOffer -> reply
            is ConnectError -> throw ConnectRefused(reply.code)
            else -> throw ConnectRefused("protocol")
        }
        val serverPub = Base64.decode(offer.pub)
        val shared = runCatching { ConnectCrypto.agree(own, serverPub) }.getOrNull()
            ?: throw ConnectRefused("protocol")
        val transcript = ConnectCrypto.transcript(me.id, peer.id, clientNonce, serverNonce, ownPub, serverPub)
        val key = ConnectCrypto.pairingKey(shared, transcript)
        val channel = diallerChannel(key, clientNonce, serverNonce)
        showCode(PairingRequest(peer.name, peer.platform, peer.form, ConnectCrypto.pairingCode(shared, transcript), incoming = false))
        try {
            withTimeout(PAIRING_MS + STEP_MS) { expectReady(ws, channel) }
        } finally {
            showCode(null)
        }
        keys.remember(peer.paired(key, now()))
        ws.sendSealed(channel, Ready(me.name))
        return ConnectLink(peer, dialled = true, ws, channel)
    }

    private fun listenerChannel(key: ByteArray, clientNonce: ByteArray, serverNonce: ByteArray): ConnectCrypto.Channel {
        val (c2s, s2c) = ConnectCrypto.sessionKeys(key, clientNonce, serverNonce)
        return ConnectCrypto.Channel(sendKey = s2c, receiveKey = c2s)
    }

    private fun diallerChannel(key: ByteArray, clientNonce: ByteArray, serverNonce: ByteArray): ConnectCrypto.Channel {
        val (c2s, s2c) = ConnectCrypto.sessionKeys(key, clientNonce, serverNonce)
        return ConnectCrypto.Channel(sendKey = c2s, receiveKey = s2c)
    }

    /** The listener's sealed Ready, or its refusal as text. */
    private suspend fun expectReady(ws: WebSocketSession, channel: ConnectCrypto.Channel) {
        when (val frame = ws.incoming.receive()) {
            is Frame.Binary -> {
                val message = channel.open(frame.readBytes())?.let { ConnectProtocol.decode(it.decodeToString()) }
                if (message !is Ready) throw ConnectRefused("unpaired")
            }
            is Frame.Text -> throw ConnectRefused((ConnectProtocol.decode(frame.readText()) as? ConnectError)?.code ?: "protocol")
            else -> throw ConnectRefused("protocol")
        }
    }

    private fun ConnectIdentity.hello(nonce: ByteArray, known: Boolean?) = Hello(
        id = id,
        name = name,
        platform = platform,
        form = form,
        app = app,
        nonce = Base64.encode(nonce),
        known = known,
    )

    private fun Hello.paired(key: ByteArray, at: Long) = PairedDevice(id, name, platform, form, Base64.encode(key), at)

    private suspend fun WebSocketSession.receiveText(): ConnectMessage? =
        (withTimeout(STEP_MS) { incoming.receive() } as? Frame.Text)?.let { ConnectProtocol.decode(it.readText()) }

    private suspend fun WebSocketSession.sendText(message: ConnectMessage) =
        send(Frame.Text(ConnectProtocol.encode(message)))

    private suspend fun WebSocketSession.sendSealed(channel: ConnectCrypto.Channel, message: ConnectMessage) =
        send(Frame.Binary(true, channel.seal(ConnectProtocol.encode(message).encodeToByteArray())))

    /** Says why when there is something to say, closes, and answers null. */
    private suspend fun WebSocketSession.refuse(error: ConnectError?, reason: String): ConnectLink? {
        if (error != null) runCatching { sendText(error) }
        runCatching { close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, reason)) }
        return null
    }
}
