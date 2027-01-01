package com.music.laya.desktop

import com.music.laya.data.model.Song
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** An addon row under the track's own YouTube id is known by its file's length, not its listed one. */
class DesktopOwnIdLengthTest {
    /** `fLaC` and a STREAMINFO stating [seconds] at 44.1 kHz. */
    private fun flacHead(seconds: Long): ByteArray {
        val samples = seconds * 44_100L
        val info = ByteArray(34)
        info[10] = (44_100 shr 12).toByte()
        info[11] = (44_100 shr 4).toByte()
        info[12] = ((44_100 and 0xF) shl 4).toByte()
        for (i in 0..3) info[14 + i] = (samples shr (24 - 8 * i)).toByte()
        return "fLaC".toByteArray() + byteArrayOf(0x80.toByte(), 0, 0, 34) + info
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

    private val song = Song("dQw4w9WgXcQ", "Song One", "Artist", thumbnailUrl = null, durationText = "5:02")

    @Test
    fun `a wrong listed length is measured and carried to the stream`() = ownIdAddon(listed = 200, actual = 302) { base ->
        runBlocking {
            val config = DesktopSourceConfig("own-1", DesktopSourceKind.ADDON, baseUrl = base)
            val match = DesktopAddonSource.matches(config, song).single()
            assertEquals("5:02", match.durationText)
            assertEquals(302, DesktopAddonSource.stream(config, match, "LOSSLESS").getOrThrow()?.durationSec)
        }
    }

    @Test
    fun `a file that really is another cut is still refused`() = ownIdAddon(listed = 200, actual = 209) { base ->
        runBlocking {
            val config = DesktopSourceConfig("own-2", DesktopSourceKind.ADDON, baseUrl = base)
            assertTrue(DesktopAddonSource.matches(config, song).isEmpty())
        }
    }
}
