package com.music.laya.data.spotify

import com.music.laya.data.SPOTIFY_CHARTS_SECTION
import com.music.laya.data.SPOTIFY_HOME_SECTION
import com.music.laya.data.YOUR_PLAYLISTS_SECTION
import com.music.laya.data.YtMusicRepository
import com.music.laya.data.canvas.deviceCountry
import com.music.laya.data.home.HomeFreshness
import com.music.laya.data.model.HomeShelf
import com.music.laya.data.model.ShelfItem
import com.music.laya.platform.ioDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.music.laya.platform.deviceRegion
import com.music.laya.platform.systemTimeZoneId
import kotlin.random.Random

/**
 * Home's Spotify rows, there only while Spotify is signed in: the Top 50 charts (Global and the device's country)
 * and Spotify's own Home for the account. Signed out they are empty, so Home and Customize Home don't offer them.
 * Each platform's Home draws them through [withLayaSections].
 */
object SpotifyHomeFeed {
    private val _charts = MutableStateFlow<List<ShelfItem>>(emptyList())
    val charts: StateFlow<List<ShelfItem>> = _charts.asStateFlow()

    private val _sections = MutableStateFlow<List<HomeShelf>>(emptyList())
    val sections: StateFlow<List<HomeShelf>> = _sections.asStateFlow()

    private val freshness = HomeFreshness(maxAgeMs = 30 * 60_000L)
    private val lock = Mutex()

    /**
     * Signed in ([connected]): the charts and Spotify's Home, when half an hour or a night has passed since the last
     * time, or at once with [force] (Home's pull to refresh). Signed out: both cleared. Never throws.
     */
    suspend fun refresh(connected: Boolean, force: Boolean = false) = withContext(ioDispatcher) {
        lock.withLock { load(connected, force) }
    }

    private suspend fun load(connected: Boolean, force: Boolean) {
        if (!connected) {
            _charts.value = emptyList()
            _sections.value = emptyList()
            freshness.expire()
            return
        }
        if (!force && !freshness.due()) return
        // The account's region once its profile is in (it's read alongside sign-in), then the device's.
        val account = withTimeoutOrNull(8_000) { SpotifyAccount.profile.first { it != null } }?.country
        val ids = SpotifyCharts.ids(account)
        // Today's covers: a chart's changes daily.
        _charts.value = loadCharts(ids)
        // A failed load leaves what was there, and is tried again the next time Home asks.
        loadHome()?.let {
            _sections.value = it.varied(Random.Default)
            freshness.loaded()
        }
    }

    private suspend fun loadCharts(ids: List<String>): List<ShelfItem> = ids.map { id ->
        // The chart's own title ("Top 50 - India") and today's cover, read with the account's token.
        val (name, cover) = runCatching { SpotifyLibrary.header(id) }.getOrDefault(null to null)
        ShelfItem(
            title = name ?: if (id == SpotifyCharts.GLOBAL) "Top 50 - Global" else "Top 50",
            subtitle = "Spotify",
            thumbnailUrl = cover,
            videoId = null,
            browseId = SPOTIFY_PAGE_PREFIX + id,
        )
    }

    private suspend fun loadHome(): List<HomeShelf>? {
        // The device's own zone: Spotify's Home deals by the time of day there (morning mixes, evening ones).
        val sections = runCatching { SpotifyLibrary.home(systemTimeZoneId()) }
            .onFailure { println("Laya: Spotify home failed: ${it.message}") }
            .getOrNull() ?: return null
        return sections.map { (title, playlists) ->
            HomeShelf(
                title = title,
                subtitle = "Spotify",
                items = playlists.map { it.asShelfItem() },
                sourceBadges = true,
                sectionKey = SPOTIFY_HOME_SECTION,
            )
        }
    }

    private fun SpotifyPlaylist.asShelfItem() = ShelfItem(
        title = name,
        subtitle = owner ?: "Spotify",
        thumbnailUrl = imageUrl,
        videoId = null,
        browseId = SPOTIFY_PAGE_PREFIX + id,
    )
}

private const val MAX_SPOTIFY_ROWS = 6

/**
 * Spotify's Home dealt differently each load: it sends much the same rows in the same order for days. The row with
 * the Daily Mixes keeps its place and order; the others, and the cards in them, are shuffled, so the rows past the
 * [MAX_SPOTIFY_ROWS] Home has room for get their turn.
 */
internal fun List<HomeShelf>.varied(random: Random): List<HomeShelf> {
    val (mixes, others) = partition { row -> row.items.any { it.title.startsWith("Daily Mix") } }
    return (mixes + others.shuffled(random).map { it.copy(items = it.items.shuffled(random)) }).take(MAX_SPOTIFY_ROWS)
}

/**
 * Laya's own Home sections, slotted in after the feed's lead shelf so Customize Home lists them with YouTube's:
 * every playlist of the account's (YouTube's, Laya's and Spotify's, each badged), Spotify's charts, and Spotify's
 * Home when signed in there. Titles come from the caller, in the app's language.
 */
fun List<HomeShelf>.withLayaSections(
    libraryPlaylists: List<ShelfItem>,
    spotifyPlaylists: List<SpotifyPlaylist>,
    charts: List<ShelfItem>,
    spotifyHome: List<HomeShelf>,
    yourPlaylistsTitle: String,
    chartsTitle: String,
): List<HomeShelf> {
    val mine = libraryPlaylists + spotifyPlaylists.map {
        ShelfItem(title = it.name, subtitle = it.owner ?: "Spotify", thumbnailUrl = it.imageUrl, videoId = null, browseId = SPOTIFY_PAGE_PREFIX + it.id)
    }
    val extras = buildList {
        if (mine.isNotEmpty()) add(HomeShelf(yourPlaylistsTitle, mine, sourceBadges = true, sectionKey = YOUR_PLAYLISTS_SECTION))
        if (charts.isNotEmpty()) {
            add(HomeShelf(chartsTitle, charts, subtitle = "Spotify", sourceBadges = true, sectionKey = SPOTIFY_CHARTS_SECTION))
        }
        addAll(spotifyHome)
    }
    if (extras.isEmpty()) return this
    return take(1) + extras + drop(1)
}

/** The library's Playlists shelf, the one [withLayaSections] takes the account's playlists from. */
fun List<HomeShelf>.libraryPlaylists(): List<ShelfItem> =
    firstOrNull { it.title == YtMusicRepository.PLAYLISTS_SHELF }?.items.orEmpty()

/** Spotify's Top 50 playlists: the Global chart and each country's, by ISO country code. */
object SpotifyCharts {
    const val GLOBAL = "37i9dQZEVXbMDoHDwVN2tF"

    fun topFifty(country: String?): String? = country?.uppercase()?.let(TOP_50::get)

    /**
     * The charts Home shows and Preview draws on: Global, then the Top 50 of [account]'s country, the device's
     * region and the device's country, each once. A country with no Top 50 gets Global only.
     */
    fun ids(account: String?): List<String> =
        (listOf(GLOBAL) + listOfNotNull(account, deviceRegion(), deviceCountry()).mapNotNull(::topFifty)).distinct()

    // From public lists of Spotify's chart playlists (collected 2020–2023); a country missing here gets Global only.
    private val TOP_50 = mapOf(
        "AE" to "37i9dQZEVXbM4UZuIrvHvA", "AR" to "37i9dQZEVXbMMy2roB9myp", "AT" to "37i9dQZEVXbKNHh6NIXu36",
        "AU" to "37i9dQZEVXbJPcfkRz0wJ0", "BE" to "37i9dQZEVXbJNSeeHswcKB", "BG" to "37i9dQZEVXbNfM2w2mq1B8",
        "BO" to "37i9dQZEVXbJqfMFK4d691", "BR" to "37i9dQZEVXbMXbN3EUUhlg", "BY" to "37i9dQZEVXbIYfjSLbWr4V",
        "CA" to "37i9dQZEVXbKj23U1GF4IR", "CH" to "37i9dQZEVXbJiyhoAPEfMK", "CL" to "37i9dQZEVXbL0GavIqMTeb",
        "CO" to "37i9dQZEVXbOa2lmxNORXQ", "CR" to "37i9dQZEVXbMZAjGMynsQX", "CZ" to "37i9dQZEVXbIP3c3fqVrJY",
        "DE" to "37i9dQZEVXbJiZcmkrIHGU", "DK" to "37i9dQZEVXbL3J0k32lWnN", "DO" to "37i9dQZEVXbKAbrMR8uuf7",
        "EC" to "37i9dQZEVXbJlM6nvL1nD1", "EE" to "37i9dQZEVXbLesry2Qw2xS", "EG" to "37i9dQZEVXbLn7RQmT5Xv2",
        "ES" to "37i9dQZEVXbNFJfN1Vw8d9", "FI" to "37i9dQZEVXbMxcczTSoGwZ", "FR" to "37i9dQZEVXbIPWwFssbupI",
        "GB" to "37i9dQZEVXbLnolsZ8PSNw", "GR" to "37i9dQZEVXbJqdarpmTJDL", "GT" to "37i9dQZEVXbLy5tBFyQvd4",
        "HK" to "37i9dQZEVXbLwpL8TjsxOG", "HN" to "37i9dQZEVXbJp9wcIM9Eo5", "HU" to "37i9dQZEVXbNHwMxAkvmF8",
        "ID" to "37i9dQZEVXbObFQZ3JLcXt", "IE" to "37i9dQZEVXbKM896FDX8L1", "IL" to "37i9dQZEVXbJ6IpvItkve3",
        "IN" to "37i9dQZEVXbLZ52XmnySJg", "IS" to "37i9dQZEVXbKMzVsSGQ49S", "IT" to "37i9dQZEVXbIQnj7RRhdSX",
        "JP" to "37i9dQZEVXbKXQ4mDTEBXq", "KR" to "37i9dQZEVXbNxXF4SkHj9F", "KZ" to "37i9dQZEVXbM472oKPNKzS",
        "LT" to "37i9dQZEVXbMx56Rdq5lwc", "LU" to "37i9dQZEVXbKGcyg6TFGx6", "LV" to "37i9dQZEVXbJWuzDrTxbKS",
        "MA" to "37i9dQZEVXbJU9eQpX8gPT", "MX" to "37i9dQZEVXbO3qyFxbkOE1", "MY" to "37i9dQZEVXbJlfUljuZExa",
        "NG" to "37i9dQZEVXbKY7jLzlJ11V", "NI" to "37i9dQZEVXbISk8kxnzfCq", "NL" to "37i9dQZEVXbKCF6dqVpDkS",
        "NO" to "37i9dQZEVXbJvfa0Yxg7E7", "NZ" to "37i9dQZEVXbM8SIrkERIYl", "PA" to "37i9dQZEVXbKypXHVwk1f0",
        "PE" to "37i9dQZEVXbJfdy5b0KP7W", "PH" to "37i9dQZEVXbNBz9cRCSFkY", "PK" to "37i9dQZEVXbJkgIdfsJyTw",
        "PL" to "37i9dQZEVXbN6itCcaL3Tt", "PT" to "37i9dQZEVXbKyJS56d1pgi", "PY" to "37i9dQZEVXbNOUPGj7tW6T",
        "RO" to "37i9dQZEVXbNZbJ6TZelCq", "RU" to "37i9dQZEVXbL8l7ra5vVdB", "SA" to "37i9dQZEVXbLrQBcXqUtaC",
        "SE" to "37i9dQZEVXbLoATJ81JYXz", "SG" to "37i9dQZEVXbK4gjvS1FjPY", "SK" to "37i9dQZEVXbKIVTPX9a2Sb",
        "SV" to "37i9dQZEVXbLxoIml4MYkT", "TH" to "37i9dQZEVXbMnz8KIWsvf9", "TR" to "37i9dQZEVXbIVYVBNw9D5K",
        "TW" to "37i9dQZEVXbMnZEatlMSiu", "UA" to "37i9dQZEVXbKkidEfWYRuD", "US" to "37i9dQZEVXbLRQDuF5jeBp",
        "UY" to "37i9dQZEVXbMJJi3wgRbAy", "VE" to "37i9dQZEVXbNLrliB10ZnX", "VN" to "37i9dQZEVXbLdGSmz6xilI",
        "ZA" to "37i9dQZEVXbMH2jvi6jvjk",
    )
}
