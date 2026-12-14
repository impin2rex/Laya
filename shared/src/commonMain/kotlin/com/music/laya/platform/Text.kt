package com.music.laya.platform

expect fun normalizeNfd(text: String): String
expect fun normalizeNfkc(text: String): String
expect fun languageOf(tag: String): String
expect fun systemLanguageTag(): String
/** The device's time zone, as an IANA id ("Asia/Kolkata"). */
expect fun systemTimeZoneId(): String
expect fun displayLanguageName(code: String, inTag: String): String
expect fun decimalSeparator(): Char

/** The full name of calendar month [month] (1..12) in the device language, e.g. "August". */
expect fun monthName(month: Int): String

/** [epochMs] as a date and time in the device's language, medium date and short time ("21 Nov 2026, 14:30"). */
expect fun localDateTime(epochMs: Long): String

/**
 * The device's region (two-letter ISO code) as set in the system, not the app's own language choice — "IN" for
 * an Indian phone even with Laya in plain English. Null when the system names none.
 */
expect fun deviceRegion(): String?
