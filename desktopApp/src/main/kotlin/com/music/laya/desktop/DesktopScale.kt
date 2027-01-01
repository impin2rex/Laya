package com.music.laya.desktop

import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import java.awt.Dimension
import java.awt.event.KeyEvent as AwtKeyEvent
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The main window's zoom, relative to the display it is currently on. */
internal object DesktopScale {
    private const val KEY = "desktop_ui_scale"
    val choices = 75..175 step 5
    private val persistence = DesktopPersistence()
    private val _percent = MutableStateFlow(normalize(persistence.int(KEY, 100)))
    val percent: StateFlow<Int> = _percent

    fun normalize(value: Int): Int =
        (value.coerceIn(choices.first, choices.last).toFloat() / choices.step).roundToInt() * choices.step

    fun set(value: Int) {
        val next = normalize(value)
        if (next == _percent.value) return
        persistence.saveInt(KEY, next)
        _percent.value = next
    }

    fun apply(base: Density, percent: Int): Density = Density(base.density * percent / 100f, base.fontScale)

    // The two-column player starts at 560dp. AWT already accounts for the display's scale,
    // so only apply the user's zoom and keep the minimum within the usable screen.
    fun minimumSize(percent: Int, availableWidth: Int, availableHeight: Int) = Dimension(
        (560 * percent / 100).coerceAtMost(availableWidth),
        (400 * percent / 100).coerceAtMost(availableHeight),
    )
}

// BoxWithConstraints can keep the previous density when the pixel constraints stay the same.
// Read the current density so changing zoom updates the layout without a window resize.
internal val BoxWithConstraintsScope.scaledMaxWidth: Dp
    @Composable get() = with(LocalDensity.current) { constraints.maxWidth.toDp() }

internal class DesktopZoomKeys(private val mac: Boolean) {
    private var pressed = false

    fun handle(event: KeyEvent, current: Int, zoom: (Int) -> Unit): Boolean {
        // Linux can send a separate typed character after the shortcut, even in a focused search field.
        if (event.awtEventOrNull?.id == AwtKeyEvent.KEY_TYPED) return pressed
        pressed = false
        val modifierPressed = if (mac) event.isMetaPressed else event.isCtrlPressed
        if (!modifierPressed || event.isAltPressed) return false
        val step = DesktopScale.choices.step
        val next = when (event.key) {
            Key.Plus, Key.Equals, Key.NumPadAdd -> current + step
            Key.Minus, Key.NumPadSubtract -> current - step
            Key.Zero, Key.NumPad0 -> 100
            else -> return false
        }
        if (event.type == KeyEventType.KeyDown) {
            pressed = true
            zoom(DesktopScale.normalize(next))
        }
        return true
    }
}
