package com.music.laya.data

import com.music.laya.platform.normalizeNfd
import com.music.laya.platform.normalizeNfkc

/** Compose combining marks and fold full-width spellings before parsing catalogue metadata. */
fun normalizeMusicText(text: String): String =
    // An acute accent typed for an apostrophe would become a stray combining mark, and ™ the letters "tm".
    normalizeNfkc(text.replace('´', '\'').replace(TRADE_MARKS, "")).lowercase()
        // Emoji presentation selectors are marks too. Once their symbols are stripped, they
        // must not become a shared title or artist key for otherwise unrelated emoji.
        .replace("\uFE0E", "")
        .replace("\uFE0F", "")
        .replace(OPTIONAL_MARKS, "")

private val TRADE_MARKS = Regex("[™℠]")

/**
 * Marks that a word is written with or without: Arabic and Hebrew vowel points, and the Devanagari dot
 * of ज़ and फ़. Vowel signs such as those of माता and मेता are part of the word and stay.
 */
private val OPTIONAL_MARKS = Regex(
    "[\u0591-\u05BD\u05BF\u05C1\u05C2\u05C4\u05C5\u05C7\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06DC\u06DF-\u06E4\u06E7\u06E8\u06EA-\u06ED\u093C]",
)

/**
 * Fold Latin and Greek accents in lowercased search keys only. Greek leaves them off in capitals.
 * Removing every combining mark would also turn Japanese が into か and change names in other scripts.
 */
internal fun foldAccents(text: String): String {
    if (text.all { it.code < 128 }) return text
    val folded = ACCENTS.replace(normalizeNfd(text)) { match ->
        // These stroked letters and the dotless i do not decompose under NFD.
        when (val base = match.value.first()) {
            'đ' -> "d"
            'ħ' -> "h"
            'ı' -> "i"
            'ł' -> "l"
            'ø' -> "o"
            'ŧ' -> "t"
            else -> base.toString()
        }
    }
    // Recompose the other scripts, including Hangul syllables and kana with dakuten.
    return normalizeNfkc(folded)
}

private val ACCENTS = Regex("""[a-zα-ω][\u0300-\u036f]+|[đħıłøŧ]""")
