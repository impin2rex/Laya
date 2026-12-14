package com.music.laya.data.preview

/**
 * The H.264 video in a run of MPEG-TS segments rewritten as one plain MP4, without re-encoding:
 * the same frames, moved from transport-stream packets into an MP4's sample table.
 *
 * YouTube's HLS has its H.264 renditions in TS (its fMP4 ones are VP9, which an iPhone won't
 * play here), and AVPlayer opens TS only inside a live HLS stream, never as a file. An MP4 it
 * opens anywhere, and so does Media3. Audio is left out: Preview's picture plays muted.
 *
 * Times start at zero whatever point in the song the segments were cut from.
 */
internal object TsToMp4 {
    private const val PACKET = 188
    private const val TIMESCALE = 90_000

    private class Sample(val dts: Long, val pts: Long, val data: ByteArray, val key: Boolean)

    /** [ts] (whole TS segments, back to back) as an MP4 of [width] by [height], or null when it holds no H.264 video. */
    fun convert(ts: ByteArray, width: Int, height: Int): ByteArray? {
        var sps: ByteArray? = null
        var pps: ByteArray? = null
        val samples = mutableListOf<Sample>()
        for (pes in videoPes(ts)) {
            val (pts, dts, payload) = parsePes(pes) ?: continue
            val nals = nals(payload)
            nals.firstOrNull { it.type == 7 }?.let { if (sps == null) sps = it.bytes }
            nals.firstOrNull { it.type == 8 }?.let { if (pps == null) pps = it.bytes }
            // Parameter sets go in the header, delimiters nowhere: what's left is the picture.
            val kept = nals.filter { it.type !in setOf(7, 8, 9) }
            if (kept.isEmpty()) continue
            val data = ByteArray(kept.sumOf { 4 + it.bytes.size })
            var at = 0
            for (nal in kept) {
                putU32(data, at, nal.bytes.size.toLong()); at += 4
                nal.bytes.copyInto(data, at); at += nal.bytes.size
            }
            samples += Sample(dts, pts, data, kept.any { it.type == 5 })
        }
        val first = samples.indexOfFirst { it.key }
        if (first < 0 || sps == null || pps == null) return null
        return write(samples.drop(first), sps!!, pps!!, width, height)
    }

    /** The video stream's PES packets, each whole. Any PID carrying a video stream id is it. */
    private fun videoPes(ts: ByteArray): List<ByteArray> {
        val out = mutableListOf<ByteArray>()
        var videoPid = -1
        var current: MutableList<ByteArray>? = null
        fun flush() { current?.let { out += join(it) }; current = null }
        var at = 0
        while (at + PACKET <= ts.size) {
            if (ts[at] != 0x47.toByte()) { at++; continue }
            val pid = ((ts[at + 1].toInt() and 0x1F) shl 8) or (ts[at + 2].toInt() and 0xFF)
            val start = ts[at + 1].toInt() and 0x40 != 0
            val adaptation = (ts[at + 3].toInt() shr 4) and 3
            var payload = at + 4
            if (adaptation == 2 || adaptation == 3) payload += 1 + (ts[at + 4].toInt() and 0xFF)
            val end = at + PACKET
            if ((adaptation == 1 || adaptation == 3) && payload < end) {
                if (start && payload + 4 <= end && ts[payload] == 0.toByte() && ts[payload + 1] == 0.toByte() &&
                    ts[payload + 2] == 1.toByte() && (ts[payload + 3].toInt() and 0xF0) == 0xE0
                ) {
                    if (videoPid < 0) videoPid = pid
                }
                if (pid == videoPid) {
                    if (start) { flush(); current = mutableListOf() }
                    current?.add(ts.copyOfRange(payload, end))
                }
            }
            at = end
        }
        flush()
        return out
    }

    private fun parsePes(pes: ByteArray): Triple<Long, Long, ByteArray>? {
        if (pes.size < 9 || pes[0] != 0.toByte() || pes[1] != 0.toByte() || pes[2] != 1.toByte()) return null
        val flags = pes[7].toInt() and 0xC0
        val headerEnd = 9 + (pes[8].toInt() and 0xFF)
        if (flags and 0x80 == 0 || headerEnd > pes.size) return null
        val pts = timestamp(pes, 9)
        val dts = if (flags == 0xC0) timestamp(pes, 14) else pts
        return Triple(pts, dts, pes.copyOfRange(headerEnd, pes.size))
    }

    private fun timestamp(b: ByteArray, at: Int): Long =
        ((b[at].toLong() and 0x0E) shl 29) or ((b[at + 1].toLong() and 0xFF) shl 22) or
            ((b[at + 2].toLong() and 0xFE) shl 14) or ((b[at + 3].toLong() and 0xFF) shl 7) or
            ((b[at + 4].toLong() and 0xFE) shr 1)

    private class Nal(val bytes: ByteArray) { val type get() = bytes[0].toInt() and 0x1F }

    /** The NAL units of an Annex B stream, start codes cut away. */
    private fun nals(b: ByteArray): List<Nal> {
        val starts = mutableListOf<Int>()
        var i = 0
        while (i + 2 < b.size) {
            if (b[i] == 0.toByte() && b[i + 1] == 0.toByte() && b[i + 2] == 1.toByte()) { starts += i + 3; i += 3 } else i++
        }
        return starts.mapIndexedNotNull { n, s ->
            var e = if (n + 1 < starts.size) starts[n + 1] - 3 else b.size
            while (e > s && b[e - 1] == 0.toByte()) e-- // a four-byte start code's leading zero, or trailing padding
            if (e > s) Nal(b.copyOfRange(s, e)) else null
        }
    }

    private fun write(samples: List<Sample>, sps: ByteArray, pps: ByteArray, width: Int, height: Int): ByteArray {
        val base = samples.first().dts
        val dts = samples.map { it.dts - base }
        val offsets = samples.map { (it.pts - it.dts).coerceAtLeast(0) }
        val durations = dts.zipWithNext { a, b -> (b - a).coerceAtLeast(1) }.let { it + (it.lastOrNull() ?: 3000L) }
        val total = durations.sum()
        val totalMs = total * 1000 / TIMESCALE

        val avcC = box("avcC", byteArrayOf(1, sps[1], sps[2], sps[3], 0xFF.toByte(), 0xE1.toByte()) +
            u16(sps.size) + sps + byteArrayOf(1) + u16(pps.size) + pps)
        val avc1 = box("avc1", ByteArray(6) + u16(1) + ByteArray(16) + u16(width) + u16(height) +
            u32(0x00480000) + u32(0x00480000) + u32(0) + u16(1) + ByteArray(32) + u16(0x18) + u16(0xFFFF) + avcC)
        val stts = full("stts", runs(durations).let { r -> u32(r.size.toLong()) + join(r.flatMap { (n, d) -> listOf(u32(n), u32(d)) }) })
        val ctts = if (offsets.any { it != 0L }) full("ctts", runs(offsets).let { r -> u32(r.size.toLong()) + join(r.flatMap { (n, d) -> listOf(u32(n), u32(d)) }) }) else ByteArray(0)
        val keys = samples.indices.filter { samples[it].key }
        val stss = full("stss", u32(keys.size.toLong()) + join(keys.map { u32(it + 1L) }))
        val stsz = full("stsz", u32(0) + u32(samples.size.toLong()) + join(samples.map { u32(it.data.size.toLong()) }))
        val stsc = full("stsc", u32(1) + u32(1) + u32(samples.size.toLong()) + u32(1))
        fun moov(chunkOffset: Long): ByteArray {
            val stco = full("stco", u32(1) + u32(chunkOffset))
            val stbl = box("stbl", full("stsd", u32(1) + avc1) + stts + ctts + stss + stsz + stsc + stco)
            val minf = box("minf", full("vmhd", ByteArray(8), flags = 1) + box("dinf", full("dref", u32(1) + full("url ", ByteArray(0), flags = 1))) + stbl)
            val mdia = box("mdia", full("mdhd", u32(0) + u32(0) + u32(TIMESCALE.toLong()) + u32(total) + u16(0x55C4) + u16(0)) +
                full("hdlr", u32(0) + "vide".encodeToByteArray() + ByteArray(12) + "VideoHandler".encodeToByteArray() + byteArrayOf(0)) + minf)
            val tkhd = full("tkhd", u32(0) + u32(0) + u32(1) + u32(0) + u32(totalMs) + ByteArray(8) + u16(0) + u16(0) + u16(0) + u16(0) +
                MATRIX + u32(width.toLong() shl 16) + u32(height.toLong() shl 16), flags = 3)
            val mvhd = full("mvhd", u32(0) + u32(0) + u32(1000) + u32(totalMs) + u32(0x00010000) + u16(0x0100) + ByteArray(10) +
                MATRIX + ByteArray(24) + u32(2))
            return box("moov", mvhd + box("trak", tkhd + mdia))
        }
        val ftyp = box("ftyp", "isom".encodeToByteArray() + u32(0x200) + "isomiso2avc1mp41".encodeToByteArray())
        val moovSize = moov(0).size
        val moov = moov((ftyp.size + moovSize + 8).toLong())
        val media = join(samples.map { it.data })
        return ftyp + moov + u32(8L + media.size) + "mdat".encodeToByteArray() + media
    }

    /** Equal neighbours folded into (count, value) runs, as stts and ctts store them. */
    private fun runs(values: List<Long>): List<Pair<Long, Long>> {
        val out = mutableListOf<Pair<Long, Long>>()
        for (v in values) if (out.isNotEmpty() && out.last().second == v) out[out.size - 1] = out.last().first + 1 to v else out += 1L to v
        return out
    }

    /** [parts] in one array, copied once: a fold of `+` copies everything before at every step. */
    fun join(parts: List<ByteArray>): ByteArray {
        val out = ByteArray(parts.sumOf { it.size })
        var at = 0
        parts.forEach { it.copyInto(out, at); at += it.size }
        return out
    }

    private val MATRIX = u32(0x00010000) + u32(0) + u32(0) + u32(0) + u32(0x00010000) + u32(0) + u32(0) + u32(0) + u32(0x40000000)

    private fun box(type: String, payload: ByteArray) = u32(8L + payload.size) + type.encodeToByteArray() + payload
    private fun full(type: String, payload: ByteArray, flags: Int = 0) = box(type, byteArrayOf(0, 0, 0, flags.toByte()) + payload)
    private fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
    private fun u32(v: Long) = ByteArray(4) { (v shr (8 * (3 - it))).toByte() }
    private fun putU32(b: ByteArray, at: Int, v: Long) = u32(v).copyInto(b, at)
}
