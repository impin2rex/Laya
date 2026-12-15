package com.music.laya.ios

import com.music.laya.ui.screens.ClipPlayer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import platform.AVFoundation.automaticallyWaitsToMinimizeStalling
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.muted
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.setMuted
import platform.AVFoundation.timeControlStatus
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.AVFoundation.seekToTime
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.darwin.NSObjectProtocol

/**
 * Preview's clips, on AVPlayers of their own beside the app's engine. As Android's: a clip heard
 * before (a scroll back, a day later) or fetched ahead by [com.music.laya.data.preview.PreviewClips]
 * plays off disk; any other streams at once and is kept on disk as it comes in ([IosClipStream]).
 *
 * Two players, as Android's: the one heard, and one holding the next page's clip [ready], loaded
 * and paused, so a swipe starts on sound at once.
 */
@OptIn(ExperimentalForeignApi::class)
class IosClipPlayer : ClipPlayer {
    private class Slot {
        // Starts as soon as it can play: left to wait for a buffer it judges safe, it sat 2-3 s
        // silent on a clip whose bytes come through IosClipStream, whose speed it can't measure.
        val player = AVPlayer().apply { automaticallyWaitsToMinimizeStalling = false }
        /** The clip streaming here, held for as long as it plays (AVFoundation holds it only weakly). */
        var stream: IosClipStream? = null
        var url: String? = null

        /** [url] loaded, paused; false when it can't be. */
        fun load(url: String): Boolean {
            clear()
            val local = url.takeIf { it.startsWith("file:") } ?: IosClipCache.cached(url)
            val item = if (local != null) {
                NSURL.URLWithString(local)?.let { AVPlayerItem.playerItemWithURL(it) }
            } else if (url.startsWith("https://")) {
                IosClipStream(url).also { stream = it }.let { AVPlayerItem.playerItemWithAsset(it.asset) }
            } else {
                NSURL.URLWithString(url)?.let { AVPlayerItem.playerItemWithURL(it) }
            } ?: return false
            player.replaceCurrentItemWithPlayerItem(item)
            this.url = url
            return true
        }

        fun clear() {
            player.pause()
            stream?.cancel()
            stream = null
            url = null
            player.replaceCurrentItemWithPlayerItem(null)
        }
    }

    private var active = Slot()
    private var standby = Slot()
    private val scope = MainScope()
    private var muted = false
    private var done = false
    private var endObserver: NSObjectProtocol? = null

    override fun prefetch(url: String) {
        if (url.startsWith("file:")) return
        scope.launch(Dispatchers.Default) { IosClipCache.fileFor(url) }
    }

    override fun ready(url: String) {
        if (standby.url == url) return
        standby.load(url)
    }

    override fun play(url: String) {
        stopObserving()
        done = false
        if (standby.url == url) {
            // The one readied for this: swapped in, the one heard so far emptied to stand by.
            active.clear()
            active = standby.also { standby = active }
            active.player.seekToTime(CMTimeMake(0, 1))
        } else if (!active.load(url)) {
            done = true
            return
        }
        val player = active.player
        endObserver = NSNotificationCenter.defaultCenter.addObserverForName(
            AVPlayerItemDidPlayToEndTimeNotification,
            player.currentItem,
            NSOperationQueue.mainQueue,
        ) { _ -> done = true }
        player.muted = muted
        player.play()
    }

    override fun setPaused(paused: Boolean) = if (paused) active.player.pause() else active.player.play()

    override fun setMuted(muted: Boolean) {
        this.muted = muted
        active.player.muted = muted
    }

    override val positionMs: Long
        get() {
            val player = active.player
            val seconds = CMTimeGetSeconds(player.currentTime())
            return if (player.timeControlStatus == AVPlayerTimeControlStatusPlaying || seconds > 0) (seconds * 1000).toLong() else -1
        }

    override val ended: Boolean
        get() = done || active.player.currentItem?.status == AVPlayerItemStatusFailed

    override fun release() {
        stopObserving()
        active.clear()
        standby.clear()
    }

    private fun stopObserving() {
        endObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        endObserver = null
    }
}
