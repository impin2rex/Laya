package com.music.laya.connect

import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** [ConnectCrypto]'s primitives on the JVM (Android and desktop): java.security. */
internal actual object ConnectPrimitives {
    private val random = SecureRandom()

    actual fun random(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)

    actual fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    actual fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }

    actual fun generateKeyPair(): ConnectKeyPair =
        connectKeyPairOf(KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair())

    /** What Node's `ECDH.computeSecret` answers: the X coordinate, 32 bytes. */
    actual fun agree(own: ConnectKeyPair, peerPublic: ByteArray): ByteArray {
        val pair = own.private as KeyPair
        val like = pair.public as ECPublicKey
        val point = ECPoint(BigInteger(1, peerPublic.copyOfRange(1, 33)), BigInteger(1, peerPublic.copyOfRange(33, 65)))
        val peer = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, like.params))
        return KeyAgreement.getInstance("ECDH").run {
            init(pair.private)
            doPhase(peer, true)
            generateSecret()
        }.let { if (it.size == 32) it else BigInteger(1, it).toFixed(32) }
    }

    actual fun aesGcmSeal(key: ByteArray, iv: ByteArray, plain: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            doFinal(plain)
        }

    actual fun aesGcmOpen(key: ByteArray, iv: ByteArray, sealed: ByteArray): ByteArray? = runCatching {
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            doFinal(sealed)
        }
    }.getOrNull()
}

/** A java.security key pair as Connect holds it; the test builds fixed ones this way. */
internal fun connectKeyPairOf(pair: KeyPair): ConnectKeyPair {
    val w = (pair.public as ECPublicKey).w
    return ConnectKeyPair(byteArrayOf(4) + w.affineX.toFixed(32) + w.affineY.toFixed(32), pair)
}

private fun BigInteger.toFixed(size: Int): ByteArray {
    val raw = toByteArray()
    return when {
        raw.size == size -> raw
        raw.size > size -> raw.copyOfRange(raw.size - size, raw.size)
        else -> ByteArray(size - raw.size) + raw
    }
}
