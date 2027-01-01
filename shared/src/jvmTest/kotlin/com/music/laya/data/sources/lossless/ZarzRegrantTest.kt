package com.music.laya.data.sources.lossless

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject

/**
 * A 428 VERIFY_REQUIRED on a download, from a broker that still grants this install a session without a
 * captcha, must not drop the session; one that answers with a challenge must. A retry carries a fresh ticket.
 */
class ZarzRegrantTest {

    private val store = mutableMapOf<String, String?>()
    private val renewals = AtomicInteger()

    private fun broker(grantsAgain: Boolean, block: (base: String, downloads: AtomicInteger, tickets: MutableList<String>) -> Unit) {
        LosslessStore.read = { store[it] }
        LosslessStore.write = { k, v -> store[k] = v }
        store.clear()
        val downloads = AtomicInteger()
        val tickets = mutableListOf<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        fun reply(ex: com.sun.net.httpserver.HttpExchange, code: Int, body: String) {
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/dl/tid") { ex ->
            tickets += ex.requestHeaders.getFirst("X-Zarz-Ticket").orEmpty()
            if (downloads.incrementAndGet() == 1) reply(ex, 428, """{"code":"VERIFY_REQUIRED","error":"VERIFY_REQUIRED"}""")
            else reply(ex, 200, """{"ok":true}""")
        }
        val refusals = AtomicInteger()
        server.createContext("/dl/stale") { ex ->
            if (refusals.incrementAndGet() <= 2) reply(ex, 401, """{"code":"SESSION_INVALID","error":"SESSION_INVALID"}""")
            else reply(ex, 200, """{"ok":true}""")
        }
        val busy = AtomicInteger()
        server.createContext("/dl/busy") { ex ->
            if (busy.incrementAndGet() <= 2) reply(ex, 429, """{"code":"V2_BUSY","origin":"gateway"}""") else reply(ex, 200, """{"ok":true}""")
        }
        server.createContext("/dl/spent") { ex ->
            tickets += ex.requestHeaders.getFirst("X-Zarz-Ticket").orEmpty()
            if (tickets.size == 1) reply(ex, 403, """{"code":"TICKET_INVALID","retryable":true}""") else reply(ex, 200, """{"ok":true}""")
        }
        server.createContext("/tickets") { ex ->
            downloads.incrementAndGet()
            ex.responseHeaders.add("Retry-After", "3600")
            reply(ex, 429, """{"error":"Temporarily blocked"}""")
        }
        server.createContext("/session/refresh") { ex ->
            renewals.incrementAndGet()
            reply(ex, 200, """{"expires_at":"2999-01-02T00:00:00Z"}""")
        }
        server.createContext("/bootstrap") { ex ->
            reply(
                ex, 200,
                if (grantsAgain) """{"session_id":"s2","session_secret":"k2","expires_at":"2999-01-01T00:00:00Z"}"""
                else """{"challenge_url":"https://example.invalid/challenge"}""",
            )
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}", downloads, tickets)
        } finally {
            server.stop(0)
            LosslessStore.read = { null }
            LosslessStore.write = { _, _ -> }
        }
    }

    private fun held(name: String) {
        store["zarz_session_$name"] = """{"install_id":"i","session_id":"s1","session_secret":"k1","expires_at":"2999-01-01T00:00:00Z"}"""
    }

    @Test
    fun regrantedSessionIsKeptAndRetriedWithFreshTicket() = broker(grantsAgain = true) { base, downloads, tickets ->
        held("regrant-yes")
        val session = ZarzSession("regrant-yes@1", base) { "test" }
        var n = 0
        val result = runBlocking { session.post("/dl/tid", buildJsonObject {}) { mapOf("X-Zarz-Ticket" to "t${++n}") } }
        assertEquals("true", result["ok"].toString())
        assertEquals(2, downloads.get())
        assertEquals(listOf("t1", "t2"), tickets)
        assertTrue(session.verified.value)
        assertFalse(session.expired.value)
        assertTrue(store["zarz_session_regrant-yes"]!!.contains("\"s2\""))
    }

    @Test
    fun challengeDropsSession() = broker(grantsAgain = false) { base, downloads, _ ->
        held("regrant-no")
        val session = ZarzSession("regrant-no@1", base) { "test" }
        val refused = runBlocking { runCatching { session.post("/dl/tid", buildJsonObject {}) }.exceptionOrNull() }
        assertIs<VerificationRequired>(refused)
        assertEquals(1, downloads.get())
        assertFalse(session.verified.value)
        assertTrue(session.expired.value)
    }

    @Test
    fun watcherRenewsLongBeforeTheEndButOnlyOnceAnHour() = broker(grantsAgain = false) { base, _, _ ->
        held("hourly")
        val session = ZarzSession("hourly@1", base) { "test" }
        runBlocking { repeat(3) { session.renewOrCheck() } }
        assertEquals(1, renewals.get())
        assertTrue(store["zarz_session_hourly"]!!.contains("2999-01-02"))
    }

    @Test
    fun aBusyBrokerIsAskedAgain() = broker(grantsAgain = false) { base, _, _ ->
        held("busy")
        val session = ZarzSession("busy@1", base) { "test" }
        assertEquals("true", runBlocking { session.post("/dl/busy", buildJsonObject {}) }["ok"].toString())
    }

    @Test
    fun aRefusedTicketIsReplacedOnce() = broker(grantsAgain = false) { base, _, tickets ->
        held("spent")
        val session = ZarzSession("spent@1", base) { "test" }
        var n = 0
        runBlocking { session.post("/dl/spent", buildJsonObject {}) { mapOf("X-Zarz-Ticket" to "t${++n}") } }
        assertEquals(listOf("t1", "t2"), tickets)
        assertTrue(session.verified.value)
    }

    @Test
    fun aBlockedClientStopsAskingForTickets() = broker(grantsAgain = false) { base, asked, _ ->
        held("blocked")
        val session = ZarzSession("blocked@1", base) { "test" }
        repeat(3) { assertIs<ZarzException>(runBlocking { runCatching { session.post("/tickets", buildJsonObject {}) }.exceptionOrNull() }) }
        assertEquals(1, asked.get())
        assertTrue(session.verified.value)
    }

    @Test
    fun aRequestRenewsOnceTheBrokersOwnTimeHasCome() = broker(grantsAgain = false) { base, _, _ ->
        store["zarz_session_after"] =
            """{"install_id":"i","session_id":"s1","session_secret":"k1","expires_at":"2999-01-01T00:00:00Z","refresh_after":"2000-01-01T00:00:00Z"}"""
        val session = ZarzSession("after@1", base) { "test" }
        runBlocking { repeat(2) { session.post("/dl/busy", buildJsonObject {}) } }
        assertEquals(1, renewals.get())
    }

    private fun ranOut(name: String) {
        store["zarz_session_$name"] = """{"install_id":"i","session_id":"s1","session_secret":"k1","expires_at":"2000-01-01T00:00:00Z"}"""
    }

    @Test
    fun sessionPastItsEndIsGrantedAgainBeforeAnyLoss() = broker(grantsAgain = true) { base, _, _ ->
        ranOut("ranout-yes")
        val session = ZarzSession("ranout-yes@1", base) { "test" }
        session.reload()
        assertTrue(session.verified.value, "held until the broker has been asked")
        runBlocking { session.renewOrCheck() }
        assertTrue(session.verified.value)
        assertFalse(session.expired.value)
        assertTrue(store["zarz_session_ranout-yes"]!!.contains("\"s2\""))
    }

    @Test
    fun sessionPastItsEndIsLostWhenTheBrokerWantsItsCaptcha() = broker(grantsAgain = false) { base, _, _ ->
        ranOut("ranout-no")
        val session = ZarzSession("ranout-no@1", base) { "test" }
        val refused = runBlocking { runCatching { session.post("/dl/tid", buildJsonObject {}) }.exceptionOrNull() }
        assertIs<VerificationRequired>(refused)
        assertFalse(session.verified.value)
        assertTrue(session.expired.value)
    }

    @Test
    fun sessionInvalidTwiceIsBootstrappedNotDropped() = broker(grantsAgain = true) { base, _, _ ->
        held("stale")
        val session = ZarzSession("stale@1", base) { "test" }
        val result = runBlocking { session.post("/dl/stale", buildJsonObject {}) }
        assertEquals("true", result["ok"].toString())
        assertTrue(session.verified.value)
        assertFalse(session.expired.value)
    }
}
