package com.music.laya.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/** Optional host for the lossless provider’s existing, user-completed verification page. */
internal object DesktopWebView2 {
    private const val KEY = "lossless_verify_webview2"
    private val preferences = DesktopPersistence()
    private var selected by mutableStateOf(preferences.boolean(KEY, false))

    var enabled: Boolean
        get() = DesktopPlatform.isWindows && selected
        set(value) {
            selected = value
            preferences.saveBoolean(KEY, value)
        }
}

/** The window only signals lifecycle events. The ordinary verification callback stays in DesktopLossless. */
internal class VerificationWindow {
    val ready = CompletableDeferred<Boolean>()
    val closed = CompletableDeferred<Unit>()
    val stop = CompletableDeferred<Unit>()
}

/** Closing an open window is a user decision. Only failure to start may open the system browser. */
internal suspend fun <T> awaitVerification(
    callback: Deferred<T>,
    startWindow: (() -> VerificationWindow)?,
    openBrowser: () -> Unit,
): T {
    currentCoroutineContext().ensureActive()
    val window = try {
        startWindow?.invoke()
    } catch (_: LinkageError) {
        null
    }
    try {
        // If startup times out, claim the result before opening the browser. A late native
        // callback must not show a second window. If it already won, keep that window.
        if (window != null && withTimeoutOrNull(15_000L) { window.ready.await() } == null) {
            window.ready.complete(false)
        }
        if (window == null || !window.ready.await()) {
            window?.stop?.complete(Unit)
            currentCoroutineContext().ensureActive()
            openBrowser()
            return callback.await()
        }
        return select {
            callback.onAwait { it }
            window.closed.onAwait { error(DesktopStrings["lossless_verify_failed", "Verification failed"]) }
        }
    } finally {
        window?.stop?.complete(Unit)
    }
}
