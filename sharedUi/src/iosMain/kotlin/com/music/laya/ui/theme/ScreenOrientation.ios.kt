package com.music.laya.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationMask
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindowSceneGeometryPreferencesIOS

/**
 * The window scene asked to turn, as YouTube does on an iPhone. A nudge, as on Android: the app
 * still supports every orientation it lists, so turning the phone afterwards turns the screen.
 */
private class SceneOrientation : ScreenOrientation {
    /** Turned to landscape here and not back yet: put back to portrait on the way out. */
    private var turned = false

    override fun landscape() {
        turned = true
        request(UIInterfaceOrientationMaskLandscape)
    }

    override fun portrait() {
        turned = false
        request(UIInterfaceOrientationMaskPortrait)
    }

    override fun release() {
        if (turned) portrait()
    }

    private fun request(mask: UIInterfaceOrientationMask) {
        val scene = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>().firstOrNull() ?: return
        scene.requestGeometryUpdateWithPreferences(UIWindowSceneGeometryPreferencesIOS(mask)) { _ -> }
    }
}

@Composable
actual fun rememberScreenOrientation(): ScreenOrientation {
    val orientation = remember { SceneOrientation() }
    DisposableEffect(orientation) { onDispose { orientation.release() } }
    return orientation
}

/**
 * Whether the app is held upright now. Read by the Swift app delegate's
 * supportedInterfaceOrientationsFor, which is what actually stops a turn on iOS.
 */
object PortraitLock {
    var held = false
        internal set
}

@Composable
actual fun LockPortrait() {
    DisposableEffect(Unit) {
        PortraitLock.held = true
        applyPortraitLock(UIInterfaceOrientationMaskPortrait)
        onDispose {
            PortraitLock.held = false
            applyPortraitLock(null)
        }
    }
}

/**
 * Turns upright now when [turnTo] asks. The app delegate is asked again on every turn of the
 * phone, so the lock itself needs nothing more, and neither does letting go of it.
 */
private fun applyPortraitLock(turnTo: UIInterfaceOrientationMask?) {
    turnTo ?: return
    val scene = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>().firstOrNull() ?: return
    scene.requestGeometryUpdateWithPreferences(UIWindowSceneGeometryPreferencesIOS(turnTo)) { _ -> }
}
