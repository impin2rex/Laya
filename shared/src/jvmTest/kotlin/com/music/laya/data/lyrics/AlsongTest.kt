package com.music.laya.data.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [Alsong]'s reading of the service's replies. The network half is not tested
 * here — the host is a third party's — so these pin the parts that decide
 * whether what comes back is believed and how it is turned into lines.
 */
class AlsongTest {

    private val searchReply = """
        <?xml version="1.0" encoding="utf-8"?>
        <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body>
        <GetResembleLyricList2Response xmlns="ALSongWebServer"><GetResembleLyricList2Result>
        <ST_SEARCHLYRIC_LIST><lyricID>12345</lyricID><title>봄날</title><artist>방탄소년단</artist><album>YOU NEVER WALK ALONE</album></ST_SEARCHLYRIC_LIST>
        <ST_SEARCHLYRIC_LIST><lyricID>999</lyricID><title>Spring &amp; Day</title><artist>BTS</artist><album /></ST_SEARCHLYRIC_LIST>
        <ST_SEARCHLYRIC_LIST><title>no id, so no use</title></ST_SEARCHLYRIC_LIST>
        </GetResembleLyricList2Result></GetResembleLyricList2Response>
        </soap:Body></soap:Envelope>
    """.trimIndent()

    @Test
    fun `search replies become candidates, unescaped, and entries without an id are dropped`() {
        val found = Alsong.parseCandidates(searchReply)

        assertEquals(listOf("12345", "999"), found.map { it.id })
        assertEquals("봄날", found[0].title)
        assertEquals("Spring & Day", found[1].title)
        assertEquals("BTS", found[1].artist)
    }

    @Test
    fun `a reply with no entries is no candidates`() {
        assertTrue(Alsong.parseCandidates("<soap:Envelope><soap:Body/></soap:Envelope>").isEmpty())
    }

    @Test
    fun `detail reply gives the lyric and its length, and lyricID is not mistaken for lyric`() {
        val reply = """
            <GetLyricByID2Response xmlns="ALSongWebServer"><GetLyricByID2Result>
            <lyricID>12345</lyricID><title>봄날</title><playtime>274</playtime>
            <lyric>[00:10.00]first&lt;br&gt;[00:20.00]second</lyric>
            </GetLyricByID2Result></GetLyricByID2Response>
        """.trimIndent()

        val detail = Alsong.parseDetail(reply)!!

        assertEquals("[00:10.00]first<br>[00:20.00]second", detail.lyric)
        assertEquals(274_000L, detail.playtimeMs)
    }

    @Test
    fun `detail reply with no lyric is nothing`() {
        assertNull(Alsong.parseDetail("<GetLyricByID2Response><lyricID>1</lyricID><lyric /></GetLyricByID2Response>"))
    }

    @Test
    fun `cdata and numeric entities are unwrapped`() {
        assertEquals("a < b", Alsong.unescape("<![CDATA[a < b]]>"))
        assertEquals("가 &", Alsong.unescape("&#44032; &amp;"))
        assertEquals("가", Alsong.unescape("&#xAC00;"))
        assertEquals("🎵", Alsong.unescape("&#127925;"))
        assertEquals("&unknown;", Alsong.unescape("&unknown;"))
    }

    @Test
    fun `lines joined with br become one stamped line each`() {
        val lrc = Alsong.toLrc("[00:10.00]first<br>[00:20.00]second<BR/>[00:30.00]third")

        assertEquals(
            listOf("[00:10.00]first", "[00:20.00]second", "[00:30.00]third"),
            lrc.lines().filter { it.isNotEmpty() },
        )
    }

    @Test
    fun `a line under several stamps is written once per stamp`() {
        val lrc = Alsong.toLrc("[00:10.00]verse\n[01:10.00][02:45.00]chorus\r\n[03:00.00]end")

        assertEquals(
            listOf("[00:10.00]verse", "[01:10.00]chorus", "[02:45.00]chorus", "[03:00.00]end"),
            lrc.lines().filter { it.isNotEmpty() },
        )
    }

    @Test
    fun `unstamped lines are dropped`() {
        val lrc = Alsong.toLrc("a note from the uploader\n[00:10.00]sung\n[00:20.00]sung again")

        assertEquals(listOf("[00:10.00]sung", "[00:20.00]sung again"), lrc.lines().filter { it.isNotEmpty() })
    }

    @Test
    fun `a signature at either end is cut, the same words mid-song are not`() {
        val raw = (
            listOf("[00:01.00]Made by someone@hanmail.net") +
                (1..10).map { "[00:%02d.00]line $it".format(it + 10) } +
                listOf("[01:00.00]visit cyworld.com/somebody")
            ).joinToString("<br>")
        val lines = Alsong.toLrc(raw).lines().filter { it.isNotEmpty() }

        assertEquals(10, lines.size)
        assertTrue(lines.none { "hanmail" in it || "cyworld" in it })

        val middle = (1..10).joinToString("\n") { i ->
            if (i == 5) "[%02d:00.00]see www.example.com now".format(i) else "[%02d:00.00]line $i".format(i)
        }
        assertEquals(10, Alsong.toLrc(middle).lines().count { it.isNotEmpty() })
    }

    @Test
    fun `only candidates whose title matches survive, best first`() {
        val ranked = Alsong.rank(
            listOf(
                Alsong.Candidate("1", "Something Else", "BTS"),
                Alsong.Candidate("2", "Spring Day (Live)", "BTS"),
                Alsong.Candidate("3", "spring day", "bts"),
            ),
            title = "Spring Day",
            artist = "BTS",
        )

        assertEquals(listOf("3", "2"), ranked.map { it.candidate.id })
    }

    @Test
    fun `title outweighs artist`() {
        val ranked = Alsong.rank(
            listOf(
                Alsong.Candidate("a", "Spring Day (Live)", "BTS"),
                Alsong.Candidate("b", "Spring Day", "Someone Else"),
            ),
            title = "Spring Day",
            artist = "BTS",
        )

        assertEquals("b", ranked.first().candidate.id)
    }

    @Test
    fun `no more than three candidates are ever downloaded`() {
        val many = (1..8).map { Alsong.Candidate("$it", "Song", "Artist") }

        assertEquals(3, Alsong.rank(many, "Song", "Artist").size)
    }

    @Test
    fun `an artist match is enough on its own, a clearly different length is not`() {
        val byArtist = Alsong.Ranked(Alsong.Candidate("1", "t", "a"), titleScore = 50, artistScore = 30)
        val byTitleOnly = Alsong.Ranked(Alsong.Candidate("2", "t", "a"), titleScore = 50, artistScore = 0)

        assertTrue(Alsong.plausible(byArtist, playtimeMs = 0, artist = "A", durationMs = 200_000))
        assertTrue(Alsong.plausible(byArtist, playtimeMs = 205_000, artist = "A", durationMs = 200_000))
        assertFalse(Alsong.plausible(byArtist, playtimeMs = 260_000, artist = "A", durationMs = 200_000))

        // No artist match: the length has to vouch for it, and a missing length cannot.
        assertTrue(Alsong.plausible(byTitleOnly, playtimeMs = 205_000, artist = "A", durationMs = 200_000))
        assertFalse(Alsong.plausible(byTitleOnly, playtimeMs = 0, artist = "A", durationMs = 200_000))
        assertFalse(Alsong.plausible(byTitleOnly, playtimeMs = 215_000, artist = "A", durationMs = 200_000))

        // Nothing to compare an artist against.
        assertTrue(Alsong.plausible(byTitleOnly, playtimeMs = 0, artist = "", durationMs = 200_000))
    }

    @Test
    fun `the request carries the action, the token and titles safely`() {
        val body = Alsong.envelope(
            "GetResembleLyricList2",
            "ALSongWebServer",
            listOf("title" to "A <b> & ]]> c", "artist" to "가수", "pageNo" to "1"),
        )

        assertTrue("""<GetResembleLyricList2 xmlns="ALSongWebServer">""" in body)
        assertTrue(Regex("<encData>[0-9a-f]{256}</encData>").containsMatchIn(body))
        assertTrue("<title><![CDATA[A <b> & ]]]]><![CDATA[> c]]></title>" in body)
        assertTrue("<artist><![CDATA[가수]]></artist>" in body)
        assertTrue(body.endsWith("</GetResembleLyricList2></soap:Body></soap:Envelope>"))
    }
}
