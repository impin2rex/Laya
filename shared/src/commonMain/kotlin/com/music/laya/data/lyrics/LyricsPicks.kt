package com.music.laya.data.lyrics

import com.music.laya.platform.ioDispatcher
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.Path

/**
 * The provider picked by hand in the player's lyrics drawer, per track, kept across restarts.
 *
 * Every player keys its lyrics on the playing track, so leaving a song (for its music video, or for
 * another track) and coming back used to drop the pick and settle on the automatic choice again.
 * Kept here instead, where each platform's player, the lock screen's own lookup and a download read it.
 *
 * Saved to a small file of its own ([install]), one `videoId<TAB>SOURCE` line per pick, the most recent
 * [MAX_PICKS] only: not in the settings store, which is read whole at launch and goes into backups.
 */
object LyricsPicks {
    private const val MAX_PICKS = 2_000
    private val lock = SynchronizedObject()
    // Oldest pick first (a re-pick moves to the end), so the oldest is the first dropped past the cap.
    private val picks = LinkedHashMap<String, LyricsSource>()
    private val fs = FileSystem.SYSTEM
    private var file: Path? = null
    private var writeRevision = 0L
    private val writes = CoroutineScope(SupervisorJob() + ioDispatcher)

    /** Bumped on every pick, so a lookup running outside the player (the lock screen's) can redo its own. */
    val version = MutableStateFlow(0)

    /** Reads the saved picks from [path] and saves every later one there. */
    fun install(path: Path) {
        synchronized(lock) {
            val saved = runCatching { fs.read(path) { readUtf8() } }.getOrNull().orEmpty()
            writeRevision++
            file = path
            saved.lineSequence().forEach { line ->
                val id = line.substringBefore('\t')
                val source = LyricsSource.entries.firstOrNull { it.name == line.substringAfter('\t', "") }
                if (id.isNotEmpty() && source != null && id !in picks) picks[id] = source
            }
        }
    }

    operator fun get(videoId: String): LyricsSource? = synchronized(lock) { picks[videoId] }

    operator fun set(videoId: String, source: LyricsSource) {
        save(videoId, source, writes)
    }

    internal fun save(videoId: String, source: LyricsSource, scope: CoroutineScope): Job {
        val revision = synchronized(lock) {
            picks.remove(videoId)
            picks[videoId] = source
            while (picks.size > MAX_PICKS) picks.remove(picks.keys.first())
            ++writeRevision
        }
        version.update { it + 1 }
        return scope.launch {
            synchronized(lock) {
                // An earlier queued writer could otherwise replace a freshly reloaded file
                // with a second copy of the last selection.
                if (writeRevision != revision) return@synchronized
                val path = file ?: return@synchronized
                val snapshot = picks.entries.joinToString("\n") { "${it.key}\t${it.value.name}" }
                runCatching {
                    fs.createDirectories(path.parent!!)
                    val tmp = path.parent!! / "${path.name}.tmp"
                    fs.write(tmp) { writeUtf8(snapshot) }
                    fs.atomicMove(tmp, path)
                }
            }
        }
    }
}
