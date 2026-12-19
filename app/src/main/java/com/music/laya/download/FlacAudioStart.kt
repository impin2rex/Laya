package com.music.laya.download

/**
 * Byte offset of the first audio frame, or null if [input] isn't a FLAC.
 * Everything before it — tags, lyrics, the cover [FlacTagger] embeds — is not
 * audio, and counting it into a bitrate reads a download higher than the
 * very stream it was saved from.
 */
internal fun flacAudioStart(input: java.io.InputStream): Long? = runCatching {
    val data = java.io.DataInputStream(input)
    val magic = ByteArray(4).also(data::readFully)
    if (!magic.contentEquals("fLaC".toByteArray(Charsets.US_ASCII))) return null
    var offset = 4L
    while (true) {
        val header = data.readInt() // flags byte + 24-bit length
        val length = header and 0xFFFFFF
        data.readFully(ByteArray(length))
        offset += 4 + length
        if (header < 0) return offset // bit 7 of the flags: last block
    }
    @Suppress("UNREACHABLE_CODE") null
}.getOrNull()
