package com.music.laya.data.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** #98: a source handed Apple's TTML over as plain text, and the panel drew the markup. */
class PlainTtmlTest {
    private val ttml = """
        <?xml version='1.0' encoding='utf-8'?>
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Line" xml:lang="ko">
        <head>
        <metadata>
        <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal" leadingSilence="0.300">
        </iTunesMetadata>
        </metadata>
        </head>
        <body dur="3:10.000">
        <div begin="12.300" end="20.000">
        <p begin="12.300" end="15.100">첫 번째 줄</p>
        <p begin="15.100" end="20.000">Second line</p>
        </div>
        </body>
        </tt>
    """.trimIndent()

    /** As a provider's plain path leaves it: one untimed line per line of text. */
    private fun asPlain(text: String) =
        text.lineSequence().map(String::trim).filter(String::isNotEmpty).map { LyricLine(0L, it) }.toList()

    @Test
    fun plainTtmlIsReadAsTtml() {
        val lines = TtmlLyrics.ifPlainTtml(asPlain(ttml))!!.filter { it.text.isNotBlank() }
        assertEquals(listOf("첫 번째 줄", "Second line"), lines.map { it.text })
        assertEquals(listOf(12_300L, 15_100L), lines.map { it.timeMs })
    }

    @Test
    fun ordinaryPlainLyricsAreLeftAlone() {
        val plain = asPlain("Love foolish\nI keep on falling")
        assertSame(plain, TtmlLyrics.ifPlainTtml(plain))
    }

    @Test
    fun ttmlWithNothingSungIsNoLyrics() {
        assertNull(TtmlLyrics.ifPlainTtml(asPlain("<tt xmlns=\"http://www.w3.org/ns/ttml\"><body></body></tt>")))
    }
}
