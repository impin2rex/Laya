package com.music.laya.platform

import android.content.res.Resources

// The system configuration, not the app's: a per-app language ("en") would hide the region.
actual fun deviceRegion(): String? =
    Resources.getSystem().configuration.locales.get(0)?.country?.takeIf { it.length == 2 }?.uppercase()
