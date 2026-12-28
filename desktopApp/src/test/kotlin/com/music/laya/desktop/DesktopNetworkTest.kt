package com.music.laya.desktop

import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.net.http.HttpTimeoutException
import java.nio.channels.UnresolvedAddressException
import javax.net.ssl.SSLHandshakeException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopNetworkTest {
    private val address = InetSocketAddress.createUnresolved("proxy.example", 8080)

    @Test
    fun parsingDoesNotContactTheProxy() {
        assertEquals(address, YouTubeProxy.parse(" proxy.example:8080 "))
        val v6 = assertNotNull(YouTubeProxy.parse("[::1]:65535"))
        assertEquals("::1", v6.hostString)
        assertTrue(v6.isUnresolved)
        assertEquals(65535, v6.port)
    }

    @Test
    fun onlyABareEndpointCanBeStored() {
        listOf(
            "", "example", "proxy:0", "proxy:65536", "proxy:port", "bad host:8080",
            "http://proxy:80", "proxy:80/path", "proxy:80?test", "proxy:80#test",
            "u:p@proxy:80", "@proxy:80", "proxy:80\nsecond:9090", "::1:8080",
        ).forEach { assertNull(YouTubeProxy.parse(it), it) }
    }

    @Test
    fun onlyYouTubeHttpsAndMediaUseTheSelectedRoute() {
        val selector = YouTubeProxy(address, system = null)
        listOf(
            "youtube.com", "Music.YouTube.Com", "www.youtube.com.", "r1.googlevideo.com",
            "i.ytimg.com", "youtubei.googleapis.com",
        ).forEach { host ->
            val route = selector.select(URI("https://$host/video")).single()
            assertEquals(Proxy.Type.HTTP, route.type())
            assertEquals(address, route.address())
        }
        listOf(
            "https://fakeyoutube.com", "https://youtube.com.example", "http://youtube.com",
            "https://localhost", "https://accounts.google.com", "https://example.com/?url=youtube.com",
        ).forEach { assertEquals(listOf(Proxy.NO_PROXY), selector.select(URI(it))) }
    }

    @Test
    fun unrelatedRequestsKeepTheirExistingSystemRouteAndFailureHandler() {
        val fallback = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("system.example", 3128))
        val failures = mutableListOf<URI>()
        val system = object : ProxySelector() {
            override fun select(uri: URI) = listOf(fallback)
            override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) {
                failures += uri
            }
        }
        val selector = YouTubeProxy(address, system)
        val unrelated = URI("https://example.com/")
        assertEquals(listOf(fallback), selector.select(unrelated))
        selector.connectFailed(unrelated, fallback.address(), IOException())
        selector.connectFailed(URI("https://youtube.com/"), address, IOException())
        assertEquals(listOf(unrelated), failures)
    }

    @Test
    fun pooledConnectionsAndSystemArtworkRespectTheChosenProxy() {
        val art = URI("https://i.ytimg.com/vi/x/hq720.jpg")
        val plain = YouTubeProxy(null, null)
        val configured = YouTubeProxy(address, null)
        val proxy = configured.select(art).single()
        assertTrue(configured.routes(art))
        assertTrue(configured.permits(art, proxy))
        assertFalse(configured.permits(art, Proxy.NO_PROXY))
        assertFalse(plain.routes(art))
        assertFalse(plain.permits(art, proxy))
        assertTrue(plain.permits(art, Proxy.NO_PROXY))
        assertTrue(configured.permits(URI("https://example.com"), Proxy.NO_PROXY))
    }

    @Test
    fun diagnosticsNeverCopyExceptionsOrNetworkAddresses() {
        val detail = "private-host.local/video?private=example"
        assertEquals("TIMEOUT", diagnosticFailure(HttpTimeoutException(detail)))
        assertEquals("DNS_ERROR", diagnosticFailure(UnknownHostException(detail)))
        assertEquals("DNS_ERROR", diagnosticFailure(ConnectException(detail).initCause(UnresolvedAddressException())))
        assertEquals("TLS_ERROR", diagnosticFailure(SSLHandshakeException(detail)))
        assertEquals("CONNECT_ERROR", diagnosticFailure(ConnectException(detail)))
        assertEquals("NETWORK_ERROR", diagnosticFailure(IOException(detail)))
    }
}
