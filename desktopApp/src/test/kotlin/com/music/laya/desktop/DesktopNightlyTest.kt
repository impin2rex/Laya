package com.music.laya.desktop

import com.music.laya.data.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** HiRes-Nightly on desktop behaves as on the phone: matched by video id, fixed in the list. */
class DesktopNightlyTest {
    private val nightly = DesktopSourceConfig(
        NIGHTLY_SOURCE_ID,
        DesktopSourceKind.ADDON,
        baseUrl = "http://127.0.0.1:9/api/v1/stream/lossless",
        apiKey = "key",
    )

    @Test
    fun `a keyed addon matches a YouTube track by its video id without searching`() = runBlocking {
        val song = Song(videoId = "-Sddr4IcHDM", title = "Nazar Lagi", artist = "Goldie Sohel", thumbnailUrl = null, fromAutoplay = false)
        val match = DesktopAddonSource.matches(nightly, song).single()
        assertEquals("-Sddr4IcHDM", DesktopAddonSource.parseTrack(match.videoId)?.trackId)
        assertEquals(NIGHTLY_SOURCE_ID, DesktopAddonSource.parseTrack(match.videoId)?.sourceId)
        // Not a YouTube id: nothing to ask it for.
        assertTrue(DesktopAddonSource.matches(nightly, song.copy(videoId = "jiosaavn:abc")).isEmpty())
    }

    @Test
    fun `nightly is not reorderable and stays after the lossless sources`() {
        val addon = DesktopSourceConfig("mine", DesktopSourceKind.ADDON, baseUrl = "http://a")
        val qobuz = DesktopSourceConfig("q", DesktopSourceKind.QOBUZ)
        assertFalse(nightly.isReorderable)
        assertTrue(addon.isReorderable)
        assertEquals(listOf("mine", "q", NIGHTLY_SOURCE_ID), listOf(nightly, qobuz, addon).inSourceOrder().map { it.id })
        // Nightly is not in the movable group: the lone addon has nowhere to go, and Nightly can't move.
        val list = listOf(nightly, qobuz, addon)
        assertEquals(list, moveUserSource(list, "mine", 1))
        assertEquals(list, moveUserSource(list, NIGHTLY_SOURCE_ID, -1))
    }
}
