package com.music.laya.data.net

/**
 * A standard WireGuard `.conf` (the file `wg-quick` reads, and every provider's "download config" button),
 * parsed and checked. Only what a userspace tunnel needs is kept; `PostUp`, `Table` and the other wg-quick
 * extras are ignored, as there is no routing table to touch.
 *
 * [toString] never prints a key, so a log line or an error dialog can't leak one.
 */
data class WireGuardConfig(
    val privateKey: String,
    /** The tunnel's own addresses, CIDR as written (`10.2.0.2/32`). */
    val addresses: List<String>,
    val dns: List<String>,
    val mtu: Int?,
    val peers: List<Peer>,
) {
    data class Peer(
        val publicKey: String,
        val presharedKey: String?,
        val allowedIps: List<String>,
        /** `host:port`; a bracketed `[v6]:port` stays as written. */
        val endpoint: String?,
        val keepaliveSeconds: Int?,
    ) {
        override fun toString() = "Peer(endpoint=$endpoint)"
    }

    /** One line for the profile card: where it connects, without a secret. */
    val summary: String
        get() = buildString {
            append(peers.firstOrNull()?.endpoint ?: "WireGuard")
            addresses.firstOrNull()?.let { append(" · ").append(it) }
        }

    override fun toString() = "WireGuardConfig($summary)"

    companion object {
        /** Why a file was refused; the message is meant to be shown to the person. */
        class ParseException(message: String) : IllegalArgumentException(message)

        fun parseOrNull(text: String): WireGuardConfig? = try { parse(text) } catch (_: ParseException) { null }

        fun parse(text: String): WireGuardConfig {
            var section: String? = null
            var iface = HashMap<String, String>()
            var seenInterface = false
            val peers = ArrayList<HashMap<String, String>>()

            for ((n, raw) in text.removePrefix("﻿").lines().withIndex()) {
                // `#` starts a comment anywhere on the line: keys are base64 and never contain one.
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) continue
                if (line.startsWith("[")) {
                    if (!line.endsWith("]")) throw ParseException("Line ${n + 1}: unclosed section header")
                    when (val name = line.substring(1, line.length - 1).trim().lowercase()) {
                        "interface" -> {
                            if (seenInterface) throw ParseException("More than one [Interface] section")
                            seenInterface = true
                            section = name
                        }
                        "peer" -> {
                            section = name
                            peers += HashMap()
                        }
                        else -> throw ParseException("Line ${n + 1}: unknown section [$name]")
                    }
                    continue
                }
                val eq = line.indexOf('=')
                if (eq <= 0) throw ParseException("Line ${n + 1}: expected key = value")
                val key = line.substring(0, eq).trim().lowercase()
                val value = line.substring(eq + 1).trim()
                val target = when (section) {
                    "interface" -> iface
                    "peer" -> peers.last()
                    else -> throw ParseException("Line ${n + 1}: setting outside a section")
                }
                // A repeated list key (two AllowedIPs lines) adds to the first, as wg-quick does.
                target[key] = if (key in LIST_KEYS && key in target) target[key] + "," + value else value
            }

            if (!seenInterface) throw ParseException("No [Interface] section")
            val privateKey = iface["privatekey"] ?: throw ParseException("[Interface] has no PrivateKey")
            requireKey(privateKey, "PrivateKey")
            val addresses = list(iface["address"])
            if (addresses.isEmpty()) throw ParseException("[Interface] has no Address")
            addresses.forEach { requireCidr(it, "Address") }
            val mtu = iface["mtu"]?.let { it.toIntOrNull()?.takeIf { v -> v in 576..65535 } ?: throw ParseException("Bad MTU: $it") }
            if (peers.isEmpty()) throw ParseException("No [Peer] section")

            return WireGuardConfig(
                privateKey = privateKey,
                addresses = addresses,
                dns = list(iface["dns"]),
                mtu = mtu,
                peers = peers.map { p ->
                    val pub = p["publickey"] ?: throw ParseException("A [Peer] has no PublicKey")
                    requireKey(pub, "PublicKey")
                    p["presharedkey"]?.let { requireKey(it, "PresharedKey") }
                    val endpoint = p["endpoint"]?.also(::requireEndpoint)
                    val allowed = list(p["allowedips"])
                    if (allowed.isEmpty()) throw ParseException("A [Peer] has no AllowedIPs")
                    allowed.forEach { requireCidr(it, "AllowedIPs") }
                    Peer(
                        publicKey = pub,
                        presharedKey = p["presharedkey"],
                        allowedIps = allowed,
                        endpoint = endpoint,
                        keepaliveSeconds = p["persistentkeepalive"]?.let {
                            if (it == "off") null else it.toIntOrNull()?.takeIf { v -> v in 0..65535 }
                                ?: throw ParseException("Bad PersistentKeepalive: $it")
                        },
                    )
                },
            )
        }

        private val LIST_KEYS = setOf("address", "dns", "allowedips")

        private fun list(v: String?): List<String> = v.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

        /** 32 bytes of base64 is 44 characters ending in one `=`. */
        private fun requireKey(k: String, what: String) {
            val ok = k.length == 44 && k.last() == '=' && k.dropLast(1).all { it.isLetterOrDigit() && it.code < 128 || it == '+' || it == '/' }
            if (!ok) throw ParseException("$what isn't a WireGuard key")
        }

        private fun requireCidr(v: String, what: String) {
            val (ip, bits) = if ('/' in v) v.substringBefore('/') to v.substringAfter('/') else v to null
            val max = if (':' in ip) 128 else 32
            val okBits = bits == null || bits.toIntOrNull()?.let { it in 0..max } == true
            val okIp = if (':' in ip) ip.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
            else ip.split('.').let { p -> p.size == 4 && p.all { s -> s.toIntOrNull()?.let { it in 0..255 } == true } }
            if (!okBits || !okIp) throw ParseException("$what has a bad address: $v")
        }

        private fun requireEndpoint(v: String) {
            val port = v.substringAfterLast(':', "").toIntOrNull()
            val host = v.substringBeforeLast(':', "")
            if (host.isEmpty() || port == null || port !in 1..65535) throw ParseException("Bad Endpoint: $v")
        }
    }
}

/** What the connection setup's "Use the proxy for" pills pick. */
enum class ProxyScope(val key: String) {
    /** Browse and playback both go through the tunnel. */
    EVERYTHING("everything"),

    /** Only YouTube Music's lists (Home, the library); the audio itself goes direct. */
    LISTS("lists"),

    NONE("none");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: NONE
    }
}
