package com.music.laya.data.innertube

import com.music.laya.data.settings.AppSettings

/**
 * YouTube Premium's audio: Opus at ~256kbps (itag 774) or AAC at 256kbps
 * (itag 141), served only to a Premium account that asks for it
 * ([InnerTubeXResolver.extract]).
 *
 * The listener says whether they have Premium ([AppSettings.youtubePremiumAudio]);
 * nothing is guessed. With it on, a free account still plays: YouTube just
 * answers the Premium ask with its usual formats.
 */
object YouTubePremium {

    private val PREMIUM_ITAGS = setOf(774, 141)
    private val SIGNED_IN = Regex("(?:^|;\\s*)SAPISID=[^;]")

    /** Every YouTube play asks for Premium audio: the setting is on and someone is signed in. */
    val on: Boolean
        get() = AppSettings.youtubePremiumAudio.value && Innertube.cookie?.let { SIGNED_IN.containsMatchIn(it) } == true

    fun isPremiumFormat(itag: Int) = itag in PREMIUM_ITAGS
}
