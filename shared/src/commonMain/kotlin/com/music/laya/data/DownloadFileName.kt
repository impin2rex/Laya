package com.music.laya.data

import com.music.laya.data.model.Song

/**
 * What an exported download is called, on every phone: `Artist - Title.ext`.
 *
 * Artist first because a Music folder (or the Files app) is sorted by name and nothing
 * else — no tags to group by — so leading with the artist is the only thing that puts an
 * album back together in the listing.
 */
fun downloadFileName(song: Song, extension: String): String {
    val artist = sanitise(song.artist)
    val title = sanitise(song.title)
    val stem = when {
        artist.isEmpty() -> title
        title.isEmpty() -> artist
        else -> "$artist - $title"
    }.ifEmpty { song.videoId }
    return "${stem.take(MAX_STEM_CHARS).trimEnd()}.$extension"
}

/**
 * Everything a FAT32 volume, the media store, iOS or a shell would each object to for its
 * own reasons, plus the whitespace that survives them.
 */
private fun sanitise(raw: String): String = raw
    .replace(ILLEGAL, " ")
    .replace(WHITESPACE, " ")
    .trim()
    .trim('.')

private val ILLEGAL = Regex("""[\\/:*?"<>|\x00-\x1F]""")
private val WHITESPACE = Regex("""\s+""")

/** Long enough for anything real, short of the 255-byte filename ceiling. */
private const val MAX_STEM_CHARS = 120
