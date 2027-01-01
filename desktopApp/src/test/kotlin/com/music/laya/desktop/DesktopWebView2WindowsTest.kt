package com.music.laya.desktop

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Kernel32Util
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** Run on the Windows CI machine, or opt in locally with the WebView2 Runtime installed. */
class DesktopWebView2WindowsTest {
    private fun requireWindowsTest() {
        val windowsRunner = DesktopPlatform.isWindows && System.getenv("GITHUB_ACTIONS") == "true"
        org.junit.Assume.assumeTrue(windowsRunner || System.getenv("LAYA_TEST_WEBVIEW2") == "1")
        assertTrue(DesktopPlatform.isWindows, "LAYA_TEST_WEBVIEW2 requires Windows")
    }

    @Test
    fun missingRuntimeFallsBackOnce() = runBlocking {
        requireWindowsTest()
        // Point the loader at an empty Fixed Version directory in this test process.
        val key = "WEBVIEW2_BROWSER_EXECUTABLE_FOLDER"
        val previous = Kernel32Util.getEnvironmentVariable(key)
        val empty = Files.createTempDirectory("laya-no-runtime-")
        try {
            assertTrue(Kernel32.INSTANCE.SetEnvironmentVariable(key, empty.toString()))
            val window = openEdgeWindow("Laya test", "about:blank")
            val result = CompletableDeferred<Unit>()
            var opened = 0
            withTimeout(25_000L) {
                awaitVerification(result, { window }) {
                    opened++
                    result.complete(Unit)
                }
                window.closed.await()
            }
            assertEquals(1, opened)
        } finally {
            Kernel32.INSTANCE.SetEnvironmentVariable(key, previous)
            Files.delete(empty)
        }
    }

    @Test
    fun popupReturnsToItsOpenerAndClosingTheWindowCancels() = runBlocking {
        requireWindowsTest()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val result = CompletableDeferred<String>()
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val html = when (path) {
                "/start" -> """
                    <script>
                    const popup = window.open('/popup', 'check', 'width=400,height=400');
                    window.addEventListener('message', e => {
                        if (e.origin === location.origin && e.source === popup && e.data === 'verified')
                            fetch('/done', {method: 'POST'});
                    });
                    </script>
                """.trimIndent()
                "/popup" -> "<script>window.opener.postMessage('verified', location.origin); window.close();</script>"
                else -> "Waiting"
            }.toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/html")
            exchange.sendResponseHeaders(200, html.size.toLong())
            exchange.responseBody.use { it.write(html) }
            if (path == "/done" && exchange.requestMethod == "POST") result.complete("verified")
        }
        server.start()
        try {
            suspend fun checkWindow(path: String, check: suspend (VerificationWindow, WinDef.HWND) -> Unit) {
                val title = "Laya test ${UUID.randomUUID()}"
                val window = openEdgeWindow(title, "http://127.0.0.1:${server.address.port}/$path")
                try {
                    withTimeout(30_000L) {
                        assertTrue(window.ready.await(), "WebView2 did not start")
                        val handle = assertNotNull(User32.INSTANCE.FindWindow(null, title))
                        check(window, handle)
                        window.closed.await()
                        assertFalse(User32.INSTANCE.IsWindow(handle))
                    }
                } finally {
                    window.stop.complete(Unit)
                }
            }

            checkWindow("start") { window, _ ->
                assertEquals("verified", awaitVerification(result, { window }) { fail("Unexpected browser fallback") })
            }
            checkWindow("waiting") { window, handle ->
                val pending = CompletableDeferred<Unit>()
                User32.INSTANCE.PostMessage(handle, WinUser.WM_CLOSE, WinDef.WPARAM(0), WinDef.LPARAM(0))
                val failure = runCatching {
                    awaitVerification(pending, { window }) { fail("Unexpected browser fallback") }
                }.exceptionOrNull()
                assertTrue(failure is IllegalStateException && failure !is CancellationException)
                assertFalse(pending.isCompleted)
            }
        } finally {
            server.stop(0)
        }
    }
}
