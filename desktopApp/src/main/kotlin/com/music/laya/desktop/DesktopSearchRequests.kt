package com.music.laya.desktop

import com.music.laya.data.model.SearchFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Owned by the Search page. A null filter denotes the Addons tab. */
internal class DesktopSearchRequests(private val scope: CoroutineScope) {
    private var key: Pair<String, SearchFilter?>? = null
    private var job: Job? = null

    fun cancel() {
        job?.cancel()
        job = null
        key = null
    }

    fun <T> submit(
        query: String,
        filter: SearchFilter?,
        fetch: suspend () -> Result<T>,
        publish: (Result<T>) -> Unit,
    ) {
        val request = query to filter
        if (key == request && job?.isActive == true) return
        cancel()
        key = request
        job = scope.launch {
            // Some providers wrap cancellation in Result.failure. Never let a retired request
            // replace the newer rows, dismiss their spinner, or add a stale hit to history.
            val result = runCatching { fetch().getOrThrow() }
            if (isActive) publish(result)
        }
    }
}
