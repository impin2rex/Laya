package com.music.laya.data.sources

import com.music.laya.data.sources.addon.AddonClient
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** The HiRes-Nightly length/bitrate probe: a FLAC's STREAMINFO plus the size in Content-Range. */
class KeyedAddonProbeTest {
    /** `fLaC` + a STREAMINFO header + payload for [seconds] at 44.1 kHz/16-bit stereo. */
    private fun flacHead(seconds: Long): ByteArray {
        val rate = 44_100L
        val samples = seconds * rate
        val info = ByteArray(34)
        info[10] = (rate shr 12).toByte()
        info[11] = (rate shr 4).toByte()
        // rate low 4 bits | channels-1 (1) << 1 | bps-1 (15) high bit
        info[12] = (((rate and 0xF) shl 4) or (1L shl 1) or 0L).toByte()
        info[13] = ((15L and 0xF) shl 4 or ((samples shr 32) and 0xF)).toByte()
        info[14] = (samples shr 24).toByte()
        info[15] = (samples shr 16).toByte()
        info[16] = (samples shr 8).toByte()
        info[17] = samples.toByte()
        return "fLaC".toByteArray() + byteArrayOf(0x80.toByte(), 0, 0, 34) + info
    }

    private fun serve(body: ByteArray, total: Long?, block: (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/a.flac") { ex ->
            total?.let { ex.responseHeaders.add("Content-Range", "bytes 0-${body.size - 1}/$it") }
            ex.sendResponseHeaders(206, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}/a.flac")
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `reads the length from STREAMINFO and the size from Content-Range`() = serve(flacHead(342), 13_000_000) { url ->
        val (seconds, bytes) = runBlocking { AddonClient("http://x").flacInfo(url) }!!
        assertEquals(342, seconds)
        assertEquals(13_000_000L, bytes)
    }

    @Test
    fun `a refusing CDN falls through to the mirror that serves`() = serve(flacHead(277), 60_000_000) { url ->
        val dead = url.replace("/a.flac", "/gone.flac") // unregistered path: 404
        val (served, info) = runBlocking { AddonClient("http://x").firstFlac(listOf(dead, url)) }!!
        assertEquals(url, served)
        assertEquals(277, info.first)
        assertNull(runBlocking { AddonClient("http://x").firstFlac(listOf(dead)) })
    }

    @Test
    fun `health asks the endpoint itself with both key headers`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/stream/lossless") { ex ->
            val ok = ex.requestHeaders.getFirst("X-API-Key") == "k" &&
                ex.requestHeaders.getFirst("Authorization") == "Bearer k"
            ex.sendResponseHeaders(if (ok) 400 else 401, -1) // 400: key taken, no `id` given
            ex.close()
        }
        server.createContext("/down") { ex -> ex.sendResponseHeaders(503, -1); ex.close() }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            assertTrue(runBlocking { AddonClient("$base/api/v1/stream/lossless", apiKey = "k").probeBase() }.isSuccess)
            assertTrue(runBlocking { AddonClient("$base/api/v1/stream/lossless", apiKey = "wrong").probeBase() }.isFailure)
            assertTrue(runBlocking { AddonClient("$base/down", apiKey = "k").probeBase() }.isFailure)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `a file that is not a FLAC tells nothing`() = serve("OggS".toByteArray() + ByteArray(60), 100) { url ->
        assertNull(runBlocking { AddonClient("http://x").flacInfo(url) })
    }

    /** An addon listing a 302s song under its own YouTube id as [listed]s, whose file runs [actual]s. */
    private fun ownIdAddon(listed: Int, actual: Long, rowId: String = "dQw4w9WgXcQ", block: (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val base = "http://127.0.0.1:${server.address.port}"
        fun answer(path: String, body: ByteArray) = server.createContext(path) { ex ->
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        answer("/manifest.json", """{"id":"m","name":"M","resources":["search","stream"]}""".toByteArray())
        answer("/search", """{"tracks":[{"id":"$rowId","title":"Song One","artist":"Artist","duration":$listed,"format":"flac"}]}""".toByteArray())
        answer("/stream/$rowId", """{"url":"$base/a.flac","format":"flac","codec":"flac"}""".toByteArray())
        answer("/a.flac", flacHead(actual))
        server.start()
        try {
            block(base)
        } finally {
            server.stop(0)
        }
    }

    private fun measuredMatches(base: String): List<String?> = runBlocking {
        val target = TrackMatcher.Target("Song One", "Artist", durationSec = 302, videoId = "dQw4w9WgXcQ")
        val source = AddonSource(SourceConfig(kind = SourceKind.ADDON, baseUrl = base))
        val rows = source.search("song one", limit = 10)
        TrackMatcher.ranked(source.withMeasuredLength(rows, target, StreamRequest.Lossless), target)
            .filter { TrackMatcher.withinSeconds(it, target, 2) }
            .map { it.durationText }
    }

    @Test
    fun `a wrong length listed under the track's own id is measured instead`() =
        ownIdAddon(listed = 200, actual = 302) { assertEquals(listOf<String?>("5:02"), measuredMatches(it)) }

    @Test
    fun `a file under the track's own id that really is another cut is still refused`() =
        ownIdAddon(listed = 200, actual = 209) { assertTrue(measuredMatches(it).isEmpty()) }

    @Test
    fun `a row under any other id is still known by what it lists`() =
        ownIdAddon(listed = 200, actual = 302, rowId = "other") { assertTrue(measuredMatches(it).isEmpty()) }
}
