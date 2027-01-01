package com.music.laya.desktop

import com.music.laya.data.LosslessLookup
import kotlinx.coroutines.currentCoroutineContext
import com.music.laya.data.SourceHttpFailure
import com.music.laya.data.model.SearchFilter
import com.music.laya.data.model.SearchResult
import com.music.laya.data.model.Song
import com.music.laya.data.sources.addon.ADDON_FAILING_MS
import com.music.laya.data.sources.addon.ADDON_RETRIES
import com.music.laya.data.sources.addon.addonRetryDelayMs
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.appendPathSegments
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// ── Protocol models ────────────────────────────────────────────────────── The addon protocol is
// three GET endpoints returning JSON.

@Serializable
internal data class DesktopAddonManifest(
    @SerialName("id") val id: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("version") val version: String = "",
    @SerialName("resources") val resources: List<String> = emptyList(),
    /**
     * The settings schema the addon declares, read for its *defaults* rather than to build a form.
     */
    @SerialName("settings") val settings: List<DesktopAddonSetting> = emptyList(),
    /**
     * `allowDownloads` — `0` keeps the addon to playback only. Absent means allowed. (Android also
     * reads `checkValidLossless`; the desktop app deliberately does not.)
     */
    @SerialName("allowDownloads") val allowDownloads: JsonElement? = null,
) {
    val downloadsAllowed: Boolean get() = allowDownloads.asFlag() ?: true

    fun declares(resource: String): Boolean = resources.any { it.equals(resource, ignoreCase = true) }

    /** Whether this addon is worth asking anything. */
    val isPlayable: Boolean get() = resources.isEmpty() || declares("search")

    /** What to show when the user did not name the addon themselves. */
    val displayName: String get() = name.ifBlank { id }
}

@Serializable
internal data class DesktopAddonSetting(
    @SerialName("key") val key: String = "",
    @SerialName("default") val default: JsonElement? = null,
    @SerialName("options") val options: List<DesktopAddonSettingOption> = emptyList(),
) {
    val defaultValue: String? get() = default?.asQueryValue()
}

@Serializable
internal data class DesktopAddonSettingOption(
    @SerialName("value") val value: JsonElement? = null,
) {
    val stringValue: String? get() = value?.asQueryValue()
}

@Serializable
internal data class DesktopAddonSearchResponse(
    @SerialName("tracks") val tracks: List<DesktopAddonTrack> = emptyList(),
)

@Serializable
internal data class DesktopAddonTrack(
    @SerialName("id") val id: String = "",
    @SerialName("title") val title: String = "",
    @SerialName("artist") val artist: String = "",
    @SerialName("album") val album: String = "",
    /** Seconds, read as a double so an addon sending `240.0` is not a parse failure. */
    @SerialName("duration") val duration: Double? = null,
    @SerialName("artworkURL") val artworkURL: String? = null,
    @SerialName("albumArtworkURL") val albumArtworkURL: String? = null,
    @SerialName("format") val format: String = "",
    /** Not in the spec, but several addons send it and it says the same thing. */
    @SerialName("audioQuality") val audioQuality: String = "",
    @SerialName("audioMode") val audioMode: String? = null,
    @SerialName("audioModes") val audioModes: List<String> = emptyList(),
    @SerialName("atmos") val atmos: Boolean? = null,
    /** A stream URL for the row itself; used only as a fallback — see [DesktopAddonSource]. */
    @SerialName("streamURL") val streamURL: String? = null,
) {
    val durationSec: Int? get() = duration?.takeIf { it > 0 }?.toInt()

    val artwork: String? get() = artworkURL?.ifBlank { null } ?: albumArtworkURL?.ifBlank { null }

    /** Whether this catalogue row is the immersive mix rather than its stereo sibling. */
    val isDolbyAtmos: Boolean
        get() = atmos == true || ATMOS_HINT.containsMatchIn(
            "$audioQuality ${audioMode.orEmpty()} ${audioModes.joinToString(" ")} $format",
        )

    /** Whether the row names the hi-res tier — Tidal's `HI_RES_LOSSLESS`, `hires-96`, `24-bit`. */
    val isHiRes: Boolean get() = HI_RES_HINT.containsMatchIn("$audioQuality $format")
}

/** How a row spells the hi-res lossless tier in its quality label. */
private val HI_RES_HINT = Regex("""hi[-_ ]?res|24[-_ ]?bit""", RegexOption.IGNORE_CASE)

@Serializable
internal data class DesktopAddonStream(
    @SerialName("url") val url: String = "",
    @SerialName("urls") val urls: List<String> = emptyList(),
    @SerialName("format") val format: String = "",
    @SerialName("quality") val quality: String = "",
    /** Non-standard spellings of [quality] that addons in the wild send instead. */
    @SerialName("streamQuality") val streamQuality: String = "",
    @SerialName("audioQuality") val audioQuality: String = "",
    @SerialName("codec") val codec: String? = null,
    @SerialName("fileCodec") val fileCodec: String? = null,
    @SerialName("container") val container: String? = null,
    @SerialName("containerFormat") val containerFormat: String? = null,
    /** `none`, `hls` or `dash` — what the returned URL points at. */
    @SerialName("manifest") val manifest: String? = null,
    /** Older spelling used by compatible addons. */
    @SerialName("mediaType") val mediaType: String? = null,
    @SerialName("mimeType") val mimeType: String? = null,
    /** `false`, or the name of a DRM scheme. */
    @SerialName("encrypted") val encrypted: JsonElement? = null,
    @SerialName("sampleRate") val sampleRate: Double? = null,
    @SerialName("bitDepth") val bitDepth: Double? = null,
    @SerialName("bitrate") val bitrate: Double? = null,
    @SerialName("audioMode") val audioMode: String? = null,
    @SerialName("audioModes") val audioModes: List<String> = emptyList(),
    /** Why there is no [url], when the addon bothered to say. */
    @SerialName("error") val error: String? = null,
) {
    val statedCodec: String?
        get() = (codec?.ifBlank { null } ?: fileCodec?.ifBlank { null })?.lowercase()

    val statedContainer: String?
        get() = (container?.ifBlank { null } ?: containerFormat?.ifBlank { null })?.lowercase()

    /** Every free-text quality field at once, for the label readers below. */
    val qualityText: String get() = "$quality $streamQuality $audioQuality $format"

    /** Whether this rendition is behind a DRM scheme. */
    val isEncrypted: Boolean
        get() {
            val element = encrypted as? JsonPrimitive ?: return false
            element.booleanOrNull?.let { return it }
            return element.content.isNotBlank() &&
                !element.content.equals("false", ignoreCase = true) &&
                !element.content.equals("none", ignoreCase = true)
        }

    /** The demuxer the addon explicitly selected, including extensionless manifest URLs. */
    val transport: String?
        get() {
            val stated = manifest?.ifBlank { null }
                ?: mediaType?.ifBlank { null }
                ?: format.ifBlank { null }
                ?: return null
            return when (stated.lowercase()) {
                "hls", "m3u8", "application/x-mpegurl", "application/vnd.apple.mpegurl" -> HLS
                "dash", "mpd", "application/dash+xml" -> DASH
                else -> null
            }
        }

    /**
     * Sample rate from the field when the addon filled it in, and from its own quality label when
     * it did not.
     */
    val sampleRateHz: Int?
        get() = sampleRate?.takeIf { it > 0 }?.let {
            // Some publishers state kHz where the field is specified in Hz.
            if (it < 1000) (it * 1000).toInt() else it.toInt()
        } ?: KHZ_LABEL.find(qualityText)?.groupValues?.get(1)?.toDoubleOrNull()
            ?.takeIf { it > 0 }?.let { (it * 1000).toInt() }

    /** As [sampleRateHz], for bit depth: the number in `24-bit` when there is no field. */
    val bits: Int?
        get() = bitDepth?.takeIf { it > 0 }?.toInt()
            ?: BIT_DEPTH_LABEL.find(qualityText)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 8..32 }

    /** Bitrate in kbps, whichever unit the addon used. */
    val kbps: Int?
        get() = bitrate?.takeIf { it > 0 }?.let { if (it > 3_000) (it / 1000).toInt() else it.toInt() }
            ?: KBPS_LABEL.find(qualityText)?.groupValues?.get(1)?.toIntOrNull()

    /** Whether the addon says this is the immersive mix rather than a stereo one. */
    val isDolbyAtmos: Boolean
        get() = ATMOS.containsMatchIn(
            "$qualityText ${audioMode.orEmpty()} ${audioModes.joinToString(" ")} ${statedCodec.orEmpty()}",
        )

    companion object {
        private val KBPS_LABEL = Regex("""(\d{2,4})\s*kbps""", RegexOption.IGNORE_CASE)
        private val KHZ_LABEL = Regex("""([\d.]+)\s*kHz""", RegexOption.IGNORE_CASE)
        private val BIT_DEPTH_LABEL = Regex("""(\d{1,2})\s*-?\s*bit""", RegexOption.IGNORE_CASE)
        const val HLS = "hls"
        const val DASH = "dash"

        private val ATMOS = ATMOS_HINT
    }
}

/** Every spelling compatible addons use for Dolby Atmos in catalogue and stream metadata. */
private val ATMOS_HINT = Regex("""atmos|dolby|eac3[_-]?joc|e-?ac-?3|ec-?3""", RegexOption.IGNORE_CASE)

/** Process-local setting read by clients without constructing preferences for every request. */
internal object DesktopAddonSettings {
    @Volatile
    var dolbyAtmosEnabled: Boolean = DesktopPersistence().boolean("dolby_atmos", true)
}

/**
 * A manifest switch however the addon wrote it — `1`/`0`, `true`/`false`, or either as a string —
 * or null for "use the default", so a typo cannot flip a policy the wrong way. Same rule as
 * Android's `AddonModels.asFlag`.
 */
internal fun JsonElement?.asFlag(): Boolean? {
    val primitive = this as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    primitive.booleanOrNull?.let { return it }
    return when (primitive.content.trim().lowercase()) {
        "1", "true", "yes", "on" -> true
        "0", "false", "no", "off" -> false
        else -> primitive.content.toDoubleOrNull()?.let { it != 0.0 }
    }
}

private fun JsonElement.asQueryValue(): String? {
    if (this is JsonNull) return null
    val primitive = this as? JsonPrimitive ?: return null
    return primitive.content.takeIf { it.isNotBlank() }
}

// ── Failures ─────────────────────────────────────────────────────────────

internal open class DesktopAddonException(message: String) : Exception(message)

/** The addon does not hold this recording — a miss, not a fault. */
internal class DesktopAddonNotFound : DesktopAddonException("Not found")

/** A transient outage rather than a configuration error; the row says so. */
internal class DesktopAddonUnavailable(message: String, override val statusCode: Int? = null) :
    DesktopAddonException(message), SourceHttpFailure

// ── Client ───────────────────────────────────────────────────────────────

/** One addon server, and every question this app knows how to ask it. */
internal class DesktopAddonClient(rawBaseUrl: String, userAgent: String = "", apiKey: String = "") {

    /** Where this addon lives, with `/manifest.json` and trailing slashes off. */
    val baseUrl: String = normalizeBase(rawBaseUrl)

    /** What every request to this addon says it is — see [DesktopSourceConfig.userAgent]. */
    val userAgent: String = userAgent.trim().ifBlank { USER_AGENT }
    val apiKey: String = apiKey.trim()

    /** Whether [url] is on this addon's own server rather than somewhere it hands off to. */
    fun ownsHost(url: String): Boolean {
        val host = runCatching { Url(url).host }.getOrNull()?.takeIf(String::isNotBlank) ?: return false
        return host.equals(runCatching { Url(baseUrl).host }.getOrNull(), ignoreCase = true)
    }

    private val calls = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val manifests = DesktopSharedCalls<DesktopAddonManifest>(MANIFEST_TTL_MS, calls)
    private val searches = DesktopSharedCalls<DesktopAddonSearchResponse>(SEARCH_TTL_MS, calls)
    private val streams = DesktopSharedCalls<DesktopAddonStream>(STREAM_TTL_MS, calls)

    /** When this addon may be spoken to again after it said it was being asked too often. */
    @Volatile
    private var quietUntilMs = 0L

    /**
     * Until then a failing addon is asked once rather than three times. Each question starts with the
     * manifest, so the waits would otherwise be served twice over for every track.
     */
    @Volatile
    private var failingUntilMs = 0L

    /** What the addon says it is, or a failure explaining why it cannot be used. */
    suspend fun manifest(): Result<DesktopAddonManifest> = manifests.get(baseUrl) {
        fetch<DesktopAddonManifest>(manifestUrl(baseUrl)).mapCatching { manifest ->
            if (manifest.id.isBlank()) {
                throw DesktopAddonException("That URL answered, but not with an addon manifest")
            }
            if (!manifest.isPlayable) {
                val declared = manifest.resources.joinToString(", ")
                throw DesktopAddonException("This addon declares $declared — Laya needs search")
            }
            manifest
        }.recoverCatching { failure ->
            // A manifest 404 is not "no such track", it is "no addon here".
            if (failure is DesktopAddonNotFound) throw DesktopAddonException("No manifest at that URL")
            throw failure
        }
    }

    /** Whether the search endpoint answers, asked without reference to a manifest. */
    suspend fun probeSearch(): Result<Int> =
        fetch<DesktopAddonSearchResponse>(endpoint(listOf("search"), mapOf("q" to PROBE_QUERY)))
            .map { it.tracks.size }

    /** Tracks the addon holds for [query]. */
    suspend fun search(query: String, tier: String): Result<List<DesktopAddonTrack>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return Result.success(emptyList())
        val params = settingsFor(tier)
        // The parameters are in the key because they are in the request: the same query at a
        // different quality is a different question.
        return searches.get(keyOf(trimmed, params.toString())) {
            fetch<DesktopAddonSearchResponse>(endpoint(listOf("search"), params + ("q" to trimmed)))
        }.map { it.tracks }
    }

    /** A playable URL for one of this addon's own track ids. */
    /** [stereoOnly] withholds the `?atmos=` hint; see [DesktopAddonSource.stream]. */
    suspend fun stream(trackId: String, tier: String, stereoOnly: Boolean = false): Result<DesktopAddonStream> {
        if (apiKey.isNotBlank()) {
            return streams.get(keyOf(trackId)) {
                fetch<DesktopAddonStream>(endpoint(emptyList(), mapOf("id" to trackId)))
            }
        }
        val params = settingsFor(tier, stereoOnly)
        return streams.get(keyOf(trackId, params.toString())) {
            fetch<DesktopAddonStream>(endpoint(listOf("stream", trackId), params))
        }
    }

    /** Everything held about this addon, dropped — reached when it is edited or removed. */
    fun clear() {
        manifests.clear()
        searches.clear()
        streams.clear()
        quietUntilMs = 0L
        failingUntilMs = 0L
    }

    /** Forces a real retry for completed track calls while retaining work already on the wire. */
    fun clearCompletedTrackCalls() {
        searches.clearCompleted()
        streams.clearCompleted()
        failingUntilMs = 0L
    }

    /** The query parameters that travel with every request. */
    private suspend fun settingsFor(tier: String, stereoOnly: Boolean = false): Map<String, String> {
        val declared = manifest().getOrNull()?.settings.orEmpty()
        val params = LinkedHashMap<String, String>()
        declared.forEach { setting ->
            val key = setting.key.takeIf { it.isNotBlank() } ?: return@forEach
            setting.defaultValue?.let { params[key] = it }
        }
        if (tier.isNotBlank()) {
            val options = declared.firstOrNull { it.key == QUALITY_KEY }
                ?.options.orEmpty()
                .mapNotNull { it.stringValue }
            params[QUALITY_KEY] = matchTier(tier, options) ?: tier
        }
        // `auto` asks for Atmos when available and stereo otherwise. A declared addon default is
        // authoritative, exactly as on Android, so this never overwrites one.
        // A stereo row picked by hand is asked for as stereo: no hint, and a declared `atmos`
        // setting pinned to its "off" value — `auto` there swaps in the row's Atmos sibling.
        if (stereoOnly) {
            val atmosSetting = declared.firstOrNull { it.key == ATMOS_KEY }
            if (atmosSetting == null) {
                params.remove(ATMOS_KEY)
            } else {
                params[ATMOS_KEY] = atmosSetting.options
                    .mapNotNull { it.stringValue }
                    .firstOrNull { ATMOS_OFF.matches(it) }
                    ?: ATMOS_NEVER
            }
            return params
        }
        val atmosWanted = DesktopCodecs.supportsDolbyAtmos && DesktopAddonSettings.dolbyAtmosEnabled
        if (atmosWanted) params.putIfAbsent(ATMOS_KEY, ATMOS_AUTO)
        return params
    }

    /** The option that best answers a request for [tier]. */
    private fun matchTier(tier: String, options: List<String>): String? {
        if (options.isEmpty()) return null
        options.firstOrNull { it.equals(tier, ignoreCase = true) }?.let { return it }
        val wanted = when (tier.uppercase()) {
            TIER_LOSSLESS -> LOSSLESS_WORDS
            TIER_LOW -> LOW_WORDS
            else -> HIGH_WORDS
        }
        return options.firstOrNull { option -> wanted.any { it in option.lowercase() } } ?: options.first()
    }

    /** `{base}/{segments…}?{params}`, with every part properly encoded. */
    private fun endpoint(segments: List<String>, params: Map<String, String>): String {
        val parsed = runCatching { Url(baseUrl) }.getOrNull()
            ?: throw DesktopAddonException("That is not a usable address")
        if (parsed.protocol.name.lowercase() !in setOf("http", "https") || parsed.host.isBlank()) {
            throw DesktopAddonException("That is not a usable address")
        }
        return URLBuilder(parsed).apply {
            appendPathSegments(segments)
            params.forEach { (key, value) -> parameters.append(key, value) }
        }.buildString()
    }

    private suspend inline fun <reified T> fetch(url: String): Result<T> =
        runCatching { json.decodeFromString<T>(body(url)) }

    /**
     * Seconds of audio in the FLAC at [url] (from its STREAMINFO block) and the file's total size
     * (from `Content-Range`, null if unstated); null when it isn't a FLAC.
     */
    suspend fun flacInfo(url: String, headers: Map<String, String> = emptyMap()): Pair<Int, Long?>? = runCatching {
        val response = withContext(Dispatchers.IO) {
            http.get(url) {
                headers.forEach { (name, value) -> header(name, value) }
                header("Range", "bytes=0-41")
            }
        }
        val head = response.body<ByteArray>()
        val total = response.headers["Content-Range"]?.substringAfterLast('/')?.toLongOrNull()
        if (head.size < 42 || String(head, 0, 4, Charsets.US_ASCII) != "fLaC") return@runCatching null
        val b = { i: Int -> head[8 + i].toLong() and 0xFF } // STREAMINFO payload starts at byte 8
        val rate = (b(10) shl 12) or (b(11) shl 4) or (b(12) shr 4)
        val samples = ((b(13) and 0xF) shl 32) or (b(14) shl 24) or (b(15) shl 16) or (b(16) shl 8) or b(17)
        if (rate <= 0 || samples <= 0) null else (samples / rate).toInt() to total
    }.getOrNull()

    suspend fun firstFlac(urls: List<String>, headers: Map<String, String> = emptyMap()): Pair<String, Pair<Int, Long?>>? {
        for (url in urls) flacInfo(url, headers)?.let { return url to it }
        return null
    }

    /** A right key gets 400 ("missing id") from the endpoint; a wrong or missing one gets 401. */
    suspend fun probeBase(): Result<String> = runCatching {
        val code = withContext(Dispatchers.IO) {
            http.get(baseUrl) {
                header("User-Agent", userAgent)
                if (apiKey.isNotBlank()) {
                    header("X-API-Key", apiKey)
                    header("Authorization", "Bearer $apiKey")
                }
            }.status.value
        }
        when {
            code == 401 || code == 403 -> throw DesktopAddonException("The addon refused its key (HTTP $code)")
            code >= 500 -> throw DesktopAddonUnavailable("HTTP $code", code)
        }
        "Ready"
    }

    /** One GET, with the addon's own back-pressure honoured. */
    private suspend fun body(url: String): String = withContext(Dispatchers.IO) {
        var attempt = if (System.currentTimeMillis() < failingUntilMs) ADDON_RETRIES else 0
        while (true) {
            (quietUntilMs - System.currentTimeMillis()).takeIf { it > 0 }?.let { delay(it) }

            val response = try {
                http.get(url) {
                    header("Accept", "application/json")
                    header("User-Agent", userAgent)
                    if (apiKey.isNotBlank()) {
                        header("X-API-Key", apiKey)
                        header("Authorization", "Bearer $apiKey")
                    }
                }
            } catch (e: java.nio.channels.UnresolvedAddressException) {
                // What being offline looks like here, and not an IOException.
                throw java.io.IOException("The addon's address could not be found", e)
            }
            val code = response.status.value
            val wait = when {
                code in 200..299 -> {
                    failingUntilMs = 0L
                    return@withContext response.bodyAsText().takeIf { it.isNotBlank() }
                        ?: throw DesktopAddonException("Empty response")
                }
                code == 404 -> throw DesktopAddonNotFound()
                else -> addonRetryDelayMs(code, response.headers["Retry-After"], attempt)
                    ?: when {
                        code == 429 -> throw DesktopAddonUnavailable("This addon is rate limiting Laya", 429)
                        code >= 500 -> {
                            failingUntilMs = System.currentTimeMillis() + ADDON_FAILING_MS
                            throw DesktopAddonUnavailable("HTTP $code", code)
                        }
                        else -> throw DesktopAddonException("HTTP $code")
                    }
            }
            // Rate limits affect the whole provider. An individual gateway failure need only
            // hold up this request.
            if (code == 429) quietUntilMs = System.currentTimeMillis() + wait else delay(wait)
            attempt++
        }
        @Suppress("UNREACHABLE_CODE")
        throw DesktopAddonException("unreachable")
    }

    /** Parts joined length-prefixed, so no byte a part may contain can act as a delimiter. */
    private fun keyOf(vararg parts: String) = parts.joinToString("|") { "${it.length}:$it" }

    companion object {
        /** The tiers [DesktopAddonSource] asks in. */
        const val TIER_LOSSLESS = "LOSSLESS"
        const val TIER_HIGH = "HIGH"
        const val TIER_LOW = "LOW"

        /**
         * A backstop against a server that dribbles, not a budget: how long anyone actually waits
         * is decided by [DesktopSourceRegistry]'s own caps. A cold multi-backend addon needs well
         * over ten seconds to mint a lossless URL, and cutting it off there is what left a Hi-Res
         * copy unfound while a 320 kbps one played.
         */
        const val CALL_TIMEOUT_MS = 20_000L
        const val MANIFEST_TTL_MS = 10 * 60 * 1000L
        const val SEARCH_TTL_MS = 10 * 60 * 1000L
        const val STREAM_TTL_MS = 5 * 60 * 1000L

        private const val QUALITY_KEY = "quality"
        private const val ATMOS_KEY = "atmos"
        private const val ATMOS_AUTO = "auto"
        private const val ATMOS_NEVER = "0"
        private val ATMOS_OFF = Regex("0|false|off|no|none|never|stereo", RegexOption.IGNORE_CASE)
        private const val MANIFEST_SUFFIX = "/manifest.json"
        internal val USER_AGENT = "Laya/v${System.getProperty("laya.version") ?: "1.10.2"}"
        private const val PROBE_QUERY = "music"

        private val LOSSLESS_WORDS = listOf("lossless", "flac", "hifi", "hi-res", "hires", "max", "best")
        private val HIGH_WORDS = listOf("high", "320", "normal", "standard")
        private val LOW_WORDS = listOf("low", "96", "128", "min")

        internal val json = Json {
            isLenient = true
            ignoreUnknownKeys = true
            explicitNulls = false
            coerceInputValues = true
        }

        /** A ceiling on the whole call: the spec asks addons to answer in seconds, not minutes. */
        private val http = HttpClient(CIO) {
            install(HttpTimeout) { requestTimeoutMillis = CALL_TIMEOUT_MS }
        }

        /** A base URL from whatever the user pasted. */
        fun normalizeBase(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            val lastSegment = trimmed.substringAfterLast('/', "")
            return if (lastSegment.endsWith(".json", ignoreCase = true) && trimmed.contains("://")) {
                trimmed.dropLast(lastSegment.length).trimEnd('/')
            } else {
                trimmed
            }
        }

        fun manifestUrl(base: String): String = "$base$MANIFEST_SUFFIX"

        /** A URL with its token-bearing path hidden, for anything user-visible or logged. */
        fun redact(url: String): String = runCatching {
            val parsed = Url(url)
            "${parsed.protocol.name}://${parsed.host}/***"
        }.getOrDefault("***")
    }
}

// ── Source ───────────────────────────────────────────────────────────────

/** One addon's track, addressed the way the rest of the desktop app addresses tracks. */
internal data class DesktopAddonTrackRef(val sourceId: String, val trackId: String)

/**
 * The translation between what an addon says and what the rest of the app understands, and
 * deliberately the only place that knows both vocabularies.
 */
internal object DesktopAddonSource {
    private const val TRACK_PREFIX = "addon:"
    private val YOUTUBE_ID = Regex("^[A-Za-z0-9_-]{11}$")

    /** How far a keyed addon's copy may run from the track's length and still be the same cut. */
    private const val KEYED_DRIFT_SEC = 5
    private const val SEPARATOR = ""
    private const val MAX_ROWS = 400

    private val clients = ConcurrentHashMap<String, DesktopAddonClient>()

    /** Search rows kept so a `/stream` miss can fall back to the row's own URL. */
    private val rows = ConcurrentHashMap<String, DesktopAddonTrack>()

    fun trackKey(sourceId: String, trackId: String): String =
        TRACK_PREFIX + sourceId + SEPARATOR + trackId

    fun parseTrack(videoId: String): DesktopAddonTrackRef? {
        if (!videoId.startsWith(TRACK_PREFIX)) return null
        val encoded = videoId.removePrefix(TRACK_PREFIX)
        val at = encoded.indexOf(SEPARATOR)
        if (at < 1) return null
        return DesktopAddonTrackRef(encoded.substring(0, at), encoded.substring(at + SEPARATOR.length))
    }

    private fun client(config: DesktopSourceConfig): DesktopAddonClient {
        val base = DesktopAddonClient.normalizeBase(config.baseUrl)
        val existing = clients[config.id]
        val agent = config.userAgent.trim().ifBlank { DesktopAddonClient.USER_AGENT }
        if (existing != null && existing.baseUrl == base && existing.userAgent == agent && existing.apiKey == config.apiKey.trim()) return existing
        existing?.clear()
        return DesktopAddonClient(config.baseUrl, config.userAgent, config.apiKey).also { clients[config.id] = it }
    }

    /** Drops everything held for a source that was edited or removed. */
    fun forget(sourceId: String) {
        clients.remove(sourceId)?.clear()
        rows.keys.removeIf { it.startsWith("$sourceId$SEPARATOR") }
    }

    /** Drops completed catalogue and stream answers but preserves requests already in flight. */
    fun clearCompletedTrackCalls() = clients.values.forEach(DesktopAddonClient::clearCompletedTrackCalls)

    // ── Manifest policy ─────────────────────────────────────────────────

    /**
     * What each addon's manifest said about `allowDownloads` this session. Read ahead of the
     * stored config, which only catches up when the value actually changes.
     */
    private val learned = ConcurrentHashMap<String, Boolean>()

    fun allowsDownloads(config: DesktopSourceConfig): Boolean = learned[config.id] ?: config.allowDownloads

    /** Picks up a changed `allowDownloads` from the manifest — the client's cached copy, which the request reads anyway. */
    private suspend fun refreshPolicy(config: DesktopSourceConfig) {
        client(config).manifest().getOrNull()?.let { record(config, it) }
    }

    private fun record(config: DesktopSourceConfig, manifest: DesktopAddonManifest) {
        val allowed = manifest.downloadsAllowed
        if (learned.put(config.id, allowed) == allowed || config.allowDownloads == allowed) return
        val persistence = DesktopPersistence()
        val stored = persistence.sourceConfigs()
        // An unsaved candidate from the editor has nothing to update.
        if (stored.none { it.id == config.id }) return
        DesktopTrackLog.log("${config.displayName}: manifest now says allowDownloads=$allowed")
        persistence.saveSourceConfigs(stored.map { if (it.id == config.id) it.copy(allowDownloads = allowed) else it })
    }

    /** Whether this addon can be used, and what to say about it. */
    suspend fun health(config: DesktopSourceConfig): Result<String> {
        if (config.baseUrl.isBlank()) return Result.failure(DesktopAddonException("An addon URL is required"))
        val addon = client(config)
        // A keyed addon (HiRes-Nightly) has no manifest or search: up means its host answers.
        if (addon.apiKey.isNotBlank()) return addon.probeBase()
        return addon.manifest().fold(
            onSuccess = { manifest ->
                record(config, manifest)
                Result.success(
                    listOfNotNull(
                        manifest.displayName.takeIf { it.isNotBlank() },
                        manifest.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                    ).joinToString(" ").ifBlank { "Addon ready" },
                )
            },
            onFailure = { failure ->
                if (addon.probeSearch().isSuccess) {
                    Result.success("No manifest · search works")
                } else {
                    Result.failure(failure)
                }
            },
        )
    }

    /** The addon's own name, for a source row the user never named themselves. */
    suspend fun manifestName(config: DesktopSourceConfig): String? =
        client(config).manifest().getOrNull()?.displayName?.takeIf { it.isNotBlank() }

    suspend fun search(
        config: DesktopSourceConfig,
        query: String,
        limit: Int,
    ): Result<List<SearchResult>> = runCatching {
        // A keyed addon (HiRes-Nightly) has no /search; see [matches].
        if (query.isBlank() || config.apiKey.isNotBlank()) return@runCatching emptyList()
        refreshPolicy(config)
        val tracks = client(config)
            .search(query, DesktopAddonClient.TIER_LOSSLESS)
            .getOrElse {
                if (it !is DesktopAddonNotFound) currentCoroutineContext()[LosslessLookup]?.failed(it)
                noteSourceFailure()
                return@runCatching emptyList()
            }
        tracks.asSequence()
            .filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .take(limit)
            .map { track ->
                remember(config.id, track)
                SearchResult.Track(
                    Song(
                        videoId = trackKey(config.id, track.id),
                        title = track.title,
                        artist = track.artist,
                        albumName = track.album.ifBlank { null },
                        thumbnailUrl = track.artwork,
                        durationText = track.durationSec?.let {
                            "${it / 60}:${"%02d".format(Locale.ROOT, it % 60)}"
                        },
                        sourceQuality = if (track.isDolbyAtmos) {
                            DesktopModuleSource.DOLBY
                        } else {
                            DesktopModuleSource.qualityTier("${track.audioQuality} ${track.format}")
                        },
                        sourceHiRes = !track.isDolbyAtmos && track.isHiRes,
                    ),
                )
            }
            .toList()
    }

    /** The addon's own copy of a track that arrived from somewhere else. */
    suspend fun match(config: DesktopSourceConfig, song: Song): Song? =
        matches(config, song).firstOrNull()

    /** Every copy this addon holds of [song], most confident first. */
    suspend fun matches(config: DesktopSourceConfig, song: Song): List<Song> {
        if (song.title.isBlank() || song.isVideo) return emptyList()
        // A keyed addon (HiRes-Nightly) serves the very YouTube upload by its video id: nothing to
        // search or rank. [stream] checks the length, since the id alone can name a different cut.
        if (config.apiKey.isNotBlank()) {
            return if (YOUTUBE_ID.matches(song.videoId)) listOf(song.copy(videoId = trackKey(config.id, song.videoId))) else emptyList()
        }
        for (query in DesktopTrackMatcher.queries(song)) {
            val candidates = search(config, query, 25).getOrDefault(emptyList())
                .mapNotNull { (it as? SearchResult.Track)?.song }
                .map { withMeasuredLength(config, it, song) }
            DesktopTrackMatcher.ranked(candidates, song).ifEmpty { null }?.let { return it }
        }
        return emptyList()
    }

    /**
     * [row] with its length read off the FLAC when it is filed under [song]'s own YouTube id but
     * lists another length, as Muzo's can. See the phone's `AddonSource.withMeasuredLength`.
     */
    private suspend fun withMeasuredLength(config: DesktopSourceConfig, row: Song, song: Song): Song {
        val wanted = song.durationText.durationSeconds().toInt()
        if (wanted <= 0 || !YOUTUBE_ID.matches(song.videoId) || row.videoId != trackKey(config.id, song.videoId)) return row
        val listed = row.durationText.durationSeconds().toInt()
        if (com.music.laya.data.sources.SourceResolver.sameRecordingAs(listed, wanted)) return row
        val stream = stream(config, row, "LOSSLESS").getOrNull()?.takeIf { it.format.isLossless } ?: return row
        val seconds = client(config).flacInfo(stream.url, stream.headers)?.first ?: return row
        DesktopTrackLog.log("${config.displayName}: '${row.title}' lists ${row.durationText ?: "no length"}, its file runs ${seconds}s")
        // The stream takes its length from the remembered row, and the upgrade checks that one.
        rows.computeIfPresent(rowKey(config.id, song.videoId)) { _, track -> track.copy(duration = seconds.toDouble()) }
        return row.copy(durationText = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}")
    }

    /**
     * @param picked [song] is the queue's own row from this addon — chosen from the Addons search —
     *   not a match found for another track. A stereo row is then asked for as stereo, with no
     *   `?atmos=auto` to turn it into its Atmos sibling. Matches and upgrades leave it false.
     */
    suspend fun stream(
        config: DesktopSourceConfig,
        song: Song,
        quality: String?,
        picked: Boolean = false,
    ): Result<DesktopStream?> = runCatching {
        val reference = parseTrack(song.videoId)
            ?: return@runCatching null
        refreshPolicy(config)
        val tier = tierFor(quality)
        val stereoOnly = picked && song.sourceQuality != null && song.sourceQuality != DesktopModuleSource.DOLBY
        val outcome = client(config).stream(reference.trackId, tier, stereoOnly)
        val answer = outcome.getOrNull()
        if (answer == null) {
            // A 404 is the addon saying it does not hold this one, which is a miss, not a fault.
            val failure = outcome.exceptionOrNull()
            if (failure != null && failure !is DesktopAddonNotFound) {
                currentCoroutineContext()[LosslessLookup]?.failed(failure)
                DesktopTrackLog.log(
                    "${config.displayName}: stream failed for ${reference.trackId} — " +
                        "${failure?.javaClass?.simpleName}: ${redact(failure?.message)}",
                )
            }
            return@runCatching fromRow(config, reference.trackId, tier)
        }
        val url = answer.url.ifBlank { null }
        if (url == null) {
            // Some addons name a credential the listener has to go and set on their own setup page.
            DesktopTrackLog.log(
                "${config.displayName}: no stream for ${reference.trackId}" +
                    (answer.error?.ifBlank { null }?.let { " — $it" } ?: ""),
            )
            return@runCatching fromRow(config, reference.trackId, tier)
        }
        val stream = openable(config, url, answer, reference.trackId, tier)
        if (stream == null || config.apiKey.isBlank()) return@runCatching stream
        val hosts = (listOf(url) + answer.urls).filter { it.isNotBlank() }.distinct()
        val (served, info) = client(config).firstFlac(hosts, stream.headers) ?: run {
            DesktopTrackLog.log("${config.displayName}: none of ${hosts.size} host(s) answered with a FLAC header for ${reference.trackId}")
            return@runCatching null
        }
        val (actual, bytes) = info
        val expected = song.durationText.durationSeconds().toInt()
        if (expected > 0 && kotlin.math.abs(actual - expected) > KEYED_DRIFT_SEC) {
            DesktopTrackLog.log("${config.displayName}: ${reference.trackId} is ${actual}s against ${expected}s — a different cut; skipping it")
            com.music.laya.data.NerdStats.noteDurationMiss(reference.trackId, config.displayName, actual, expected)
            return@runCatching null
        }
        // Size over length, as the phone measures it; FLAC states no bitrate of its own.
        val kbps = bytes?.takeIf { actual > 0 }?.let { (it * 8 / actual / 1000).toInt() }
        com.music.laya.data.sources.StreamMirrors.remember(served, hosts - served)
        stream.copy(url = served, durationSec = actual, format = stream.format.copy(kbps = stream.format.kbps ?: kbps))
    }

    /** The stream the search row carried, when the `/stream` call had nothing. */
    private fun fromRow(config: DesktopSourceConfig, trackId: String, tier: String): DesktopStream? {
        val row = rows[rowKey(config.id, trackId)] ?: return null
        val url = row.streamURL?.ifBlank { null } ?: return null
        return openable(config, url, DesktopAddonStream(url = url, format = row.format), trackId, tier)
    }

    private fun openable(
        config: DesktopSourceConfig,
        url: String,
        answer: DesktopAddonStream,
        trackId: String,
        tier: String,
    ): DesktopStream? {
        if (!playableUrl(url)) {
            DesktopTrackLog.log("${config.displayName}: malformed stream URL; skipping it")
            return null
        }
        // Never sent a `?drm=`, so an encrypted answer is an addon ignoring the protocol.
        if (answer.isEncrypted) {
            DesktopTrackLog.log(
                "${config.displayName}: that rendition came back encrypted, which Laya never asked for",
            )
            return null
        }
        val client = client(config)
        return DesktopStream(
            url = url,
            format = formatOf(answer, url, tier),
            // Served from the addon's own host, the stream is gated the way its API is.
            headers = if (config.apiKey.isNotBlank() || client.ownsHost(url)) mapOf("User-Agent" to client.userAgent) else emptyMap(),
            sourceId = config.id,
            isDolbyAtmos = answer.isDolbyAtmos,
            transport = answer.transport,
            durationSec = rows[rowKey(config.id, trackId)]?.durationSec,
        )
    }

    /**
     * What the player is being handed, from whichever field the addon filled in.
     *
     * The free-text quality label is load-bearing: a Tidal Hi-Res row states neither codec nor
     * container and carries its only claim in words like `Hi-Res FLAC (DASH)`.
     */
    private fun formatOf(answer: DesktopAddonStream, url: String, tier: String): DesktopStreamFormat {
        val codec = answer.statedCodec?.takeIf { it in AUDIO_CODECS }
            ?: answer.statedContainer?.takeIf { it in SELF_DESCRIBING_CONTAINERS }
            ?: answer.mimeType?.substringAfterLast('/')?.substringBefore(';')?.trim()
                ?.lowercase(Locale.ROOT)?.takeIf { it in AUDIO_CODECS }
            ?: if (answer.isDolbyAtmos) {
                "eac3-joc"
            } else if (DesktopModuleSource.qualityTier(answer.qualityText) == DesktopModuleSource.LOSSLESS) {
                "flac"
            } else {
                url.substringBefore('?').substringAfterLast('.')
                    .lowercase(Locale.ROOT).takeIf { it in AUDIO_CODECS }
            }
        return DesktopStreamFormat(
            codec = codec,
            // The tier's published meaning is the last resort, and only on the lossy rungs.
            kbps = answer.kbps ?: when (tier) {
                DesktopAddonClient.TIER_HIGH -> 320
                DesktopAddonClient.TIER_LOW -> 128
                else -> null
            },
            sampleRateHz = answer.sampleRateHz,
            bitDepth = answer.bits,
        )
    }

    /** The tier to ask an addon for, from the app's own quality rung. */
    private fun tierFor(quality: String?): String = when (quality?.uppercase()) {
        "LOW" -> DesktopAddonClient.TIER_LOW
        "MEDIUM", "STANDARD", "HIGH" -> DesktopAddonClient.TIER_HIGH
        else -> DesktopAddonClient.TIER_LOSSLESS
    }

    private fun remember(sourceId: String, track: DesktopAddonTrack) {
        if (rows.size > MAX_ROWS) rows.clear()
        rows[rowKey(sourceId, track.id)] = track
    }

    /** Only absolute HTTP(S) URLs may leave an addon and reach FFmpeg. */
    private fun playableUrl(url: String): Boolean = runCatching {
        val parsed = java.net.URI.create(url)
        parsed.host?.isNotBlank() == true && parsed.scheme.lowercase() in setOf("http", "https") &&
            !url.contains("${parsed.scheme}://${parsed.scheme}://", ignoreCase = true)
    }.getOrDefault(false)

    private fun rowKey(sourceId: String, trackId: String) = "$sourceId$trackId"

    /** An addon's base URL embeds the account's signed token, so no message may carry one. */
    private fun redact(message: String?): String =
        message?.replace(Regex("""https?://\S+"""), "the addon") ?: "no reason given"

    /** Containers that name their own codec. */
    private val SELF_DESCRIBING_CONTAINERS = setOf("flac", "wav", "mp3", "aiff")

    /** What may be believed as a codec, from a field or from a URL's extension. */
    private val AUDIO_CODECS = setOf(
        "flac", "alac", "wav", "aiff", "mp3", "aac", "he-aac", "m4a", "mp4",
        "ogg", "opus", "vorbis", "webm", "eac3-joc", "ec3-joc",
    )
}

// ── URL identification ───────────────────────────────────────────────────

/** What is on the end of a URL somebody pasted into the sources editor. */
internal sealed interface DesktopDetectedFormat {
    /** An addon server. */
    data class Addon(val manifest: DesktopAddonManifest, val baseUrl: String) : DesktopDetectedFormat

    /** A module index: JS plugins listed under `category:*` keys. */
    data class ModuleIndex(val moduleCount: Int, val url: String) : DesktopDetectedFormat

    data class Unsupported(val reason: String) : DesktopDetectedFormat
}

/** Identifies what a pasted URL actually points at. */
internal object DesktopSourceFormats {

    suspend fun identify(rawUrl: String, userAgent: String = ""): Result<DesktopDetectedFormat> = withContext(Dispatchers.IO) {
        val agent = userAgent.trim().ifBlank { DesktopAddonClient.USER_AGENT }
        val url = rawUrl.trim().trimEnd('/')
        val parsed = runCatching { Url(url) }.getOrNull()
        if (
            url.isBlank() || parsed == null || parsed.host.isBlank() ||
            parsed.protocol.name.lowercase() !in setOf("http", "https")
        ) {
            return@withContext Result.success(
                DesktopDetectedFormat.Unsupported(DesktopStrings["d_addon_err_bad_address", "That is not a web address Laya can open"]),
            )
        }
        val base = DesktopAddonClient.normalizeBase(url)
        val isDocument = url.substringBefore('?').endsWith(".json", ignoreCase = true)
        val attempts = if (isDocument) {
            listOf(url, DesktopAddonClient.manifestUrl(base))
        } else {
            listOf(DesktopAddonClient.manifestUrl(url), url)
        }

        var lastFailure: Throwable? = null
        var firstUnsupported: DesktopDetectedFormat.Unsupported? = null
        for (attempt in attempts) {
            val body = fetch(attempt, agent).getOrElse { failure ->
                lastFailure = failure
                continue
            }
            when (val found = detect(body, attempt)) {
                is DesktopDetectedFormat.Unsupported -> firstUnsupported = firstUnsupported ?: found
                else -> return@withContext Result.success(found)
            }
        }

        // Nothing readable was published.
        if (DesktopAddonClient(base, agent).probeSearch().isSuccess) {
            return@withContext Result.success(
                DesktopDetectedFormat.Addon(manifest = synthesised(base), baseUrl = base),
            )
        }
        // Report what was actually found over a transport error from a URL the user never typed.
        firstUnsupported?.let { return@withContext Result.success(it) }
        Result.failure(lastFailure ?: DesktopAddonUnavailable("Nothing answered at that address"))
    }

    internal fun detect(body: String, url: String = ""): DesktopDetectedFormat {
        val root = runCatching { DesktopAddonClient.json.parseToJsonElement(body) }.getOrNull()
            ?: return DesktopDetectedFormat.Unsupported(DesktopStrings["d_addon_err_not_json", "That address did not return JSON"])
        val obj = root as? JsonObject
            ?: return DesktopDetectedFormat.Unsupported(
                DesktopStrings["d_addon_err_json_list", "That JSON is a list, and every format Laya reads is an object"],
            )

        // A module index first: its marker is unmistakable and belongs to no other format.
        if (obj.keys.any { it.startsWith("category:") }) {
            val modules = runCatching { DesktopModuleSource.parseIndex(body) }.getOrDefault(emptyList())
            return if (modules.isEmpty()) {
                DesktopDetectedFormat.Unsupported(DesktopStrings["d_addon_err_no_modules", "That module index listed no modules"])
            } else {
                DesktopDetectedFormat.ModuleIndex(modules.size, url)
            }
        }

        val looksLikeManifest = obj["resources"] is JsonArray ||
            (obj.containsKey("id") && (obj.containsKey("name") || obj.containsKey("version")))
        if (looksLikeManifest) {
            val manifest = runCatching {
                DesktopAddonClient.json.decodeFromString<DesktopAddonManifest>(body)
            }.getOrNull() ?: return DesktopDetectedFormat.Unsupported(
                DesktopStrings["d_addon_err_manifest_unreadable", "That looks like an addon manifest, but it could not be read"],
            )
            return when {
                manifest.id.isBlank() ->
                    DesktopDetectedFormat.Unsupported(DesktopStrings["d_addon_err_no_id", "That JSON has no addon id, so it is not a manifest"])
                !manifest.isPlayable -> DesktopDetectedFormat.Unsupported(
                    DesktopStrings.format("d_addon_err_needs_search", manifest.resources.joinToString(", "), fallback = "This addon declares %1\$s — Laya needs search"),
                )
                else -> DesktopDetectedFormat.Addon(manifest, DesktopAddonClient.normalizeBase(url))
            }
        }

        val listKey = obj.entries.firstOrNull { it.value is JsonArray && (it.value as JsonArray).isNotEmpty() }?.key
        if (listKey != null) {
            return DesktopDetectedFormat.Unsupported(
                DesktopStrings.format("d_addon_err_unknown_list", listKey, fallback = "That JSON lists “%1\$s”, which is not a format Laya reads"),
            )
        }
        val keys = obj.keys.take(4).joinToString(", ").ifBlank { "nothing" }
        return DesktopDetectedFormat.Unsupported(DesktopStrings.format("d_addon_err_unrecognised", keys, fallback = "Unrecognised JSON — it holds %1\$s"))
    }

    /** Stand-in for an addon that works but published nothing describing itself. */
    private fun synthesised(base: String) = DesktopAddonManifest(
        id = base,
        name = runCatching { Url(base).host }.getOrNull().orEmpty().ifBlank { "Addon" },
        resources = listOf("search", "stream"),
    )

    private suspend fun fetch(url: String, userAgent: String): Result<String> = runCatching {
        val response = http.get(url) {
            header("Accept", "application/json")
            header("User-Agent", userAgent)
        }
        val code = response.status.value
        when {
            code in 200..299 -> response.bodyAsText().takeIf { it.isNotBlank() }
                ?: throw DesktopAddonException("Empty response")
            code == 404 -> throw DesktopAddonNotFound()
            code >= 500 -> throw DesktopAddonUnavailable("HTTP $code", code)
            else -> throw DesktopAddonException("HTTP $code")
        }
    }

    private val http = HttpClient(CIO) {
        install(HttpTimeout) { requestTimeoutMillis = DesktopAddonClient.CALL_TIMEOUT_MS }
    }
}
