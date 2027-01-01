package com.music.laya.playback

import com.music.laya.data.innertube.InnertubeParser
import com.music.laya.data.model.ArtistRef
import com.music.laya.data.model.Song
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class QueueRecordingTest {
    private val seed = Song("audio", "봄날", "방탄소년단", null, durationText = "4:34", artistId = "channel")

    @Test
    fun linkedArtistBridgesTranslationsAndVideoIntros() {
        val video = Song(
            "music-video", "BTS - 봄 날 [Official MV]", "BTS", null,
            durationText = "5:15", artists = listOf(ArtistRef("BTS", "channel")), isVideo = true,
        )
        assertTrue(QueueBuilder.isSameRecording(seed, video))
        assertTrue(QueueBuilder.isSameRecording(video, seed))
        assertFalse(QueueBuilder.isSameRecording(seed, video.copy(durationText = "15:00")))
        assertFalse(QueueBuilder.isSameRecording(seed, seed.copy(videoId = "other", artistId = "namesake")))
    }

    @Test
    fun aDifferentTakeSurvivesEvenWithAnIdenticalRuntime() {
        for (label in listOf("Live", "Remix", "cover", "Acoustic", "カバー", "어쿠스틱", "翻唱", "ремикс")) {
            val take = seed.copy(videoId = label, title = "봄날 [$label]")
            assertFalse(QueueBuilder.isSameRecording(seed, take), label)
        }
    }

    @Test
    fun whatTheTitleKeyDropsStillTellsDifferentSongsApart() {
        fun song(title: String, artist: String = "Singer") = Song(title, title, artist, null, durationText = "4:00")
        fun same(a: String, b: String, artist: String = "Singer") =
            QueueBuilder.isSameRecording(song(a, artist), song(b, artist))

        // The channel is the uploader, so the parser keeps the artist and drops the songs.
        assertFalse(same("Queen - Hammer To Fall (Live Aid 1985)", "Queen - We Are The Champions (Live Aid 1985)", "Live Aid"))
        assertFalse(same("Παντελίδης - Σκούπισε (Live)", "Παντελίδης - Πυρκαγιά (Live)", "Pantelidis"))
        assertFalse(same("Night (Live at Wembley)", "Night (Live in Paris)"))
        assertFalse(same("Night (Alpha Remix)", "Night (Beta Remix)"))
        assertFalse(same("Night (Part 1)", "Night (Part 2)"))
        assertFalse(same("Night (Japanese Ver.)", "Night (English Ver.)"))
        assertFalse(same("Night (Inst.)", "Night"))
        assertTrue(same("Night (Inst.)", "Night (Instrumental)"))
        assertTrue(same("Night (Live)", "Night (Live at Wembley)"))
        assertTrue(same("Night (From \"Movie\")", "Night (feat. Guest)"))
        assertTrue(same("Night | Movie | Label (Official Video)", "Night (From \"Movie\")"))
        assertTrue(same("Night (2011 Remaster)", "Night - Remastered 2009"))
        assertTrue(same("Night - Singer", "Night (From \"Movie\")"))
    }

    @Test
    fun aTitleMadeOnlyOfPackagingWordsStillHasAnIdentity() {
        val song = Song("a", "With You", "Singer", null, durationText = "4:00")
        assertTrue(QueueBuilder.isSameRecording(song, song.copy(videoId = "b", title = "With You (Official Video)")))
        assertFalse(QueueBuilder.isSameRecording(song, song.copy(videoId = "b", title = "With Or Without You")))
        assertFalse(QueueBuilder.isSameRecording(song, song.copy(videoId = "b", title = "(OK)")))
    }

    @Test
    fun allCreditedArtistsCountRegardlessOfOrderOrScript() {
        val song = Song("a", "Мне", "林、뷔", null)
        assertTrue(QueueBuilder.isSameRecording(song, song.copy(videoId = "b", artist = "뷔 - Topic")))
        assertFalse(QueueBuilder.isSameRecording(song, song.copy(videoId = "c", artist = "Я")))
        val group = listOf("A", "B", "C").map { song.copy(videoId = it, title = it, artist = "$it & 林") }
        assertEquals(group.take(2), QueueBuilder.extend(listOf(seed), group, 10))
    }

    @Test
    fun nextBatchAndLatePartyEchoCannotRepeatTheFirstBatch() {
        val first = seed.copy(videoId = "one", title = "첫눈")
        val next = seed.copy(videoId = "two", title = "밤")
        val repeated = first.copy(videoId = "upload", title = "첫눈 (Official Video)")
        val late = QueueBuilder.extend(listOf(seed), listOf(repeated, next), 10)
        val live = listOf(seed, first)
        assertEquals(listOf(next), QueueBuilder.fresh(live, late, 10))
        assertEquals(listOf(next), QueueBuilder.extend(live, listOf(repeated, next), 10))
        assertTrue(QueueBuilder.fresh(live, late, 0).isEmpty())
    }

    @Test
    fun anExplicitYouTubeUploadKeepsItsQueueEntryAndBlocksARepeat() {
        val upload = seed.copy(
            videoId = "selected", isVideo = true, isVideoOrigin = true,
            fromYouTubeSearch = true, queueEntryId = "chosen-entry",
        )
        val next = seed.copy(videoId = "next", title = "첫눈")
        assertSame(upload, QueueBuilder.fresh(emptyList(), listOf(upload, seed), 10).single())
        assertEquals(listOf(next), QueueBuilder.extend(listOf(upload), listOf(seed, next), 10, preferVideos = true))
        assertEquals(listOf(next), QueueBuilder.fresh(listOf(upload), listOf(seed, next), 10))
    }

    @Test
    fun aCappedCollaborationDoesNotReserveTheOtherArtistsRecording() {
        val first = Song("one", "One", "Guest", null)
        val second = Song("two", "Two", "Guest", null)
        val capped = Song("duet", "Night", "Guest & Singer", null)
        val eligible = capped.copy(videoId = "single", artist = "Singer")
        val station = listOf(first, second, capped, eligible)
        assertEquals(listOf(first, second, eligible), QueueBuilder.extend(listOf(seed), station, 10))
    }

    @Test
    fun theCurrentSeedDeterminesTheCapEvenWithHistoryAppended() {
        val history = Song("old", "Other", "Someone", null)
        val songs = (1..5).map { seed.copy(videoId = "song$it", title = "Song $it") }
        assertEquals(songs.take(4), QueueBuilder.extend(listOf(seed, history), songs, 10, seed = seed))
    }

    @Test
    fun watchRowsUseTheVideoTypeInEveryLocaleAndChooseTheOfficialCut() {
        val rows = listOf("UGC", "OMV", "ATV").joinToString(",") { type ->
            """{"playlistPanelVideoRenderer":{
                "videoId":"$type","title":{"runs":[{"text":"밤"}]},
                "longBylineText":{"runs":[{"text":"뷔"},{"text":" • 조회수 1만회"}]},
                "navigationEndpoint":{"watchEndpoint":{"musicVideoType":"MUSIC_VIDEO_TYPE_$type"}}
            }}"""
        }
        val station = InnertubeParser.parseWatchQueue(Json.parseToJsonElement("[$rows]"))
        assertEquals(listOf(true, true, false), station.map { it.isVideo })
        assertEquals("OMV", QueueBuilder.extend(emptyList(), station, 10, preferVideos = true).single().videoId)
        assertEquals("ATV", QueueBuilder.extend(emptyList(), station, 10).single().videoId)
    }
}
