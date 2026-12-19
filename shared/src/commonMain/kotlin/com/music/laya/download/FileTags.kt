package com.music.laya.download

import okio.Buffer
import okio.FileSystem
import okio.Path

/**
 * Tags an audio file on disk in place, whichever of the three taggable containers it is (told by its first bytes,
 * not its name). A temp file beside it is moved over it at the end, so the file is never half-written.
 *
 * FLAC is streamed — only its metadata region is read — since a lossless track is the one large enough to matter;
 * MP4 and WebM are rewritten in memory, as Android's downloads always were.
 *
 * @return false when nothing was written: not a container there is a tagger for, or one it would not touch.
 */
object FileTags {
    private const val FLAC_HEAD_BYTES = 16L * 1024 * 1024

    fun write(
        path: Path,
        title: String,
        artist: String,
        album: String?,
        lyrics: String?,
        wordLyrics: String?,
        cover: ByteArray?,
        fs: FileSystem = FileSystem.SYSTEM,
    ): Boolean = runCatching {
        val head = readHead(fs, path, FLAC_HEAD_BYTES)
        val tmp = path.parent!! / "${path.name}.tagging"
        try {
            when {
                head.startsWith("fLaC") -> {
                    val rewrite = FlacTagger.header(head, title, artist, album, lyrics, cover, "image/jpeg", wordLyrics)
                        ?: return@runCatching false
                    fs.write(tmp) {
                        write(rewrite.metadata)
                        fs.read(path) { skip(rewrite.audioStart.toLong()); writeAll(this) }
                    }
                }
                head.size >= 8 && head.startsWith("ftyp", at = 4) || head.startsWith("\u001A\u0045\u00DF\u00A3") -> {
                    val bytes = fs.read(path) { readByteArray() }
                    val tagged = if (head.startsWith("ftyp", at = 4)) {
                        Mp4Tagger.tag(bytes, title, artist, album, lyrics, cover, coverIsPng = false, wordLyrics = wordLyrics)
                    } else {
                        WebmTagger.tag(bytes, title, artist, album, lyrics, cover, "image/jpeg", wordLyrics)
                    }
                    if (tagged === bytes) return@runCatching false
                    fs.write(tmp) { write(tagged) }
                }
                else -> return@runCatching false
            }
            fs.atomicMove(tmp, path)
            true
        } finally {
            fs.delete(tmp, mustExist = false)
        }
    }.getOrDefault(false)

    private fun readHead(fs: FileSystem, path: Path, max: Long): ByteArray = fs.read(path) {
        val out = Buffer()
        while (out.size < max && read(out, max - out.size) != -1L) Unit
        out.readByteArray()
    }

    private fun ByteArray.startsWith(magic: String, at: Int = 0): Boolean =
        size >= at + magic.length && magic.indices.all { this[at + it] == magic[it].code.toByte() }
}
