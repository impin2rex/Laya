package com.music.laya.desktop

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import java.awt.Dimension
import java.awt.event.InputEvent
import javax.swing.JPanel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import java.awt.event.KeyEvent as AwtKeyEvent

@OptIn(InternalComposeUiApi::class)
class DesktopScaleTest {
    @Test
    fun zoomFollowsTheCurrentDisplayAndKeepsItsFontScale() {
        val laptop = DesktopScale.apply(Density(1f, 1.1f), 150)
        val external = DesktopScale.apply(Density(2f, 1.1f), 150)
        assertEquals(1.5f, laptop.density)
        assertEquals(3f, external.density)
        assertEquals(1.1f, external.fontScale)
    }

    @Test
    fun minimumWindowFitsTheWorkArea() {
        assertEquals(Dimension(560, 400), DesktopScale.minimumSize(100, 1920, 1080))
        assertEquals(Dimension(840, 600), DesktopScale.minimumSize(150, 1920, 1080))
        assertEquals(Dimension(960, 650), DesktopScale.minimumSize(175, 960, 650))
    }

    @Test
    fun savedValuesAndShortcutsUseTheSameStepsAsTheMenu() {
        assertEquals(75, DesktopScale.normalize(-1))
        assertEquals(175, DesktopScale.normalize(200))
        assertEquals(125, DesktopScale.normalize(124))
        val keys = DesktopZoomKeys(mac = false)
        var zoom = 100
        fun press(key: Key) = keys.handle(KeyEvent(key, KeyEventType.KeyDown, isCtrlPressed = true), zoom) { zoom = it }
        assertTrue(press(Key.Equals))
        assertEquals(105, zoom)
        repeat(20) { press(Key.NumPadAdd) }
        assertEquals(175, zoom)
        repeat(21) { press(Key.Minus) }
        assertEquals(75, zoom)
        assertTrue(press(Key.NumPad0))
        assertEquals(100, zoom)
        assertFalse(press(Key.F))
    }

    @Test
    fun commandZoomOnMacLeavesOtherModifiersAlone() {
        val keys = DesktopZoomKeys(mac = true)
        var zoom = 100
        fun press(ctrl: Boolean = false, meta: Boolean = false, alt: Boolean = false) = keys.handle(
            KeyEvent(Key.Plus, KeyEventType.KeyDown, isCtrlPressed = ctrl, isMetaPressed = meta, isAltPressed = alt),
            zoom,
        ) { zoom = it }

        assertFalse(press(ctrl = true))
        assertFalse(press(meta = true, alt = true))
        assertTrue(press(meta = true))
        assertEquals(105, zoom)
    }

    @Test
    fun aZoomShortcutAlsoTakesTheCharacterItTypes() {
        val source = JPanel()
        fun event(id: Int, code: Int, key: Key, type: KeyEventType, ctrl: Boolean) = KeyEvent(
            key = key,
            type = type,
            isCtrlPressed = ctrl,
            nativeEvent = AwtKeyEvent(source, id, 0L, if (ctrl) InputEvent.CTRL_DOWN_MASK else 0, code, '0'),
        )
        val keys = DesktopZoomKeys(mac = false)
        var zoom = 140
        fun handle(event: KeyEvent) = keys.handle(event, zoom) { zoom = it }
        fun press(ctrl: Boolean) =
            handle(event(AwtKeyEvent.KEY_PRESSED, AwtKeyEvent.VK_0, Key.Zero, KeyEventType.KeyDown, ctrl))
        fun typed(ctrl: Boolean) = handle(
            event(AwtKeyEvent.KEY_TYPED, AwtKeyEvent.VK_UNDEFINED, Key.Unknown, KeyEventType.Unknown, ctrl),
        )

        assertTrue(press(ctrl = true))
        assertEquals(100, zoom)
        assertTrue(typed(ctrl = true))
        assertTrue(handle(event(AwtKeyEvent.KEY_RELEASED, AwtKeyEvent.VK_0, Key.Zero, KeyEventType.KeyUp, true)))
        assertFalse(press(ctrl = false))
        assertFalse(typed(ctrl = false))
    }
}
