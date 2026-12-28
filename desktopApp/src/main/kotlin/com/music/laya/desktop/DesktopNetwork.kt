package com.music.laya.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import com.music.laya.data.Http
import com.music.laya.data.NetworkRoutePolicy
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.channels.UnresolvedAddressException
import java.time.Duration
import javax.net.ssl.SSLException

/** Optional HTTP CONNECT endpoint for HTTPS traffic to YouTube and its media hosts. */
internal class YouTubeProxy(
    private val address: InetSocketAddress?,
    private val system: ProxySelector?,
    private val tunnel: () -> TunnelState = { TunnelState.Off },
) : ProxySelector(), NetworkRoutePolicy {
    // A proxy with no usable destination keeps clients from interpreting an empty list as DIRECT.
    private val blocked = InetSocketAddress("127.0.0.1", 0)

    private fun endpoint(): InetSocketAddress? = when (val current = tunnel()) {
        TunnelState.Off -> address
        is TunnelState.Connected -> current.address
        else -> blocked
    }

    private fun applies(uri: URI): Boolean {
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
        return domains.any { host == it || host.endsWith(".$it") }
    }

    /** True while [uri] has to go through the tunnel or the proxy, or wait for one. */
    fun routes(uri: URI): Boolean = applies(uri) && endpoint() != null

    private fun systemRoutes(uri: URI): List<Proxy> =
        system?.select(uri)?.takeIf { it.isNotEmpty() } ?: listOf(Proxy.NO_PROXY)

    override fun select(uri: URI): List<Proxy> {
        if (applies(uri)) endpoint()?.let { return listOf(Proxy(Proxy.Type.HTTP, it)) }
        return systemRoutes(uri)
    }

    // A pooled HTTP/2 connection can survive a proxy change. Reject it before sending a request.
    override fun permits(uri: URI, proxy: Proxy): Boolean {
        if (!applies(uri)) return true
        return when (val current = tunnel()) {
            // A pooled connection to the old helper may still exist during disconnect.
            // Accept only the proxy or system routes that have just been restored.
            TunnelState.Off -> if (address != null) {
                proxy.type() == Proxy.Type.HTTP && proxy.address() == address
            } else {
                proxy in systemRoutes(uri)
            }
            is TunnelState.Connected -> proxy.type() == Proxy.Type.HTTP && proxy.address() == current.address
            else -> false
        }
    }

    override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) {
        if (!applies(uri) || endpoint() == null) system?.connectFailed(uri, sa, ioe)
    }

    companion object {
        private val domains = listOf("youtube.com", "youtubei.googleapis.com", "googlevideo.com", "ytimg.com")

        /** Accept a hostname or bracketed IPv6 and a port. Credentials, paths and queries are never saved. */
        fun parse(input: String): InetSocketAddress? {
            val raw = input.trim()
            if (raw.isEmpty() || raw.length > 260) return null
            val uri = runCatching { URI("http://$raw") }.getOrNull() ?: return null
            if (uri.rawAuthority != raw) return null
            if (uri.rawUserInfo != null || uri.rawPath.isNotEmpty() || uri.rawQuery != null || uri.rawFragment != null) return null
            val host = uri.host?.removeSurrounding("[", "]") ?: return null
            if (uri.port !in 1..65535) return null
            return InetSocketAddress.createUnresolved(host, uri.port)
        }
    }
}

internal object DesktopNetwork {
    private const val REQUIRE_TUNNEL = "youtube_require_wireguard"
    private const val PROXY = "youtube_https_proxy"
    private val store = DesktopPersistence()
    val atStartup = store.string(PROXY)
    val configured get() = store.string(PROXY)
    private val system = ProxySelector.getDefault()

    val wireGuard = DesktopWireGuard(
        routeChanged = { Http.client.connectionPool.evictAll() },
        requiredAtStartup = store.boolean(REQUIRE_TUNNEL, false),
        saveRequired = { required ->
            store.saveBoolean(REQUIRE_TUNNEL, required)
            store.preferences.flush()
        },
    )

    private val selector = YouTubeProxy(YouTubeProxy.parse(atStartup), system) { wireGuard.status.value }

    /**
     * [url] for a system service to fetch by itself, such as Windows' media overlay. It knows neither the
     * tunnel nor the proxy, so a YouTube picture that has to use one is kept from it.
     */
    fun forSystem(url: String): String? =
        url.takeUnless { runCatching { selector.routes(URI(it)) }.getOrDefault(false) }

    /** Both shared OkHttp and the desktop's range reader capture their selector at construction. */
    fun install() {
        ProxySelector.setDefault(selector)
        Runtime.getRuntime().addShutdownHook(Thread({ wireGuard.shutdown() }, "Laya-WireGuard-shutdown"))
    }

    fun saveProxy(input: String): Boolean {
        if (input.isNotBlank() && YouTubeProxy.parse(input) == null) return false
        return runCatching {
            store.saveString(PROXY, input.trim())
            store.preferences.flush()
        }.isSuccess
    }

    /** The probe uses no account client, cookies, playback URLs, redirects, or response body. */
    suspend fun diagnose(input: String): String = runInterruptible(Dispatchers.IO) {
        val endpoint = YouTubeProxy.parse(input)
        require(input.isBlank() || endpoint != null)
        val selected = wireGuard.status.value
        val http = HttpClient.newBuilder().apply {
            connectTimeout(Duration.ofSeconds(4))
            followRedirects(HttpClient.Redirect.NEVER)
            proxy(YouTubeProxy(endpoint, system) { wireGuard.status.value })
        }.build()
        buildString {
            appendLine(when {
                selected is TunnelState.Connected -> "Route: WireGuard"
                selected != TunnelState.Off -> return@runInterruptible "WireGuard · OFFLINE"
                endpoint != null -> "Route: HTTP CONNECT"
                else -> "Route: system"
            })
            for (host in listOf("music.youtube.com", "www.youtube.com")) {
                val start = System.nanoTime()
                val request = HttpRequest.newBuilder(URI("https://$host/"))
                    .timeout(Duration.ofSeconds(6))
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .build()
                val result = try {
                    "HTTP " + http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
                } catch (e: IOException) {
                    diagnosticFailure(e)
                }
                val elapsedMs = (System.nanoTime() - start) / 1_000_000
                appendLine("$host  $result  ${elapsedMs}ms")
            }
        }.trimEnd()
    }
}

/** Only bounded categories may be shown or copied. Throwable messages can contain private network data. */
internal fun diagnosticFailure(error: Throwable): String = when (error) {
    is HttpTimeoutException -> "TIMEOUT"
    is UnknownHostException, is UnresolvedAddressException -> "DNS_ERROR"
    is SSLException -> "TLS_ERROR"
    is ConnectException -> if (error.cause is UnresolvedAddressException || error.cause is UnknownHostException) {
        "DNS_ERROR"
    } else {
        "CONNECT_ERROR"
    }
    else -> "NETWORK_ERROR"
}
