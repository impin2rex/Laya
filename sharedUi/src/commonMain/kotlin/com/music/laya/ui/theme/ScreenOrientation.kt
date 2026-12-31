package com.music.laya.ui.theme

import androidx.compose.runtime.Composable

/**
 * Turns the screen for a music video, as YouTube does: the full-screen button
 * asks for landscape, leaving full screen asks for portrait. Either is only a
 * nudge — once the phone is physically held that way the screen follows the
 * sensor again, so turning it back undoes it. Let go of, and the screen handed
 * back to the sensor, when this leaves composition.
 */
interface ScreenOrientation {
    fun landscape()
    fun portrait()

    /** Lets go of a turn asked for here, and hands the screen back; nothing when none was. */
    fun release() = Unit
}

@Composable
expect fun rememberScreenOrientation(): ScreenOrientation

/**
 * Holds the screen upright for as long as this is composed, whatever the
 * sensor says — unlike [ScreenOrientation.portrait], which is only a nudge.
 * For pages laid out for a phone held one way only, such as Preview's reels.
 */
@Composable
expect fun LockPortrait()
