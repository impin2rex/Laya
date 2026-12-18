package com.music.laya.data.innertube

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WebmOpusTest {

    // One second of a 440 Hz tone, stereo Opus at 48kHz, as ffmpeg's WebM muxer writes it.
    private val webm = javaClass.getResourceAsStream("/opus-1s.webm")!!.readBytes()

    @Test
    fun `rewraps every Opus packet into an MP4 about a second long`() {
        val mp4 = WebmOpus.toMp4(webm)
        System.getProperty("webmOpus.out")?.let { File(it).writeBytes(mp4) } // for a look in AVPlayer by hand
        assertEquals("ftyp", mp4.decodeToString(4, 8))
        assertEquals("moov", mp4.decodeToString(mp4.u32(0), mp4.u32(0) + 8).substring(4))
        // 51 packets of 960, less the 312 priming samples; the last packet's padding (WebM's DiscardPadding) is kept.
        assertEquals(51 * 960 - 312, mp4.field("mvhd", 12), "playable length at 48kHz")
        assertEquals(312, mp4.field("dOps", 2, bytes = 2), "pre-skip carried over from OpusHead")
        val packets = mp4.field("stsz", 4)
        assertEquals(51, packets, "one 20ms packet per sample")
        // The mdat holds the packets as they were, so their bytes appear in the WebM unchanged.
        val mdat = mp4.indexOf("mdat") + 4
        val first = mp4.copyOfRange(mdat, mdat + mp4.field("stsz", 8))
        assertTrue(webm.indexOf(first) > 0)
        assertContentEquals(byteArrayOf(0x4F, 0x70, 0x75, 0x73), mp4.copyOfRange(mp4.indexOf("Opus"), mp4.indexOf("Opus") + 4))
    }

    @Test
    fun `refuses what is not Opus WebM`() {
        assertFailsWith<IllegalArgumentException> { WebmOpus.toMp4(ByteArray(64) { 0x1A }) }
        assertFailsWith<IllegalArgumentException> { WebmOpus.toMp4(webm.copyOf(webm.size / 3)) }
    }

    // Three seconds (3.008 as encoded) in one-second clusters with the index ahead of them, as YouTube lays its WebM out.
    private val indexed = javaClass.getResourceAsStream("/opus-3s-cues.webm")!!.readBytes()

    @Test
    fun `streams as fragments whose places are all known before any audio is fetched`() {
        val layout = WebmOpus.layout(indexed.copyOf(4096), indexed.size.toLong())
        assertEquals(4, layout.units.size, "one fragment per cluster (the last holds the final 8ms)")
        assertEquals(listOf(49, 50, 50, 2), layout.units.map { it.packets }, "20ms packets per cluster, from the index alone (its times start 6.5ms late)")
        assertEquals(indexed.size.toLong(), layout.units.last().webmEnd)

        // Made one fragment at a time, each exactly where the layout said, the whole is the file it promised.
        val mp4 = layout.units.indices.fold(layout.init) { acc, k ->
            val u = layout.units[k]
            assertEquals(acc.size.toLong(), layout.startOf(k))
            assertEquals(k, layout.unitAt(layout.startOf(k) + 1))
            acc + layout.fragment(k, indexed.copyOfRange(u.webmStart.toInt(), u.webmEnd.toInt())).also {
                assertEquals(u.outSize, it.size.toLong())
                assertContentEquals(layout.header(k), it.copyOf(layout.header(k).size), "the moof AVPlayer reads first needs no audio")
            }
        }
        assertEquals(layout.size, mp4.size.toLong())
        assertEquals(-1, layout.unitAt(10))
        System.getenv("WEBM_OPUS_OUT")?.let { File(it).writeBytes(mp4) } // for a look in AVPlayer by hand
        assertEquals(4, Regex("moof").findAll(String(mp4, Charsets.ISO_8859_1)).count())
    }

    @Test
    fun `asks for more when the header runs past what was fetched`() {
        assertFailsWith<IllegalArgumentException> { WebmOpus.layout(indexed.copyOf(200), indexed.size.toLong()) }
        assertFailsWith<IllegalArgumentException> { WebmOpus.layout(webm, webm.size.toLong()) } // no index up front
    }

    private fun ByteArray.u32(at: Int) =
        ((this[at].toInt() and 0xFF) shl 24) or ((this[at + 1].toInt() and 0xFF) shl 16) or
            ((this[at + 2].toInt() and 0xFF) shl 8) or (this[at + 3].toInt() and 0xFF)

    /** The big-endian field [offset] bytes past the version/flags word of box [type]. */
    private fun ByteArray.field(type: String, offset: Int, bytes: Int = 4): Int {
        val at = indexOf(type) + 4 + (if (type == "dOps") 0 else 4) + offset
        return if (bytes == 4) u32(at) else ((this[at].toInt() and 0xFF) shl 8) or (this[at + 1].toInt() and 0xFF)
    }

    private fun ByteArray.indexOf(type: String) = indexOf(type.encodeToByteArray())

    private fun ByteArray.indexOf(needle: ByteArray): Int =
        (0..size - needle.size).first { i -> needle.indices.all { this[i + it] == needle[it] } }
}
