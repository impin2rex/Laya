package com.music.laya.desktop

import com.music.laya.data.model.artworkAt
import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import java.awt.EventQueue

/**
 * macOS' Now Playing: Control Center and the menu bar's card, the lock screen, the media keys and
 * headphone buttons.
 *
 * The macOS counterpart of [DesktopWindowsMedia], and the same contract. What it talks to is
 * Apple's MediaPlayer framework, through native/nowplaying/LayaNowPlaying.swift. Without that
 * library (a build made with no Swift compiler) everything here is a no-op.
 */
internal object DesktopMacMedia {

    @Suppress("FunctionName")
    private interface NativeNowPlaying : Library {
        fun laya_nowplaying_start(callback: CommandCallback)
        fun laya_nowplaying_stop()
        fun laya_nowplaying_clear()
        fun laya_nowplaying_update(
            title: String, artist: String, album: String, art: String,
            playing: Int, position: Double, duration: Double, rate: Double,
        )
    }

    fun interface CommandCallback : Callback {
        fun invoke(command: Int, seconds: Double)
    }

    @Volatile private var controller: DesktopWindowsMedia.Controller? = null
    @Volatile private var onPlayPause: () -> Unit = {}

    /**
     * Held for good: native code calls it on every button press. It arrives on AppKit's main
     * thread, which must not wait on ours, so the work is handed over.
     */
    private val nativeCallback = CommandCallback { command, seconds ->
        EventQueue.invokeLater { onCommand(command, seconds) }
    }

    private val native: NativeNowPlaying? by lazy {
        if (!DesktopPlatform.isMac) return@lazy null
        runCatching {
            Native.load(
                DesktopAnalysisRuntime.nativePath("laya_nowplaying"),
                NativeNowPlaying::class.java,
                mapOf(Library.OPTION_STRING_ENCODING to "UTF-8"),
            )
        }.onFailure { DesktopTrackLog.log("macOS media controls unavailable: ${it.message}") }.getOrNull()
    }

    fun start(controller: DesktopWindowsMedia.Controller, onPlayPause: () -> Unit) {
        this.controller = controller
        this.onPlayPause = onPlayPause
        native?.laya_nowplaying_start(nativeCallback)
    }

    fun stop() {
        controller = null
        onPlayPause = {}
        native?.laya_nowplaying_stop()
    }

    /** Publishes the current track, playing at [speed]. Called on every change the card would show. */
    fun publish(state: DesktopPlaybackState, speed: Float) {
        val native = native ?: return
        val song = state.song ?: return native.laya_nowplaying_clear()
        val moving = state.isPlaying && !state.isLoading && !state.awaitingAudio
        native.laya_nowplaying_update(
            title = song.title,
            artist = song.artist,
            album = song.albumName.orEmpty(),
            art = DesktopSystemArt.forUrl(song.thumbnailUrl)?.let {
                it.file ?: it.remote.artworkAt(ART_PX)?.let(DesktopNetwork::forSystem)
            }.orEmpty(),
            playing = if (state.isPlaying) 1 else 0,
            position = state.positionMs / 1000.0,
            duration = state.durationMs / 1000.0,
            rate = if (moving) speed.toDouble() else 0.0,
        )
    }

    /** What the native side's command numbers mean; they are listed in LayaNowPlaying.swift. */
    internal fun onCommand(command: Int, seconds: Double) {
        val target = controller ?: return
        when (command) {
            0 -> target.onPlay()
            1 -> target.onPause()
            2 -> target.onNext()
            3 -> target.onPrevious()
            4 -> target.onStop()
            5 -> onPlayPause()
            6 -> target.onSeek((seconds * 1000).toLong().coerceAtLeast(0L))
        }
    }

    private const val ART_PX = 600
}
