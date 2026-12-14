package com.music.laya.data.preview

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewClipsTest {
    @Test
    fun `picks the tallest H264 rendition up to 720p`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=397709,CODECS="avc1.4D4015,mp4a.40.2",RESOLUTION=426x240
            https://g/240.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,CODECS="avc1.4D401F,mp4a.40.2",RESOLUTION=1280x720
            v720.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,CODECS="vp09.00.40.08,mp4a.40.2",RESOLUTION=1280x720
            https://g/vp9.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4500000,CODECS="avc1.640028,mp4a.40.2",RESOLUTION=1920x1080
            https://g/1080.m3u8
        """.trimIndent()
        val picked = PreviewClips.pickVariant(master, "https://g/hls/master.m3u8?x=1")!!
        assertEquals("https://g/hls/v720.m3u8", picked.url)
        assertEquals(1280, picked.width)
    }

    @Test
    fun `window starts at the segment holding the best part and covers the preview`() {
        val segments = PreviewClips.parseMedia(
            """
            #EXTM3U
            #EXTINF:5.0,
            https://g/s0
            #EXTINF:5.0,
            https://g/s1
            #EXTINF:5.0,
            https://g/s2
            #EXTINF:5.0,
            https://g/s3
            #EXTINF:5.0,
            https://g/s4
            """.trimIndent(),
            "https://g/v.m3u8",
        )
        val picked = PreviewClips.window(segments, startMs = 7_000, lengthMs = 9_000)
        assertEquals(listOf("https://g/s1", "https://g/s2"), picked.map { it.url })
    }

}
