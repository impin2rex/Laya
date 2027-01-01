package com.music.laya.desktop

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.WString
import java.nio.file.Files
import kotlin.concurrent.thread

private interface WebView2Host : Library {
    fun interface Signal : Callback {
        fun invoke(): Int
    }

    fun laya_webview2_show(
        loader: WString,
        title: WString,
        url: WString,
        profile: WString,
        ready: Signal,
        stopped: Signal,
    )
}

// Resolve both libraries once, even if two providers start at the same time.
private val host by lazy {
    Native.load(DesktopAnalysisRuntime.nativePath("laya_webview2"), WebView2Host::class.java)
}
private val loader by lazy { WString(DesktopAnalysisRuntime.nativePath("WebView2Loader")) }

internal fun openEdgeWindow(title: String, url: String): VerificationWindow {
    val window = VerificationWindow()
    thread(name = "Laya verification", isDaemon = true) {
        var profile: java.io.File? = null
        try {
            profile = Files.createTempDirectory("laya-verification-").toFile()
            host.laya_webview2_show(
                loader, WString(title), WString(url), WString(profile.absolutePath),
                ready = { if (!window.stop.isCompleted && window.ready.complete(true)) 1 else 0 },
                stopped = { if (window.stop.isCompleted) 1 else 0 },
            )
        } catch (_: LinkageError) {
            // A developer build can lack the optional native bridge.
        } catch (_: Exception) {
            // A startup error can contain the verification URL. Keep it out of diagnostics.
        } finally {
            window.ready.complete(false)
            window.closed.complete(Unit)
            // WebView2 may hold the profile briefly while its processes exit.
            if (profile != null) {
                for (attempt in 0..10) {
                    if (profile.deleteRecursively()) break
                    Thread.sleep(200L)
                }
            }
        }
    }
    return window
}
