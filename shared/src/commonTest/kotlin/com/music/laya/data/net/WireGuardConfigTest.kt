package com.music.laya.data.net

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WireGuardConfigTest {
    private val k1 = "yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk="
    private val k2 = "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg="

    private val sample = """
        # exported by provider
        [Interface]
        PrivateKey = $k1
        Address = 10.2.0.2/32, fd00::2/128
        DNS = 10.2.0.1
        MTU = 1280

        [Peer]
        PublicKey = $k2   # server
        AllowedIPs = 0.0.0.0/0
        AllowedIPs = ::/0
        Endpoint = 203.0.113.7:51820
        PersistentKeepalive = 25
    """.trimIndent()

    @Test fun parsesAFullProfile() {
        val c = WireGuardConfig.parse(sample)
        assertEquals(k1, c.privateKey)
        assertEquals(listOf("10.2.0.2/32", "fd00::2/128"), c.addresses)
        assertEquals(listOf("10.2.0.1"), c.dns)
        assertEquals(1280, c.mtu)
        val p = c.peers.single()
        assertEquals(k2, p.publicKey)
        assertEquals(listOf("0.0.0.0/0", "::/0"), p.allowedIps)
        assertEquals("203.0.113.7:51820", p.endpoint)
        assertEquals(25, p.keepaliveSeconds)
    }

    @Test fun toStringNeverShowsAKey() {
        val c = WireGuardConfig.parse(sample)
        assertTrue(k1 !in c.toString() && k2 !in c.toString() && k2 !in c.peers[0].toString())
        assertEquals("203.0.113.7:51820 · 10.2.0.2/32", c.summary)
    }

    @Test fun keysAreCaseInsensitiveAndCrlfIsFine() {
        val c = WireGuardConfig.parse(sample.replace("PrivateKey", "privatekey").replace("\n", "\r\n"))
        assertEquals(k1, c.privateKey)
    }

    @Test fun refusesWhatIsNotAProfile() {
        assertNull(WireGuardConfig.parseOrNull("hello"))
        assertNull(WireGuardConfig.parseOrNull(sample.replace(k1, "short")))
        assertNull(WireGuardConfig.parseOrNull(sample.replace("[Peer]", "")))
        assertNull(WireGuardConfig.parseOrNull(sample.replace("Endpoint = 203.0.113.7:51820", "Endpoint = nohost")))
        assertNull(WireGuardConfig.parseOrNull(sample.replace("10.2.0.2/32", "10.2.0.999/32")))
        assertNull(WireGuardConfig.parseOrNull(sample.replace("MTU = 1280", "MTU = 5")))
        assertFailsWith<WireGuardConfig.Companion.ParseException> { WireGuardConfig.parse("[Interface]\n") }
    }

    @Test fun endpointMayBeIpv6AndPeerMayHaveNone() {
        val c = WireGuardConfig.parse(sample.replace("203.0.113.7:51820", "[2001:db8::1]:51820"))
        assertEquals("[2001:db8::1]:51820", c.peers[0].endpoint)
        assertNull(WireGuardConfig.parse(sample.replace("Endpoint = 203.0.113.7:51820\n", "")).peers[0].endpoint)
    }

    @Test fun proxyScopeKeyRoundTripsAndDefaultsToNone() {
        ProxyScope.entries.forEach { assertEquals(it, ProxyScope.fromKey(it.key)) }
        assertEquals(ProxyScope.NONE, ProxyScope.fromKey("garbage"))
        assertEquals(ProxyScope.NONE, ProxyScope.fromKey(null))
    }
}
