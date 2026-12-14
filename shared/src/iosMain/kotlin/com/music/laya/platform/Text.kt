@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.music.laya.platform

import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.localTimeZone
import platform.Foundation.NSLocaleIdentifier
import platform.Foundation.currentLocale
import platform.Foundation.decimalSeparator
import platform.Foundation.decomposedStringWithCanonicalMapping
import platform.Foundation.languageCode
import platform.Foundation.precomposedStringWithCompatibilityMapping
import platform.Foundation.preferredLanguages

@Suppress("CAST_NEVER_SUCCEEDS")
actual fun normalizeNfd(text: String): String = (text as platform.Foundation.NSString).decomposedStringWithCanonicalMapping

@Suppress("CAST_NEVER_SUCCEEDS")
actual fun normalizeNfkc(text: String): String = (text as platform.Foundation.NSString).precomposedStringWithCompatibilityMapping

actual fun languageOf(tag: String): String = NSLocale(localeIdentifier = tag).languageCode

actual fun systemLanguageTag(): String = (NSLocale.preferredLanguages.firstOrNull() as? String) ?: "en"
actual fun systemTimeZoneId(): String = NSTimeZone.localTimeZone.name

actual fun displayLanguageName(code: String, inTag: String): String =
    NSLocale(localeIdentifier = inTag).displayNameForKey(NSLocaleIdentifier, code) ?: code

actual fun decimalSeparator(): Char = NSLocale.currentLocale.decimalSeparator.firstOrNull() ?: '.'

actual fun monthName(month: Int): String =
    (platform.Foundation.NSDateFormatter().monthSymbols.getOrNull(month - 1) as? String) ?: month.toString()

actual fun localDateTime(epochMs: Long): String = platform.Foundation.NSDateFormatter().apply {
    dateStyle = platform.Foundation.NSDateFormatterMediumStyle
    timeStyle = platform.Foundation.NSDateFormatterShortStyle
}.stringFromDate(platform.Foundation.NSDate(timeIntervalSinceReferenceDate = epochMs / 1000.0 - 978_307_200.0))

actual fun deviceRegion(): String? =
    (NSLocale.currentLocale.objectForKey(platform.Foundation.NSLocaleCountryCode) as? String)
        ?.takeIf { it.length == 2 }?.uppercase()
