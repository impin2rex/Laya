package com.music.laya.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer

/**
 * Song info for a file on the phone that isn't a download: its tags and format, read with
 * Android's own retriever, and any YouTube link a downloader left in its tags. Shared with TV,
 * which builds from these sources.
 */
internal object LocalSongInfo {

    fun install(context: Context) {
        val app = context.applicationContext
        SongInfoRepository.localFiles = { song -> read(app, song) }
    }

    private fun read(context: Context, song: com.music.laya.data.model.Song): LocalFileInfo? {
        val uri = (song.localUri ?: song.localPath?.let { Uri.fromFile(File(it)).toString() }
            ?: song.videoId.takeIf { it.startsWith("content:") || it.startsWith("file:") })
            ?.let(Uri::parse) ?: return null
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            fun key(k: Int) = retriever.extractMetadata(k)?.trim()?.takeIf { it.isNotEmpty() }
            val size = runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
            }.getOrNull()?.takeIf { it > 0 }
            return LocalFileInfo(
                album = key(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                date = date(key(MediaMetadataRetriever.METADATA_KEY_DATE)) ?: key(MediaMetadataRetriever.METADATA_KEY_YEAR),
                genre = key(MediaMetadataRetriever.METADATA_KEY_GENRE)?.takeUnless { it.matches(Regex("\\(\\d+\\)")) },
                codec = codec(key(MediaMetadataRetriever.METADATA_KEY_MIMETYPE), uri),
                bitsPerSample = if (Build.VERSION.SDK_INT >= 31) key(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull() else null,
                sampleRateHz = if (Build.VERSION.SDK_INT >= 31) key(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() else null,
                bitrateKbps = key(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let { (it / 1000).toInt() },
                sizeBytes = size,
                texts = tagText(context, uri, size),
            )
        } catch (e: Exception) {
            return null
        } finally {
            retriever.release()
        }
    }

    /** The retriever's "20190503T000000.000Z" as "2019-05-03"; its 1904 placeholder means no date. */
    private fun date(raw: String?): String? {
        val m = Regex("^(\\d{4})(\\d{2})(\\d{2})").find(raw ?: return null) ?: return null
        val (y, mo, d) = m.destructured
        return if (y == "1904" || y == "0000") null else "$y-$mo-$d"
    }

    private fun codec(mime: String?, uri: Uri): String? = when (mime?.lowercase()) {
        "audio/flac", "audio/x-flac" -> "FLAC"
        "audio/mpeg" -> "MP3"
        "audio/mp4", "audio/x-m4a", "audio/mp4a-latm", "audio/aac" -> "AAC"
        "audio/ogg", "application/ogg" -> "Ogg"
        "audio/opus" -> "Opus"
        "audio/wav", "audio/x-wav" -> "WAV"
        else -> uri.lastPathSegment?.substringAfterLast('.', "")?.takeIf { it.length in 2..4 }?.uppercase()
    }

    /** Every text tag but lyrics, walked by [TagText]: the retriever can't list comment or URL tags. */
    private fun tagText(context: Context, uri: Uri, size: Long?): List<String> = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).channel.use { channel ->
                TagText.of(
                    TagText.Source(size ?: channel.size()) { offset, length ->
                        val buffer = ByteBuffer.allocate(length.coerceAtLeast(0))
                        channel.position(offset)
                        while (buffer.hasRemaining() && channel.read(buffer) > 0) Unit
                        buffer.array().copyOf(buffer.position())
                    },
                )
            }
        }
    }.getOrNull().orEmpty()
}
