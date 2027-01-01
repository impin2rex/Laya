package com.music.laya.data.home

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeFreshnessTest {
    @Test fun rowsAreDueWhenOldOrFromAnEarlierDay() {
        val freshness = HomeFreshness(maxAgeMs = 30 * 60_000L)
        val noon = 1_800_000_000_000L
        assertTrue(freshness.due(noon))
        freshness.loaded(noon)
        assertFalse(freshness.due(noon + 60_000))
        assertTrue(freshness.due(noon + 31 * 60_000))
        assertTrue(HomeFreshness(maxAgeMs = Long.MAX_VALUE).apply { loaded(noon) }.due(noon + 24 * 60 * 60_000))
    }
}
