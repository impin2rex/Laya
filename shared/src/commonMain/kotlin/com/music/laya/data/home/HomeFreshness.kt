package com.music.laya.data.home

import com.music.laya.data.stats.CivilDate
import com.music.laya.platform.currentTimeMillis

/**
 * Whether one of Laya's own Home rows is due another load: never loaded, loaded on an earlier day, or longer ago
 * than [maxAgeMs]. Home asks whenever it comes on screen, so most answers are "not yet".
 */
internal class HomeFreshness(private val maxAgeMs: Long) {
    private var loadedAt: Long? = null

    fun due(now: Long = currentTimeMillis()): Boolean {
        val last = loadedAt ?: return true
        return now - last !in 0 until maxAgeMs || CivilDate.ofEpochMillis(now) != CivilDate.ofEpochMillis(last)
    }

    fun loaded(now: Long = currentTimeMillis()) { loadedAt = now }

    fun expire() { loadedAt = null }
}
