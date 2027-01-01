package com.music.laya.ui.screens

import androidx.compose.runtime.Composable
import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class PartyInfo(val code: String?, val memberCount: Int)

/** One line describing the audio output ("sink · device · 48 kHz · PCM 16"), and the two facts rows branch on. */
class AudioOutputInfo(val summary: String, val isUsb: Boolean, val isFloat: Boolean)

/**
 * What the bit-perfect output is doing, for Settings: the modes this phone can
 * use, whether lossless tracks will go to it ([ready] fades the rows it
 * bypasses), and the playing track's verdict.
 */
class BitPerfectUi(
    val supported: Set<com.music.laya.data.settings.BitPerfectMode>,
    val ready: Boolean = false,
    val active: Boolean = false,
    val deviceName: String? = null,
    val sampleRateHz: Int = 0,
    val outputBits: Int = 0,
    val exact: Boolean = true,
    val dacLimited: Boolean = false,
    val fallbackReason: String? = null,
    /** The DAC's own volume while direct USB output holds it; null otherwise. */
    val dacVolume: DacVolumeUi? = null,
)

class DacVolumeUi(val minDb: Double, val maxDb: Double, val currentDb: Double)

class RefreshRates(val supported: List<Int>, val selected: Int, val openBatterySettings: () -> Unit)

class LocalMusicFolder(
    val label: String?,
    val pick: () -> Unit,
    /** The row's subtitle with no folder chosen; null says "All audio folders", as Android scans them all. */
    val unsetLabel: String? = null,
    /** The row that forgets the folder, where its wording differs from Android's "Use all audio folders". */
    val clearTitle: String? = null,
    val clearSubtitle: String? = null,
    /** Forgets the folder; null just clears the setting, as Android does. */
    val clear: (() -> Unit)? = null,
)

class BackupActions(val export: () -> Unit, val import: () -> Unit)

/**
 * What [SettingsScreen] needs from the platform. Every default is "not available", and the
 * row behind it is hidden — which is how iOS runs; Android installs the real thing at start.
 */
interface SettingsHost {
    /** Whether the mini player can show a music video, which offers its setting. */
    val musicVideoInMiniPlayer: Boolean get() = false
    /** null hides the Dolby Atmos row; otherwise whether this device can decode it. */
    val playsDolbyAtmos: Boolean? get() = null
    val party: StateFlow<PartyInfo> get() = NO_PARTY
    /** null hides the output-precision and USB DAC rows. */
    val audioOutput: StateFlow<AudioOutputInfo?> get() = NO_OUTPUT
    /** false shows the "equaliser can't touch a bitstream" notice. */
    val dspAvailable: StateFlow<Boolean> get() = DSP_AVAILABLE
    /** null hides the "system equaliser" row. */
    val openSystemEqualizer: (() -> Unit)? get() = null
    val hasDownloads: Boolean get() = false
    /** false hides "Export compatible downloads". */
    val hasExportDownloads: Boolean get() = true
    /** Where "Export compatible downloads" puts them, shown under the switch while it is on. */
    val exportDownloadsFolder: String get() = "Music/Laya"
    /** Whether this platform's player implements Direct Source Stream (Android only). */
    val hasDirectSourceStream: Boolean get() = false
    /** null hides Bit-perfect output and its rows (iOS); see [BitPerfectUi]. */
    val bitPerfect: StateFlow<BitPerfectUi>? get() = null
    /** Sets the DAC's own attenuator while direct USB output holds it. */
    fun setDacVolumeDb(db: Double) {}
    val hasSongCache: Boolean get() = false
    /** false hides "Show cache folder": only Android lists cached songs as a library folder. */
    val hasCacheFolder: Boolean get() = false
    val hasBackgroundService: Boolean get() = false
    /**
     * false hides the rows that only drive Android's playback service: streaming quality ceilings,
     * prefer music only, loudness, crossfade / automix, don't repeat, hide status bar, version alignment.
     */
    val hasEngineOptions: Boolean get() = true
    /** false hides the crossfade slider; it follows [hasEngineOptions] unless a host has its own crossfade. */
    val hasCrossfade: Boolean get() = hasEngineOptions
    /** false hides the Automix switch and its performance picker. */
    val hasAutomix: Boolean get() = hasEngineOptions
    /** false hides just the Wi-Fi / mobile-data streaming-quality rows, which are what addons are asked at. */
    val hasQualityOptions: Boolean get() = hasEngineOptions
    /** false hides the Liquid Glass switch: it gates Android's own nav bar, which iOS replaces with the always-glass GlassNavBar. */
    val hasLiquidGlassOption: Boolean get() = true
    val appIconRow: (@Composable () -> Unit)? get() = null
    /** Android only: the lock-screen player's switch and the permissions it needs. */
    val lockScreenRow: (@Composable () -> Unit)? get() = null
    /** Android only: opens the system's "Open by default" page, where Laya's link types are switched on. */
    val supportedLinksRow: (@Composable () -> Unit)? get() = null
    /** Android only: Laya Connect, other Laya devices on the network, and the ones paired. */
    val connectRow: (@Composable () -> Unit)? get() = null

    @Composable fun versionName(): String = ""
    @Composable fun appLanguageName(): String = ""
    @Composable fun WearOsRow(onClick: () -> Unit) {}
    @Composable fun rememberRefreshRates(stored: Int, onBatteryReturn: () -> Unit): RefreshRates? = null
    @Composable fun rememberLocalFolder(uri: String): LocalMusicFolder? = null
    /** [onExported]/[onImported] get the one-line outcome to show under the row. */
    @Composable fun rememberBackup(onExported: (String) -> Unit, onImported: (String) -> Unit): BackupActions? = null

    fun clearSongCache() {}
    fun clearImageCache() {}
    /** Song, video and image caches and leftover temporary files: everything the app can fetch again. */
    fun clearAllCache() {}
}

private val NO_PARTY = MutableStateFlow(PartyInfo(null, 0))
private val DSP_AVAILABLE = MutableStateFlow(true)
private val NO_OUTPUT = MutableStateFlow<AudioOutputInfo?>(null)

object SettingsExtras {
    @Volatile
    var host: SettingsHost = object : SettingsHost {}
}
