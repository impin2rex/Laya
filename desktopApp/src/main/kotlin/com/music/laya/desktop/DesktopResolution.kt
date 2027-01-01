package com.music.laya.desktop

import com.music.laya.data.LosslessLookup
import com.music.laya.data.LosslessStatus
import com.music.laya.data.model.Song
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One play request, including the race and any upgrade still pending after the first sound.
 * A prepared deck owns another instance. Promoting that deck transfers its running work too.
 */
internal class DesktopResolution(parent: CoroutineScope) : CoroutineScope {
    val lossless = LosslessLookup()
    override val coroutineContext = parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]) + lossless

    // A slower source can lose the first race and immediately be asked again for a better copy.
    // The identical catalogue lookup belongs to this request, independent of either waiter.
    private val searches = ConcurrentHashMap<Pair<String, DesktopSourceConfig>, Deferred<List<Song>>>()

    fun matches(videoId: String, source: DesktopSourceConfig, search: suspend () -> List<Song>): Deferred<List<Song>> =
        searches.computeIfAbsent(videoId to source) {
            async {
                val result = runCatching { withTimeoutOrNull(SEARCH_TIMEOUT_MS) { search() } }
                coroutineContext.ensureActive()
                if (source.kind.supportsLossless) {
                    val error = result.exceptionOrNull()
                    when {
                        error != null -> lossless.failed(error)
                        result.getOrNull() == null -> lossless.note(LosslessStatus.NETWORK_ERROR)
                    }
                }
                result.getOrNull().orEmpty()
            }
        }

    private companion object {
        const val SEARCH_TIMEOUT_MS = 90_000L
    }
}

/** Keep the current and prepared decks independent, even when both refer to the same video. */
internal class DesktopDeckResolutions(private val parent: CoroutineScope) {
    @Volatile var current = DesktopResolution(parent)
        private set
    @Volatile var next: DesktopResolution? = null
        private set

    @Synchronized
    fun replaceCurrent(): DesktopResolution {
        current.cancel()
        return DesktopResolution(parent).also { current = it }
    }

    @Synchronized
    fun prepareNext(): DesktopResolution {
        next?.cancel()
        return DesktopResolution(parent).also { next = it }
    }

    @Synchronized
    fun clearNext() {
        next?.cancel()
        next = null
    }

    @Synchronized
    fun promote(request: DesktopResolution): Boolean {
        if (next !== request || !request.isActive) return false
        current.cancel()
        current = request
        next = null
        return true
    }
}
