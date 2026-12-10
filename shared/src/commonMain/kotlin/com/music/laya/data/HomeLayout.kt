package com.music.laya.data

import com.music.laya.data.model.HomeShelf

/** Customize Home's keys for Laya's own rows (see [HomeShelf.sectionKey]). */
const val YOUR_PLAYLISTS_SECTION = "laya:your_playlists"
const val SPOTIFY_CHARTS_SECTION = "laya:spotify_charts"
const val SPOTIFY_HOME_SECTION = "laya:spotify_home"

/** Laya's rows in their default order: always listed in Customize Home, whether or not Home has them right now. */
val LAYA_SECTIONS = listOf(YOUR_PLAYLISTS_SECTION, SPOTIFY_CHARTS_SECTION, SPOTIFY_HOME_SECTION)

/** The rows that need a Spotify sign-in: listed but inactive without one. */
val SPOTIFY_SECTIONS = setOf(SPOTIFY_CHARTS_SECTION, SPOTIFY_HOME_SECTION)

/** What Customize Home calls this shelf: its [HomeShelf.sectionKey], else its title. */
val HomeShelf.homeKey: String get() = sectionKey ?: title

/**
 * Home's sections as Customize Home left them (Melo's Customize For You): the hidden ones dropped, the rest in the
 * saved [order]. A section the order has never seen (a new YouTube shelf, or one a continuation brought in) keeps
 * its place in the feed after the ordered ones — the sort is stable, which also keeps the shelves that share a key
 * (Spotify's Home rows) together.
 */
fun List<HomeShelf>.arrangedForHome(order: List<String>, hidden: Set<String>): List<HomeShelf> {
    if (order.isEmpty() && hidden.isEmpty()) return this
    val rank = order.withIndex().associate { (index, key) -> key to index }
    return filterNot { it.homeKey in hidden }.sortedBy { rank[it.homeKey] ?: Int.MAX_VALUE }
}

/**
 * Every section Customize Home lists, in its order: what the feed offers right now, hidden ones too, plus Laya's
 * own rows even when Home doesn't have them (no playlists yet, or Spotify signed out) — they sit where the feed
 * puts them, after its lead shelf.
 */
fun List<HomeShelf>.homeSectionKeys(order: List<String>): List<String> {
    val feed = map { it.homeKey }.distinct()
    val listed = (feed.take(1) + LAYA_SECTIONS + feed.drop(1)).distinct()
    val rank = order.withIndex().associate { (index, key) -> key to index }
    return listed.sortedBy { rank[it] ?: Int.MAX_VALUE }
}

/**
 * The order to save after the sheet moved [shown] (what it lists now) into a new order. Sections it isn't listing
 * today keep their saved place after them, so they come back where they were left.
 */
fun mergedHomeOrder(shown: List<String>, saved: List<String>): List<String> =
    (shown + saved.filterNot { it in shown }).take(MAX_HOME_SECTIONS)

private const val MAX_HOME_SECTIONS = 200
