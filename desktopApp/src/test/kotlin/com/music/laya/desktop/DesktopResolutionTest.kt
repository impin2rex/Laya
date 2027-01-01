package com.music.laya.desktop

import com.music.laya.data.LosslessStatus
import com.music.laya.data.model.Song
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DesktopResolutionTest {
    private val source = DesktopSourceConfig("catalogue", DesktopSourceKind.ADDON)
    private val song = Song("module:id", "Song", "Artist", null)

    @Test
    fun `a rate limit on the upcoming deck stays with the promoted request`() = runBlocking {
        val decks = DesktopDeckResolutions(this)
        try {
            val incoming = decks.prepareNext()
            incoming.matches(song.videoId, source) { throw DesktopAddonUnavailable("private", 429) }.await()
            assertNull(decks.current.lossless.fallback.value)
            decks.promote(incoming)
            assertEquals(LosslessStatus.RATE_LIMITED, decks.current.lossless.fallback.value)
            assertNull(decks.replaceCurrent().lossless.fallback.value)
        } finally {
            decks.clearNext()
            decks.current.cancel()
        }
    }

    @Test
    fun `the first race and its upgrade join a single catalogue lookup`() = runBlocking {
        val request = DesktopResolution(this)
        try {
            var calls = 0
            val first = request.matches(song.videoId, source) {
                calls++
                listOf(song)
            }
            val upgrade = request.matches(song.videoId, source) { error("duplicate") }
            assertSame(first, upgrade)
            assertEquals(listOf(song), upgrade.await())
            assertEquals(1, calls)
            assertEquals(emptyList(), request.matches("other", source) { emptyList() }.await())
            assertEquals(emptyList(), request.matches(song.videoId, source.copy(baseUrl = "changed")) { emptyList() }.await())
        } finally {
            request.cancel()
        }
    }

    @Test
    fun `retry cancels an obsolete search even if the provider catches cancellation`() = runBlocking {
        val decks = DesktopDeckResolutions(this)
        try {
            val started = CompletableDeferred<Unit>()
            val old = decks.current.matches(song.videoId, source) {
                started.complete(Unit)
                runCatching { awaitCancellation() }
                listOf(song)
            }
            started.await()
            val retry = decks.replaceCurrent()
            old.join()
            assertTrue(old.isCancelled)
            assertEquals(emptyList(), retry.matches(song.videoId, source) { emptyList() }.await())
        } finally {
            decks.current.cancel()
        }
    }

    @Test
    fun `changing the queue leaves live work alone and promotion carries its pending upgrade`() = runBlocking {
        val decks = DesktopDeckResolutions(this)
        try {
            val playing = decks.current
            val stale = decks.prepareNext()
            val incoming = decks.prepareNext()
            assertFalse(stale.isActive)
            assertFalse(decks.promote(stale))
            assertSame(playing, decks.current)
            assertTrue(playing.isActive)
            assertTrue(decks.promote(incoming))
            assertFalse(playing.isActive)
            decks.prepareNext()
            decks.clearNext()
            assertSame(incoming, decks.current)
            assertTrue(incoming.isActive)
        } finally {
            decks.clearNext()
            decks.current.cancel()
        }
    }

    @Test
    fun `a failed restore can retry at its saved position without reloading a working stream`() {
        val position = restoredPositionMs("module:id:12345", song.videoId)
        assertEquals(12_345L, position)
        assertEquals(0L, restoredPositionMs("module:id:12345", "module"))
        assertEquals(0L, restoredPositionMs("module:id:-1", song.videoId))
        val failed = DesktopPlaybackState(song = song, positionMs = position, error = "Offline")
        assertTrue(failed.canRetry)
        assertFalse(failed.copy(isLoading = true).canRetry)
        assertFalse(failed.copy(streamFormat = DesktopStreamFormat()).canRetry)
        assertFalse(failed.copy(error = null).canRetry)
    }

    @Test
    fun `previous skips a failed or loading restore even past the restart threshold`() {
        val restored = DesktopPlaybackState(song = song, positionMs = 12_345L)
        assertFalse(restored.copy(isLoading = true).previousRestartsTrack)
        assertFalse(restored.copy(error = "Offline").previousRestartsTrack)
        assertTrue(restored.copy(streamFormat = DesktopStreamFormat()).previousRestartsTrack)
        assertFalse(restored.copy(positionMs = 10_000L).previousRestartsTrack)
    }

    @Test
    fun `retrying a track leaves the same song on the next deck ready for handoff`() = runBlocking {
        val decks = DesktopDeckResolutions(this)
        try {
            val current = decks.current.matches(song.videoId, source) { awaitCancellation() }
            val next = decks.prepareNext()
            val pending = next.matches(song.videoId, source) { listOf(song) }
            decks.replaceCurrent()
            assertTrue(current.isCancelled)
            assertTrue(decks.promote(next))
            assertEquals(listOf(song), pending.await())
        } finally {
            decks.clearNext()
            decks.current.cancel()
        }
    }

    @Test
    fun aVersionSwitchReportsApartFromThePlayingTrackAndEndsWithIt() = runBlocking {
        val decks = DesktopDeckResolutions(this)
        try {
            val playing = decks.current
            val switch = DesktopResolution(playing)
            switch.matches("video", source) { throw java.io.IOException("offline") }.await()
            assertEquals(LosslessStatus.NETWORK_ERROR, switch.lossless.fallback.value)
            assertNull(playing.lossless.fallback.value)
            decks.replaceCurrent()
            assertFalse(switch.isActive)
        } finally {
            decks.current.cancel()
        }
    }

    @Test
    fun retiredDeckCannotReplaceCurrentTrackBeforeClearCommandRuns() = runBlocking {
        val decks = DesktopDeckResolutions(this)
        try {
            val incoming = decks.prepareNext()
            decks.clearNext()
            val chosen = decks.replaceCurrent()
            assertFalse(decks.promote(incoming))
            assertSame(chosen, decks.current)
            assertTrue(chosen.isActive)

            val cancelled = decks.prepareNext()
            cancelled.cancel()
            assertFalse(decks.promote(cancelled))
            assertSame(chosen, decks.current)
        } finally {
            decks.clearNext()
            decks.current.cancel()
        }
    }
}
