package com.music.laya.data.innertube

import com.music.laya.data.settings.AppSettings
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class YouTubePremiumTest {

    @Test
    fun asksOnlyWhenSwitchedOnAndSignedIn() {
        val cookie = Innertube.cookie
        try {
            Innertube.cookie = "SID=a; SAPISID=b"
            AppSettings.youtubePremiumAudio.value = false
            assertFalse(YouTubePremium.on, "off by default")
            AppSettings.youtubePremiumAudio.value = true
            assertTrue(YouTubePremium.on)
            Innertube.cookie = null
            assertFalse(YouTubePremium.on, "signed out")
            Innertube.cookie = "SID=a; __Secure-3PAPISID=b"
            assertFalse(YouTubePremium.on, "no SAPISID")
        } finally {
            Innertube.cookie = cookie
            AppSettings.youtubePremiumAudio.value = false
        }
    }
}
