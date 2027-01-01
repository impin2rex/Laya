package com.music.laya.data

import com.music.laya.data.sources.addon.AddonUnavailable
import com.music.laya.data.sources.lossless.VerificationRequired
import com.music.laya.data.sources.lossless.ZarzException
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.runBlocking

class LosslessLookupTest {
    @Test
    fun `status comes from the response rather than provider text`() {
        assertEquals(LosslessStatus.NO_MATCH, LosslessStatus.from(ZarzException("429", 404)))
        assertEquals(LosslessStatus.SOURCE_ERROR, LosslessStatus.from(ZarzException("HTTP 429")))
        assertEquals(LosslessStatus.NETWORK_ERROR, LosslessStatus.from(IOException("offline")))
        assertEquals(LosslessStatus.RATE_LIMITED, LosslessStatus.from(ZarzException("slow", 429)))
        assertEquals(LosslessStatus.RATE_LIMITED, LosslessStatus.from(AddonUnavailable("slow", 429)))
        assertNull(LosslessStatus.from(CancellationException()))
    }

    @Test
    fun `a search only shows its fallback after the race and only for lossy playback`() {
        val lookup = LosslessLookup()
        assertNull(lookup.fallback.value)
        lookup.note(LosslessStatus.NO_MATCH)
        lookup.failed(IOException())
        val status = lookup.fallback.value
        assertEquals(LosslessStatus.SEARCHING, status?.visible(searching = true, fulfilled = false, verifyAgain = false))
        assertEquals(LosslessStatus.NETWORK_ERROR, status?.visible(searching = false, fulfilled = false, verifyAgain = false))
        assertNull(status?.visible(searching = false, fulfilled = true, verifyAgain = true))
    }

    @Test
    fun `verifying again is asked for exactly while a session is expired`() {
        assertNull(LosslessStatus.VERIFY_AGAIN.visible(searching = false, fulfilled = false, verifyAgain = false))
        for (status in listOf(LosslessStatus.NO_MATCH, LosslessStatus.VERIFY_AGAIN)) {
            assertEquals(LosslessStatus.VERIFY_AGAIN, status.visible(searching = false, fulfilled = false, verifyAgain = true))
        }
    }

    @Test
    fun `concurrent failures preserve verification and never expose request data`() = runBlocking {
        val lookup = LosslessLookup()
        val signed = "https://example.test/verify?ticket=secret"
        val tasks = listOf(VerificationRequired(signed), ZarzException(signed, 429), IOException(signed))
            .map { error -> async(lookup) { currentCoroutineContext()[LosslessLookup]?.failed(error) } }
        tasks.forEach { it.await() }
        assertEquals("lossless=VERIFY_AGAIN", lookup.fallback.value?.diagnostic)
    }

    @Test
    fun `read ahead and a stale search cannot update a replacement lookup`() {
        val old = LosslessLookup()
        val retry = LosslessLookup()
        val next = LosslessLookup()
        try {
            NerdStats.observeLossless("playing", old)
            NerdStats.observeLossless("next", next)
            NerdStats.observeLossless("playing", retry)
            old.failed(VerificationRequired())
            next.failed(IOException())
            assertNull(NerdStats.losslessLookups.value["playing"]?.fallback?.value)
            assertEquals(LosslessStatus.NETWORK_ERROR, NerdStats.losslessLookups.value["next"]?.fallback?.value)
        } finally {
            NerdStats.forgetLastSession()
        }
    }

    @Test
    fun retriesAndReadAheadKeepTheCurrentDiagnosticAtCapacity() {
        try {
            NerdStats.forgetLastSession()
            NerdStats.onTrackTransition("current")
            val current = LosslessLookup()
            NerdStats.observeLossless("current", current)
            repeat(63) { NerdStats.observeLossless("prefetch-$it", LosslessLookup()) }
            val retry = LosslessLookup()
            NerdStats.observeLossless("prefetch-1", retry)
            assertEquals(64, NerdStats.losslessLookups.value.size)
            NerdStats.observeLossless("next", LosslessLookup())
            assertEquals(64, NerdStats.losslessLookups.value.size)
            assertSame(current, NerdStats.losslessLookups.value["current"])
            assertSame(retry, NerdStats.losslessLookups.value["prefetch-1"])
            assertNull(NerdStats.losslessLookups.value["prefetch-0"])
        } finally {
            NerdStats.forgetLastSession()
        }
    }
}
