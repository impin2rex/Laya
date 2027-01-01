package com.music.laya.data.sources.lossless

import com.music.laya.data.SourceHttpFailure
import com.music.laya.data.TrackLog
import com.music.laya.platform.HttpRequest
import com.music.laya.platform.HttpResponse
import com.music.laya.platform.NetHttp
import com.music.laya.platform.ioDispatcher
import io.ktor.http.URLBuilder
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okio.ByteString.Companion.encodeUtf8
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

/**
 * Where session records are kept. Each platform points these at its own
 * (preferably encrypted) store at startup; until then nothing persists.
 */
object LosslessStore {
    var read: (key: String) -> String? = { null }
    var write: (key: String, value: String?) -> Unit = { _, _ -> }

    /**
     * Saves a DASH manifest the provider handed over as text and returns a URL the player can
     * open it from, or null where the player can't play DASH (iOS) — the stream is passed over.
     */
    var manifestFile: (name: String, mpd: String) -> String? = { _, _ -> null }
}

/** The broker wants its one-time browser check (a captcha) before it will answer. */
class VerificationRequired(val url: String = "") : Exception("Verification required")

class ZarzException(message: String, override val statusCode: Int? = null) : Exception(message), SourceHttpFailure

/**
 * A signed session with the `api.zarz.moe` broker the SpotiFLAC / Mornye Tidal and Qobuz
 * extensions stream through (LGPL-3.0, github.com/mornyeapp/Mornye — `signed_session/`).
 *
 * The handshake: `/bootstrap` either hands back a session or a challenge URL; the challenge is a
 * captcha page that redirects to [CALLBACK] carrying a `grant`, which `/session/exchange` trades
 * for a session id and secret. Every call after that is HMAC-signed with a key that rolls every
 * [WINDOW_SECONDS]. The broker scopes a session to [appVersion], so each provider holds its own.
 */
class ZarzSession(
    val appVersion: String,
    /** The broker; tests point it at a local stand-in so an expired session's bootstrap never leaves the machine. */
    var base: String = BASE,
    private val userAgent: () -> String,
) {

    @Serializable
    private data class Record(
        @SerialName("install_id") val installId: String = randomHex(16),
        @SerialName("session_id") val sessionId: String = "",
        @SerialName("session_secret") val sessionSecret: String = "",
        @SerialName("expires_at") val expiresAt: String = "",
        /** When the broker wants the session renewed from; blank when it doesn't say. */
        @SerialName("refresh_after") val refreshAfter: String = "",
    ) {
        fun expiry(): Instant? = expiresAt.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it) }.getOrNull() }
        fun usable(now: Instant) = held() && (expiry()?.let { now < it } ?: true)
        fun held() = sessionId.isNotBlank() && sessionSecret.isNotBlank()
        fun cleared() = copy(sessionId = "", sessionSecret = "", expiresAt = "", refreshAfter = "")
        /** As in Mornye: from the time the broker named, else in the last hour before the end. */
        fun refreshDue(now: Instant): Boolean {
            val from = runCatching { Instant.parse(refreshAfter) }.getOrNull() ?: expiry()?.minus(1.hours)
            return from != null && now >= from
        }
    }

    private val key = "zarz_session_" + appVersion.substringBefore('@')
    private val mutex = Mutex()
    private var record: Record = LosslessStore.read(key)
        ?.let { runCatching { json.decodeFromString(Record.serializer(), it) }.getOrNull() }
        ?: Record()
    // Held, not usable: a session that ran out while the app was closed is asked to be granted again (as Mornye
    // does) by the first [renewOrCheck] or request, and only reported lost when the broker wants its captcha.
    private val _verified = MutableStateFlow(record.held())
    /** When a renewal was last tried or a session last granted. Not stored: the first check of a run renews. */
    private var renewTriedAt = Instant.DISTANT_PAST
    /** Until when no ticket is asked for: the broker blocked this client (see [TICKETS]). */
    private var ticketsBlockedUntil = Instant.DISTANT_PAST

    /** Whether a usable session is held, for the sources screens. */
    val verified: StateFlow<Boolean> get() = _verified

    private val _expiresAt = MutableStateFlow(record.expiry()?.takeIf { record.usable(Clock.System.now()) }?.toEpochMilliseconds())
    /**
     * When the session held ends, as the broker stated it (epoch ms), or null when none is held or it states no end.
     * Moves later when the session is renewed, which happens by itself every hour while the app runs.
     */
    val expiresAtMs: StateFlow<Long?> get() = _expiresAt

    private val _expired = MutableStateFlow(false)
    /** The last session ran out or was revoked (not [forget]); cleared once verified again or switched by hand. */
    val expired: StateFlow<Boolean> get() = _expired

    private val _lost = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /**
     * Fires when a session the listener held is lost: past its end, or refused by the broker. Each platform turns
     * the source off and says so once. Not replayed (an old loss must not be reported twice); a listener that
     * starts after one, such as a session found expired at launch, reads [expired] — see
     * [com.music.laya.data.sources.LosslessSource.lossesOf].
     */
    val lost: SharedFlow<Unit> get() = _lost

    /**
     * Reports a session that has passed its end as lost without waiting for the next request: a capped quality never
     * makes one, and the sources screen would go on saying "Verified" for a session that no longer works.
     */
    fun check() {
        val now = Clock.System.now()
        if (!record.usable(now)) lose(record, "past its end (${record.expiresAt}, clock $now)")
    }

    /**
     * Renews a session (no captcha) once an hour, then [check]s it. Called by the expiry watcher, so a session is
     * extended even when nothing streams through it, and has most of its life left when the app is closed. Once it
     * is due ([Record.refreshDue]) every call tries, as a failed renewal can't wait for the next hour then.
     */
    suspend fun renewOrCheck() {
        refresh(onlyIfDue = Clock.System.now() - renewTriedAt < 1.hours)
        regrantIfPastEnd()
        check()
    }

    /**
     * A session past its end gets one bootstrap before it counts as lost, as in Mornye: the broker often grants this
     * install a new session outright, with no captcha. A failed or challenged bootstrap leaves it for [check].
     */
    private suspend fun regrantIfPastEnd(): Boolean {
        val held = record
        if (!held.held() || held.usable(Clock.System.now())) return false
        val again = runCatching { regranted(held) }.getOrDefault(false) && record.usable(Clock.System.now())
        if (again) TrackLog.d(TAG, "$appVersion: session ran out; granted again without a captcha until ${record.expiresAt}")
        return again
    }

    /**
     * Renews now, whatever time is left (an expiry reminder was tapped): the new end (epoch ms), or null when there
     * was no session to renew or the broker refused, which leaves verifying again by hand.
     */
    suspend fun renewNow(): Long? {
        val renewed = refresh(onlyIfDue = false)
        check()
        return if (renewed) _expiresAt.value else null
    }

    /** Drops [stale] (if still the one held) and reports it lost; [why] goes to the track log. */
    private fun lose(stale: Record, why: String) {
        if (record != stale || stale.sessionId.isBlank()) return
        TrackLog.w(TAG, "$appVersion: verification lost: $why")
        save(stale.cleared())
        _expired.value = true
        _lost.tryEmit(Unit)
    }

    /** Re-reads the store; platforms call this once [LosslessStore] is wired, in case it was read before. */
    fun reload() {
        record = LosslessStore.read(key)
            ?.let { runCatching { json.decodeFromString(Record.serializer(), it) }.getOrNull() }
            ?: record
        // Past its end is not lost yet: see [_verified]. The expiry watcher's first pass asks again or reports it.
        _verified.value = record.held()
        _expiresAt.value = record.expiry()?.takeIf { record.usable(Clock.System.now()) }?.toEpochMilliseconds()
    }

    private fun save(next: Record) {
        record = next
        renewTriedAt = Clock.System.now()
        LosslessStore.write(key, json.encodeToString(Record.serializer(), next))
        _verified.value = next.usable(Clock.System.now())
        _expiresAt.value = next.expiry()?.takeIf { _verified.value }?.toEpochMilliseconds()
        if (_verified.value) _expired.value = false
    }

    /** Drops the session by hand (the switch): no [lost] report, and no longer [expired]. */
    fun forget() {
        _expired.value = false
        save(record.cleared())
    }

    /**
     * The captcha page to show, or "" when the broker granted a session outright. Bootstrap is
     * unsigned; the `state` it carries is echoed back on the callback and is not checked here — the
     * grant is only ever read from a page this app opened itself.
     */
    /**
     * [callback] is where the page sends its grant: the default is caught inside an in-app WebView;
     * desktop passes a loopback URL so the check can run in the real browser, which the captcha
     * accepts where an embedded old WebKit does not.
     */
    suspend fun verificationUrl(callback: String = CALLBACK): String = mutex.withLock {
        val body = bootstrap()
        if (granted(body)) return ""
        val url = body.str("auth_url").ifBlank { body.str("challenge_url") }.ifBlank {
            body.str("challenge_id").takeIf { it.isNotBlank() }?.let {
                "$BASE/challenge?id=${it.encodeURLParameter()}&cb=${"$CALLBACK?cb_version=v2grant".encodeURLParameter()}"
            }
        } ?: throw ZarzException("Verification service returned neither a session nor a challenge")
        if (callback == CALLBACK) return url
        // As Mornye-Python's desktop flow: the challenge page with `cb` replaced outright.
        val builder = URLBuilder(body.str("challenge_url").ifBlank { url })
        builder.parameters["cb"] = callback
        builder.buildString()
    }

    /** Asks [base] for a session for this install: one outright, or a challenge (see [verificationUrl]). */
    private suspend fun bootstrap(): JsonObject {
        val response = admitted {
            send(
                "GET",
                "$base/bootstrap?app_version=${appVersion.encodeURLParameter()}&install_id=${record.installId}",
                null,
                emptyMap(),
            )
        }
        if (response.code !in 200..299) throw ZarzException("Verification service returned HTTP ${response.code}", response.code)
        return parse(response)
    }

    /** Keeps the session [body] granted; false when it holds none (a bootstrap's challenge). */
    private fun granted(body: JsonObject): Boolean {
        val session = body.str("session_id")
        if (session.isBlank() || body.str("session_secret").isBlank()) return false
        save(
            record.copy(
                sessionId = session,
                sessionSecret = body.str("session_secret"),
                expiresAt = body.str("expires_at"),
                refreshAfter = body.str("refresh_after"),
            ),
        )
        return true
    }

    /**
     * After a VERIFY_REQUIRED: whether the broker hands this install a session again without its captcha. The
     * session refused is still alive (renewals and tickets go through), so it is not dropped while the broker will
     * grant another. A failed bootstrap throws, which fails this request and keeps the session.
     */
    private suspend fun regranted(stale: Record): Boolean = mutex.withLock {
        if (record != stale) return@withLock true
        granted(bootstrap())
    }

    /** Trades the grant from the captcha callback for a session. */
    suspend fun completeGrant(grant: String) = mutex.withLock {
        val body = buildJsonObject {
            put("grant", grant)
            put("install_id", record.installId)
            put("app_version", appVersion)
            put("platform", PLATFORM)
        }.toString()
        val response = admitted { send("POST", "$base/session/exchange", body, mapOf("Content-Type" to "application/json")) }
        if (response.code !in 200..299) throw ZarzException("Verification was not accepted (HTTP ${response.code})", response.code)
        val fields = parse(response)
        if (!granted(fields)) throw ZarzException("Verification response held no session")
        TrackLog.d(TAG, "$appVersion: verified")
    }

    /**
     * A signed POST to [path] under [BASE]. Throws [VerificationRequired] when the broker wants
     * the captcha again — the session is dropped then, so the sources screen shows "Verify".
     * [headers] are asked for again on each attempt: a ticket is spent by the first one.
     */
    suspend fun post(path: String, body: JsonObject, headers: suspend () -> Map<String, String> = { emptyMap() }): JsonObject =
        call("POST", path, body.toString(), headers)

    /** A signed GET; [path] may carry a query, which (as in Mornye) is not part of the signature. */
    suspend fun get(path: String): JsonObject = call("GET", path, null) { emptyMap() }

    private suspend fun call(method: String, path: String, text: String?, headers: suspend () -> Map<String, String>): JsonObject {
        if (path == TICKETS && Clock.System.now() < ticketsBlockedUntil) {
            throw ZarzException("The broker blocked this client until $ticketsBlockedUntil; no ticket asked for", 429)
        }
        refresh(onlyIfDue = true)
        var providerRetries = 0
        var ticketReplaced = false
        var renewed = false
        var bootstrapped = false
        while (true) {
            var current = record
            if (!current.usable(Clock.System.now())) {
                if (!bootstrapped) {
                    bootstrapped = true
                    if (regrantIfPastEnd()) continue
                }
                mutex.withLock { lose(current, "past its end (${current.expiresAt}, clock ${Clock.System.now()})") }
                throw VerificationRequired()
            }
            // First, as asking for a ticket may renew the session: a request signed before that is refused.
            val extra = headers()
            if (record != current && record.usable(Clock.System.now())) current = record
            val json = if (text != null) mapOf("Content-Type" to "application/json") else emptyMap()
            val response = admitted {
                val signed = signedHeaders(
                    current, method, "/v2" + path.substringBefore('?'), text.orEmpty(),
                    Clock.System.now().toEpochMilliseconds(), randomHex(12),
                )
                send(method, base + path, text, signed + json + extra)
            }
            val error = runCatching { parse(response) }.getOrNull()
            val code = error?.str("code")?.uppercase().orEmpty()
            val origin = error?.str("origin")?.lowercase().orEmpty()
            when {
                response.code in 200..299 -> return parse(response)
                response.code == 503 && origin == "provider" && code == "PROVIDER_UNAVAILABLE" && providerRetries < 2 -> {
                    providerRetries++
                    delay(PROVIDER_RETRY_MS)
                }
                // The ticket was spent or belonged to the session a renewal just replaced: once more, with a new one.
                response.code == 403 && !ticketReplaced && extra.isNotEmpty() && code == "TICKET_INVALID" -> ticketReplaced = true
                // Signed with a secret a renewal replaced while the request was in flight.
                response.code == 403 && code == "REQUEST_AUTH_INVALID" && record != current -> Unit
                (response.code == 401 && code == "SESSION_INVALID") || (response.code == 428 && code == "VERIFY_REQUIRED") -> {
                    val why = "HTTP ${response.code} $code for ${path.substringBefore('?')}" +
                        (error?.str("error")?.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty())
                    // One refusal used to end the session for good, before its stated end: a request signed with the
                    // secret a renewal had just replaced, or one that crossed a signing window in flight, was enough.
                    // Signed again with what is held now, it is lost only if refused a second time. A 401 is a stale
                    // secret, so renew first. A 428 is the broker wanting its check again while the session itself
                    // still renews (seen 2026-12-17, Tidal and Qobuz in the same second): renewing doesn't answer
                    // that, a fresh bootstrap may, and only when it hands back a captcha is the session lost.
                    // Then, as Mornye does for both refusals, a bootstrap: the broker often grants this install a
                    // new session outright.
                    if (record != current) continue
                    if (response.code == 401 && !renewed) {
                        renewed = true
                        TrackLog.w(TAG, "$appVersion: $why; renewing and asking again")
                        refresh(onlyIfDue = false)
                        continue
                    }
                    if (!bootstrapped) {
                        bootstrapped = true
                        if (regranted(current)) {
                            TrackLog.w(TAG, "$appVersion: $why; granted again without a captcha, asking again")
                            continue
                        }
                    }
                    mutex.withLock { lose(current, why) }
                    throw VerificationRequired()
                }
                else -> {
                    val wait = retryAfterSeconds(response, error)
                    if (path == TICKETS && response.code == 429 && code != BUSY && wait >= 60) {
                        ticketsBlockedUntil = Clock.System.now() + wait.seconds.coerceAtMost(15.minutes)
                    }
                    throw ZarzException(
                        "HTTP ${response.code} for ${path.substringBefore('?')}",
                        response.code,
                    )
                }
            }
        }
    }

    /** [onlyIfDue]: only when [Record.refreshDue]. A failure leaves the old one in use. */
    private suspend fun refresh(onlyIfDue: Boolean): Boolean = mutex.withLock {
        val now = Clock.System.now()
        if (record.expiry() == null || !record.usable(now) || (onlyIfDue && !record.refreshDue(now))) return@withLock false
        renewTriedAt = now
        val text = buildJsonObject { put("install_id", record.installId) }.toString()
        runCatching {
            val signed = signedHeaders(record, "POST", "/v2/session/refresh", text, now.toEpochMilliseconds(), randomHex(12))
            val response = send("POST", "$base/session/refresh", text, signed + ("Content-Type" to "application/json"))
            if (response.code in 200..299) {
                val fields = parse(response)
                save(
                    record.copy(
                        sessionId = fields.str("session_id").ifBlank { record.sessionId },
                        sessionSecret = fields.str("session_secret").ifBlank { record.sessionSecret },
                        expiresAt = fields.str("expires_at").ifBlank { record.expiresAt },
                        refreshAfter = fields.str("refresh_after"), // blank too: a time already passed would renew on every call
                    ),
                )
                TrackLog.d(TAG, "$appVersion: session renewed until ${record.expiresAt}")
                true
            } else {
                TrackLog.w(TAG, "$appVersion: session refresh returned HTTP ${response.code}")
                false
            }
        }.onFailure { TrackLog.w(TAG, "$appVersion: session refresh failed: ${it.message}") }.getOrDefault(false)
    }

    /**
     * [ask]s again while the broker is too busy to take the request (429 V2_BUSY, sent before any ticket or grant is
     * spent), as Mornye does; for [BUSY_BUDGET] at most, as a song may be waiting. The last answer is returned as is.
     */
    private suspend fun admitted(ask: suspend () -> HttpResponse): HttpResponse {
        val giveUpAt = Clock.System.now() + BUSY_BUDGET
        var attempt = 0
        while (true) {
            val response = ask()
            if (response.code != 429) return response
            val error = runCatching { parse(response) }.getOrNull()
            if (error?.str("code")?.uppercase() != BUSY || error.str("retryable") == "false") return response
            val wait = maxOf(retryAfterSeconds(response, error).seconds, (250L shl attempt).milliseconds)
            if (attempt++ >= 4 || Clock.System.now() + wait >= giveUpAt) return response
            delay(wait)
        }
    }

    /** The broker's stated wait, from the header or the error body; 0 when it states none. */
    private fun retryAfterSeconds(response: HttpResponse, error: JsonObject?): Long =
        listOf(response.header("Retry-After"), error?.str("retry_after_seconds"), error?.str("retry_after"))
            .firstNotNullOfOrNull { it?.trim()?.toLongOrNull() }?.coerceAtLeast(0) ?: 0

    private suspend fun send(method: String, url: String, body: String?, headers: Map<String, String>): HttpResponse =
        withContext(ioDispatcher) {
            NetHttp.execute(
                HttpRequest(
                    url = url,
                    method = method,
                    headers = mapOf("Accept" to "application/json", "User-Agent" to userAgent()) + headers,
                    body = body?.encodeToByteArray(),
                    contentType = if (body != null) "application/json" else null,
                    callTimeoutMs = CALL_TIMEOUT_MS,
                ),
            )
        }

    private fun parse(response: HttpResponse): JsonObject = json.parseToJsonElement(response.text()).jsonObject

    private fun JsonObject.str(name: String): String = this[name]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()

    private fun signedHeaders(record: Record, method: String, path: String, body: String, nowMs: Long, nonce: String): Map<String, String> =
        signedHeaders(record.sessionId, record.sessionSecret, appVersion, method, path, body, nowMs, nonce)

    companion object {
        const val BASE = "https://api.zarz.moe/v2"
        /** Where the captcha page sends its grant. Never opened by the OS: the WebView catches it. */
        const val CALLBACK = "mornye://session-grant"
        private const val SCHEME = "ZARZ-HMAC-V1"
        private const val PREFIX = "X-Zarz-"
        private const val PLATFORM = "extension"
        private const val WINDOW_SECONDS = 300L
        private const val CALL_TIMEOUT_MS = 30_000L
        private const val PROVIDER_RETRY_MS = 1_500L
        /**
         * Where tickets come from. A long 429 there blocks the whole client, not one track, so no more are asked for
         * until it ends; 15 minutes at most, as the block is by IP and the network may have changed.
         */
        const val TICKETS = "/tickets"
        private const val BUSY = "V2_BUSY"
        private val BUSY_BUDGET = 10.seconds
        private const val TAG = "Laya"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** The `grant` on a captcha callback, or null when [url] is not one. */
        fun grantFrom(url: String, callback: String = CALLBACK): String? {
            if (!url.startsWith(callback)) return null
            return url.substringAfter('?', "").split('&')
                .firstOrNull { it.startsWith("grant=") }
                ?.removePrefix("grant=")
                ?.decodeURLQueryComponent()
                ?.takeIf { it.isNotBlank() }
        }

        /** Hex SHA-256, as the broker hashes ticket resources and bodies. */
        fun sha256Hex(text: String): String = text.encodeUtf8().sha256().hex()

        /** Ported from Mornye's `protocol::signed_headers`; pure so it can be checked against fixed inputs. */
        fun signedHeaders(
            sessionId: String,
            sessionSecret: String,
            appVersion: String,
            method: String,
            path: String,
            body: String,
            nowMs: Long,
            nonce: String,
        ): Map<String, String> {
            val iso = Instant.fromEpochMilliseconds(nowMs).toString()
            val timestamp = iso.substringBefore('.').removeSuffix("Z") + "." + (nowMs % 1000).toString().padStart(3, '0') + "Z"
            val hash = sha256Hex(body)
            val window = (nowMs / 1000) / WINDOW_SECONDS
            val rolling = hmac(sessionSecret, "$window:$sessionId")
            val signing = listOf(SCHEME, method, path, "", hash, timestamp, nonce, sessionId, appVersion, PLATFORM).joinToString("\n")
            return mapOf(
                "Session" to sessionId,
                "Timestamp" to timestamp,
                "Nonce" to nonce,
                "Body-SHA256" to hash,
                "Signature" to hmac(rolling, signing),
                "App-Version" to appVersion,
                "Platform" to PLATFORM,
            ).mapKeys { PREFIX + it.key }
        }

        private fun hmac(key: String, message: String): String =
            message.encodeUtf8().hmacSha256(key.encodeUtf8()).base64Url().trimEnd('=')

        private fun randomHex(bytes: Int): String =
            (Uuid.random().toHexString() + Uuid.random().toHexString()).take(bytes * 2)
    }
}
