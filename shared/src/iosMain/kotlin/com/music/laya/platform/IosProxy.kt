package com.music.laya.platform

import com.music.laya.data.net.ProxyScope
import com.music.laya.data.settings.AppSettings
import platform.Foundation.NSUserDefaults

/**
 * Where the connection setup's proxy is, for the Ktor/Darwin clients. iosApp/iosApp/NetProxy.swift makes the same
 * decision for the player's own URLSessions (which carry the audio), from the same stored keys.
 */
object IosProxy {
    /** wireguard-go's HTTP proxy, bound on loopback by iosApp/iosApp/WireGuardTunnel.swift. */
    const val LOCAL_PORT = 18090

    /** Swift sets this once the tunnel is up and clears it when it isn't, so a dead tunnel never black-holes the app. */
    const val KEY_WG_ACTIVE = "net_wg_active"

    /** The proxy to use, or null for a direct connection. [music] is whether this is audio rather than browse traffic. */
    fun endpoint(music: Boolean = false): Pair<String, Int>? {
        val scope = AppSettings.proxyScope.value
        if (scope == ProxyScope.NONE || (music && scope != ProxyScope.EVERYTHING)) return null
        AppSettings.customProxy.value.trim().takeIf { it.isNotEmpty() }?.let { c ->
            val host = c.removePrefix("http://").trimEnd('/').substringBeforeLast(':')
            val port = c.substringAfterLast(':').toIntOrNull()
            if (host.isNotEmpty() && port != null) return host to port
        }
        return if (NSUserDefaults.standardUserDefaults.boolForKey(KEY_WG_ACTIVE)) "127.0.0.1" to LOCAL_PORT else null
    }

    /** NSURLSessionConfiguration.connectionProxyDictionary for [endpoint]; the CFNetwork keys, spelled out. */
    fun dictionary(music: Boolean = false): Map<Any?, Any?>? = endpoint(music)?.let { (host, port) ->
        mapOf(
            "HTTPEnable" to 1, "HTTPProxy" to host, "HTTPPort" to port,
            "HTTPSEnable" to 1, "HTTPSProxy" to host, "HTTPSPort" to port,
            // The phone's own network (a Listen Together host, a NAS, the tunnel's loopback) never goes out and back.
            "ExceptionsList" to listOf("localhost", "127.0.0.1", "*.local", "10.*", "192.168.*", "172.16.*"),
        )
    }
}
