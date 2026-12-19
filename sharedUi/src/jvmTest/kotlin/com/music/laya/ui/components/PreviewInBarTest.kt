package com.music.laya.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewInBarTest {
    private val tabs = listOf("Home", "Explore", "Radio", "Library", "Search").map { BottomTab(it, Icons.Filled.Home) }
    private val preview = BottomTab("Preview", Icons.Filled.Home)

    private fun pressed(bar: PreviewInBar, index: Int): String {
        var got = ""
        bar.select(index, { got = tabs[it].label }) { got = "Preview" }
        return got
    }

    @Test
    fun `every entry shown, Preview after Home`() {
        val bar = PreviewInBar(tabs, preview)
        assertEquals(listOf("Home", "Preview", "Explore", "Radio", "Library", "Search"), bar.barTabs.map { it.label })
        assertEquals(2, bar.barIndex(1))
        assertEquals("Preview", pressed(bar, 1))
    }

    @Test
    fun `hidden entries close up and every tab keeps its own index`() {
        val bar = PreviewInBar(tabs, preview, showPreview = false, hidden = setOf(1, 2))
        assertEquals(listOf("Home", "Library", "Search"), bar.barTabs.map { it.label })
        assertEquals(-1, bar.barIndex(1))
        assertEquals(1, bar.barIndex(3))
        assertEquals("Library", pressed(bar, 1))
        assertEquals("", pressed(bar, 5))
    }
}
