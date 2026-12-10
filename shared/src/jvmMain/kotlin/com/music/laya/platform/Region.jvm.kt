package com.music.laya.platform

actual fun deviceRegion(): String? =
    (System.getProperty("user.country") ?: java.util.Locale.getDefault().country)
        ?.takeIf { it.length == 2 }?.uppercase()
