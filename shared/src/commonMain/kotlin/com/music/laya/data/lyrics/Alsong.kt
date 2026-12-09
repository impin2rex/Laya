package com.music.laya.data.lyrics

import com.music.laya.platform.HttpRequest
import com.music.laya.platform.NetHttp
import com.music.laya.platform.ioDispatcher
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Line-synced lyrics from ALSong (알송) — the lyrics database behind Korea's
 * long-running desktop player, and the one place a lot of Korean catalogue has
 * been timed by hand.
 *
 * Two SOAP calls against the same endpoint the desktop client talks to,
 * chained: `GetResembleLyricList2` for candidates by name, then
 * `GetLyricByID2` for the winner. Both carry the client's fixed `encData`
 * blob and nothing else by way of credentials.
 *
 * Plain `http`: the service has never answered on TLS. That is why the
 * platform configs carry a cleartext exception for exactly this one host.
 *
 * ALSong's search hands back names and no lengths, and it is a fuzzy search
 * ("resemble"), so a hit is only taken when its title actually matches and
 * either the artist matches or the recording's length vouches for it. A near
 * miss here is worse than no answer — the sources behind this one would have
 * had the right words.
 */
object Alsong {

    private const val ENDPOINT = "http://lyrics.alsong.co.kr/alsongwebservice/service1.asmx"
    private const val SOAP_AGENT = "gSOAP/2.7"

    /** Candidates worth the cost of downloading; each one is a round trip. */
    private const val MAX_CANDIDATES = 3

    /** A length this close to the playing track's is taken as the same recording. */
    private const val SAME_LENGTH_MS = 10_000L

    /**
     * A length this far off is another cut entirely. Looser than
     * [SAME_LENGTH_MS] on purpose: the figure is whatever the contributor's
     * file said, and it is only used to turn a candidate down when it is
     * clearly wrong.
     */
    private const val DIFFERENT_CUT_MS = 30_000L

    /** The desktop client's fixed token; the service rejects calls without it. */
    private const val ENC_DATA =
        "7c2d15b8f51ac2f3b2a37d7a445c3158455defb8a58d621eb77a3ff8ae4921318e49cefe24e515f7" +
            "9892a4c29c9a3e204358698c1cfe79c151c04f9561e945096ccd1d1c0a8d8f265a2f3fa7995939b2" +
            "1d8f663b246bbc433c7589da7e68047524b80e16f9671b6ea0faaf9d6cde1b7dbcf1b89aa8a1d67a" +
            "8bbc566664342e12"

    /** The service has answered under both spellings over the years; the first is current. */
    private val NAMESPACES = listOf("ALSongWebServer", "ALSongWebService")

    suspend fun lyrics(
        title: String,
        artist: String,
        durationMs: Long,
    ): List<LyricLine>? = withContext(ioDispatcher) {
        if (title.isBlank()) return@withContext null

        // With an artist the search is tighter; without one it reaches the
        // titles the artist's name is spelled differently on (Hangul against
        // Latin, mostly). The second pass is only worth making if the first
        // came up empty-handed.
        val passes = if (artist.isBlank()) listOf("") else listOf(artist, "")
        val tried = HashSet<String>()

        for (searchArtist in passes) {
            val hits = rank(search(title, searchArtist), title, artist)
                .filter { tried.add(it.candidate.id) }
            for (hit in hits) {
                val detail = detail(hit.candidate.id) ?: continue
                if (!plausible(hit, detail.playtimeMs, artist, durationMs)) continue
                parse(detail.lyric)?.let { return@withContext it }
            }
        }
        null
    }

    private fun search(title: String, artist: String): List<Candidate> {
        val xml = soap(
            "GetResembleLyricList2",
            listOf("title" to title, "artist" to artist, "pageNo" to "1"),
        ) ?: return emptyList()
        return parseCandidates(xml)
    }

    private fun detail(id: String): Detail? {
        val xml = soap("GetLyricByID2", listOf("lyricID" to id)) ?: return null
        return parseDetail(xml)
    }

    /** One SOAP call; the body of the first answer that is not a fault. */
    private fun soap(action: String, params: List<Pair<String, String>>): String? {
        for (namespace in NAMESPACES) {
            val response = runCatching {
                NetHttp.execute(
                    HttpRequest(
                        url = ENDPOINT,
                        method = "POST",
                        headers = mapOf(
                            "User-Agent" to SOAP_AGENT,
                            "SOAPAction" to "$namespace/$action",
                        ),
                        body = envelope(action, namespace, params).encodeToByteArray(),
                        contentType = "text/xml; charset=utf-8",
                        callTimeoutMs = 6_000,
                        connectTimeoutMs = 3_000,
                    ),
                )
            }.getOrNull() ?: continue
            if (!response.isSuccessful) continue
            val xml = response.text()
            if (xml.contains("<soap:Fault", ignoreCase = true)) continue
            return xml
        }
        return null
    }

    // ---- request -----------------------------------------------------------

    internal fun envelope(action: String, namespace: String, params: List<Pair<String, String>>): String =
        buildString {
            append("""<?xml version="1.0" encoding="utf-8"?>""")
            append(
                """<soap:Envelope xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" """ +
                    """xmlns:xsd="http://www.w3.org/2001/XMLSchema" """ +
                    """xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">""",
            )
            append("<soap:Body>")
            append("""<$action xmlns="$namespace">""")
            append("<encData>$ENC_DATA</encData>")
            params.forEach { (name, value) -> append("<$name>${cdata(value)}</$name>") }
            append("</$action>")
            append("</soap:Body></soap:Envelope>")
        }

    /** Titles are free text in any script; CDATA carries them through untouched. */
    private fun cdata(value: String): String =
        "<![CDATA[" + value.replace("]]>", "]]]]><![CDATA[>") + "]]>"

    // ---- response ----------------------------------------------------------

    internal class Candidate(val id: String, val title: String, val artist: String)

    internal class Detail(val lyric: String, val playtimeMs: Long)

    internal class Ranked(val candidate: Candidate, val titleScore: Int, val artistScore: Int) {
        val total get() = titleScore + artistScore
    }

    internal fun parseCandidates(xml: String): List<Candidate> =
        ENTRY.findAll(xml).mapNotNull { entry ->
            val block = entry.groupValues[1]
            val id = tag(block, "lyricID")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            Candidate(id, tag(block, "title").orEmpty(), tag(block, "artist").orEmpty())
        }.toList()

    internal fun parseDetail(xml: String): Detail? {
        val lyric = tag(xml, "lyric")?.takeIf { it.isNotBlank() } ?: return null
        val seconds = tag(xml, "playtime")?.trim()?.toLongOrNull() ?: 0L
        return Detail(lyric, seconds * 1000)
    }

    /**
     * Candidates whose title actually matches, best first, capped at
     * [MAX_CANDIDATES]. Title weighs more than artist, and breaks a tie in the
     * total; whether a title-only hit is believed is [plausible]'s call, not
     * the ranking's.
     */
    internal fun rank(candidates: List<Candidate>, title: String, artist: String): List<Ranked> =
        candidates
            .map { Ranked(it, closeness(it.title, title, 50, 20), closeness(it.artist, artist, 30, 10)) }
            .filter { it.titleScore > 0 }
            .sortedWith(compareByDescending<Ranked> { it.total }.thenByDescending { it.titleScore })
            .take(MAX_CANDIDATES)

    private fun closeness(found: String, wanted: String, exact: Int, partial: Int): Int {
        val a = found.comparable()
        val b = wanted.comparable()
        return when {
            a.isEmpty() || b.isEmpty() -> 0
            a == b -> exact
            a.contains(b) || b.contains(a) -> partial
            else -> 0
        }
    }

    /** Case, spacing and punctuation are noise; every script's letters and digits are not. */
    private fun String.comparable(): String = filter { it.isLetterOrDigit() }.lowercase()

    /**
     * Whether a ranked hit can be believed. Its length, when ALSong has one,
     * can only argue against it ([DIFFERENT_CUT_MS]) or — where the artist
     * didn't match — for it ([SAME_LENGTH_MS]).
     */
    internal fun plausible(hit: Ranked, playtimeMs: Long, artist: String, durationMs: Long): Boolean {
        val known = playtimeMs > 0 && durationMs > 0
        val gap = if (known) abs(playtimeMs - durationMs) else 0L
        if (known && gap > DIFFERENT_CUT_MS) return false
        return artist.isBlank() || hit.artistScore > 0 || (known && gap <= SAME_LENGTH_MS)
    }

    // ---- lyrics ------------------------------------------------------------

    internal fun parse(raw: String): List<LyricLine>? =
        LrcLib.parseLrc(toLrc(raw)).takeIf { lines -> lines.count { !it.isGap } >= 2 }

    /**
     * ALSong's lyric field as plain LRC: one stamped line per stamp.
     *
     * Lines come joined with `<br>` rather than a newline, and a repeated
     * line (a chorus) is written once under several stamps —
     * `[01:10.00][02:45.00]words` — which [LrcLib.parseLrc] would read as the
     * first only. Both are undone here.
     *
     * Contributors also sign their work, and the signature rides in as a
     * stamped line at either end ("cyworld.com/…", an e-mail address). Only
     * the first and last few lines are checked, and only for something that
     * looks like an address, so a sung line is never mistaken for one.
     */
    internal fun toLrc(raw: String): String {
        val entries = raw.replace(BREAK, "\n").replace("\r", "").lineSequence().mapNotNull { line ->
            val stamps = LEADING_STAMPS.find(line) ?: return@mapNotNull null
            STAMP.findAll(stamps.value).map { it.value }.toList() to line.substring(stamps.range.last + 1).trim()
        }.toList()

        val kept = entries.filterIndexed { index, (_, text) ->
            val atEdge = index < SIGNATURE_WINDOW || index >= entries.size - SIGNATURE_WINDOW
            !(atEdge && ADDRESS.containsMatchIn(text))
        }
        return buildString {
            kept.forEach { (stamps, text) -> stamps.forEach { appendLine("$it$text") } }
        }
    }

    private const val SIGNATURE_WINDOW = 3

    private val ENTRY = Regex("""<ST_SEARCHLYRIC_LIST[^>]*>(.*?)</ST_SEARCHLYRIC_LIST>""", RegexOption.DOT_MATCHES_ALL)
    private val BREAK = Regex("""<br\s*/?>|&lt;br\s*/?&gt;""", RegexOption.IGNORE_CASE)
    private val STAMP = Regex("""\[\d{1,3}:\d{2}[.:]\d{2,3}]""")
    private val LEADING_STAMPS = Regex("""^\s*(?:\[\d{1,3}:\d{2}[.:]\d{2,3}])+""")
    private val ADDRESS = Regex(
        """https?://|www\.|[\w.+-]+@[\w-]+\.[\w.]+|\.(?:com|net|org|co\.kr|kr)\b""",
        RegexOption.IGNORE_CASE,
    )

    // ---- XML ---------------------------------------------------------------

    /**
     * The text of the first `<name>` element in [xml], unescaped. A regex is
     * enough: the replies are flat, namespace-prefix-free and machine-written,
     * and there is no XML parser in common code to reach for.
     */
    internal fun tag(xml: String, name: String): String? =
        Regex("""<$name(?:\s[^>/]*)?>(.*?)</$name>""", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.let(::unescape)

    internal fun unescape(raw: String): String {
        val wrapped = CDATA.matchEntire(raw.trim())
        if (wrapped != null) return wrapped.groupValues[1]
        return ENTITY.replace(raw) { match ->
            when (val entity = match.groupValues[1]) {
                "lt" -> "<"
                "gt" -> ">"
                "amp" -> "&"
                "quot" -> "\""
                "apos" -> "'"
                else -> {
                    val code = when {
                        entity.startsWith("#x") || entity.startsWith("#X") -> entity.substring(2).toIntOrNull(16)
                        entity.startsWith("#") -> entity.substring(1).toIntOrNull()
                        else -> null
                    }
                    code?.let(::codePointString) ?: match.value
                }
            }
        }
    }

    private fun codePointString(codePoint: Int): String? = when (codePoint) {
        in 0..0xFFFF -> codePoint.toChar().toString()
        in 0x10000..0x10FFFF -> {
            val offset = codePoint - 0x10000
            charArrayOf((0xD800 + (offset shr 10)).toChar(), (0xDC00 + (offset and 0x3FF)).toChar()).concatToString()
        }
        else -> null
    }

    private val CDATA = Regex("""<!\[CDATA\[(.*)]]>""", RegexOption.DOT_MATCHES_ALL)
    private val ENTITY = Regex("""&(#[xX]?[0-9a-fA-F]+|[a-zA-Z]+);""")
}
