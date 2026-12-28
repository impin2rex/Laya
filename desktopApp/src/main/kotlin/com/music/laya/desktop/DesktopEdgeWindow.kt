package com.music.laya.desktop

import java.nio.file.Files
import kotlin.concurrent.thread
import org.eclipse.swt.SWT
import org.eclipse.swt.SWTError
import org.eclipse.swt.browser.Browser
import org.eclipse.swt.layout.FillLayout
import org.eclipse.swt.widgets.Display
import org.eclipse.swt.widgets.Shell

/** Loaded only when the Windows WebView2 option is selected. SWT owns its own UI thread. */
internal fun openEdgeWindow(title: String, url: String): VerificationWindow {
    val window = VerificationWindow()
    thread(name = "Laya verification", isDaemon = true) {
        try {
            displayVerification(window, title, url)
        } catch (_: LinkageError) {
            // Missing Windows native loader.
        } catch (_: SWTError) {
            // WebView2 is optional even on Windows.
        } catch (_: Exception) {
            // A startup error can contain the verification URL. Keep it out of diagnostics.
        } finally {
            window.ready.complete(false)
            window.closed.complete(Unit)
        }
    }
    return window
}

private fun displayVerification(window: VerificationWindow, title: String, url: String) {
    // Never open a preconfigured browser profile. Each verification has its own short-lived data.
    if (System.getProperty("org.eclipse.swt.browser.EdgeDataDir") != null) return
    val directory = Files.createTempDirectory("laya-verification-").toFile()
    try {
        val display = Display()
        try {
            // SWT 3.135 reads this per-display key when creating the Edge environment. Leave the
            // process-wide EdgeDataDir property untouched, including during overlapping attempts.
            display.setData("org.eclipse.swt.internal.win32.Edge.userDataFolder", directory.absolutePath)
            val shell = Shell(display).apply {
                text = title
                layout = FillLayout()
                setSize(560, 540)
            }
            val browser = Browser(shell, SWT.EDGE)
            check(browser.browserType == "edge")
            // The provider's existing popup must share the opener so the normal callback works.
            browser.addOpenWindowListener { event ->
                val popup = Shell(shell, SWT.SHELL_TRIM).apply {
                    text = title
                    layout = FillLayout()
                    setSize(560, 800)
                }
                event.browser = Browser(popup, SWT.EDGE).apply {
                    addCloseWindowListener { popup.close() }
                }
                popup.open()
            }
            if (window.stop.isCompleted || !browser.setUrl(url)) return
            shell.open()
            window.stop.invokeOnCompletion { runCatching { display.wake() } }
            window.ready.complete(true)
            while (!window.stop.isCompleted && !shell.isDisposed) {
                if (!display.readAndDispatch()) display.sleep()
            }
        } finally {
            display.dispose()
        }
    } finally {
        window.closed.complete(Unit)
        window.ready.complete(false)
        // WebView2 may hold the profile open briefly while the renderer exits.
        for (attempt in 0..10) {
            if (directory.deleteRecursively()) break
            Thread.sleep(200L)
        }
    }
}
