package com.music.laya.data

/**
 * Every free-text value in an audio file's tags, lyrics left out: comments, URLs, descriptions,
 * user-defined fields — where a downloader leaves the link it saved from (yt-dlp's purl and
 * comment). Song info looks in these for that link with [youtubeIdIn].
 *
 * Walks the tag structures themselves (ID3v2 and ID3v1, FLAC and Ogg Vorbis comments, MP4's item
 * list), through bounded reads, so only the tag regions are touched however big the file. Lyrics
 * are skipped on purpose: they quote links of their own. Anything unparseable reads as nothing.
 */
object TagText {

    /** Random access into the file: [read] returns at most [length] bytes from [offset]. */
    class Source(val size: Long, val read: (offset: Long, length: Int) -> ByteArray)

    private const val MAX_WALK_BYTES = 16 * 1024 * 1024
    private const val MAX_FIELD_BYTES = 64 * 1024

    fun of(source: Source): List<String> = runCatching {
        val magic = source.read(0, 12)
        if (magic.size < 12) return emptyList()
        val found = when {
            magic.startsWith("ID3") -> id3(source, magic)
            magic.startsWith("fLaC") -> flac(source)
            magic.copyOfRange(4, 8).startsWith("ftyp") -> mp4(source)
            magic.startsWith("OggS") -> ogg(source)
            else -> emptyList()
        }
        found + id3v1(source)
    }.getOrDefault(emptyList()).filter { it.isNotBlank() }

    private fun ByteArray.startsWith(text: String) =
        size >= text.length && text.indices.all { this[it] == text[it].code.toByte() }

    private fun latin1(bytes: ByteArray, from: Int = 0, to: Int = bytes.size): String =
        buildString(to - from) { for (i in from until to) append((bytes[i].toInt() and 0xFF).toChar()) }

    // ── ID3v2 (MP3, and some others) ───────────────────────────────────────

    private fun id3(source: Source, magic: ByteArray): List<String> {
        val version = magic[3].toInt() and 0xFF
        if (version !in 2..4) return emptyList()
        val unsync = magic[5].toInt() and 0x80 != 0
        val tagSize = syncsafe(magic, 6)
        if (tagSize <= 0 || tagSize > MAX_WALK_BYTES) return emptyList()
        val tag = source.read(10, tagSize)
        val idLen = if (version == 2) 3 else 4
        val headLen = if (version == 2) 6 else 10
        var pos = 0
        if (version > 2 && magic[5].toInt() and 0x40 != 0 && tag.size >= 4) {
            // Extended header: v2.3 counts the size field itself, v2.4 doesn't, and both ship.
            val declared = if (version == 4) syncsafe(tag, 0) else u32(tag, 0)
            pos = listOf(declared, declared + 4, 6, 10).firstOrNull { at ->
                at in 0..tag.size - idLen && latin1(tag, at, at + idLen).all { it.isLetterOrDigit() }
            } ?: return emptyList()
        }
        val texts = mutableListOf<String>()
        while (pos + headLen <= tag.size) {
            val id = latin1(tag, pos, pos + idLen)
            if (!id.all { it.isUpperCase() || it.isDigit() }) break // padding
            val size = when (version) {
                2 -> u24(tag, pos + 3)
                4 -> syncsafe(tag, pos + 4)
                else -> u32(tag, pos + 4)
            }
            if (size <= 0 || pos + headLen + size > tag.size) break
            val flags = if (version == 2) 0 else tag[pos + 9].toInt() and 0xFF
            var payload = tag.copyOfRange(pos + headLen, pos + headLen + size)
            pos += headLen + size
            // Compressed or encrypted frames can't be read here; skip them, not the tag.
            val packed = if (version == 4) flags and 0x0C != 0 else flags and 0xC0 != 0
            if (packed || size > MAX_FIELD_BYTES) continue
            if (unsync || (version == 4 && flags and 0x02 != 0)) payload = deunsync(payload)
            if (version == 4 && flags and 0x01 != 0) payload = payload.copyOfRange(minOf(4, payload.size), payload.size)
            frameText(id, payload, version)?.let(texts::add)
        }
        return texts
    }

    /** A text, URL or comment frame's words; null for the rest, lyrics included. */
    private fun frameText(id: String, payload: ByteArray, version: Int): String? {
        if (payload.isEmpty()) return null
        val lyrics = if (version == 2) id == "ULT" || id == "SLT" else id == "USLT" || id == "SYLT"
        if (lyrics) return null
        val comment = if (version == 2) id == "COM" else id == "COMM"
        val userUrl = if (version == 2) id == "WXX" else id == "WXXX"
        return when {
            // Encoding, language, description, then the comment itself.
            comment -> if (payload.size > 4) decode(payload[0], payload, 4) else null
            userUrl -> decode(payload[0], payload, 1) + " " + latin1(payload, 1)
            id.startsWith("W") -> latin1(payload)
            id.startsWith("T") -> decode(payload[0], payload, 1)
            else -> null
        }
    }

    /** ID3 text in its declared encoding, every null-separated part kept (a TXXX's name and value). */
    private fun decode(encoding: Byte, bytes: ByteArray, from: Int): String {
        if (from >= bytes.size) return ""
        val body = bytes.copyOfRange(from, bytes.size)
        return when (encoding.toInt()) {
            1 -> utf16(body, bigEndian = !(body.size >= 2 && body[0] == 0xFF.toByte() && body[1] == 0xFE.toByte()))
            2 -> utf16(body, bigEndian = true)
            3 -> body.decodeToString()
            else -> latin1(body)
        }.replace('\u0000', ' ')
    }

    private fun utf16(bytes: ByteArray, bigEndian: Boolean): String = buildString {
        var i = 0
        while (i + 1 < bytes.size) {
            val a = bytes[i].toInt() and 0xFF
            val b = bytes[i + 1].toInt() and 0xFF
            val c = if (bigEndian) (a shl 8) or b else (b shl 8) or a
            if (c != 0xFEFF) append(c.toChar())
            i += 2
        }
    }

    private fun deunsync(bytes: ByteArray): ByteArray {
        val out = ByteArray(bytes.size)
        var w = 0
        var r = 0
        while (r < bytes.size) {
            out[w++] = bytes[r]
            if (bytes[r] == 0xFF.toByte() && r + 1 < bytes.size && bytes[r + 1] == 0.toByte()) r++
            r++
        }
        return out.copyOf(w)
    }

    /** The 30-byte comment of an ID3v1 tag in the file's last 128 bytes. */
    private fun id3v1(source: Source): List<String> {
        if (source.size < 128) return emptyList()
        val tail = source.read(source.size - 128, 128)
        if (tail.size < 128 || !tail.startsWith("TAG")) return emptyList()
        return listOf(latin1(tail, 97, 127).trimEnd('\u0000', ' '))
    }

    // ── Vorbis comments (FLAC, Ogg Vorbis, Opus) ───────────────────────────

    private fun flac(source: Source): List<String> {
        var at = 4L
        while (at < minOf(source.size, MAX_WALK_BYTES.toLong())) {
            val head = source.read(at, 4)
            if (head.size < 4) return emptyList()
            val last = head[0].toInt() and 0x80 != 0
            val type = head[0].toInt() and 0x7F
            val length = u24(head, 1)
            if (type == 4) return vorbisComments(source.read(at + 4, minOf(length, MAX_WALK_BYTES)), 0)
            if (last) return emptyList()
            at += 4 + length
        }
        return emptyList()
    }

    private fun ogg(source: Source): List<String> {
        var at = 0L
        var packet = ByteArray(0)
        var pages = 0
        while (pages++ < 64 && at < MAX_WALK_BYTES) {
            val head = source.read(at, 27)
            if (head.size < 27 || !head.startsWith("OggS")) return emptyList()
            val continued = head[5].toInt() and 0x01 != 0
            val count = head[26].toInt() and 0xFF
            val table = source.read(at + 27, count)
            if (table.size < count) return emptyList()
            val bodyLen = table.sumOf { it.toInt() and 0xFF }
            val body = source.read(at + 27 + count, bodyLen)
            packet = if (continued) packet + body else body
            at += 27 + count + bodyLen
            if (table.isNotEmpty() && table.last().toInt() and 0xFF < 255) {
                if (packet.size > 7 && packet[0] == 0x03.toByte() && latin1(packet, 1, 7) == "vorbis") {
                    return vorbisComments(packet, 7)
                }
                if (packet.size > 8 && latin1(packet, 0, 8) == "OpusTags") return vorbisComments(packet, 8)
                packet = ByteArray(0)
            }
        }
        return emptyList()
    }

    /** "KEY=value" fields after a vendor string, little-endian lengths; lyrics fields skipped. */
    private fun vorbisComments(block: ByteArray, start: Int): List<String> {
        var pos = start
        fun u32le(): Int {
            if (pos + 4 > block.size) return -1
            val v = (block[pos].toInt() and 0xFF) or ((block[pos + 1].toInt() and 0xFF) shl 8) or
                ((block[pos + 2].toInt() and 0xFF) shl 16) or ((block[pos + 3].toInt() and 0xFF) shl 24)
            pos += 4
            return v
        }
        val vendor = u32le()
        if (vendor < 0 || pos + vendor > block.size) return emptyList()
        pos += vendor
        val count = u32le()
        val texts = mutableListOf<String>()
        repeat(count.coerceIn(0, 4096)) {
            val length = u32le()
            if (length < 0 || pos + length > block.size) return texts
            val field = block.decodeToString(pos, pos + length)
            pos += length
            val key = field.substringBefore('=').uppercase()
            if (length <= MAX_FIELD_BYTES && "LYRICS" !in key && key != "METADATA_BLOCK_PICTURE") {
                texts += field.substringAfter('=')
            }
        }
        return texts
    }

    // ── MP4 / M4A item list ────────────────────────────────────────────────

    private class Box(val type: String, val start: Long, val end: Long)

    private fun boxes(source: Source, from: Long, until: Long): List<Box> {
        val found = mutableListOf<Box>()
        var at = from
        while (at + 8 <= until && found.size < 512) {
            val head = source.read(at, 16)
            if (head.size < 8) break
            var size = u32(head, 0).toLong() and 0xFFFFFFFFL
            var headerLen = 8L
            if (size == 1L && head.size >= 16) {
                size = u64(head, 8)
                headerLen = 16
            } else if (size == 0L) {
                size = until - at
            }
            if (size < headerLen || at + size > until) break
            found += Box(latin1(head, 4, 8), at + headerLen, at + size)
            at += size
        }
        return found
    }

    private fun mp4(source: Source): List<String> {
        fun child(parent: Box?, type: String, skip: Long = 0) =
            parent?.let { boxes(source, it.start + skip, it.end).firstOrNull { b -> b.type == type } }
        val moov = boxes(source, 0, source.size).firstOrNull { it.type == "moov" }
        // meta is a full box: 4 version and flag bytes come before its children.
        val ilst = child(child(child(moov, "udta"), "meta"), "ilst", skip = 4) ?: return emptyList()
        val texts = mutableListOf<String>()
        for (item in boxes(source, ilst.start, ilst.end)) {
            // ©lyr is lyrics; covr is the picture.
            if (item.type == "\u00A9lyr" || item.type == "covr") continue
            for (data in boxes(source, item.start, item.end)) {
                // A "----" item's mean and name, and every item's data, all hold text.
                val length = (data.end - data.start).toInt()
                if (length <= 0 || length > MAX_FIELD_BYTES) continue
                val body = source.read(data.start, length)
                when (data.type) {
                    "data" -> if (body.size > 8 && u32(body, 0) and 0xFFFFFF == 1) texts += body.decodeToString(8, body.size)
                    "name" -> if (body.size > 4) texts += body.decodeToString(4, body.size)
                }
            }
        }
        return texts
    }

    // ── Numbers ────────────────────────────────────────────────────────────

    private fun syncsafe(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0x7F) shl 21) or ((b[at + 1].toInt() and 0x7F) shl 14) or
            ((b[at + 2].toInt() and 0x7F) shl 7) or (b[at + 3].toInt() and 0x7F)

    private fun u24(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 16) or ((b[at + 1].toInt() and 0xFF) shl 8) or (b[at + 2].toInt() and 0xFF)

    private fun u32(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
            ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)

    private fun u64(b: ByteArray, at: Int): Long =
        ((u32(b, at).toLong() and 0xFFFFFFFFL) shl 32) or (u32(b, at + 4).toLong() and 0xFFFFFFFFL)
}
