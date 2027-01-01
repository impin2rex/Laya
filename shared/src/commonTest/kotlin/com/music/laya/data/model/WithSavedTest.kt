package com.music.laya.data.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** The Library card of a playlist saved or removed from its own page. */
class WithSavedTest {
    private val other = ShelfItem("Other", "", null, null, "VLother")
    private val page = DetailPage("VL1", "Party", "Playlist", null, UiState.Loading, type = BrowseType.PLAYLIST)

    @Test
    fun aCardFollowsItsPage() {
        val saved = listOf(other).withSaved(page, saved = true)
        assertEquals(listOf("VL1", "VLother"), saved.map { it.browseId })
        assertEquals(saved, saved.withSaved(page, saved = true))
        assertEquals(listOf(other), saved.withSaved(page, saved = false))
    }
}
