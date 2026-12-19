/*
 * Copyright (C) 2026 BitChord Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */
package com.music.laya.playback.audio.bitperfect.usb

import com.music.laya.playback.audio.bitperfect.BitPerfectPcm
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.pow
import kotlin.random.Random

/**
 * The app's own volume for a DAC with no Feature Unit it can set, opted into
 * under Settings. Samples are scaled just before they go to the DAC. At 0 dB
 * the stream is passed through untouched, so it stays bit-exact; below that
 * it is scaled with TPDF dither at the DAC's depth and is no longer exact.
 *
 * [db] is set from the volume thread and read by the playback thread. A
 * change is ramped across the next block written, so it does not click.
 */
internal class SoftwareVolume(
    private val containerBytes: Int,
    validBits: Int,
    private val channels: Int,
    startDb: Double,
) {
    @Volatile var db: Double = startDb.coerceIn(MIN_DB, MAX_DB)
        set(value) {
            field = value.coerceIn(MIN_DB, MAX_DB)
        }

    val snapshot: UsbVolume.Snapshot
        get() = UsbVolume.Snapshot(
            available = true,
            minDb = MIN_DB,
            maxDb = MAX_DB,
            currentDb = db,
            restoreLimitDb = MAX_DB,
        )

    /** The gain the last block written ended on; the next block ramps from it. */
    private var applied = gainOf(db)

    /** A fixed seed: dither needs no secrecy, and a repeated track then renders identically. */
    private val random = Random(0)
    private val shift = 32 - validBits
    private val max = (1L shl (validBits - 1)) - 1
    private val min = -(1L shl (validBits - 1))
    private var scratch: ByteBuffer? = null

    /**
     * Returns [source] itself at unity gain. Otherwise a scaled copy of at
     * most [limit] bytes (whole frames) of it, leaving [source] untouched:
     * whatever the DAC does not take is offered again and scaled again.
     */
    fun process(source: ByteBuffer, limit: Int): ByteBuffer {
        val target = gainOf(db)
        val start = applied
        if (target == 1.0 && start == 1.0) return source
        val frameBytes = containerBytes * channels
        val frames = minOf(source.remaining(), limit) / frameBytes
        if (frames == 0) return source
        val out = scratch?.takeIf { it.capacity() >= frames * frameBytes }
            ?: ByteBuffer.allocateDirect(maxOf(limit, frames * frameBytes)).also { scratch = it }
        out.clear()
        out.order(ByteOrder.LITTLE_ENDIAN)
        val input = source.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        for (frame in 1..frames) {
            val gain = start + (target - start) * frame / frames
            repeat(channels) {
                BitPerfectPcm.putSample(out, scale(read(input), gain), containerBytes * 8)
            }
        }
        applied = target
        out.flip()
        return out
    }

    private fun read(input: ByteBuffer): Int = when (containerBytes) {
        2 -> input.short.toInt() shl 16
        3 -> ((input.get().toInt() and 255) shl 8) or
            ((input.get().toInt() and 255) shl 16) or
            (input.get().toInt() shl 24)
        else -> input.int
    }

    /** [sample] is left-aligned in 32 bits; the result is too, rounded to the DAC's depth. */
    private fun scale(sample: Int, gain: Double): Int {
        // Silence stays digital silence, so a DAC that mutes on it still does.
        if (sample == 0 || gain == 0.0) return 0
        val value = (sample shr shift) * gain + random.nextDouble() - random.nextDouble()
        val rounded = floor(value + 0.5).toLong().coerceIn(min, max)
        return (rounded shl shift).toInt()
    }

    companion object {
        /** The bottom of the slider, which is silence. */
        const val MIN_DB = -100.0
        const val MAX_DB = 0.0

        /** Where a DAC starts the first time, when nothing is remembered for it. */
        const val START_DB = -30.0

        /**
         * The loudest a level remembered from an earlier session may start
         * at: the first track after plugging in never plays near full scale.
         */
        const val START_CAP_DB = -20.0

        fun gainOf(db: Double): Double = when {
            db <= MIN_DB -> 0.0
            db >= MAX_DB -> 1.0
            else -> 10.0.pow(db / 20.0)
        }
    }
}
