package com.music.laya.data.innertube

import com.music.laya.data.model.ArtistRef
import com.music.laya.data.model.Song
import okio.Path.Companion.toOkioPath
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class VideoLinksTest {
    private val dir: File = createTempDirectory("video-links").toFile()
    private var time = 1_798_700_000_000L

    /** A new one each time, as after the app is closed and opened again. */
    private fun open() = VideoLinks(File(dir, "links.json").toOkioPath()) { time }

    private fun stream(url: String, headers: Map<String, String> = mapOf("User-Agent" to "x")) =
        InnerTubeXResolver.VideoStream("vid", url, 1920, 1080, "video/webm", headers, listOf(1080, 720))

    private fun url(hoursLeft: Int) = "https://r.googlevideo.com/videoplayback?a=1&expire=${time / 1000 + hoursLeft * 3600}&ip=0"

    @AfterTest
    fun clean() {
        dir.deleteRecursively()
    }

    @Test
    fun aMatchAndItsStreamOutliveTheApp() {
        val video = Song("vid", "Title", "A & B", "thumb", artists = listOf(ArtistRef("A", "UC1")), isVideo = true, videoType = "OMV")
        open().apply { rememberMatch("song", video); rememberStream(stream(url(6)), 1080) }

        val again = open()
        assertEquals(video, again.match("song"))
        val kept = assertNotNull(again.stream("vid", 1080))
        assertEquals(url(6), kept.url)
        assertEquals(listOf(1080, 720), kept.heights)
        assertNull(again.stream("vid", 480), "asked for at another height")
    }

    @Test
    fun aStreamNearItsExpiryIsNotHandedOut() {
        open().rememberStream(stream(url(6)), 1080)
        time += 5 * 3_600_000L
        assertNull(open().stream("vid", 1080))
    }

    @Test
    fun aRefusedStreamIsForgotten() {
        open().rememberStream(stream(url(6)), 1080)
        open().forget(url(6))
        assertNull(open().stream("vid", 1080))
    }

    @Test
    fun aSignedInStreamNeverReachesTheFile() {
        open().rememberStream(stream(url(6), mapOf("Cookie" to "SID=secret")), 1080)
        assertNull(open().stream("vid", 1080))
    }

    @Test
    fun aPlaylistSaysItsExpiryInItsPath() {
        val hls = "https://manifest.googlevideo.com/api/manifest/hls_variant/expire/${time / 1000 + 21_600}/ei/x"
        open().rememberManifest("vid", hls)
        assertEquals(hls, open().manifest("vid"))
        assertNull(VideoLinks.expiryOf("https://example.com/video"))
    }

    @Test
    fun aBrokenFileStartsOver() {
        File(dir, "links.json").writeText("{not json")
        assertNull(open().match("song"))
    }
}
