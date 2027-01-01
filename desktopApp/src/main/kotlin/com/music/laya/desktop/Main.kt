package com.music.laya.desktop

import com.music.laya.data.aifilter.AiSongs
import androidx.compose.runtime.CompositionLocalProvider
import com.music.laya.ui.player.PlayerPlatform
import com.music.laya.data.DebugLog
import com.music.laya.data.TrackLog
import com.music.laya.data.innertube.InnerTubeXResolver
import com.music.laya.data.innertube.StreamResolver
import com.music.laya.data.innertube.potoken.PoTokenGenerator
import com.music.laya.data.lyrics.LyricsTranslation
import com.music.laya.data.spotify.SpotifyLibrary
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import laya.desktopapp.generated.resources.Res
import laya.desktopapp.generated.resources.logo
import java.awt.Dimension
import java.awt.Rectangle
import java.awt.Toolkit
import java.beans.PropertyChangeListener
import okio.Path.Companion.toOkioPath
import kotlin.math.roundToInt
import okio.Path.Companion.toOkioPath
import org.jetbrains.compose.resources.painterResource

fun main() {
    // Before anything else, and above all before any WebView: see claimSingleInstance.
    if (!claimSingleInstance()) kotlin.system.exitProcess(0)
    // Before any WebView exists, so the sign-in window can start over with an empty jar.
    DesktopWebCookies.install()
    // Install the route selector before the first HTTP client captures the system default.
    DesktopNetwork.install()
    DesktopLossless.install()
    DesktopWindowVisibility.install()
    // The shared settings the desktop reads (the Home dials, colour background, splash): without
    // a store their setters threw. A node of their own, apart from the desktop's other preferences.
    // A properties file, not java.util.prefs: Preferences refuses values over 8 KB, and the
    // saved Home dial is longer than that.
    com.music.laya.data.settings.AppSettings.init(desktopAppSettingsStore(), com.music.laya.data.settings.AppSettingsHost())
    // The player is the phone's, from the shared UI module; this is what it reads underneath.
    PlayerPlatform.install(DesktopPlayerHost)
    com.music.laya.ui.AppUi.install(DesktopAppUiHost)
    // The data layer both apps share logs through here, and keeps translated
    // lyrics beside the rest of the desktop's cache.
    DebugLog.sink = DebugLog.Sink { level, tag, message, error ->
        DesktopTrackLog.log("$tag/$level: $message" + (error?.let { " (${it.message})" } ?: ""))
    }
    LyricsTranslation.cacheDir = DesktopMediaCache.directory.toOkioPath()
    // A download's lyrics as picked in the player, written into its file once it stops playing.
    com.music.laya.data.lyrics.SavedLyrics.install(
        DesktopAnalysisRuntime.analysisHome().toPath().parent.resolve("saved-lyrics").toOkioPath(),
    )
    com.music.laya.data.lyrics.SavedLyrics.fileWriter = DesktopDownloadManager::rewriteLyrics
    com.music.laya.data.lyrics.LyricsPicks.install(
        DesktopAnalysisRuntime.analysisHome().toPath().parent.resolve("lyrics-picks.tsv").toOkioPath(),
    )
    AiSongs.warmUp()
    // The Spotify library both apps share, on the tokens the web player mints in JavaFX.
    SpotifyLibrary.auth = SpotifyLibrary.Auth {
        DesktopSpotifyToken.accessToken()?.let { SpotifyLibrary.Tokens(it, DesktopSpotifyToken.clientToken()) }
    }
    // Desktop follows its own language picker (zh-Hant / zh-Hans preserved).
    com.music.laya.data.innertube.Innertube.appLanguage = { DesktopStrings.resolvedTag() }
    // YouTube playback is the phone's StreamResolver over InnerTubeX, with BotGuard PoTokens
    // minted in JavaFX's WebView where the phone uses Android's.
    TrackLog.echo = { level, tag, message, error ->
        DesktopTrackLog.log("$tag/$level: $message" + (error?.let { " (${it.message})" } ?: ""))
    }
    // On unless the listener turned it off; see AiSongs.
    AiSongs.hide.value = DesktopPersistence().boolean(KEY_HIDE_AI_SONGS, true)
    StreamResolver.maxKbps = {
        DesktopStreamClient.ceiling.get() ?: DesktopSourceRegistry.ceiling(null).maxKbps
    }
    InnerTubeXResolver.init(
        filesDir = DesktopMediaCache.directory.toOkioPath(),
        store = DesktopInnerTubeXStore,
        poTokenProvider = PoTokenGenerator(
            createMinter = { DesktopPoTokenWebView.getNewPoTokenGenerator() },
            available = { DesktopPoTokenWebView.available },
        ).asTokenProvider(),
    )
    // The public "apps open right now" count; see Presence.
    DesktopPresence.install()
    // Laya Connect: listens and advertises here only if Settings turned it on.
    DesktopConnect.init()
    desktopMain()
}

private fun desktopMain() = application {
    // Closing puts the window away rather than ending the process, while there is a tray icon to
    // bring it back from — see [DesktopWindowVisibility].
    val visible by DesktopWindowVisibility.visible.collectAsState()
    val state = rememberWindowState(width = 1_220.dp, height = 780.dp)
    LaunchedEffect(visible) {
        if (visible && state.isMinimized) {
            state.isMinimized = false
        }
    }
    // Hoisted so the player can fill the screen and the caption buttons can maximize — see
    // [DesktopWindowMode]. Fullscreen on Windows is a native borderless window that covers the
    // taskbar, so it needs no placement change here; only ordinary maximize does.
    val placement by DesktopWindowMode.placement.collectAsState()
    LaunchedEffect(placement) { state.placement = placement }
    // ...and back, for the times the window is moved between placements by something that is not
    // us; see [DesktopWindowMode.adopt].
    LaunchedEffect(state) {
        snapshotFlow { state.placement }.collect(DesktopWindowMode::adopt)
    }
    val maximized by DesktopWindowMode.maximized.collectAsState()
    LaunchedEffect(maximized) {
        if (DesktopPlatform.isMac) {
            DesktopMacFrame.updateCornerRadius(maximized)
        }
    }
    val zoomKeys = remember { DesktopZoomKeys(DesktopPlatform.isMac) }
    Window(
        onCloseRequest = { if (DesktopWindowVisibility.onCloseRequest()) exitApplication() },
        visible = visible,
        title = "Laya",
        icon = painterResource(Res.drawable.logo),
        state = state,
        // No system title bar on Windows, where the application draws its own instead — see
        // [DesktopWindowChrome].
        undecorated = DesktopPlatform.drawsOwnWindowFrame,
        transparent = DesktopWindowBackdrop.transparent,
        resizable = true,
        // Every key, before the page and whether or not anything on it has focus — see [DesktopShortcuts].
        onPreviewKeyEvent = {
            zoomKeys.handle(it, DesktopScale.percent.value, DesktopScale::set) ||
                DesktopShortcuts.handler?.invoke(it) == true
        },
    ) {
        val composeWindow = window
        val openingSize = remember { state.size }
        val scale by DesktopScale.percent.collectAsState()
        DisposableEffect(composeWindow, scale) {
            fun updateMinimum() {
                val screen = composeWindow.graphicsConfiguration
                val insets = Toolkit.getDefaultToolkit().getScreenInsets(screen)
                composeWindow.minimumSize = DesktopScale.minimumSize(
                    scale,
                    screen.bounds.width - insets.left - insets.right,
                    screen.bounds.height - insets.top - insets.bottom,
                )
            }
            updateMinimum()
            val listener = PropertyChangeListener { updateMinimum() }
            composeWindow.addPropertyChangeListener("graphicsConfiguration", listener)
            onDispose { composeWindow.removePropertyChangeListener("graphicsConfiguration", listener) }
        }
        LaunchedEffect(composeWindow) {
            DesktopWindowVisibility.attachWindow(composeWindow)
            // AWT's default is white, and it is what shows for the frame or two a moved or resized
            // window takes to repaint: a white band along its edges.
            // Not over a transparent window, whose clear background is what the material shows
            // through; DWM moves that window, so there is no band to hide.
            if (!DesktopWindowBackdrop.transparent) {
                composeWindow.background = java.awt.Color.BLACK
                composeWindow.contentPane.background = java.awt.Color.BLACK
            } else {
                composeWindow.background = java.awt.Color(0, 0, 0, 0)
                composeWindow.contentPane.background = java.awt.Color(0, 0, 0, 0)
                (composeWindow.contentPane as? javax.swing.JComponent)?.isOpaque = false
                composeWindow.rootPane.isOpaque = false
            }
            // Setting AWT's minimum during the first composition can resize the native peer to
            // that minimum without updating Compose's state. Compose would then keep laying out a
            // 1220dp surface inside a 900dp window, cropping the right edge and putting its resize
            // boundary off-screen until a maximize/restore cycle synchronised the two. Re-assert
            // the requested opening size on the native peer so both layers start in agreement.
            composeWindow.size = Dimension(
                openingSize.width.value.roundToInt(),
                openingSize.height.value.roundToInt(),
            )
            if (DesktopPlatform.isWindows && DesktopWindowsFrame.install("Laya")) {
                DesktopWindowBackdrop.apply()
            } else if (DesktopPlatform.isMac && DesktopMacFrame.install(composeWindow)) {
                DesktopWindowBackdrop.apply()
            }
        }
        val actions = remember {
            DesktopWindowActions(
                minimize = {
                    if (!DesktopWindowsFrame.minimize()) state.isMinimized = true
                },
                toggleMaximize = {
                    if (!DesktopWindowsFrame.toggleMaximize()) {
                        // An undecorated AWT window otherwise maximizes to the monitor bounds on
                        // Windows when the native frame bridge is unavailable. Give AWT the
                        // monitor's usable work area before Compose switches the placement.
                        if (DesktopPlatform.isWindows && !DesktopWindowMode.maximized.value) {
                            val screen = composeWindow.graphicsConfiguration.bounds
                            val insets = Toolkit.getDefaultToolkit().getScreenInsets(
                                composeWindow.graphicsConfiguration,
                            )
                            composeWindow.maximizedBounds = Rectangle(
                                screen.x + insets.left,
                                screen.y + insets.top,
                                screen.width - insets.left - insets.right,
                                screen.height - insets.top - insets.bottom,
                            )
                        }
                        DesktopWindowMode.toggleMaximized()
                    }
                },
                // The same door the system's close button went through, so the tray keeps the
                // process alive exactly as it did before.
                close = { if (DesktopWindowVisibility.onCloseRequest()) exitApplication() },
            )
        }
        val onScreen by DesktopWindowVisibility.onScreen.collectAsState()
        CompositionLocalProvider(
            com.music.laya.ui.player.LocalPlayerWindowVisible provides onScreen,
            LocalDesktopWindowActions provides actions,
            LocalDesktopWindowScope provides this,
            LocalDensity provides DesktopScale.apply(LocalDensity.current, scale),
        ) {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                LayaDesktopApp()
                com.music.laya.ui.components.ColdStartSplash()
            }
        }
    }
    DesktopPictureInPictureWindow()
    DesktopMiniPlayerWindow()
}

/** Desktop's own key for [AiSongs.hide], which the phone keeps in AppSettings. */
internal const val KEY_HIDE_AI_SONGS = "hide_ai_songs"

/** The shared settings, kept in `~/.config/laya/app-settings.properties` and written on each change. */
private fun desktopAppSettingsStore(): com.russhwolf.settings.Settings {
    val dir = java.nio.file.Path.of(
        System.getenv("XDG_CONFIG_HOME")?.takeIf(String::isNotBlank) ?: "${System.getProperty("user.home")}/.config",
        "laya",
    )
    val file = dir.resolve("app-settings.properties")
    val properties = java.util.Properties()
    runCatching { java.nio.file.Files.newInputStream(file).use(properties::load) }
    return com.russhwolf.settings.PropertiesSettings(properties) { changed ->
        // One writer at a time: settings change from more than one thread.
        synchronized(properties) { runCatching {
            java.nio.file.Files.createDirectories(dir)
            val temp = dir.resolve("app-settings.properties.tmp")
            java.nio.file.Files.newOutputStream(temp).use { changed.store(it, null) }
            java.nio.file.Files.move(
                temp, file,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } }
    }
}

private const val SINGLE_INSTANCE_PORT = 47242
private const val SHOW: Int = 'S'.code
private const val HERE: Int = 'L'.code

/**
 * One Laya at a time. A second copy (opened while the first sits in the tray, or a freshly
 * installed build launched over one still running) opens WebKit's LocalStorage that the first
 * holds and waits on it for good: the spinning beachball, a window that never loads. The first
 * copy holds a loopback port; a later one asks it to show its window and quits. A port held by
 * something that does not answer as Laya does not stop this copy starting.
 *
 * ponytail: a fixed port, not a lock file, because the port is also the "show yourself" channel.
 */
private fun claimSingleInstance(): Boolean {
    val loopback = java.net.InetAddress.getLoopbackAddress()
    val server = try {
        java.net.ServerSocket(SINGLE_INSTANCE_PORT, 4, loopback)
    } catch (_: java.io.IOException) {
        val answered = runCatching {
            java.net.Socket().use { socket ->
                socket.connect(java.net.InetSocketAddress(loopback, SINGLE_INSTANCE_PORT), 1_000)
                socket.soTimeout = 1_000
                socket.getOutputStream().apply { write(SHOW); flush() }
                socket.getInputStream().read() == HERE
            }
        }.getOrDefault(false)
        return !answered
    }
    Thread({
        while (true) {
            runCatching {
                server.accept().use { socket ->
                    socket.soTimeout = 1_000
                    if (socket.getInputStream().read() == SHOW) {
                        socket.getOutputStream().apply { write(HERE); flush() }
                        DesktopWindowVisibility.show()
                    }
                }
            }
        }
    }, "Laya-SingleInstance").apply { isDaemon = true; start() }
    return true
}
