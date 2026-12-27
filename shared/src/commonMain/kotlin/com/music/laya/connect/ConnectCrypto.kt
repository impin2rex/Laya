package com.music.laya.connect

/** A P-256 key pair: the public half as an X9.62 uncompressed point, the private half opaque to common code. */
class ConnectKeyPair internal constructor(
    /** 0x04, then X and Y, 32 bytes each. */
    val publicRaw: ByteArray,
    internal val private: Any,
)

/**
 * What each platform supplies to [ConnectCrypto]: the JVM's java.security
 * (Android, desktop) and iOS's CryptoKit, through Swift.
 */
internal expect object ConnectPrimitives {
    fun random(size: Int): ByteArray
    fun sha256(data: ByteArray): ByteArray
    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray
    fun generateKeyPair(): ConnectKeyPair

    /** The shared X coordinate, 32 bytes. Throws for a point that isn't on the curve. */
    fun agree(own: ConnectKeyPair, peerPublic: ByteArray): ByteArray

    /** The ciphertext with its 16-byte tag appended. */
    fun aesGcmSeal(key: ByteArray, iv: ByteArray, plain: ByteArray): ByteArray

    /** Null for anything forged or damaged. */
    fun aesGcmOpen(key: ByteArray, iv: ByteArray, sealed: ByteArray): ByteArray?
}

/**
 * The cryptography of Laya Connect, adapted from BitChord Connect's
 * (TeamBitChord/BitChord, GPL-3.0) with Laya's own labels. Every platform
 * must produce `ConnectCryptoTest`'s vector, which `scripts/connect_vector.py`
 * derives independently: change them together.
 *
 * - **Pairing** is an ephemeral P-256 ECDH. Both screens show a six-digit
 *   code taken from the shared secret and everything both sides said, so a
 *   device in the middle shows different codes and the listener says no.
 * - **The pairing key** comes out of the same secret and is kept by both.
 * - **Each connection** derives two AES-256-GCM keys from the pairing key and
 *   both hellos' nonces, one per direction, so a recorded session can't be
 *   replayed into a new one. A frame is an 8-byte counter and the sealed JSON;
 *   the counter is the nonce's tail and only ever goes up.
 */
object ConnectCrypto {

    private const val PAIR_CONTEXT = "laya-connect/v1 pair"
    private const val KEY_INFO = "laya-connect/v1 key"
    private const val SESSION_INFO = "laya-connect/v1 session"
    const val NONCE_BYTES = 16
    private const val TAG_BYTES = 16

    fun nonce(): ByteArray = ConnectPrimitives.random(NONCE_BYTES)

    fun randomId(): String = ConnectPrimitives.random(12).toHex()

    // ---- P-256 ----------------------------------------------------------------

    fun generateKeyPair(): ConnectKeyPair = ConnectPrimitives.generateKeyPair()

    /** The shared secret with [peerPublic], an uncompressed point. Throws for anything else. */
    fun agree(own: ConnectKeyPair, peerPublic: ByteArray): ByteArray {
        require(peerPublic.size == 65 && peerPublic[0] == 4.toByte()) { "not an uncompressed P-256 point" }
        return ConnectPrimitives.agree(own, peerPublic)
    }

    // ---- Pairing ----------------------------------------------------------------

    /** What both sides hash: who they are, what they said, in the dialler's order. */
    fun transcript(
        clientId: String,
        serverId: String,
        clientNonce: ByteArray,
        serverNonce: ByteArray,
        clientPub: ByteArray,
        serverPub: ByteArray,
    ): ByteArray {
        val zero = byteArrayOf(0)
        return ConnectPrimitives.sha256(
            PAIR_CONTEXT.encodeToByteArray() + zero +
                clientId.encodeToByteArray() + zero +
                serverId.encodeToByteArray() + zero +
                clientNonce + serverNonce + clientPub + serverPub,
        )
    }

    /** The six digits both screens show. */
    fun pairingCode(shared: ByteArray, transcript: ByteArray): String {
        val mac = ConnectPrimitives.hmacSha256(shared, transcript)
        val n = ((mac[0].toInt() and 0xff) shl 24 or ((mac[1].toInt() and 0xff) shl 16) or
            ((mac[2].toInt() and 0xff) shl 8) or (mac[3].toInt() and 0xff)) and 0x7fffffff
        return (n % 1_000_000).toString().padStart(6, '0')
    }

    fun pairingKey(shared: ByteArray, transcript: ByteArray): ByteArray =
        hkdf(shared, transcript, KEY_INFO.encodeToByteArray(), 32)

    // ---- Sessions -------------------------------------------------------------------

    /** The dialler's sending key and the listener's, in that order. */
    fun sessionKeys(pairingKey: ByteArray, clientNonce: ByteArray, serverNonce: ByteArray): Pair<ByteArray, ByteArray> {
        val okm = hkdf(pairingKey, clientNonce + serverNonce, SESSION_INFO.encodeToByteArray(), 64)
        return okm.copyOfRange(0, 32) to okm.copyOfRange(32, 64)
    }

    /**
     * One direction each way of a session: seals with an ever-rising counter,
     * opens only ones above the last. Each direction is used by one coroutine
     * at a time (the handshake, then the link's writer or its reader).
     */
    class Channel(private val sendKey: ByteArray, private val receiveKey: ByteArray) {
        private var sent = 0L
        private var received = 0L

        fun seal(plain: ByteArray): ByteArray {
            val counter = ++sent
            return counter.toBytes() + ConnectPrimitives.aesGcmSeal(sendKey, iv(counter), plain)
        }

        /** Null for anything forged, damaged or replayed. */
        fun open(frame: ByteArray): ByteArray? {
            if (frame.size < 8 + TAG_BYTES) return null
            val counter = frame.readLong()
            if (counter <= received) return null
            val plain = ConnectPrimitives.aesGcmOpen(receiveKey, iv(counter), frame.copyOfRange(8, frame.size)) ?: return null
            received = counter
            return plain
        }

        private fun iv(counter: Long) = ByteArray(4) + counter.toBytes()
    }

    // ---- Primitives -------------------------------------------------------------------

    /** RFC 5869, as Node's `hkdfSync('sha256', …)`. An empty salt is 32 zero bytes. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = ConnectPrimitives.hmacSha256(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
        val out = ByteArray(length)
        var previous = ByteArray(0)
        var written = 0
        var block = 1
        while (written < length) {
            previous = ConnectPrimitives.hmacSha256(prk, previous + info + byteArrayOf(block.toByte()))
            val n = minOf(previous.size, length - written)
            previous.copyInto(out, written, 0, n)
            written += n
            block++
        }
        return out
    }

    private fun Long.toBytes() = ByteArray(8) { i -> (this ushr (56 - 8 * i)).toByte() }

    private fun ByteArray.readLong(): Long {
        var value = 0L
        for (i in 0 until 8) value = (value shl 8) or (this[i].toLong() and 0xff)
        return value
    }

    private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}
