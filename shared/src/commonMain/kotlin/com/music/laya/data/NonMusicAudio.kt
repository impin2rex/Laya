package com.music.laya.data

/**
 * "Filter non-music audio" (Settings › Local Music): what a file on the device is judged by when it says nothing
 * else about itself. Android adds MediaStore's own flags on top; iOS adds the file's genre tag.
 */
object NonMusicAudio {
    /** Shorter than this is a sound effect, notification or voice note, not a song. */
    const val MIN_MUSIC_MS = 30_000L

    private val folders = listOf(
        "/alarms/",
        "/notifications/",
        "/ringtones/",
        "/podcasts/",
        "/audiobooks/",
        "/recordings/",
        "/voice recorder/",
        "/voice memos/",
        "/sound_recorder/",
        "/call_rec/",
        "/whatsapp voice notes/",
    )

    /** A recorder's default name: iOS Voice Memos ("New Recording 3"), Android's recorder, WhatsApp's "PTT-20240101-…". */
    private val recorderName = Regex("""^((new |audio )?recording|voice memo)( \d+)?$|^ptt-\d{8}""", RegexOption.IGNORE_CASE)

    /** Whether the file at [path], [durationMs] long (0 when unknown), is a recording, podcast or system sound. */
    fun isNonMusic(path: String, durationMs: Long): Boolean {
        if (durationMs in 1 until MIN_MUSIC_MS) return true
        val normalized = path.replace('\\', '/').lowercase()
        if (folders.any(normalized::contains)) return true
        return recorderName.containsMatchIn(normalized.substringAfterLast('/').substringBeforeLast('.'))
    }

    /** A genre tag that says the file is talk rather than music. */
    fun isNonMusicGenre(genre: String?): Boolean =
        genre != null && listOf("podcast", "audiobook", "spoken", "speech").any { genre.contains(it, ignoreCase = true) }
}
