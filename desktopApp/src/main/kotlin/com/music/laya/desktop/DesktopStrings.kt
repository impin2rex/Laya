package com.music.laya.desktop

import com.music.laya.data.LocaleTags
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

private const val KEY_LANGUAGE = "app_language"

internal val DesktopStrings = DesktopStringCatalogue(DesktopPersistence().string(KEY_LANGUAGE))

/**
 * The app's own copy, in whichever language is in force.
 *
 * The catalogues are Android's own, copied in at build time from its `res` values folders,
 * so a translation written once is read by both targets and desktop never drifts into its own
 * wording for a string Android already has.
 *
 * A key with no translation in the chosen language falls back to English rather than showing the
 * key: a half-translated locale should read as mostly-English, not as a debug build.
 */
internal class DesktopStringCatalogue(
    initialLanguage: String,
    private val systemLanguage: String = Locale.getDefault().toLanguageTag(),
) {

    /** The languages there are catalogues for, by IETF tag. */
    val available: List<DesktopLanguage> = listOf(
        DesktopLanguage("", "System default"),
        DesktopLanguage("en", "English"),
        DesktopLanguage("de", "Deutsch"),
        DesktopLanguage("es", "Español"),
        DesktopLanguage("fr", "Français"),
        DesktopLanguage("he", "עברית"),
        DesktopLanguage("hi", "हिन्दी"),
        DesktopLanguage("bn", "বাংলা"),
        DesktopLanguage("id", "Bahasa Indonesia"),
        DesktopLanguage("it", "Italiano"),
        DesktopLanguage("ja", "日本語"),
        DesktopLanguage("ko", "한국어"),
        DesktopLanguage("pl", "Polski"),
        DesktopLanguage("pt", "Português"),
        DesktopLanguage("ru", "Русский"),
        DesktopLanguage("th", "ไทย"),
        DesktopLanguage("tr", "Türkçe"),
        DesktopLanguage("vi", "Tiếng Việt"),
        DesktopLanguage("zh-Hans", "简体中文"),
        DesktopLanguage("zh-Hant", "繁體中文"),
    )

    // Parsing the initial catalogue calls unescape() during construction.
    private val unicodeEscape = Regex("""\\u([0-9a-fA-F]{4})""")
    private val english: Map<String, String> by lazy { catalogue("en") }
    private val _language = MutableStateFlow(initialLanguage)
    private val _resolvedLanguage = MutableStateFlow(resolve(initialLanguage))

    @Volatile
    private var current = catalogue(_resolvedLanguage.value)

    /** The stored choice: a tag, or blank for the system's own language. */
    val language: StateFlow<String> = _language

    /** Which catalogue is actually in use, after the system default is resolved. */
    val resolvedLanguage: StateFlow<String> = _resolvedLanguage

    fun resolvedTag(): String = resolvedLanguage.value

    private fun resolve(chosen: String): String {
        val tag = LocaleTags.normalizeAppTag(chosen.ifBlank { systemLanguage })
        return if (available.any { it.tag == tag }) tag else "en"
    }

    /**
     * One language, both layers.
     *
     * `<tag>.xml` is Android's own catalogue, copied in at build time. `desktop-<tag>.xml` holds
     * the copy only this target has — its window chrome, the source editor, output precision — and
     * is laid over the top, so a desktop key never collides with an Android one.
     *
     * zh-Hant/zh-Hans fall back to legacy "zh" files so old installs keep
     * working while the script-tagged catalogues roll out.
     */
    private fun catalogue(tag: String): Map<String, String> = when (tag) {
        "zh-Hant" ->
            load("zh-Hant").ifEmpty { load("zh") } +
                load("desktop-zh-Hant").ifEmpty { load("desktop-zh") }
        "zh-Hans" ->
            load("zh-Hans").ifEmpty { load("zh") } +
                load("desktop-zh-Hans").ifEmpty { load("desktop-zh") }
        else -> load(tag) + load("desktop-$tag")
    }

    fun setLanguage(tag: String) {
        val resolved = resolve(tag)
        DesktopPersistence().saveString(KEY_LANGUAGE, tag)
        current = catalogue(resolved)
        _resolvedLanguage.value = resolved
        _language.value = tag
    }

    /** The label shown for the stored choice. */
    fun languageLabel(): String =
        available.firstOrNull { it.tag == _language.value }?.label ?: "System default"

    /**
     * The string for [key], or [fallback] when no catalogue has one.
     *
     * The fallback is the English text the call site would otherwise have held literally, so an
     * untranslated key still reads as the sentence it was written as.
     */
    operator fun get(key: String, fallback: String = key): String =
        current[key] ?: english[key] ?: fallback

    /** As [get], with Android's `%1$s`-style positional arguments filled in. */
    fun format(key: String, vararg arguments: Any?, fallback: String = key): String =
        runCatching { String.format(get(key, fallback), *arguments) }.getOrDefault(get(key, fallback))

    /**
     * The `<plurals>` entry [key] for [count], with [count] filled in as `%1$d` (plus any [extra]).
     *
     * Catalogues hold them as `key#quantity`. A language with no entry for the quantity its rule
     * picks falls back to `other`, then to English, then to [fallbackOne]/[fallbackOther].
     */
    fun plural(key: String, count: Int, fallbackOne: String, fallbackOther: String, vararg extra: Any?): String {
        val quantity = pluralQuantity(resolvedTag(), count)
        val text = current["$key#$quantity"] ?: current["$key#other"]
            ?: english["$key#${pluralQuantity("en", count)}"] ?: english["$key#other"]
            ?: if (count == 1) fallbackOne else fallbackOther
        return runCatching { String.format(text, count, *extra) }.getOrDefault(text)
    }

    /** CLDR plural category for [n], for the languages the catalogues cover. */
    internal fun pluralQuantity(tag: String, n: Int): String {
        val lang = tag.substringBefore('-').lowercase()
        val m10 = n % 10
        val m100 = n % 100
        return when (lang) {
            "ja", "ko", "zh", "th", "vi", "id" -> "other"
            "fr" -> if (n == 0 || n == 1) "one" else "other"
            "hi", "bn" -> if (n == 0 || n == 1) "one" else "other"
            "he" -> when (n) { 1 -> "one"; 2 -> "two"; else -> "other" }
            "ru" -> when {
                m10 == 1 && m100 != 11 -> "one"
                m10 in 2..4 && m100 !in 12..14 -> "few"
                else -> "many"
            }
            "pl" -> when {
                n == 1 -> "one"
                m10 in 2..4 && m100 !in 12..14 -> "few"
                else -> "many"
            }
            else -> if (n == 1) "one" else "other"
        }
    }

    private fun load(tag: String): Map<String, String> = runCatching {
        val stream = javaClass.getResourceAsStream("/strings/$tag.xml")
            ?: return@runCatching emptyMap()
        val document = stream.use {
            DocumentBuilderFactory.newInstance()
                .apply { isNamespaceAware = false }
                .newDocumentBuilder()
                .parse(it)
        }
        val nodes = document.getElementsByTagName("string")
        val plurals = document.getElementsByTagName("plurals")
        buildMap {
            for (index in 0 until plurals.length) {
                val node = plurals.item(index)
                val name = node.attributes?.getNamedItem("name")?.nodeValue ?: continue
                val items = node.childNodes
                for (i in 0 until items.length) {
                    val item = items.item(i)
                    val quantity = item.attributes?.getNamedItem("quantity")?.nodeValue ?: continue
                    put("$name#$quantity", unescape(item.textContent.orEmpty()))
                }
            }
            for (index in 0 until nodes.length) {
                val node = nodes.item(index)
                val name = node.attributes?.getNamedItem("name")?.nodeValue ?: continue
                put(name, unescape(node.textContent.orEmpty()))
            }
        }
    }.getOrDefault(emptyMap())

    /**
     * A catalogue value as the UI should read it.
     *
     * Android escapes an apostrophe for its own resource parser, and a `\uXXXX` can survive a
     * round trip out of source into a catalogue — either of which would otherwise be drawn
     * literally, which is how "Don't" once reached the screen as "Don\u2019t".
     */
    internal fun unescape(raw: String): String {
        val decoded = unicodeEscape.replace(raw) { it.groupValues[1].toInt(16).toChar().toString() }
        return decoded.replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n")
    }
}

/** One entry in the language picker. */
data class DesktopLanguage(val tag: String, val label: String)
