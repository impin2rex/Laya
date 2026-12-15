package com.music.laya.data.canvas

import kotlin.test.Test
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
}
