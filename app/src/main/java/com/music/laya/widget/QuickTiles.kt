package com.music.laya.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.music.laya.MainActivity
import com.music.laya.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Quick Settings play/pause (#96): resumes the last queue or pauses it without opening the app, and shows the song.
 *
 * Drawn from the snapshot the playback service publishes for the widgets, and tapped through the widgets' own
 * [MediaWidgetActions], which binds the session (allowed from the background) and restores the last queue when the
 * service isn't running.
 */
class PlaybackTileService : TileService() {

    override fun onStartListening() = draw(MediaWidgetSnapshot.load(this))

    override fun onClick() {
        val snapshot = MediaWidgetSnapshot.load(this)
        if (!snapshot.hasTrack) return
        sendBroadcast(Intent(this, MediaWidgetActions::class.java).setAction(MediaWidgetActions.ACTION_TOGGLE))
        // Answered at once, as the widget's button is; the service's publish settles it.
        draw(snapshot.copy(isPlaying = !snapshot.isPlaying))
    }

    private fun draw(snapshot: MediaWidgetSnapshot) {
        val tile = qsTile ?: return
        tile.state = when {
            !snapshot.hasTrack -> Tile.STATE_UNAVAILABLE
            snapshot.isPlaying -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = snapshot.title.ifBlank { getString(R.string.tile_playback) }
        tile.icon = Icon.createWithResource(this, if (snapshot.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
        tile.contentDescription = getString(R.string.tile_playback)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !snapshot.hasTrack -> null
                snapshot.artist.isNotBlank() -> snapshot.artist
                else -> getString(if (snapshot.isPlaying) R.string.tile_playing else R.string.tile_paused)
            }
        }
        tile.updateTile()
    }

    companion object {
        /** Redraws the tile, when it's been added; called with every widget refresh. */
        fun refresh(context: Context) {
            runCatching { requestListeningState(context, ComponentName(context, PlaybackTileService::class.java)) }
        }
    }
}

/** Quick Settings Preview: opens the app on Preview's feed of song previews. */
class PreviewTileService : TileService() {

    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.state = Tile.STATE_INACTIVE
        tile.label = getString(R.string.preview)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_preview)
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val intent = Intent(this, MainActivity::class.java)
            .putExtra(PreviewLink.EXTRA_OPEN_PREVIEW, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** The Preview tile's request to open Preview, relayed to the UI as [com.music.laya.playback.PlayerDeepLink] is. */
object PreviewLink {
    const val EXTRA_OPEN_PREVIEW = "laya.openPreview"

    private val _pending = MutableStateFlow(false)
    val pending: StateFlow<Boolean> = _pending.asStateFlow()

    fun consume(intent: Intent?) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_OPEN_PREVIEW, false)) return
        // Off the intent too, or a recreated activity would reopen Preview from getIntent().
        intent.removeExtra(EXTRA_OPEN_PREVIEW)
        _pending.value = true
    }

    /** Cleared by whoever opened Preview, so a recreated composition doesn't serve it again. */
    fun handled() {
        _pending.value = false
    }
}
