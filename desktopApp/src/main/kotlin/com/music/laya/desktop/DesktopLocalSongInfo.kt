package com.music.laya.desktop

import com.music.laya.data.LocalFileInfo
import com.music.laya.data.model.Song
import java.nio.file.Files
import java.nio.file.Path
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avutil.AVDictionary
import org.bytedeco.ffmpeg.avutil.AVDictionaryEntry
import org.bytedeco.ffmpeg.global.avcodec.avcodec_get_name
import org.bytedeco.ffmpeg.global.avformat.av_find_best_stream
import org.bytedeco.ffmpeg.global.avformat.avformat_close_input
import org.bytedeco.ffmpeg.global.avformat.avformat_find_stream_info
import org.bytedeco.ffmpeg.global.avformat.avformat_open_input
import org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_AUDIO
import org.bytedeco.ffmpeg.global.avutil.AV_DICT_IGNORE_SUFFIX
import org.bytedeco.ffmpeg.global.avutil.av_dict_get

/**
 * Song info for a file on this computer: its tags and format, read by the FFmpeg that plays it,
 * and every tag value, where a downloader may have left the YouTube link it saved from
 * (yt-dlp's purl and comment).
 */
internal object DesktopLocalSongInfo {

    fun read(song: Song): LocalFileInfo? {
        val path = song.localPath ?: return null
        val format = AVFormatContext(null)
        if (avformat_open_input(format, path, null, null as AVDictionary?) < 0) return null
        try {
            avformat_find_stream_info(format, null as AVDictionary?)
            val index = av_find_best_stream(format, AVMEDIA_TYPE_AUDIO, -1, -1, null as org.bytedeco.ffmpeg.avcodec.AVCodec?, 0)
            val stream = if (index >= 0) format.streams(index) else null
            // FLAC and Ogg keep their tags on the stream, MP3 and MP4 on the container.
            val tags = entries(format.metadata()) + (stream?.let { entries(it.metadata()) } ?: emptyList())
            fun tag(vararg keys: String) = keys.firstNotNullOfOrNull { key ->
                tags.firstOrNull { it.first.equals(key, ignoreCase = true) }?.second?.trim()?.takeIf { it.isNotEmpty() }
            }
            val parameters = stream?.codecpar()
            return LocalFileInfo(
                album = tag("album"),
                date = tag("date", "year", "originaldate"),
                genre = tag("genre"),
                codec = parameters?.let { avcodec_get_name(it.codec_id())?.string }?.let(::codecName),
                bitsPerSample = parameters?.bits_per_raw_sample()?.takeIf { it > 0 },
                sampleRateHz = parameters?.sample_rate()?.takeIf { it > 0 },
                bitrateKbps = format.bit_rate().takeIf { it > 0 }?.let { (it / 1000).toInt() },
                sizeBytes = runCatching { Files.size(Path.of(path)) }.getOrNull(),
                // Lyrics quote links of their own (FFmpeg names them "lyrics", "lyrics-eng", "UNSYNCEDLYRICS").
                texts = tags.filterNot { it.first.contains("lyric", ignoreCase = true) }.map { it.second },
            )
        } finally {
            avformat_close_input(format)
        }
    }

    private fun entries(dictionary: AVDictionary?): List<Pair<String, String>> {
        if (dictionary == null) return emptyList()
        val found = mutableListOf<Pair<String, String>>()
        var entry: AVDictionaryEntry? = null
        while (true) {
            entry = av_dict_get(dictionary, "", entry, AV_DICT_IGNORE_SUFFIX) ?: break
            val key = entry.key()?.string ?: continue
            val value = entry.value()?.string ?: continue
            found += key to value
        }
        return found
    }

    private fun codecName(name: String): String = when (name) {
        "mp3", "mp3float" -> "MP3"
        "aac" -> "AAC"
        "alac" -> "ALAC"
        "flac" -> "FLAC"
        "opus" -> "Opus"
        "vorbis" -> "Vorbis"
        else -> name.uppercase()
    }
}
