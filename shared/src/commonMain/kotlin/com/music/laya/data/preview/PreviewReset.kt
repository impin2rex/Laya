package com.music.laya.data.preview

import com.music.laya.data.lyrics.LyricsTranslation
import com.music.laya.data.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okio.FileSystem
import okio.Path

/**
 * Preview learns the listener from their accounts (playlists, likes, Spotify's mixes), so a sign-out
 * of any account, YouTube or Spotify, forgets all of it: what the reel learnt, the songs it has shown,
 * and the taste read off the playlists. The next account starts the reel afresh.
 */
object PreviewReset {
    /** Where Preview keeps the taste it read off the account's playlists. */
    val profileFile: Path? get() = LyricsTranslation.cacheDir?.div("preview-profile.txt")

    private val _signOuts = MutableStateFlow(0)
    /** Bumped on each sign-out; Preview drops what it holds in memory when this changes. */
    val signOuts: StateFlow<Int> = _signOuts.asStateFlow()

    fun signedOut() {
        AppSettings.setPreviewMemory("")
        profileFile?.let { runCatching { FileSystem.SYSTEM.delete(it) } }
        _signOuts.update { it + 1 }
    }
}
