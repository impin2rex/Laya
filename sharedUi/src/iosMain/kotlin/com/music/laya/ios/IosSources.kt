package com.music.laya.ios

import com.music.laya.data.sources.JioSaavnSource
import com.music.laya.data.sources.MusicSource
import com.music.laya.data.sources.SourceConfig
import com.music.laya.data.sources.SourceKind
import com.music.laya.data.sources.SourcesHost
import platform.Foundation.NSBundle

/**
 * iOS's answers for the shared source machinery. The source list lives in the Keychain (an addon's
 * address can carry its owner's token in the path, which is why Android keeps it encrypted too).
 * Addons, JioSaavn and YouTube exist here; modules need a JS sandbox this build doesn't carry.
 */
internal object IosSourcesHost : SourcesHost {
    override val appVersion: String
        get() = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "1.0"

    override val nightlyUrl: String
        get() = (NSBundle.mainBundle.objectForInfoDictionaryKey("NIGHTLY_URL") as? String)
            ?.trim()?.trimEnd('/')
            ?.takeIf { it.isNotBlank() && it != "\$(NIGHTLY_URL)" }
            ?: ""

    override val nightlyToken: String
        get() = (NSBundle.mainBundle.objectForInfoDictionaryKey("NIGHTLY_TOKEN") as? String)
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "\$(NIGHTLY_TOKEN)" }
            ?: ""

    override val nightlyUserAgent: String
        get() = (NSBundle.mainBundle.objectForInfoDictionaryKey("NIGHTLY_UA") as? String)
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "\$(NIGHTLY_UA)" }
            ?: ""

    // Tidal's lossless stream is a DASH manifest; LosslessStore.manifestFile (wired in
    // MainViewController) rewrites it into an HLS playlist of the same segments before it ever
    // reaches here, which is what makes it playable at all — see DashToHls.
    override fun supports(kind: SourceKind) =
        kind == SourceKind.ADDON || kind == SourceKind.YOUTUBE || kind == SourceKind.JIOSAAVN ||
            kind == SourceKind.QOBUZ || kind == SourceKind.TIDAL

    override fun build(config: SourceConfig): MusicSource? = if (config.kind == SourceKind.JIOSAAVN) JioSaavnSource(config) else null

    // AVPlayer has no way to be told a stream is a DASH/HLS manifest through the range loader the
    // engine feeds it, so those are passed over like any other stream it can't open. Atmos only
    // ever arrives that way (Tidal's is a DASH manifest), which is why the Dolby row stays hidden.
    override fun acceptTransport(url: String, transport: String) = false

    // What AVPlayer plays out of a plain file: FLAC and ALAC natively, plus the usual lossy ones.
    // Ogg/Opus/Vorbis/WebM are not among them. Unknown (null) is tried rather than refused.
    override fun canDecode(codec: String?) = codec == null || codec in PLAYABLE

    override var storedSources: String?
        get() = Keychain.get(KEY)
        set(value) = Keychain.set(KEY, value)

    override var jioSaavnOptInDone = true

    private const val KEY = "sources"
    private val PLAYABLE = setOf("flac", "alac", "wav", "aiff", "mp3", "aac", "he-aac", "m4a", "mp4")
}
