package com.music.laya.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class DesktopWebView2Test {
    @Test
    fun `without WebView2 the system browser handles the same callback`() = runBlocking {
        val unavailable = VerificationWindow().apply { ready.complete(false) }
        val options = listOf<(() -> VerificationWindow)?>(null, { unavailable }, { throw UnsatisfiedLinkError() })
        for (option in options) {
            var opened = 0
            val callback = CompletableDeferred<Int>()
            val result = awaitVerification(callback, option) {
                opened++
                callback.complete(1)
            }
            assertEquals(1, result)
            assertEquals(1, opened)
        }
        assertTrue(unavailable.stop.isCompleted)
    }

    @Test
    fun `the original callback closes the embedded window without launching another browser`() = runBlocking {
        val window = VerificationWindow().apply { ready.complete(true) }
        val result = awaitVerification(CompletableDeferred(42), { window }) { error("unexpected fallback") }
        assertEquals(42, result)
        assertTrue(window.stop.isCompleted)
    }

    @Test
    fun `a user closing the window does not start a second sign in`() = runBlocking {
        val callback = CompletableDeferred<Unit>()
        val window = VerificationWindow().apply {
            ready.complete(true)
            closed.complete(Unit)
        }
        var opened = false
        assertFailsWith<IllegalStateException> {
            awaitVerification(callback, { window }) { opened = true }
        }
        assertFalse(opened)
        assertTrue(window.stop.isCompleted)
        assertFalse(callback.isCompleted)
    }

    @Test
    fun `cancelling during startup or verification closes the window without fallback`() = runBlocking {
        for (started in listOf(false, true)) {
            val window = VerificationWindow()
            if (started) window.ready.complete(true)
            var opened = false
            val work = launch(start = CoroutineStart.UNDISPATCHED) {
                awaitVerification(CompletableDeferred<Unit>(), { window }) { opened = true }
            }
            work.cancelAndJoin()
            assertTrue(window.stop.isCompleted)
            assertFalse(opened)
        }
    }
}
