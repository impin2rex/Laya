package com.music.laya.data.lyrics

/** Lyrics stored in a song file's tag (or its `.lrc` sidecar), read the same way on every platform. */
object TagLyrics {
    /**
     * [raw] as lines: Apple's TTML, which a download from an Apple-sourced catalogue can carry (#98); LRC where it
     * is stamped; else the words as plain, unsynced lines — which is how most taggers store lyrics, and what an
     * MP3's `USLT` usually holds (#1020). Null when there is nothing to show.
     */
    fun linesOf(raw: String): List<LyricLine>? {
        if (TtmlLyrics.looksLike(raw)) return TtmlLyrics.parse(raw).takeIf { lines -> lines.any { it.text.isNotBlank() } }
        val synced = LrcLib.parseLrc(raw).takeIf { lines -> lines.any { it.text.isNotBlank() } }
        if (synced != null) return synced
        return raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
            .map { LyricLine(0L, it) }.toList().ifEmpty { null }
    }
}
