package com.music.laya.desktop

import com.music.laya.data.model.SearchFilter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopSearchRequestsTest {
    @Test
    fun `changing search source or filter discards late results even when cancellation is caught`() = runBlocking {
        val requests = DesktopSearchRequests(this)
        val answers = mutableListOf<String>()
        for (filter in listOf(SearchFilter.ALL, SearchFilter.SONGS, null)) {
            val started = CompletableDeferred<Unit>()
            requests.submit("one", filter, {
                started.complete(Unit)
                runCatching { awaitCancellation() }.recover { "stale" }
            }) { answers.add(it.getOrThrow()) }
            started.await()
        }
        requests.submit("two", SearchFilter.ALL, { Result.success("new") }) { answers.add(it.getOrThrow()) }
        yield()
        assertEquals(listOf("new"), answers)
    }

    @Test
    fun `identical searches share the active request and clearing the field retires it`() = runBlocking {
        val requests = DesktopSearchRequests(this)
        var calls = 0
        val answer = CompletableDeferred<Int>()
        val published = mutableListOf<Int>()
        repeat(2) {
            requests.submit("same", SearchFilter.ALL, {
                calls++
                Result.success(answer.await())
            }) { published.add(it.getOrThrow()) }
            yield()
        }
        assertEquals(1, calls)
        requests.cancel()
        answer.complete(42)
        yield()
        assertEquals(emptyList(), published)
    }
}
