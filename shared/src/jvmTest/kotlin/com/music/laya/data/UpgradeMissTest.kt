package com.music.laya.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The "found but not used" line under stats for nerds. */
class UpgradeMissTest {
    @Test
    fun `a duration miss names the source and both lengths, and clears once upgraded`() {
        NerdStats.noteDurationMiss("vid1", "HiRes-Nightly", 342, 207)
        assertEquals(
            "HiRes-Nightly copy is 5:42, track is 3:27 (duration mismatch)",
            NerdStats.upgradeMisses.value["vid1"],
        )
        NerdStats.clearUpgradeMiss("vid1")
        assertNull(NerdStats.upgradeMisses.value["vid1"])
    }
}
