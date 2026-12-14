package com.music.laya.ui.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.music.laya.data.Http
import com.music.laya.data.canvas.CanvasCache
import com.music.laya.ui.screens.ClipPlayer

/**
 * Preview's clips, on ExoPlayers of their own that take audio focus from the app's player.
 * Read through [CanvasCache]: Apple's clip links last, so one heard before, a scroll back or a
 * day later, plays off disk; one [com.music.laya.data.preview.PreviewClips] fetched ahead is
 * a file of its own, read as it is.
 *
 * Two players: the one heard, and one holding the next page's clip [ready], loaded and paused,
 * so a swipe starts on sound at once instead of on a player only then getting ready.
 */
@OptIn(UnstableApi::class)
class AndroidClipPlayer(context: Context) : ClipPlayer {
    private val context = context.applicationContext
    private var player = newPlayer()
    private var standby = newPlayer()
    private var standbyUrl: String? = null
    private var muted = false

    private fun newPlayer() = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(CanvasCache.dataSourceFactory(OkHttpDataSource.Factory(Http.client))))
        .build().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
        }

    private fun ExoPlayer.load(url: String) {
        val item = MediaItem.fromUri(url)
        if (url.startsWith("file:")) {
            setMediaSource(ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context)).createMediaSource(item))
        } else {
            setMediaItem(item)
        }
        prepare()
    }

    override fun prefetch(url: String) {
        if (url.startsWith("file:")) return
        Thread {
            runCatching {
                val source = CanvasCache.dataSourceFactory(OkHttpDataSource.Factory(Http.client)).createDataSource() as CacheDataSource
                CacheWriter(source, DataSpec(Uri.parse(url)), null, null).cache()
            }
        }.start()
    }

    override fun ready(url: String) {
        if (url == standbyUrl) return
        standbyUrl = url
        standby.playWhenReady = false
        standby.load(url)
    }

    override fun play(url: String) {
        if (url == standbyUrl) {
            // The one readied for this: swapped in, the one heard so far emptied to stand by.
            player.stop()
            player.clearMediaItems()
            player = standby.also { standby = player }
            standbyUrl = null
            player.seekTo(0)
        } else {
            player.load(url)
        }
        player.volume = if (muted) 0f else 1f
        player.playWhenReady = true
    }

    override fun setPaused(paused: Boolean) {
        player.playWhenReady = !paused
    }

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        player.volume = if (muted) 0f else 1f
    }

    override val positionMs: Long
        get() = if (player.isPlaying || player.currentPosition > 0) player.currentPosition else -1

    override val ended: Boolean
        get() = player.playbackState == Player.STATE_ENDED || player.playerError != null

    override fun release() {
        player.release()
        standby.release()
    }
}
