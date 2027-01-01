package com.music.laya.connect

import com.music.laya.data.model.Song
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * Laya Connect is adapted from BitChord Connect (TeamBitChord/BitChord, GPL-3.0):
 * the same handshake, messages and crypto, under Laya's own service name and
 * key labels so a Laya device and a BitChord one never pair by accident.
 */

/**
 * Laya Connect: two Laya devices on the same network, one playing and the
 * other its remote.
 *
 * One side listens (a WebSocket at [PATH], advertised over mDNS as
 * [SERVICE_TYPE]) and the other dials. After the handshake both are equal:
 * whichever device is *playing* publishes [State] and [Queue] as they change,
 * the other mirrors them and sends [Control]s, and [Load] hands playback over.
 * The receiver plays the queue it is given and becomes the one publishing.
 *
 * ## Handshake (text frames, in the clear)
 * 1. dialler → [Hello]; listener → [Hello] with [Hello.known].
 * 2. Both hold a key for the other: each sends [Ready], sealed (below).
 * 3. Otherwise the dialler sends [PairOffer] with its public key, the listener
 *    answers [PairOffer] with its own, and both show [ConnectCrypto.pairingCode].
 *    The listener's user accepts, and the listener's sealed [Ready] is what
 *    tells the dialler to keep the key. Declining is an [ConnectError] then a close.
 *
 * ## Session (binary frames, sealed by [ConnectCrypto.Channel])
 * Everything after the handshake. See [ConnectLink].
 */
object ConnectProtocol {
    const val VERSION = 1
    const val SERVICE_TYPE = "_laya._tcp"
    const val DEFAULT_PORT = 47241
    const val PATH = "/connect"

    /** Tracks either side sends ahead of the playing one; a queue past it is cut. */
    const val QUEUE_AHEAD = 150

    /** And behind it, so "previous" has somewhere to go. */
    const val QUEUE_BEHIND = 20

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        classDiscriminator = "t"
    }

    fun encode(message: ConnectMessage): String = json.encodeToString(ConnectMessage.serializer(), message)

    /** Null for anything this version doesn't know: a newer peer's extra messages are skipped, not fatal. */
    fun decode(text: String): ConnectMessage? =
        runCatching { json.decodeFromString(ConnectMessage.serializer(), text) }.getOrNull()
}

@Serializable
sealed interface ConnectMessage

@Serializable
@SerialName("hello")
data class Hello(
    val v: Int = ConnectProtocol.VERSION,
    val id: String,
    val name: String,
    /** android, ios, windows, macos, linux. */
    val platform: String,
    /** phone, tablet, tv, laptop, desktop. */
    val form: String,
    val app: String = "",
    /** Base64, [ConnectCrypto.NONCE_BYTES] of it. */
    val nonce: String,
    /** Listener only: whether it holds a pairing key for the dialler. */
    val known: Boolean? = null,
) : ConnectMessage

@Serializable
@SerialName("pair")
data class PairOffer(
    /** Base64 X9.62 uncompressed P-256 point. */
    val pub: String,
) : ConnectMessage

@Serializable
@SerialName("ready")
data class Ready(val name: String? = null) : ConnectMessage

@Serializable
@SerialName("error")
data class ConnectError(
    /** declined, busy, version, unplayable, unpaired. */
    val code: String,
    val message: String? = null,
) : ConnectMessage

@Serializable
@SerialName("ping")
data class Ping(val at: Long) : ConnectMessage

@Serializable
@SerialName("pong")
data class Pong(val at: Long) : ConnectMessage

/** A track either side can play: [id] is a YouTube video id. */
@Serializable
data class ConnectTrack(
    val id: String,
    val title: String,
    val artist: String = "",
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationMs: Long? = null,
    val thumbnail: String? = null,
    val explicit: Boolean = false,
    val video: Boolean = false,
)

@Serializable
@SerialName("state")
data class State(
    /** Something is loaded and this device is the one playing it. */
    val active: Boolean,
    val playing: Boolean,
    val buffering: Boolean = false,
    /** It played the last track and stopped. */
    val ended: Boolean = false,
    val track: ConnectTrack? = null,
    /** As of the moment the frame was sent. */
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** 0..1. */
    val volume: Float = 1f,
    /** off, all, one. */
    val repeat: String = "off",
    val shuffle: Boolean = false,
    /**
     * How fast the track's own clock runs: 1, except while automix
     * tempo-matches two tracks. The other device runs its playhead at this
     * rate between frames, so its bar keeps step through a mix.
     */
    val rate: Float = 1f,
) : ConnectMessage

@Serializable
@SerialName("queue")
data class Queue(
    /** A window of the queue: [index] is the playing track's place in it. */
    val tracks: List<ConnectTrack>,
    val index: Int,
) : ConnectMessage

/** "Play this here": the sender stops being the speaker and becomes the remote. */
@Serializable
@SerialName("load")
data class Load(
    val tracks: List<ConnectTrack>,
    val index: Int,
    val positionMs: Long,
    val playing: Boolean,
    val repeat: String = "off",
    val shuffle: Boolean = false,
) : ConnectMessage

@Serializable
@SerialName("control")
data class Control(
    /**
     * play, pause, seek, next, previous, jump, volume, repeat, shuffle, stop,
     * autoplay; sync: change nothing, only report State and Queue now. An
     * action the receiver doesn't know is ignored.
     */
    val action: String,
    val positionMs: Long? = null,
    /** jump: the track to move to, by id, as the last [Queue] listed it. */
    val id: String? = null,
    /** jump: its place in that [Queue], to tell repeats of one track apart. */
    val index: Int? = null,
    /** volume: 0..1. */
    val volume: Float? = null,
    /** repeat: off, all, one. */
    val repeat: String? = null,
    /** shuffle: on or off. */
    val shuffle: Boolean? = null,
    /** autoplay: AutoPlay on or off; a setting both devices share, sent whenever either changes it. */
    val autoplay: Boolean? = null,
) : ConnectMessage

/** The sender has taken the music back; the receiver stops being the speaker. */
@Serializable
@SerialName("release")
data class Release(val stop: Boolean = true) : ConnectMessage

/** The sender renamed itself. */
@Serializable
@SerialName("device")
data class DeviceInfo(val name: String) : ConnectMessage

/** What another device needs to find and show one of this device's tracks. */
fun Song.toConnect() = ConnectTrack(
    id = videoId,
    title = title,
    artist = artist,
    artistId = artistId,
    album = albumName,
    albumId = albumId,
    durationMs = durationText?.let(::parseDurationMs),
    thumbnail = thumbnailUrl,
    explicit = isExplicit == true,
    video = isVideo,
)

fun ConnectTrack.toSong() = Song(
    videoId = id,
    title = title,
    artist = artist,
    thumbnailUrl = thumbnail,
    durationText = durationMs?.let(::formatDuration),
    artistId = artistId,
    albumId = albumId,
    albumName = album,
    isVideo = video,
    isExplicit = explicit,
)

/** "3:45" or "1:02:03" to milliseconds. */
fun parseDurationMs(text: String): Long? {
    val parts = text.trim().split(':').map { it.toLongOrNull() ?: return null }
    if (parts.isEmpty() || parts.size > 3) return null
    return parts.fold(0L) { acc, n -> acc * 60 + n } * 1000
}

fun formatDuration(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
}

private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")

/** A YouTube video id: the only kind of track another device can play by itself. */
fun isPortable(id: String): Boolean = VIDEO_ID.matches(id)
