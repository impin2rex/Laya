package com.music.laya.connect

import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.interfaces.ECPublicKey
import java.security.spec.ECPrivateKeySpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Laya Connect's crypto against the vector `scripts/connect_vector.py`
 * derives with Python's `cryptography`. A difference here is two devices that
 * can never pair, so the script and this test change together or not at all.
 */
class ConnectCryptoTest {

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val clientPub = hex(
        "040217e617f0b6443928278f96999e69a23a4f2c152bdf6d6cdf66e5b80282d4ed" +
            "194a7debcb97712d2dda3ca85aa8765a56f45fc758599652f2897c65306e5794",
    )
    private val serverPub = hex(
        "04d65a93977caa3d1b081852ff57a79e465f1660577304baead505dd3a48589cf3" +
            "50185e895372df6221ea3a137557e473fddb6755f05bd507c3c533fce9c91285",
    )
    private val clientNonce = hex("000102030405060708090a0b0c0d0e0f")
    private val serverNonce = hex("101112131415161718191a1b1c1d1e1f")

    /** A fixed key pair: the private scalar from the vector, the public point derived from it. */
    private fun keyPair(privateHex: String): ConnectKeyPair {
        val params = (KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair().public as ECPublicKey).params
        val d = BigInteger(1, hex(privateHex))
        val private = KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(d, params))
        val public = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(multiply(params.generator, d, params), params))
        return connectKeyPairOf(KeyPair(public, private))
    }

    /** d·G on P-256, affine double-and-add: slow, and only ever for the two fixed keys above. */
    private fun multiply(g: ECPoint, d: BigInteger, params: java.security.spec.ECParameterSpec): ECPoint {
        val p = (params.curve.field as java.security.spec.ECFieldFp).p
        val a = params.curve.a
        fun add(x: ECPoint, y: ECPoint): ECPoint {
            if (x == ECPoint.POINT_INFINITY) return y
            if (y == ECPoint.POINT_INFINITY) return x
            val lambda = if (x == y) {
                x.affineX.pow(2).multiply(BigInteger.valueOf(3)).add(a).multiply(x.affineY.shiftLeft(1).modInverse(p))
            } else {
                if (x.affineX == y.affineX) return ECPoint.POINT_INFINITY
                y.affineY.subtract(x.affineY).multiply(y.affineX.subtract(x.affineX).modInverse(p))
            }.mod(p)
            val rx = lambda.pow(2).subtract(x.affineX).subtract(y.affineX).mod(p)
            val ry = lambda.multiply(x.affineX.subtract(rx)).subtract(x.affineY).mod(p)
            return ECPoint(rx, ry)
        }
        var result = ECPoint.POINT_INFINITY
        for (i in d.bitLength() - 1 downTo 0) {
            result = add(result, result)
            if (d.testBit(i)) result = add(result, g)
        }
        return result
    }

    @Test
    fun matchesTheReferenceVector() {
        val client = keyPair("11".repeat(32))
        val server = keyPair("22".repeat(32))
        assertContentEquals(clientPub, client.publicRaw)
        assertContentEquals(serverPub, server.publicRaw)

        val shared = ConnectCrypto.agree(client, serverPub)
        assertContentEquals(hex("ccfc261f58193c98ca4ad4a53bbac6f0ee29bc4d48438090446908622ca79af6"), shared)
        // The listener reaches the same secret from its side.
        assertContentEquals(shared, ConnectCrypto.agree(server, clientPub))

        val transcript = ConnectCrypto.transcript("pc-1", "phone-1", clientNonce, serverNonce, clientPub, serverPub)
        assertContentEquals(hex("c892d8f993d1398392f3e1271bd889f6f65530b60abe21bdb5d351b97df123b0"), transcript)
        assertEquals("014848", ConnectCrypto.pairingCode(shared, transcript))

        val key = ConnectCrypto.pairingKey(shared, transcript)
        assertContentEquals(hex("4702305aff44f4b8fb0b77d521bcfb9377cca69bfdb8dfe3692fb78caa200fa2"), key)

        val (c2s, s2c) = ConnectCrypto.sessionKeys(key, clientNonce, serverNonce)
        assertContentEquals(hex("aede5c55a435042859fa81e4bf019b6ef983aa4b0d4008f108b0d5a5c727d3d1"), c2s)
        assertContentEquals(hex("3541ef1018a23c6c20edd064e1aeede7672c1eeaa7bfd551f15602164636275d"), s2c)

        // The dialler's first sealed frame, opened by the listener's side of the channel.
        val frame = hex("0000000000000001e38d6d091691b9b8ca4025910bb15a1ab3100a9ebe8951a72b68a6156a")
        val listener = ConnectCrypto.Channel(sendKey = s2c, receiveKey = c2s)
        assertEquals("{\"t\":\"ready\"}", listener.open(frame)?.decodeToString())
        // And never twice.
        assertNull(listener.open(frame))

        val dialler = ConnectCrypto.Channel(sendKey = c2s, receiveKey = s2c)
        assertContentEquals(frame, dialler.seal("{\"t\":\"ready\"}".toByteArray()))
    }

    @Test
    fun forgedFramesAreRefused() {
        val key = ByteArray(32) { 7 }
        val (c2s, s2c) = ConnectCrypto.sessionKeys(key, clientNonce, serverNonce)
        val sealed = ConnectCrypto.Channel(c2s, s2c).seal("hello".toByteArray())
        sealed[sealed.size - 1] = (sealed.last() + 1).toByte()
        assertNull(ConnectCrypto.Channel(s2c, c2s).open(sealed))
    }

    @Test
    fun durationsRoundTrip() {
        assertEquals(225_000L, parseDurationMs("3:45"))
        assertEquals(3_723_000L, parseDurationMs("1:02:03"))
        assertEquals("3:45", formatDuration(225_000L))
        assertEquals("1:02:03", formatDuration(3_723_000L))
    }
}
