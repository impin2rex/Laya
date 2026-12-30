package com.music.laya.desktop

import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopWireGuardTest {
    private val video = URI("https://video.googlevideo.com/videoplayback")
    private val other = URI("https://example.com")
    private val peer = TunnelState.Connected(InetSocketAddress("127.0.0.1", 4321))

    @Test
    fun aCapturedSelectorFollowsTheTunnelAndBlocksStaleConnections() {
        var state: TunnelState = TunnelState.Off
        val saved = InetSocketAddress.createUnresolved("proxy.example", 8080)
        val selector = YouTubeProxy(saved, null) { state }
        val original = selector.select(video).single()
        assertEquals(saved, original.address())
        state = peer
        val active = selector.select(video).single()
        assertEquals(Proxy.Type.HTTP, active.type())
        assertEquals(peer.address, active.address())
        assertTrue(selector.permits(video, active))
        assertFalse(selector.permits(video, original))
        assertFalse(selector.permits(video, Proxy.NO_PROXY))
        assertEquals(Proxy.NO_PROXY, selector.select(other).single())
        listOf(TunnelState.Required, TunnelState.Starting, TunnelState.Failed, TunnelState.InvalidProfile).forEach {
            state = it
            val blocked = selector.select(video).single()
            assertEquals(0, (blocked.address() as InetSocketAddress).port)
            assertFalse(selector.permits(video, original))
            assertFalse(selector.permits(video, active))
            assertFalse(selector.permits(video, Proxy.NO_PROXY))
            assertTrue(selector.permits(other, Proxy.NO_PROXY))
        }
        state = TunnelState.Off
        assertEquals(original, selector.select(video).single())
        assertTrue(selector.permits(video, original))
        assertFalse(selector.permits(video, active))
        assertFalse(selector.permits(video, Proxy.NO_PROXY))
    }

    @Test
    fun aSystemServiceIsOnlyHandedWhatNeedsNoRouteOfItsOwn() {
        var state: TunnelState = TunnelState.Off
        val art = URI("https://i.ytimg.com/vi/x/hq720.jpg")
        val plain = YouTubeProxy(null, null) { state }
        assertFalse(plain.routes(art))
        assertTrue(YouTubeProxy(InetSocketAddress.createUnresolved("proxy.example", 8080), null).routes(art))
        listOf(peer, TunnelState.Starting, TunnelState.Failed).forEach {
            state = it
            assertTrue(plain.routes(art))
            assertFalse(plain.routes(other))
        }
    }

    @Test
    fun connectionsReturnedWhileTheTunnelStartedAreRetiredOnceItIsUp() = runBlocking {
        val changes = mutableListOf<TunnelState>()
        lateinit var tunnel: DesktopWireGuard
        tunnel = DesktopWireGuard(
            run = { _, publish -> publish(peer); awaitCancellation() },
            routeChanged = { synchronized(changes) { changes += tunnel.status.value } },
        )
        try {
            tunnel.connect(Path.of("profile"))
            withTimeout(5_000) {
                while (synchronized(changes) { changes.size } < 2) delay(5)
            }
            assertEquals(listOf(TunnelState.Starting, peer), synchronized(changes) { changes.toList() })
        } finally {
            tunnel.shutdown()
        }
    }

    @Test
    fun disconnectRestoresOnlyTheSystemRoutesWhenThereIsNoSavedProxy() {
        var state: TunnelState = peer
        val direct = YouTubeProxy(null, null) { state }
        val saved = InetSocketAddress.createUnresolved("system.example", 3128)
        val system = YouTubeProxy(null, ProxySelector.of(saved)) { state }
        val previous = system.select(video).single()
        state = TunnelState.Off
        assertFalse(direct.permits(video, previous))
        assertTrue(direct.permits(video, Proxy.NO_PROXY))
        assertFalse(system.permits(video, previous))
        assertFalse(system.permits(video, Proxy.NO_PROXY))
        assertTrue(system.permits(video, system.select(video).single()))
        assertTrue(system.permits(other, Proxy.NO_PROXY))
    }

    @Test
    fun acceptsOnlyBoundedLoopbackReplies() {
        assertEquals(peer, tunnelReply("READY 4321\n".byteInputStream()))
        assertEquals(TunnelState.InvalidProfile, tunnelReply("ERROR PROFILE\n".byteInputStream()))
        for (line in listOf("READY 0", "READY 65536", "READY 1:443", "READY 1 extra", "ERROR CONNECT", "s".repeat(4096))) {
            assertEquals(TunnelState.Failed, tunnelReply("$line\n".byteInputStream()))
        }
        assertEquals(TunnelState.Failed, tunnelReply("READY 42".byteInputStream()))
    }

    @Test
    fun replacingOrStoppingAProfileRetiresItsWorkerAndRejectsLateUpdates() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val closed = CompletableDeferred<Unit>()
        val tunnel = DesktopWireGuard(run = { file, publish ->
            if (file.toString() == "first") {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    publish(TunnelState.InvalidProfile)
                    closed.complete(Unit)
                }
            } else {
                closed.await()
                publish(peer)
                awaitCancellation()
            }
        })
        try {
            withTimeout(5_000) {
                tunnel.connect(Path.of("first"))
                started.await()
                tunnel.connect(Path.of("second"))
                tunnel.status.first { it == peer }
                tunnel.disconnect()
                assertEquals(TunnelState.Off, tunnel.status.value)
            }
        } finally {
            tunnel.shutdown()
        }
        assertEquals(TunnelState.Off, tunnel.status.value)
    }

    @Test
    fun replacingAWaitingWorkerCannotOverlapTheOriginalProcessCleanup() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val closing = CompletableDeferred<Unit>()
        val allowExit = CompletableDeferred<Unit>()
        val replacement = CompletableDeferred<String>()
        val tunnel = DesktopWireGuard(run = { file, _ ->
            if (file.toString() == "first") {
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        closing.complete(Unit)
                        allowExit.await()
                    }
                }
            } else {
                replacement.complete(file.toString())
                awaitCancellation()
            }
        })
        try {
            withTimeout(5_000) {
                tunnel.connect(Path.of("first"))
                started.await()
                tunnel.connect(Path.of("waiting"))
                closing.await()
                tunnel.connect(Path.of("last"))
                assertNull(withTimeoutOrNull(200) { replacement.await() })
                allowExit.complete(Unit)
                assertEquals("last", replacement.await())
            }
        } finally {
            allowExit.complete(Unit)
            tunnel.shutdown()
        }
        tunnel.connect(Path.of("after-shutdown"))
        assertEquals(TunnelState.Required, tunnel.status.value)
    }

    @Test
    fun restartBlocksBeforeAnyRequestUntilExplicitDisconnect() = runBlocking {
        var required = false
        fun launchSession() = DesktopWireGuard(
            run = { _, publish -> publish(peer); awaitCancellation() },
            requiredAtStartup = required,
            saveRequired = { required = it },
        )
        val first = launchSession()
        try {
            first.connect(Path.of("profile"))
            withTimeout(5_000) { first.status.first { it == peer } }
        } finally {
            first.shutdown()
        }
        assertTrue(required)
        val next = launchSession()
        try {
            val proxy = YouTubeProxy(null, null) { next.status.value }
            assertEquals(TunnelState.Required, next.status.value)
            assertFalse(proxy.permits(video, Proxy.NO_PROXY))
            assertTrue(proxy.permits(other, Proxy.NO_PROXY))
            next.disconnect()
            assertTrue(proxy.permits(video, Proxy.NO_PROXY))
        } finally {
            next.shutdown()
        }
        assertFalse(required)
        val last = launchSession()
        assertEquals(TunnelState.Off, last.status.value)
        last.shutdown()
    }

    @Test
    fun aFailedPreferenceWriteCannotStartTheHelperOrUnblockTraffic() {
        val tunnel = DesktopWireGuard(
            run = { _, _ -> error("Should not start") },
            saveRequired = { throw IOException() },
        )
        try {
            tunnel.connect(Path.of("profile"))
            assertEquals(TunnelState.Failed, tunnel.status.value)
            tunnel.disconnect()
            assertEquals(TunnelState.Failed, tunnel.status.value)
        } finally {
            tunnel.shutdown()
        }
    }

    @Test
    fun anUnexpectedExitDoesNotRestoreTheOrdinaryRoute() = runBlocking {
        val tunnel = DesktopWireGuard(run = { _, publish -> publish(peer) })
        try {
            tunnel.connect(Path.of("profile"))
            withTimeout(5_000) { tunnel.status.first { it == TunnelState.Failed } }
            assertFalse(YouTubeProxy(null, null) { tunnel.status.value }.permits(video, Proxy.NO_PROXY))
        } finally {
            tunnel.shutdown()
        }
    }

    @Test
    fun aBrokenPipePreservesProfileErrorsButCannotReportSuccess() {
        val closed = object : OutputStream() {
            override fun write(b: Int) = throw IOException()
        }
        val bytes = byteArrayOf(1, 2, 3)
        assertEquals(TunnelState.InvalidProfile, sendProfile(bytes, closed, "ERROR PROFILE\n".byteInputStream()))
        assertTrue(bytes.all { it == 0.toByte() })
        assertEquals(TunnelState.Failed, sendProfile(bytes, closed, "READY 4321\n".byteInputStream()))
        assertEquals(TunnelState.Failed, sendProfile(bytes, closed, "".byteInputStream()))
    }

    @Test
    fun helperIsReusedByContentAndAnAlteredCopyIsReplaced() {
        val directory = Files.createTempDirectory("laya-test-helper-")
        try {
            val binary = byteArrayOf(1, 2, 3)
            val first = installWireGuard(directory, binary)
            assertEquals(first, installWireGuard(directory, binary))
            Files.write(first, byteArrayOf(1, 2, 4))
            assertEquals(first, installWireGuard(directory, binary))
            assertTrue(Files.readAllBytes(first).contentEquals(binary))
            assertTrue(installWireGuard(directory, byteArrayOf(4, 5)) != first)
            assertEquals(2, directory.toFile().listFiles()!!.size)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun bundledEngineRejectsAnInvalidProfileWithoutNeedingAnInstalledVpn() = runBlocking {
        if (!wireGuardBundled) {
            assertEquals("network_connection", connectionTitleKey)
            assertNull(javaClass.getResource("/META-INF/laya-wireguard-NOTICES.txt"))
            return@runBlocking
        }
        assertEquals("network_connection_wireguard", connectionTitleKey)
        assertTrue(javaClass.getResource("/META-INF/laya-wireguard-NOTICES.txt") != null)
        val directory = Files.createTempDirectory("laya-test-engine-")
        val file = directory.resolve("invalid.conf")
        try {
            Files.writeString(file, "[Interface]\nPrivateKey = invalid\n")
            val states = mutableListOf<TunnelState>()
            withContext(Dispatchers.IO) { runWireGuard(file, directory) { states.add(it) } }
            assertEquals(listOf<TunnelState>(TunnelState.InvalidProfile), states)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
