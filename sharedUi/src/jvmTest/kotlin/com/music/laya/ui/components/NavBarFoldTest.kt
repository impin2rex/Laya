package com.music.laya.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import com.music.laya.ui.components.floatingtabbar.FloatingTabBarInlineBehavior
import com.music.laya.ui.components.floatingtabbar.FloatingTabBarScrollConnection
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NavBarFoldTest {
    private fun bar(inline: Boolean, behavior: FloatingTabBarInlineBehavior) =
        FloatingTabBarScrollConnection(inline, 50f, behavior)

    private fun FloatingTabBarScrollConnection.scroll(y: Float) = onPreScroll(Offset(0f, y), NestedScrollSource.UserInput)

    @Test
    fun shrunkBarOpensOnTapAndFoldsOnScrollEitherWay() {
        val bar = bar(true, FloatingTabBarInlineBehavior.Always)
        for (direction in listOf(-60f, 60f)) {
            bar.scroll(direction)
            assertTrue(bar.isInline, "a scroll never opens it")
            bar.expand()
            bar.scroll(direction / 2)
            assertFalse(bar.isInline, "a nudge leaves it open")
            bar.scroll(direction)
            assertTrue(bar.isInline)
        }
    }

    @Test
    fun expandedBarNeverFoldsAndAutoFollowsTheScroll() {
        val fixed = bar(false, FloatingTabBarInlineBehavior.Never)
        fixed.scroll(-500f)
        assertFalse(fixed.isInline)
        val auto = bar(false, FloatingTabBarInlineBehavior.OnScrollDown)
        auto.scroll(-60f)
        assertTrue(auto.isInline)
        auto.scroll(60f)
        assertFalse(auto.isInline)
    }
}
