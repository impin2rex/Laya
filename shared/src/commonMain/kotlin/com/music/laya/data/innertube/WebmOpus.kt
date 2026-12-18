package com.music.laya.data.innertube

/**
 * Rewraps YouTube's Opus-in-WebM as Opus-in-MP4, packet for packet: AVPlayer
 * decodes Opus but won't open WebM, and opens the same audio in MP4. Nothing is
 * decoded or re-encoded.
 *
 * Two shapes: [toMp4] turns a whole file into a compact MP4 (a download), and
 * [layout] maps a WebM still on the server to a fragmented MP4 that is made a
 * fragment at a time as AVPlayer reads it ([Layout]), so it streams like the
 * WebM does on Android.
 *
 * Only what YouTube serves is handled: one Opus track, unlaced blocks, and for
 * streaming its index (Cues) ahead of the audio. Anything else throws, and the
 * caller plays the AAC stream instead.
 */
object WebmOpus {

    fun toMp4(webm: ByteArray): ByteArray {
        val src = parse(webm)
        val durations = IntArray(src.packets.size) { opusSamples(webm, src.packets[it]) }
        val total = durations.fold(0L) { acc, d -> acc + d }
        val track = Track(src.opusHead, total)

        val ftyp = box("ftyp") { ftyp() }
        fun moov(dataAt: Long) = box("moov") {
            track.write(this) { stbl ->
                with(stbl) {
                    full("stts") {
                        val runs = runs(durations)
                        u32(runs.size / 2L)
                        runs.forEach { u32(it.toLong()) }
                    }
                    // One chunk holding every packet, in order.
                    full("stsc") { u32(1); u32(1); u32(src.packets.size.toLong()); u32(1) }
                    full("stsz") { u32(0); u32(src.packets.size.toLong()); src.packets.forEach { u32(it and 0xFFFFFFFFL) } }
                    full("stco") { u32(1); u32(dataAt) }
                }
            }
        }
        val moovSize = moov(0).size
        val moov = moov(ftyp.size + moovSize + 8L)
        val dataSize = src.packets.sumOf { it and 0xFFFFFFFFL }
        val out = ByteArray(ftyp.size + moov.size + 8 + dataSize.toInt())
        ftyp.copyInto(out, 0)
        moov.copyInto(out, ftyp.size)
        var at = ftyp.size + moov.size
        Bytes().apply { u32(8 + dataSize); ascii("mdat") }.toByteArray().copyInto(out, at)
        at += 8
        src.packets.forEach { p ->
            val off = (p ushr 32).toInt()
            val len = (p and 0xFFFFFFFFL).toInt()
            webm.copyInto(out, at, off, off + len)
            at += len
        }
        return out
    }

    /**
     * The fragmented MP4 for a WebM of [length] bytes whose first bytes are [head] (its header and index,
     * a few KB on YouTube; throws if [head] stops short of them). Its [Layout.size] is known before any
     * audio is fetched, so AVPlayer can treat it as an ordinary file and stream and seek through it.
     */
    fun layout(head: ByteArray, length: Long): Layout {
        var segmentStart = -1L
        var scale = 1_000_000L
        var durationTicks = -1.0
        var trackNumber = -1L
        var opusTrack = -1L
        var codec: String? = null
        var opusHead: ByteArray? = null
        var cueTime = -1L
        val cues = ArrayList<Pair<Long, Long>>() // time in ticks, cluster position in the segment
        var i = 0
        while (true) {
            val (id, idLen) = vint(head, i, keepMarker = true)
            val (size, sizeLen) = vint(head, i + idLen, keepMarker = false)
            val body = i + idLen + sizeLen
            if (id == SEGMENT) segmentStart = body.toLong()
            if (id == CLUSTER) break
            if (id in HEAD_CONTAINERS) { i = body; continue }
            require(size >= 0 && body + size <= head.size) { "WebM header longer than ${head.size} bytes" }
            val end = body + size.toInt()
            when (id) {
                TIMECODE_SCALE -> scale = uint(head, body, end)
                DURATION -> durationTicks = float(head, body, end)
                TRACK_NUMBER -> trackNumber = uint(head, body, end)
                CODEC_ID -> codec = head.decodeToString(body, end).trimEnd('\u0000')
                CODEC_PRIVATE -> opusHead = head.copyOfRange(body, end)
                CUE_TIME -> cueTime = uint(head, body, end)
                CUE_CLUSTER_POSITION -> if (cues.lastOrNull()?.second != uint(head, body, end)) cues += cueTime to uint(head, body, end)
            }
            if (opusTrack < 0 && codec == "A_OPUS" && trackNumber > 0 && opusHead != null) opusTrack = trackNumber
            i = end
        }
        val headBytes = opusHead
        require(opusTrack > 0 && headBytes != null && headBytes.size >= 19) { "no Opus track" }
        require(segmentStart >= 0 && cues.isNotEmpty()) { "no index ahead of the audio" }
        require(durationTicks > 0) { "no duration" }
        fun samples(ticks: Double) = (ticks * scale * 48 / 1_000_000).toLong()
        val total = samples(durationTicks)
        val track = Track(headBytes, total + Track.preSkipOf(headBytes), fragmented = true)

        val starts = cues.map { segmentStart + it.second }
        // Packets between one cluster's time and the next, to the nearest (times are whole ms); the last runs to
        // the end of the audio, priming included, its final packet counted even where little of it is heard.
        val ends = cues.map { samples(it.first.toDouble()) }
        val units = starts.indices.map { k ->
            val from = ends[k]
            val packets = ends.getOrNull(k + 1)?.let { (it - from + FRAME / 2) / FRAME }
                ?: ((total + track.preSkip - from + FRAME - 1) / FRAME)
            Piece(starts[k], starts.getOrNull(k + 1) ?: length, from, packets.toInt())
        }
        val sidx = box("sidx") {
            u32(0); u32(1); u32(RATE); u32(0); u32(0); u16(0); u16(units.size)
            units.forEach { u32(it.outSize); u32(it.packets * FRAME); u32(0x90000000L) }
        }
        val init = box("ftyp") { ftyp() } + box("moov") {
            track.write(this) { stbl ->
                with(stbl) {
                    full("stts") { u32(0) }
                    full("stsc") { u32(0) }
                    full("stsz") { u32(0); u32(0) }
                    full("stco") { u32(0) }
                }
            }
            box("mvex") {
                full("mehd") { u32(total) }
                full("trex") { u32(1); u32(1); u32(0); u32(0); u32(0) }
            }
        } + sidx
        return Layout(init, units)
    }

    /**
     * One fragment's worth of the WebM, from one indexed cluster to the next, and the 20ms packets it
     * holds (YouTube's Opus is all 20ms frames, so the index's times count them).
     */
    class Piece(val webmStart: Long, val webmEnd: Long, val startSample: Long, val packets: Int) {
        /** Every packet is padded to [PACKET] bytes, so the fragment's size, and its moof, follow from the count alone. */
        val outSize: Long get() = MOOF + 8 + audioSize + TAIL

        /** Its packets, all [PACKET] bytes: the one part of it that needs the WebM fetched. */
        val audioSize: Long get() = packets.toLong() * PACKET
    }

    /**
     * The fragmented MP4. AVPlayer reads every fragment's moof before it plays, starting its read some way
     * before it; neither the moof ([header]) nor the [TAIL] of padding ahead of it needs the network. Only a
     * fragment's audio ([fragment]) needs its WebM bytes fetched.
     */
    class Layout internal constructor(val init: ByteArray, val units: List<Piece>) {
        /** Where each fragment starts in the MP4, then its length. */
        private val offsets: LongArray = LongArray(units.size + 1).also { o ->
            o[0] = init.size.toLong()
            units.forEachIndexed { k, u -> o[k + 1] = o[k] + u.outSize }
        }

        val size: Long get() = offsets.last()

        fun startOf(unit: Int): Long = offsets[unit]

        /** The fragment holding byte [offset] of the MP4; -1 for the init part. */
        fun unitAt(offset: Long): Int {
            if (offset < init.size) return -1
            var lo = 0
            var hi = units.size - 1
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (offsets[mid] <= offset) lo = mid else hi = mid - 1
            }
            return lo
        }

        /** Fragment [unit]'s moof and mdat header, made without its audio: its first [HEADER] bytes. */
        fun header(unit: Int): ByteArray {
            val u = units[unit]
            val out = Bytes()
            out.box("moof") {
                full("mfhd") { u32(unit + 1L) }
                box("traf") {
                    // default-base-is-moof, and every packet the same length and size
                    full("tfhd", flags = 0x020018) { u32(1); u32(FRAME); u32(PACKET.toLong()) }
                    full("tfdt", version = 1) { u64(u.startSample) }
                    full("trun", flags = 0x000001) { u32(u.packets.toLong()); u32(MOOF + 8) }
                }
            }
            out.u32(8 + u.audioSize + TAIL); out.ascii("mdat")
            return out.toByteArray()
        }

        /**
         * Fragment [unit] whole, made from its WebM bytes ([Piece.webmStart] until [Piece.webmEnd]); exactly
         * [Piece.outSize] long. Each packet is rewritten as an Opus code-3 packet padded to [PACKET] bytes,
         * which decodes to the same audio. A cluster holding fewer packets than its time says is filled out
         * with silence, one holding more loses the extra; neither happens on YouTube's files.
         */
        fun fragment(unit: Int, webm: ByteArray): ByteArray {
            val u = units[unit]
            val out = Bytes()
            val head = header(unit)
            out.bytes(head, 0, head.size)
            var written = 0
            var i = 0
            while (i < webm.size && written < u.packets) {
                val (id, idLen) = vint(webm, i, keepMarker = true)
                val (size, sizeLen) = vint(webm, i + idLen, keepMarker = false)
                val body = i + idLen + sizeLen
                if (id == CLUSTER || id == BLOCK_GROUP) { i = body; continue }
                require(size >= 0 && body + size <= webm.size) { "truncated WebM fragment" }
                val end = body + size.toInt()
                if (id == SIMPLE_BLOCK || id == BLOCK) {
                    val tLen = vint(webm, body, keepMarker = false).second
                    require(webm[body + tLen + 2].toInt() and 0x06 == 0) { "laced WebM blocks" }
                    padded(webm, body + tLen + 3, end, out)
                    written++
                }
                i = end
            }
            repeat(u.packets - written) { padded(SILENCE, 0, SILENCE.size, out) }
            out.zeros(TAIL.toInt()) // the tail, in the mdat but no packet's
            return out.toByteArray()
        }
    }

    /**
     * The Opus packet in [b] from [from] until [to], as a code-3 packet of exactly [PACKET] bytes: the same
     * frames, then padding the decoder skips (RFC 6716 §3.2.5).
     */
    private fun padded(b: ByteArray, from: Int, to: Int, out: Bytes) {
        require(to > from) { "empty Opus packet" }
        val toc = b[from].toInt() and 0xFF
        val frames = ArrayList<IntRange>(2) // offsets into b
        var at = from + 1
        when (toc and 3) {
            0 -> frames += at until to
            1 -> { val half = (to - at) / 2; frames += at until at + half; frames += at + half until to }
            2 -> {
                val (len, n) = frameLength(b, at)
                at += n
                frames += at until at + len; frames += at + len until to
            }
            else -> {
                val count = b[at].toInt() and 0xFF
                at++
                val m = count and 0x3F
                var padding = 0
                if (count and 0x40 != 0) {
                    while (true) { val p = b[at++].toInt() and 0xFF; padding += if (p == 255) 254 else p; if (p != 255) break }
                }
                val end = to - padding
                if (count and 0x80 != 0) {
                    val lens = IntArray(m - 1) { frameLength(b, at).also { at += it.second }.first }
                    lens.forEach { frames += at until at + it; at += it }
                    frames += at until end
                } else {
                    val each = (end - at) / m
                    repeat(m) { frames += at until at + each; at += each }
                }
            }
        }
        val vbr = frames.size > 1 && frames.any { it.count() != frames[0].count() }
        val lengths = Bytes()
        if (vbr) frames.dropLast(1).forEach { f ->
            val n = f.count()
            if (n < 252) lengths.u8(n) else { lengths.u8(252 + (n and 3)); lengths.u8((n - 252 - (n and 3)) / 4) }
        }
        val data = frames.sumOf { it.count() }
        // What is left goes to padding: its length bytes (each 255 is 254 more and another byte; the last,
        // 0..254, ends it) and the padding itself, together exactly [room] bytes.
        val room = PACKET - 2 - lengths.size - data
        require(room >= 1) { "Opus packet of $data bytes won't fit $PACKET" }
        val more = (room - 1) / 255
        val last = room - 1 - 255 * more
        out.u8((toc and 0xFC) or 3)
        out.u8((if (vbr) 0x80 else 0) or 0x40 or frames.size)
        repeat(more) { out.u8(255) }
        out.u8(last)
        val lb = lengths.toByteArray()
        out.bytes(lb, 0, lb.size)
        frames.forEach { out.bytes(b, it.first, it.count()) }
        out.zeros(254 * more + last)
    }

    /** A frame length as code 2 and 3 packets give one: its value and how many bytes it took. */
    private fun frameLength(b: ByteArray, at: Int): Pair<Int, Int> {
        val first = b[at].toInt() and 0xFF
        return if (first < 252) first to 1 else (first + 4 * (b[at + 1].toInt() and 0xFF)) to 2
    }

    /** 20ms at 48kHz: YouTube's Opus frame. */
    private const val FRAME = 960L

    /** The size every packet is padded to: room for one 20ms frame at Opus's limit of 1275 bytes. */
    private const val PACKET = 1300

    /** A fragment's moof, whose size never changes (one track, defaults for every packet). */
    private const val MOOF = 96L

    /** A fragment's moof and mdat header. */
    const val HEADER = MOOF + 8

    /**
     * Zeros closing each fragment's mdat after its packets: AVPlayer starts its read for the next moof some way
     * before it (15KB, seen), and here that read finds bytes made on the spot instead of audio still to fetch.
     */
    const val TAIL = 64L * 1024

    /** 20ms of stereo silence (CELT, fullband), for a cluster short of the packets its time promised. */
    private val SILENCE = byteArrayOf(0xFC.toByte(), 0xFF.toByte(), 0xFE.toByte())

    /** The parts of the MP4 both shapes share: the Opus track's header boxes. */
    /** [fragmented]: the samples come in fragments, so the movie's own durations are 0 and its length is in mehd. */
    private class Track(val opusHead: ByteArray, val totalSamples: Long, val fragmented: Boolean = false) {
        val channels = opusHead[9].toInt() and 0xFF
        val preSkip = preSkipOf(opusHead)

        fun write(b: Bytes, sampleTable: (Bytes) -> Unit) = with(b) {
            val shown = if (fragmented) 0 else totalSamples - preSkip
            full("mvhd") {
                u32(0); u32(0); u32(RATE); u32(shown)
                u32(0x00010000); u16(0x0100); zeros(10); matrix(); zeros(24); u32(2)
            }
            box("trak") {
                full("tkhd", flags = 3) {
                    u32(0); u32(0); u32(1); u32(0); u32(shown)
                    zeros(8); u16(0); u16(0); u16(0x0100); u16(0); matrix(); u32(0); u32(0)
                }
                // The encoder's priming samples, cut by the edit as WebM's CodecDelay cuts them.
                box("edts") { full("elst") { u32(1); u32(shown); u32(preSkip.toLong()); u32(0x00010000) } }
                box("mdia") {
                    full("mdhd") { u32(0); u32(0); u32(RATE); u32(if (fragmented) 0 else totalSamples); u16(0x55C4); u16(0) }
                    full("hdlr") { u32(0); ascii("soun"); zeros(12); ascii("SoundHandler"); u8(0) }
                    box("minf") {
                        full("smhd") { u16(0); u16(0) }
                        box("dinf") { full("dref") { u32(1); full("url ", flags = 1) {} } }
                        box("stbl") {
                            full("stsd") {
                                u32(1)
                                box("Opus") {
                                    zeros(6); u16(1); zeros(8)
                                    u16(channels); u16(16); u16(0); u16(0); u32(RATE shl 16)
                                    box("dOps") {
                                        // OpusHead with its little-endian fields turned big-endian.
                                        u8(0); u8(channels); u16(preSkip)
                                        u32(le32(opusHead, 12)); u16(le16(opusHead, 16)); u8(opusHead[18].toInt() and 0xFF)
                                        if (opusHead[18].toInt() != 0) bytes(opusHead, 19, 2 + channels)
                                    }
                                }
                            }
                            sampleTable(this)
                        }
                    }
                }
            }
        }

        companion object {
            fun preSkipOf(head: ByteArray) = (head[10].toInt() and 0xFF) or ((head[11].toInt() and 0xFF) shl 8)
        }
    }

    /** Packets as (offset shl 32) or length into the WebM bytes, and the track's OpusHead. */
    private class Parsed(val packets: List<Long>, val opusHead: ByteArray)

    private fun parse(b: ByteArray): Parsed {
        var opusTrack = -1L
        var trackNumber = -1L
        var codec: String? = null
        var head: ByteArray? = null
        val packets = ArrayList<Long>(16_384)
        var i = 0
        while (i < b.size) {
            val (id, idLen) = vint(b, i, keepMarker = true)
            val (size, sizeLen) = vint(b, i + idLen, keepMarker = false)
            val body = i + idLen + sizeLen
            if (id in CONTAINERS) { i = body; continue } // walked into, which also copes with unknown sizes
            require(size >= 0 && body + size <= b.size) { "truncated WebM at $i" }
            val end = body + size.toInt()
            when (id) {
                TRACK_NUMBER -> trackNumber = uint(b, body, end)
                CODEC_ID -> codec = b.decodeToString(body, end).trimEnd('\u0000')
                CODEC_PRIVATE -> head = b.copyOfRange(body, end)
                SIMPLE_BLOCK, BLOCK -> {
                    val (track, tLen) = vint(b, body, keepMarker = false)
                    if (track == opusTrack) {
                        val flags = b[body + tLen + 2].toInt()
                        require(flags and 0x06 == 0) { "laced WebM blocks" }
                        val start = body + tLen + 3
                        packets += (start.toLong() shl 32) or (end - start).toLong()
                    }
                }
            }
            // A track's fields are all read by the time its first block can arrive.
            if (opusTrack < 0 && codec == "A_OPUS" && trackNumber > 0 && head != null) opusTrack = trackNumber
            i = end
        }
        val opusHead = head
        require(opusTrack > 0 && opusHead != null && opusHead.size >= 19) { "no Opus track" }
        require(packets.isNotEmpty()) { "no Opus packets" }
        return Parsed(packets, opusHead)
    }

    /** Samples at 48kHz in the Opus packet [p] (RFC 6716 §3.1). */
    private fun opusSamples(b: ByteArray, p: Long): Int {
        val off = (p ushr 32).toInt()
        val len = (p and 0xFFFFFFFFL).toInt()
        if (len == 0) return 0
        val toc = b[off].toInt() and 0xFF
        val config = toc shr 3
        val frame = when {
            config < 12 -> intArrayOf(480, 960, 1920, 2880)[config and 3]
            config < 16 -> if (config and 1 == 0) 480 else 960
            else -> intArrayOf(120, 240, 480, 960)[config and 3]
        }
        val frames = when (toc and 3) {
            0 -> 1
            3 -> if (len > 1) b[off + 1].toInt() and 0x3F else 1
            else -> 2
        }
        return frame * frames
    }

    /** Sample durations as stts runs: count, duration, count, duration... */
    private fun runs(d: IntArray): List<Int> {
        val out = ArrayList<Int>()
        var i = 0
        while (i < d.size) {
            var j = i
            while (j < d.size && d[j] == d[i]) j++
            out += j - i; out += d[i]
            i = j
        }
        return out
    }

    /** An EBML variable-length integer at [at]: its value (-1 for "unknown size") and its length. */
    private fun vint(b: ByteArray, at: Int, keepMarker: Boolean): Pair<Long, Int> {
        require(at < b.size) { "truncated WebM" }
        val first = b[at].toInt() and 0xFF
        require(first != 0) { "bad EBML length at $at" }
        val len = first.countLeadingZeroBits() - 23
        require(at + len <= b.size) { "truncated WebM" }
        var v = (if (keepMarker) first else first and (0xFF shr len)).toLong()
        var allOnes = v == (0xFF shr len).toLong()
        for (k in 1 until len) {
            val byte = b[at + k].toInt() and 0xFF
            if (byte != 0xFF) allOnes = false
            v = (v shl 8) or byte.toLong()
        }
        return (if (!keepMarker && allOnes) -1L else v) to len
    }

    private fun uint(b: ByteArray, from: Int, to: Int): Long {
        var v = 0L
        for (k in from until to) v = (v shl 8) or (b[k].toLong() and 0xFF)
        return v
    }

    private fun float(b: ByteArray, from: Int, to: Int): Double = when (to - from) {
        4 -> Float.fromBits(uint(b, from, to).toInt()).toDouble()
        8 -> Double.fromBits(uint(b, from, to))
        else -> -1.0
    }

    private fun le16(b: ByteArray, at: Int) = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)
    private fun le32(b: ByteArray, at: Int) = le16(b, at).toLong() or (le16(b, at + 2).toLong() shl 16)

    private const val RATE = 48_000L

    private const val SEGMENT = 0x18538067L
    private const val CLUSTER = 0x1F43B675L
    private const val TRACKS = 0x1654AE6BL
    private const val TRACK_ENTRY = 0xAEL
    private const val BLOCK_GROUP = 0xA0L
    private const val INFO = 0x1549A966L
    private const val CUES = 0x1C53BB6BL
    private const val CUE_POINT = 0xBBL
    private const val CUE_TRACK_POSITIONS = 0xB7L
    private val CONTAINERS = setOf(SEGMENT, CLUSTER, TRACKS, TRACK_ENTRY, BLOCK_GROUP)
    private val HEAD_CONTAINERS = setOf(SEGMENT, INFO, TRACKS, TRACK_ENTRY, CUES, CUE_POINT, CUE_TRACK_POSITIONS)
    private const val TIMECODE_SCALE = 0x2AD7B1L
    private const val DURATION = 0x4489L
    private const val TRACK_NUMBER = 0xD7L
    private const val CODEC_ID = 0x86L
    private const val CODEC_PRIVATE = 0x63A2L
    private const val CUE_TIME = 0xB3L
    private const val CUE_CLUSTER_POSITION = 0xF1L
    private const val TIMECODE = 0xE7L
    private const val SIMPLE_BLOCK = 0xA3L
    private const val BLOCK = 0xA1L

    private class Bytes {
        private var buf = ByteArray(256)
        var size = 0; private set
        private fun room(n: Int) { if (size + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + n)) }
        fun u8(v: Int) { room(1); buf[size++] = v.toByte() }
        fun u16(v: Int) { u8(v shr 8); u8(v) }
        fun u32(v: Long) { u16((v shr 16).toInt() and 0xFFFF); u16(v.toInt() and 0xFFFF) }
        fun u64(v: Long) { u32(v ushr 32); u32(v and 0xFFFFFFFFL) }
        fun zeros(n: Int) { room(n); size += n } // the buffer is zeroed as it grows
        fun ascii(s: String) { s.forEach { u8(it.code) } }
        fun bytes(b: ByteArray, from: Int, n: Int) { room(n); b.copyInto(buf, size, from, from + n); size += n }
        fun ftyp() { ascii("isom"); u32(0x200); ascii("isom"); ascii("iso6"); ascii("mp41") }
        fun matrix() { longArrayOf(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000).forEach(::u32) }
        fun box(type: String, body: Bytes.() -> Unit) { val b = Bytes().apply(body); u32(8L + b.size); ascii(type); bytes(b.toByteArray(), 0, b.size) }
        fun full(type: String, flags: Int = 0, version: Int = 0, body: Bytes.() -> Unit) =
            box(type) { u32((version.toLong() shl 24) or flags.toLong()); body() }
        fun toByteArray() = buf.copyOf(size)
    }

    private fun box(type: String, body: Bytes.() -> Unit): ByteArray = Bytes().apply { box(type, body) }.toByteArray()
}
