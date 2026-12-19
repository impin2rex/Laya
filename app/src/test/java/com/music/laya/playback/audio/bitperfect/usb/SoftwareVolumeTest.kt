package com.music.laya.playback.audio.bitperfect.usb

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SoftwareVolumeTest {

    private fun pcm16(vararg samples: Int): ByteBuffer =
        ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            samples.forEach { putShort(it.toShort()) }
            flip()
        }

    private fun shorts(buffer: ByteBuffer): List<Int> {
        val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        return List(b.remaining() / 2) { b.short.toInt() }
    }

    @Test
    fun fullVolumePassesTheSameBufferThrough() {
        val volume = SoftwareVolume(containerBytes = 2, validBits = 16, channels = 2, startDb = 0.0)
        val source = pcm16(1000, -1000, 32767, -32768)
        assertSame(source, volume.process(source, 1 shl 16))
    }

    @Test
    fun halvesAtMinusSixDbAndKeepsSilenceAndTheSource() {
        val volume = SoftwareVolume(containerBytes = 2, validBits = 16, channels = 2, startDb = -6.0206)
        val source = pcm16(*IntArray(64) { if (it % 2 == 0) 0 else 16000 })
        val out = shorts(volume.process(source, 1 shl 16))
        assertEquals("the source is not consumed", 128, source.remaining())
        out.forEachIndexed { i, s ->
            if (i % 2 == 0) assertEquals("silence stays silence", 0, s) else assertTrue("got $s", s in 7998..8002)
        }
    }

    @Test
    fun scales24BitContainersLeftAligned() {
        val volume = SoftwareVolume(containerBytes = 3, validBits = 24, channels = 1, startDb = -6.0206)
        val source = ByteBuffer.allocateDirect(3).order(ByteOrder.LITTLE_ENDIAN).apply {
            val v = -4_000_000
            put(v.toByte()); put((v shr 8).toByte()); put((v shr 16).toByte()); flip()
        }
        val out = volume.process(source, 1024)
        val v = (out.get().toInt() and 255) or ((out.get().toInt() and 255) shl 8) or (out.get().toInt() shl 16)
        assertTrue("got $v", v in -2_000_002..-1_999_998)
    }

    @Test
    fun bottomOfTheRangeIsSilentAndStartIsClamped() {
        val volume = SoftwareVolume(containerBytes = 2, validBits = 16, channels = 1, startDb = -500.0)
        assertEquals(SoftwareVolume.MIN_DB, volume.snapshot.currentDb, 0.0)
        assertEquals(listOf(0, 0), shorts(volume.process(pcm16(32767, -32768), 1024)))
        volume.db = 12.0
        assertEquals(SoftwareVolume.MAX_DB, volume.db, 0.0)
    }
}
