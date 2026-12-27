package com.music.laya.data.discord

import android.app.Activity
import com.music.laya.data.TrackLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Rich Presence through Discord's official Social SDK, the app's only route.
 *
 * The SDK (1.10+) binds to the installed Discord app and sets the presence
 * there with nothing but [DiscordApplication.ID], the way the desktop's local
 * socket does: no login, no account token. Without the Discord app there is no
 * presence.
 *
 * The SDK is optional at build time (see app/build.gradle.kts): without its AAR
 * the native bridge isn't built, [System.loadLibrary] fails, and [ready] stays
 * false for good. Its Java classes are reached by reflection for the same
 * reason. Discord fills in the activity's name from the application.
 */
object SocialSdkPresence {

    private val loaded = runCatching { System.loadLibrary("laya_discord") }
        .onFailure { TrackLog.d("Laya", "Discord Social SDK not in this build") }
        .isSuccess

    private val _ready = MutableStateFlow(false)

    /** True once an activity has handed the SDK its context and the Discord app is installed. */
    val ready: StateFlow<Boolean> = _ready

    /** Every native call, in order: the SDK client is not to be shared across threads. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    /** The [nativeRunCallbacks] loop. Only touched from [scope]. */
    private var pump: Job? = null

    /**
     * Gives the SDK the context it binds to Discord with, as its Android setup
     * requires, and checks for the Discord app. Called from each
     * `MainActivity.onCreate`, so a recreated activity replaces the old one
     * and an app installed since last time is noticed.
     */
    fun attach(activity: Activity) {
        if (!loaded) return
        _ready.value = runCatching {
            Class.forName("com.discord.socialsdk.DiscordSocialSdkInit")
                .getMethod("setEngineActivity", Activity::class.java)
                .invoke(null, activity)
            Class.forName("com.discord.socialsdk.NativeCalls")
                .getMethod("isDiscordAppInstalled")
                .invoke(null) as Boolean
        }.onFailure { TrackLog.d("Laya", "Discord Social SDK init failed: ${it.message}") }
            .getOrDefault(false)
    }

    fun update(card: DiscordPresenceCard) {
        scope.launch {
            val type = when (card.activityType) {
                "playing" -> 0
                "watching" -> 3
                "competing" -> 5
                else -> 2 // Listening
            }
            nativeUpdate(
                applicationId = DiscordApplication.ID.toLong(),
                type = type,
                statusDisplay = if (card.useDetails) 2 else 1, // Details : State
                details = card.details,
                detailsUrl = card.detailsUrl,
                state = card.state,
                largeImage = card.largeImage,
                largeText = card.largeText,
                startMs = card.startMs,
                endMs = card.endMs,
                buttonLabels = card.buttons.map { it.first }.toTypedArray(),
                buttonUrls = card.buttons.map { it.second }.toTypedArray(),
            )
            pumpFor(Long.MAX_VALUE)
        }
    }

    fun clear() {
        scope.launch {
            nativeClear()
            // Long enough for the clear to reach Discord, then the loop stops:
            // a paused player costs nothing.
            pumpFor(CLEAR_GRACE_MS)
        }
    }

    // ponytail: polls RunCallbacks every PUMP_MS while a presence is up. Cheap
    // (an empty queue returns at once), but an event-driven wakeup would beat it
    // if the SDK ever offers one.
    private fun pumpFor(durationMs: Long) {
        pump?.cancel()
        pump = scope.launch {
            val until = if (durationMs == Long.MAX_VALUE) Long.MAX_VALUE
            else System.currentTimeMillis() + durationMs
            while (isActive && System.currentTimeMillis() < until) {
                nativeRunCallbacks()
                delay(PUMP_MS)
            }
        }
    }

    private const val PUMP_MS = 500L
    private const val CLEAR_GRACE_MS = 5_000L

    @JvmStatic
    private external fun nativeUpdate(
        applicationId: Long,
        type: Int,
        statusDisplay: Int,
        details: String,
        detailsUrl: String,
        state: String,
        largeImage: String?,
        largeText: String?,
        startMs: Long,
        endMs: Long,
        buttonLabels: Array<String>,
        buttonUrls: Array<String>,
    )

    @JvmStatic
    private external fun nativeClear()

    @JvmStatic
    private external fun nativeRunCallbacks()
}
