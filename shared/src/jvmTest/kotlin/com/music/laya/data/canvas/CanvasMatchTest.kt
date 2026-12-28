package com.music.laya.data.canvas

import com.music.laya.data.model.isExactArtistMatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasMatchTest {
    private val artist = "Sachin-Jigar, Arijit Singh & Amitabh Bhattacharya"

    @Test
    fun `titles annotated differently in brackets still match`() {
        val apple = CanvasArtwork("u", null, "Chann (From \"Udta Teer\")", artist, null)
        assertTrue(apple.matches("Chann (Ranjha Jogiya)", "Sachin-Jigar, Arijit Singh, Amitabh Bhattacharya", null))
    }

    @Test
    fun `a different song by the same artist still does not`() {
        val other = CanvasArtwork("u", null, "Sajni (From \"Laapataa Ladies\")", artist, null)
        assertFalse(other.matches("Chann (Ranjha Jogiya)", "Sachin-Jigar, Arijit Singh, Amitabh Bhattacharya", null))
    }

    @Test
    fun `provider credits preserve names across scripts and separators`() {
        val artists = listOf("林", "뷔", "Кино")
        assertTrue(canvasMatches("夜", artists, "夜", "КИНО，林、뷔"))
        assertFalse(canvasMatches("夜", artists, "雨", "林"))
        assertFalse(canvasMatches("夜", artists, "夜", "林 ＆ 嵐"))
        assertFalse(canvasMatches("!", listOf("X"), "?", "X"))
    }

    @Test
    fun `accents and width fold without losing sound distinctions`() {
        assertEquals("beyonce", "Ｂｅｙｏｎｃｅ\u0301".normalizeForMatch())
        assertTrue("Sơn Tùng".matchesCanvasName("Son Tung"))
        assertTrue("İstanbul".matchesCanvasName("Istanbul"))
        assertTrue("Łódź".matchesCanvasName("Lodz"))
        assertTrue("が".matchesCanvasName("か\u3099"))
        assertFalse("が".matchesCanvasName("か"))
        assertFalse("माता".matchesCanvasName("मेता"))
        assertFalse("ёлка".matchesCanvasName("елка"))
    }

    @Test
    fun `artist page lookups match ё with е and preserve other letters`() {
        assertTrue(isExactArtistMatch("Ёлка", "Елка"))
        assertTrue(isExactArtistMatch("елка", "ёлка"))
        assertTrue(isExactArtistMatch("Е\u0308лка", "елка"))
        assertFalse(isExactArtistMatch("Май", "Маи"))
        assertFalse(isExactArtistMatch("が", "か"))
    }

    @Test
    fun `artist page lookups fold width and accents and preserve punctuation`() {
        assertTrue(isExactArtistMatch("Ｖ", "v"))
        assertTrue(isExactArtistMatch("Beyoncé", "Beyonce"))
        assertFalse(isExactArtistMatch("AC/DC", "AC DC"))
    }

    @Test
    fun `presentation markers do not give different emoji a common title`() {
        assertFalse("❤\uFE0F".matchesCanvasName("☀\uFE0F"))
        assertTrue("밤 ❤\uFE0F".matchesCanvasName("밤"))
    }

    @Test
    fun `an album named by a symbol is only itself`() {
        val clip = CanvasArtwork("u", title = "Moonlight", artist = "XXXTENTACION", album = "?")
        assertTrue(clip.matches("Moonlight", "XXXTENTACION", "?"))
        assertTrue(clip.matches("Moonlight", "XXXTENTACION", "？"))
        assertFalse(clip.matches("Moonlight", "XXXTENTACION", "="))
        assertFalse(clip.matches("Moonlight", "XXXTENTACION", "17"))
    }

    @Test
    fun `whole band names and full width collaboration markers keep the right credits`() {
        assertTrue(canvasMatches("夜", listOf("Earth, Wind & Fire"), "夜", "Earth, Wind & Fire"))
        assertTrue(canvasMatches("夜", listOf("뷔", "林"), "夜", "뷔 ｘ 林"))
        assertFalse(canvasMatches("夜", listOf("뷔"), "夜", "뷔 ｘ 林"))
    }

    @Test
    fun `a Korean credit cannot hide a different title or album`() {
        val clip = CanvasArtwork("u", title = "밤 (Official Audio)", artist = "뷔", album = "겨울")
        assertTrue(clip.matches("밤", "뷔", "겨울"))
        assertFalse(clip.matches("낮", "뷔", "겨울"))
        assertFalse(clip.matches("밤", "뷔", "봄"))
        assertFalse(CanvasArtwork("u", title = "밤", artist = "V").matches("낮", "V", null))
    }
}
