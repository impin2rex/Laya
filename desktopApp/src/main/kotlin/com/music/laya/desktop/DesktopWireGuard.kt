package com.music.laya.desktop

import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

private val helperResource = if (DesktopPlatform.isWindows) "/native/laya-wireguard.exe" else "/native/laya-wireguard"
internal val wireGuardBundled = DesktopWireGuard::class.java.getResource(helperResource) != null

internal sealed interface TunnelState {
    data object Off : TunnelState
    data object Required : TunnelState
    data object Starting : TunnelState
    data class Connected(val address: InetSocketAddress) : TunnelState
    data object InvalidProfile : TunnelState
    data object Failed : TunnelState
}

/** The tunnel belongs to the desktop session. Closing its settings dialog leaves playback connected. */
internal class DesktopWireGuard(
    private val run: suspend (Path, (TunnelState) -> Unit) -> Unit = { profile, publish -> runWireGuard(profile, helperDirectory(), publish) },
    private val routeChanged: () -> Unit = {},
    requiredAtStartup: Boolean = false,
    private val saveRequired: (Boolean) -> Unit = {},
) {
    private val session = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + session)
    private val lifecycle = Mutex()
    private val state = MutableStateFlow<TunnelState>(if (requiredAtStartup) TunnelState.Required else TunnelState.Off)
    val status = state.asStateFlow()
    private var generation = 0L
    private var worker: Job? = null

    @Synchronized
    fun connect(profile: Path) {
        if (!session.isActive) return
        val request = ++generation
        state.value = TunnelState.Starting
        worker?.cancel()
        // Commit the requirement before starting the helper, even for a profile that later fails.
        if (!persistRequirement(true)) return
        worker = scope.launch {
            // Joining only the last request loses the original child when a waiting
            // replacement is itself cancelled. Hold this lock through process cleanup.
            lifecycle.withLock {
                currentCoroutineContext().ensureActive()
                try {
                    routeChanged()
                    run(profile) { update ->
                        publish(request, update)
                        // A request under way at the start may have put its direct connection back since.
                        if (update is TunnelState.Connected) routeChanged()
                    }
                    if (status.value is TunnelState.Connected || status.value == TunnelState.Starting) {
                        publish(request, TunnelState.Failed)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // File names, endpoints, keys and native diagnostics never enter UI or application logs.
                    publish(request, TunnelState.Failed)
                } finally {
                    // Retire idle connections through the old local listener on exit as well.
                    runCatching { routeChanged() }
                }
            }
        }
    }

    @Synchronized
    private fun publish(request: Long, update: TunnelState) {
        if (generation == request) state.value = update
    }

    private fun persistRequirement(required: Boolean): Boolean = try {
        saveRequired(required)
        true
    } catch (_: Exception) {
        state.value = TunnelState.Failed
        false
    }

    @Synchronized
    fun disconnect() {
        if (!session.isActive) return
        generation++
        worker?.cancel()
        if (persistRequirement(false)) state.value = TunnelState.Off
    }

    fun shutdown() {
        synchronized(this) {
            // Only an explicit Disconnect may restore the previous route.
            generation++
            if (state.value != TunnelState.Off) state.value = TunnelState.Required
            session.cancel()
        }
        runBlocking { withTimeoutOrNull(3_000) { session.join() } }
    }
}

private const val MAX_PROFILE = 65_536

/** A single bounded status line. Never treat an arbitrary endpoint as the bundled transport. */
internal fun tunnelReply(input: InputStream): TunnelState {
    val line = StringBuilder()
    while (line.length < 24) {
        val ch = input.read()
        if (ch == 10) {
            val text = line.toString()
            if (text == "ERROR PROFILE") return TunnelState.InvalidProfile
            if (!text.startsWith("READY ")) return TunnelState.Failed
            val port = text.substringAfter(' ').toIntOrNull()?.takeIf { it in 1..65535 } ?: return TunnelState.Failed
            return TunnelState.Connected(InetSocketAddress("127.0.0.1", port))
        }
        if (ch !in 32..126) return TunnelState.Failed
        line.append(ch.toChar())
    }
    return TunnelState.Failed
}

private fun readProfile(path: Path): ByteArray? = try {
    if (Files.isRegularFile(path) && Files.size(path) in 1L..MAX_PROFILE.toLong()) {
        Files.newInputStream(path).use { it.readNBytes(MAX_PROFILE + 1) }
            .also { if (it.size > MAX_PROFILE) it.fill(0) }
            .takeIf { it.size in 1..MAX_PROFILE }
    } else null
} catch (_: IOException) {
    null
}

private fun helperDirectory(): Path {
    val home = Path.of(System.getProperty("user.home"))
    val base = when {
        DesktopPlatform.isWindows -> System.getenv("LOCALAPPDATA")?.takeIf(String::isNotBlank)?.let { Path.of(it) }
            ?: home.resolve("AppData/Local")
        DesktopPlatform.isMac -> home.resolve("Library/Application Support")
        else -> System.getenv("XDG_DATA_HOME")?.takeIf(String::isNotBlank)?.let { Path.of(it) }
            ?: home.resolve(".local/share")
    }
    return base.resolve("laya/wireguard")
}

/** Only the bundled executable is cached. Check the bytes again before trusting an existing file. */
internal fun installWireGuard(directory: Path, binary: ByteArray): Path {
    val digest = MessageDigest.getInstance("SHA-256").digest(binary)
    val suffix = if (DesktopPlatform.isWindows) ".exe" else ""
    val target = directory.resolve("laya-wireguard-${HexFormat.of().formatHex(digest)}$suffix")
    if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && Files.isExecutable(target) &&
        Files.size(target) == binary.size.toLong() && Files.readAllBytes(target).contentEquals(binary)
    ) return target

    Files.createDirectories(directory)
    val staging = Files.createTempFile(directory, "install-", ".part")
    try {
        Files.write(staging, binary)
        check(DesktopPlatform.isWindows || staging.toFile().setExecutable(true, true))
        return Files.move(staging, target, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        Files.deleteIfExists(staging)
    }
}

internal fun sendProfile(bytes: ByteArray, output: OutputStream, reply: InputStream): TunnelState {
    // Leave stdin open. EOF ends the tunnel after a JVM crash.
    try {
        DataOutputStream(output).apply {
            writeInt(bytes.size)
            write(bytes)
            flush()
        }
    } catch (_: IOException) {
        // A profile rejection can reach stdout just before the helper closes its input pipe.
        return if (tunnelReply(reply) == TunnelState.InvalidProfile) TunnelState.InvalidProfile else TunnelState.Failed
    } finally {
        bytes.fill(0)
    }
    return tunnelReply(reply)
}

internal suspend fun runWireGuard(profile: Path, directory: Path, publish: (TunnelState) -> Unit) {
    val binary = checkNotNull(DesktopWireGuard::class.java.getResourceAsStream(helperResource)).use { it.readBytes() }
    val executable = installWireGuard(directory, binary)
    currentCoroutineContext().ensureActive()
    val bytes = readProfile(profile) ?: return publish(TunnelState.InvalidProfile)
    val child = try {
        currentCoroutineContext().ensureActive()
        ProcessBuilder(executable.toAbsolutePath().toString())
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    } catch (failure: Exception) {
        bytes.fill(0)
        throw failure
    }
    try {
        val ready = coroutineScope {
            val reply = async(Dispatchers.IO) {
                sendProfile(bytes, child.outputStream, child.inputStream)
            }
            try {
                withTimeoutOrNull(20_000) { reply.await() } ?: TunnelState.Failed
            } finally {
                // A blocked pipe read does not respond to coroutine cancellation.
                if (!reply.isCompleted) child.destroyForcibly()
            }
        }
        publish(ready)
        if (ready is TunnelState.Connected) runInterruptible { child.waitFor() }
    } finally {
        bytes.fill(0)
        runCatching { child.outputStream.close() }
        if (!child.waitFor(1, TimeUnit.SECONDS)) {
            child.destroyForcibly()
            child.waitFor(1, TimeUnit.SECONDS)
        }
        child.inputStream.close()
    }
}
