package com.music.laya.ui.keyboard

// Compiled into both :sharedUi and :desktopApp (see the cover cropper beside it).

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager

/** Where the text box being typed into sits, in its window's root coordinates; null while none has focus. */
private object FocusedField {
    var bounds: Rect? = null
}

/** On a text box: reports where it is while it has focus, so [dismissKeyboardOnTouchOutside] can tell it apart. */
fun Modifier.keyboardField(): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    onGloballyPositioned { coords ->
        bounds = coords.boundsInRoot()
        if (focused) FocusedField.bounds = bounds
    }.onFocusChanged { state ->
        focused = state.isFocused
        if (state.isFocused) FocusedField.bounds = bounds
        else if (FocusedField.bounds == bounds) FocusedField.bounds = null
    }
}

/**
 * Puts the keyboard away when a touch starts anywhere but the focused [keyboardField], as iOS apps do: a tap on a
 * button, a row or empty space, or the start of a scroll. Seen before the content takes the touch and never
 * consumed, so the tap or scroll still does what it would have. For a window's outermost layout (the app, a sheet,
 * a dialog).
 */
fun Modifier.dismissKeyboardOnTouchOutside(): Modifier = composed {
    val focusManager = LocalFocusManager.current
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    onGloballyPositioned { coords = it }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val field = FocusedField.bounds ?: return@awaitEachGesture
            val at = coords?.takeIf { it.isAttached }?.localToRoot(down.position) ?: return@awaitEachGesture
            if (!field.contains(at)) focusManager.clearFocus()
        }
    }
}
