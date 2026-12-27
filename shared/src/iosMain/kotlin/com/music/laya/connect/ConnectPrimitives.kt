@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.music.laya.connect

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.posix.arc4random_buf
import platform.posix.memcpy

/**
 * What Laya Connect needs from Swift (iosApp/iosApp/ConnectCryptoNative.swift):
 * CryptoKit's P-256 and AES-GCM, which have no C or Objective-C API to call
 * from Kotlin. Installed at launch, before anything dials.
 */
interface ConnectCryptoNative {
    /** A new P-256 key: the raw private scalar (32 bytes), then the X9.62 uncompressed public point (65). */
    fun generateKeyPair(): List<NSData>

    /** The ECDH shared secret (the X coordinate, 32 bytes); null for a point not on the curve. */
    fun agree(privateKey: NSData, peerPublic: NSData): NSData?

    /** AES-256-GCM: the ciphertext with its 16-byte tag appended. */
    fun seal(key: NSData, nonce: NSData, plain: NSData): NSData?

    /** Null for anything forged or damaged. */
    fun open(key: NSData, nonce: NSData, sealed: NSData): NSData?
}

object IosConnectCrypto {
    var native: ConnectCryptoNative? = null
}

internal actual object ConnectPrimitives {
    private val native: ConnectCryptoNative
        get() = checkNotNull(IosConnectCrypto.native) { "ConnectCryptoNative isn't installed" }

    actual fun random(size: Int): ByteArray = ByteArray(size).also { out ->
        if (size > 0) out.usePinned { arc4random_buf(it.addressOf(0), size.toULong()) }
    }

    actual fun sha256(data: ByteArray): ByteArray = com.music.laya.platform.sha256(data)

    actual fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray = com.music.laya.platform.hmacSha256(key, data)

    actual fun generateKeyPair(): ConnectKeyPair {
        val (private, public) = native.generateKeyPair()
        return ConnectKeyPair(public.toByteArray(), private.toByteArray())
    }

    actual fun agree(own: ConnectKeyPair, peerPublic: ByteArray): ByteArray =
        native.agree((own.private as ByteArray).toNSData(), peerPublic.toNSData())?.toByteArray()
            ?: throw IllegalArgumentException("not a P-256 point")

    actual fun aesGcmSeal(key: ByteArray, iv: ByteArray, plain: ByteArray): ByteArray =
        checkNotNull(native.seal(key.toNSData(), iv.toNSData(), plain.toNSData())) { "AES-GCM seal failed" }.toByteArray()

    actual fun aesGcmOpen(key: ByteArray, iv: ByteArray, sealed: ByteArray): ByteArray? =
        native.open(key.toNSData(), iv.toNSData(), sealed.toNSData())?.toByteArray()
}

private fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    return ByteArray(size).also { out -> if (size > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) } }
}
