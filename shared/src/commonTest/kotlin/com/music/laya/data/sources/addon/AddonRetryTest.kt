package com.music.laya.data.sources.addon

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AddonRetryTest {
    @Test
    fun onlyTemporaryResponsesGetTwoRetries() {
        for (status in listOf(429, 500, 502, 503, 504)) {
            assertEquals(500L, addonRetryDelayMs(status, null, 0))
            assertEquals(1_000L, addonRetryDelayMs(status, "invalid", 1))
            assertNull(addonRetryDelayMs(status, "1", 2))
        }
        for (status in listOf(401, 403, 404, 501)) {
            assertNull(addonRetryDelayMs(status, "1", 0))
        }
    }

    @Test
    fun serverDelayIsBounded() {
        assertEquals(500L, addonRetryDelayMs(429, "0", 0))
        assertEquals(2_500L, addonRetryDelayMs(503, "2.5", 0))
        assertEquals(8_000L, addonRetryDelayMs(429, "100", 1))
    }
}
