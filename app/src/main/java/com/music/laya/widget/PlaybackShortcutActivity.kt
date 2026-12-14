package com.music.laya.widget

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * The launcher's long-press Play/Pause (#96). A shortcut can only start an activity, so this one
 * draws nothing: it hands the press to the widget's play/pause, which reaches the player whether
 * or not the app is open, and closes.
 */
class PlaybackShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sendBroadcast(Intent(this, MediaWidgetActions::class.java).setAction(MediaWidgetActions.ACTION_TOGGLE))
        finish()
    }

    companion object {
        const val ACTION = "com.music.laya.action.TOGGLE_PLAYBACK"
    }
}
