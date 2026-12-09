package com.music.laya.ios

import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.Foundation.NSLocale
import platform.Foundation.NSUserDefaults
import platform.Foundation.preferredLanguages
import platform.UIKit.UIPasteboard
import platform.posix.exit

/** Takes the text of the picked file; [text] is null when the picker was cancelled or the file wasn't text. */
interface ConfSink {
    fun deliver(text: String?)
}

/**
 * What the connection setup needs from Swift (iosApp/iosApp/WireGuardNative.swift): the system document picker for a
 * `.conf`, and whether the in-app WireGuard tunnel (wireguard-go, see native/wgproxy) came up at launch.
 */
interface WireGuardNative {
    /** Presents the Files picker; the chosen file's text goes to [sink]. */
    fun pickConf(sink: ConfSink)

    /** True once the tunnel is listening on [com.music.laya.platform.IosProxy.LOCAL_PORT]. */
    fun tunnelUp(): Boolean
}

object IosConnection {
    var native: WireGuardNative? = null

    fun clipboardText(): String? = UIPasteboard.generalPasteboard.string

    /** `"ko"` or `"en"`: what the app is running in now, from the system's (or the app's own) language list. */
    fun language(): String = if (NSLocale.preferredLanguages.firstOrNull()?.toString().orEmpty().startsWith("ko")) "ko" else "en"

    /** The per-app language iOS applies from the next launch (the same key Settings > Laya > Language writes). */
    fun setLanguage(lang: String?) {
        if (lang == null || lang == language()) return
        NSUserDefaults.standardUserDefaults.setObject(listOf(lang), forKey = "AppleLanguages")
    }

    /**
     * iOS cannot relaunch an app, so "apply and reopen" is the first half: the tunnel and every network session are
     * built at launch, and exiting is the only way to get them rebuilt. The short wait lets the saved settings land.
     */
    fun exitSoon() {
        MainScope().launch {
            NSUserDefaults.standardUserDefaults.synchronize()
            delay(700)
            exit(0)
        }
    }
}
