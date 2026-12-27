package com.music.laya.connect

import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketExtension
import io.ktor.websocket.WebSocketSession
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Both halves of [ConnectHandshake] against each other, over an in-memory socket. */
class ConnectHandshakeTest {

    private class Keys : ConnectKeys {
        val devices = mutableMapOf<String, PairedDevice>()
        override fun keyOf(id: String) = devices[id]?.let { kotlin.io.encoding.Base64.decode(it.key) }
        override fun remember(device: PairedDevice) { devices[device.id] = device }
    }

    private class Pipe(
        override val coroutineContext: CoroutineContext,
        override val incoming: ReceiveChannel<Frame>,
        override val outgoing: SendChannel<Frame>,
    ) : WebSocketSession {
        override var masking = false
        override var maxFrameSize = Long.MAX_VALUE
        override val extensions: List<WebSocketExtension<*>> = emptyList()
        override suspend fun flush() = Unit
        @Deprecated("Use cancel() instead.", ReplaceWith("cancel()"))
        override fun terminate() = Unit
    }

    private val phone = ConnectIdentity("phone-1", "Phone", "android", "phone", "test")
    private val tv = ConnectIdentity("tv-1", "TV", "android", "tv", "test")

    /** The phone dials the TV; the TV's user answers [accept]. */
    private fun connect(
        phoneKeys: Keys,
        tvKeys: Keys,
        pairing: Boolean = true,
        accept: Boolean = true,
    ): Triple<Result<ConnectLink>, ConnectLink?, List<PairingRequest>> = runBlocking {
        val toTv = Channel<Frame>(Channel.UNLIMITED)
        val toPhone = Channel<Frame>(Channel.UNLIMITED)
        val shown = mutableListOf<PairingRequest>()
        val listener = async {
            ConnectHandshake.accept(Pipe(coroutineContext, toTv, toPhone), tv, tvKeys, now = { 1L }) { request ->
                shown += request
                accept
            }
        }
        val dialler = runCatching {
            ConnectHandshake.dial(Pipe(coroutineContext, toPhone, toTv), phone, phoneKeys, now = { 1L }, pairing) { request ->
                if (request != null) shown += request
            }
        }
        // A refused dialler hangs up, as a real socket would.
        if (dialler.isFailure) {
            toTv.close()
            toPhone.close()
        }
        val accepted = listener.await()
        if (dialler.isSuccess && accepted != null) {
            // The links carry sealed messages both ways.
            val got = CompletableDeferred<ConnectMessage>()
            val reader = launch { accepted.serve { if (!got.isCompleted) got.complete(it) } }
            val writer = launch { dialler.getOrThrow().serve { } }
            dialler.getOrThrow().send(Ping(42))
            assertEquals(Ping(42), withTimeout(5_000) { got.await() })
            reader.cancel()
            writer.cancel()
        }
        toTv.close()
        toPhone.close()
        Triple(dialler, accepted, shown)
    }

    @Test
    fun pairsOnceThenReconnectsWithoutAsking() {
        val phoneKeys = Keys()
        val tvKeys = Keys()
        val (dialled, accepted, shown) = connect(phoneKeys, tvKeys)
        assertTrue(dialled.isSuccess)
        assertNotNull(accepted)
        assertEquals("tv-1", dialled.getOrThrow().id)
        assertTrue(dialled.getOrThrow().dialled)
        assertEquals("phone-1", accepted.id)
        assertFalse(accepted.dialled)
        // Both screens showed the same code, the TV's as the one that decides.
        assertEquals(2, shown.size)
        assertEquals(shown[0].code, shown[1].code)
        assertEquals(1, shown.count { it.incoming })
        assertEquals(phoneKeys.devices["tv-1"]?.key, tvKeys.devices["phone-1"]?.key)

        val (again, acceptedAgain, shownAgain) = connect(phoneKeys, tvKeys, pairing = false)
        assertTrue(again.isSuccess)
        assertNotNull(acceptedAgain)
        assertTrue(shownAgain.isEmpty())
    }

    @Test
    fun declinedPairingKeepsNoKey() {
        val phoneKeys = Keys()
        val tvKeys = Keys()
        val (dialled, accepted, _) = connect(phoneKeys, tvKeys, accept = false)
        assertEquals("declined", (dialled.exceptionOrNull() as? ConnectRefused)?.code)
        assertNull(accepted)
        assertTrue(phoneKeys.devices.isEmpty())
        assertTrue(tvKeys.devices.isEmpty())
    }

    @Test
    fun aForgottenPairingIsRefused() {
        val phoneKeys = Keys()
        val tvKeys = Keys()
        connect(phoneKeys, tvKeys)
        tvKeys.devices.clear()
        val (dialled, accepted, shown) = connect(phoneKeys, tvKeys, pairing = false)
        assertEquals("unpaired", (dialled.exceptionOrNull() as? ConnectRefused)?.code)
        assertNull(accepted)
        assertTrue(shown.isEmpty())
    }
}
