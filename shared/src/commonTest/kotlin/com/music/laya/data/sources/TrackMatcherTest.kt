package com.music.laya.data.sources

import com.music.laya.data.model.Song
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TrackMatcherTest {
    @Test
    fun singleCharacterCreditsAreIdentities() {
        for (name in listOf("뷔", "林", "嵐", "Я", "V", "X")) {
            assertTrue(TrackMatcher.sharesArtist(name, "Guest、$name"), name)
            assertFalse(TrackMatcher.sharesArtist(name, "Guest"), name)
            val song = Song("v", "밤", name, null)
            assertFalse(TrackMatcher.matches(song, "밤", "Guest"), name)
        }
        assertEquals("x", TrackMatcher.primaryArtist(" Ｘ "))
        assertTrue(TrackMatcher.sharesArtist("뷔 x 아이유", "아이유"))
        assertFalse(TrackMatcher.sharesArtist("뷔 x 아이유", "X"))
    }

    @Test
    fun initialsAreNotSeparateCredits() {
        assertTrue(TrackMatcher.sharesArtist("A. R. Rahman", "AR Rahman"))
        assertFalse(TrackMatcher.sharesArtist("A. R. Rahman", "A"))
        assertFalse(TrackMatcher.sharesArtist("林 俊杰", "林"))
    }

    @Test
    fun aSingleCharacterNameMatchesItselfBesideItsLatinSpelling() {
        assertTrue(TrackMatcher.sharesArtist("비", "비 (RAIN)"))
        assertTrue(TrackMatcher.sharesArtist("嵐 ARASHI", "嵐"))
        assertFalse(TrackMatcher.sharesArtist("X", "Malcolm X"))
        assertFalse(TrackMatcher.sharesArtist("林", "林 俊杰 JJ Lin"))
    }

    @Test
    fun marksThatAreLeftOffInWritingDoNotSeparateTitlesOrArtists() {
        for ((written, plain) in listOf(
            "نسّم علينا الهوى" to "نسم علينا الهوى",
            "ज़िन्दगी" to "जिन्दगी",
            "שָׁלוֹם" to "שלום",
            "Σ' αγαπώ" to "Σ' ΑΓΑΠΩ",
            "Can´t Stop" to "Can't Stop",
            "Song™" to "Song",
        )) {
            assertTrue(TrackMatcher.matches(Song("v", written, "محمّد عبده", null), plain, "محمد عبده"), written)
        }
        assertFalse(TrackMatcher.matches(Song("v", "काला", "माता", null), "किला", "माता"))
    }

    @Test
    fun cjkTitleIdentityKeepsSpeechSoundsAndDropsUploadLabels() {
        val song = Song("v", "밤", "아이유", null)
        assertTrue(TrackMatcher.matches(song, "밤 Official Audio", "아이유"))
        assertFalse(TrackMatcher.matches(song, "밤 (라이브)", "아이유"))
        assertFalse(TrackMatcher.matches(song.copy(title = "カド"), "カード", "아이유"))
        assertFalse(TrackMatcher.matches(song.copy(title = "かき"), "がき", "아이유"))
    }
}
