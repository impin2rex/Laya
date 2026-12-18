package com.music.laya.ui.screens

import com.music.laya.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class PreviewTasteTest {
    private fun song(id: String, artist: String, title: String = id) = Song(id, title, artist, null)
    private fun candidate(song: Song, hits: Int, lane: String = "RADIO", source: PreviewSource = PreviewSource.RADIO) =
        PreviewTaste.Candidate(song, source, lane).also { it.hits = hits }
    private fun ranked(pool: List<PreviewTaste.Candidate>, seed: Int = 1, affinity: (Song) -> Double = { 0.0 }) =
        PreviewTaste.ranked(pool, affinity, { 1.0 / 3 }, Random(seed))
    private fun pace(pool: List<PreviewTaste.Candidate>, take: Int, recent: Set<String> = emptySet(), run: PreviewTaste.Run = PreviewTaste.Run("RADIO"), seed: Int = 1) =
        PreviewTaste.pace(pool, run, recent, take, ranked(pool, seed)).second.map { it.song.videoId }

    @Test
    fun `songs several radios agree on rank first, one per artist, none by artists just shown`() {
        val pool = listOf(
            candidate(song("a1", "A"), 1),
            candidate(song("a2", "A"), 4),
            candidate(song("b1", "B"), 3),
            candidate(song("c1", "C"), 5),
        )
        assertEquals(setOf("a2", "b1"), pace(pool, take = 3, recent = setOf("c")).toSet())
    }

    @Test
    fun `a skipped artist sinks below one the listener stays on`() {
        val pool = listOf(candidate(song("x", "Skipped"), 1), candidate(song("y", "Loved"), 1))
        val taste = mapOf("skipped" to -5.0, "loved" to 5.0)
        repeat(20) { seed ->
            assertEquals("y", ranked(pool, seed) { taste.getValue(PreviewTaste.artistKey(it)) }.first().song.videoId)
        }
    }

    @Test
    fun `uploads of one song share a key, and memory survives a round trip`() {
        assertEquals(
            PreviewTaste.songKey(song("1", "Dua Lipa, DaBaby", "Levitating")),
            PreviewTaste.songKey(song("2", "Dua Lipa feat. X", "Levitating (Official Video) - Remastered")),
        )
        val m = PreviewTaste.Memory(
            listOf("a", "b"), listOf("p"), mapOf("dua lipa" to 2.5, "x" to -1.0),
            mapOf(PreviewSource.NEW to PreviewTaste.SourceStats(shown = 9, held = 4)),
        )
        assertEquals(m, PreviewTaste.decode(PreviewTaste.encode(m)))
    }

    @Test
    fun `a batch keeps to its lane with one detour, and a surprise only where one is due`() {
        val pool = (1..6).map { candidate(song("p$it", "Pop$it"), 6, lane = "pop") } +
            candidate(song("r1", "Rock1"), 1, lane = "rock") +
            candidate(song("n", "New"), 1, lane = "NEW", source = PreviewSource.NEW)
        val plain = pace(pool, take = 6, run = PreviewTaste.Run("pop"))
        assertEquals("r1", plain[2])
        assertEquals(5, plain.count { it.startsWith("p") })
        val surprised = PreviewTaste.pace(pool, PreviewTaste.Run("pop"), emptySet(), 6, ranked(pool), surpriseAt = 4).second.map { it.song.videoId }
        assertEquals("r1", surprised[2])
        assertEquals("n", surprised[4])
        assertEquals(4, surprised.count { it.startsWith("p") })
    }

    @Test
    fun `a surprise is the best placed song of its family, else of any source outside radio`() {
        val pool = listOf(candidate(song("p", "Pop"), 6, lane = "pop")) +
            (0..9).map { PreviewTaste.Candidate(song("g$it", "Global$it"), PreviewSource.CHART, "chart:global", rank = 1 - it / 10.0).also { c -> c.hits = 1 } } +
            PreviewTaste.Candidate(song("m", "Mix"), PreviewSource.MIX, "mix:Discover Mix", rank = 1.0).also { it.hits = 1 }
        fun surprise(family: (PreviewTaste.Candidate) -> Boolean) =
            PreviewTaste.pace(pool, PreviewTaste.Run("pop"), emptySet(), 2, ranked(pool), surpriseAt = 0, family = family).second.first().song.videoId
        assertEquals("g0", surprise { it.source == PreviewSource.CHART })
        assertEquals("m", surprise { it.source == PreviewSource.MIX })
        // No genre in the pool: the best placed of the rest.
        assertEquals(setOf("g0", "m").contains(surprise { it.source == PreviewSource.GENRE }), true)
    }

    @Test
    fun `a lane counts the songs dealt ahead, not only those shown`() {
        assertEquals(false, PreviewTaste.Run("pop", dealt = 5).spent)
        assertEquals(true, PreviewTaste.Run("pop", dealt = 6).spent)
        // Held through, it runs longer.
        assertEquals(false, PreviewTaste.Run("pop", dealt = 8, shown = 4, held = 3).spent)
    }

    @Test
    fun `regional languages are read off the script songs are written in`() {
        val songs = listOf(song("a", "Arijit", "তুমি যে আমার"), song("b", "Diljit", "ਪਟਿਆਲਾ"), song("c", "Arijit", "Tum Hi Ho"), song("d", "x", "तुम ही हो"))
        assertEquals(setOf("bengali", "bangla", "punjabi"), PreviewSources.languagesOf(songs))
    }

    @Test
    fun `a lane is left once tired of or skipped through`() {
        val pool = listOf(candidate(song("p", "Pop"), 9, lane = "pop"), candidate(song("r", "Rock"), 1, lane = "rock"))
        val fresh = PreviewTaste.Run("pop", shown = 3, held = 2)
        assertEquals("pop", PreviewTaste.pace(pool, fresh, emptySet(), 1, ranked(pool)).first)
        assertEquals("rock", PreviewTaste.pace(pool, PreviewTaste.Run("pop", shown = 8, held = 1), emptySet(), 1, ranked(pool)).first)
        assertEquals("rock", PreviewTaste.pace(pool, PreviewTaste.Run("pop", shown = 3, skipped = 2), emptySet(), 1, ranked(pool)).first)
        // Held through, it runs longer.
        assertEquals("pop", PreviewTaste.pace(pool, PreviewTaste.Run("pop", shown = 8, held = 5), emptySet(), 1, ranked(pool)).first)
    }

    @Test
    fun `a lane change explores a genre every other time and away from skips, never back to recent lanes`() {
        val pool = listOf(
            candidate(song("h1", "Hindi1"), 9, lane = "hindi1"),
            candidate(song("h2", "Hindi2"), 5, lane = "hindi2"),
            candidate(song("t", "Tamil"), 1, lane = "genre:Tamil", source = PreviewSource.GENRE),
        )
        val tired = PreviewTaste.Run("pop", shown = 8, held = 1)
        fun lane(run: PreviewTaste.Run, explore: Boolean, recent: List<String> = emptyList()) =
            PreviewTaste.pace(pool, run, emptySet(), 1, ranked(pool), explore, recent).first
        assertEquals("hindi1", lane(tired, explore = false))
        assertEquals("genre:Tamil", lane(tired, explore = true))
        assertEquals("genre:Tamil", lane(PreviewTaste.Run("pop", shown = 3, skipped = 2), explore = false))
        assertEquals("hindi2", lane(tired, explore = false, recent = listOf("hindi1")))
        // A chart explores as a genre does.
        val charts = pool.dropLast(1) + candidate(song("g", "Global"), 1, lane = "chart:Global", source = PreviewSource.CHART)
        assertEquals("chart:Global", PreviewTaste.pace(charts, tired, emptySet(), 1, ranked(charts), explore = true).first)
    }

    @Test
    fun `sources are taken in turns`() {
        assertEquals(listOf(1, 10, 100, 2, 20, 3), PreviewSources.interleave(listOf(1, 2, 3), listOf(10, 20), listOf(100)))
    }

    @Test
    fun `the playlist profile survives its file and seeds from every playlist`() {
        com.music.laya.data.lyrics.LyricsTranslation.cacheDir =
            okio.FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "preview-test-${System.nanoTime()}".also { okio.FileSystem.SYSTEM.createDirectories(okio.FileSystem.SYSTEM_TEMPORARY_DIRECTORY / it) }
        val profile = PreviewSources.Profile(
            builtAt = 42,
            artists = mapOf("arijit singh" to 1.5, "taylor swift" to 0.69),
            known = setOf(1, -2),
            playlists = listOf(listOf(song("a", "Arijit Singh"), song("b", "Arijit Singh")), listOf(song("sp:c", "Taylor Swift", "Song\tTab"))),
        )
        PreviewSources.writeProfile(profile)
        val read = PreviewSources.readProfile()!!
        assertEquals(42L, read.builtAt)
        assertEquals(profile.artists, read.artists)
        assertEquals(profile.known, read.known)
        assertEquals(listOf(listOf("a", "b"), listOf("sp:c")), read.playlists.map { l -> l.map { it.videoId } })
        assertEquals("Song Tab", read.playlists[1][0].title)
        // One of each playlist before a second of any.
        assertEquals(setOf(0, 1), read.seeds().take(2).map { seed -> read.playlists.indexOfFirst { seed in it } }.toSet())
    }
}
