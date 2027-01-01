package com.music.laya.playback

import com.music.laya.platform.ioDispatcher
import com.music.laya.platform.ktorClient
import com.music.laya.playback.smart.AnalysisLog
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlin.concurrent.Volatile
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okio.FileSystem
import okio.HashingSink
import okio.IOException
import okio.Path
import okio.buffer
import okio.use

/**
 * The Automix and karaoke models, fetched on request instead of riding in every
 * build: together they were a third of a phone download, for features most
 * installs never turn on.
 *
 * A feature's models are fetched when it is switched on (or from its row in
 * settings) into [install]'s folder: the same place earlier builds unpacked
 * their bundled copies to, so an update keeps those and downloads nothing.
 * Nothing is fetched behind the user's back, and nothing is retried on its own
 * after a failure. Until a model is here its feature does what it does when a
 * model cannot be read: Automix falls back to plain crossfades, karaoke stays off.
 */
object ModelDownloads {

    class Model(val fileName: String, val bytes: Long, val sha256: String)

    val BEAT = Model("beat_this_int8.onnx", 4_533_252, "fe7bbf705a5a137b164e1c693822bb8812b1ae9b9da6808de80f10293be582fe")
    val VOCALS = Model("vocals_umxhq_int8.onnx", 9_054_206, "a2be987b55a29bc149d3a6ae99b08175d81f85ee292a8ea21f96c3a473bc94cb")
    val KARAOKE = Model("UVR_MDXNET_9482.onnx", 29_704_436, "f4f365207c56deb115bceedff3ad8fe98a751c745f9e370cecec6226b8b47184")

    /**
     * Where the files are, tried in order. Both are pinned (the Hugging Face repo's `v1`
     * tag, the `models-v1` GitHub release) and never edited in place: an installed app
     * only knows the URLs it was built with, and keeps a file only if it matches the size
     * and hash above. New weights need new tags and a new app version.
     *
     * Hugging Face first: GitHub's release-asset host can crawl in some regions (26 KB/s
     * against Hugging Face's 5 MB/s, measured from India), which is twenty minutes for
     * the karaoke model.
     */
    internal var sources = listOf(
        "https://huggingface.co/impin2rex/laya-models/resolve/v1/",
        "https://github.com/impin2rex/Laya/releases/download/models-v1/",
    )

    sealed interface State {
        data object Missing : State
        data class Downloading(val fraction: Float) : State
        data object Ready : State
        data object Failed : State
    }

    /** One feature's models: one download, one delete, one line in settings. */
    class Pack internal constructor(val models: List<Model>) {
        internal val state = MutableStateFlow<State>(State.Missing)
        val status: StateFlow<State> get() = state
        val bytes: Long get() = models.sumOf { it.bytes }
        val megabytes: Int get() = ((bytes + 500_000) / 1_000_000).toInt()
        internal var job: Job? = null
    }

    /** Desktop measures no vocals, so its Automix pack is the beat model alone; see [install]. */
    var automix = Pack(listOf(BEAT, VOCALS))
        private set
    val karaoke = Pack(listOf(KARAOKE))

    private val lock = SynchronizedObject()
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val client by lazy { ktorClient {} }

    @Volatile
    private var directory: Path? = null

    /**
     * Once at launch: where the models live, which ones this platform's Automix uses,
     * and its Automix switch. Switching Automix or karaoke on fetches what is missing.
     */
    fun install(directory: Path, automixModels: List<Model>, automixOn: Flow<Boolean>) {
        synchronized(lock) {
            if (this.directory != null) return
            this.directory = directory
            automix = Pack(automixModels)
        }
        FileSystem.SYSTEM.createDirectories(directory)
        refresh(automix)
        refresh(karaoke)
        scope.launch { automixOn.collect { if (it) download(automix) } }
        scope.launch { Karaoke.enabled.collect { if (it) download(karaoke) } }
    }

    /** Where [model] is, or null while it has not been downloaded. Any thread. */
    fun path(model: Model): String? = fileFor(model)?.takeIf { isPresent(model) }?.toString()

    fun ready(pack: Pack): Boolean = pack.state.value == State.Ready

    /** Fetch whatever [pack] is missing. Does nothing while one is running or all is here. */
    fun download(pack: Pack) {
        synchronized(lock) {
            if (directory == null || pack.job?.isActive == true) return
            if (refresh(pack)) return
            pack.job = scope.launch { fetchMissing(pack) }
        }
    }

    /**
     * Frees [pack]'s space. The caller turns Automix off (karaoke is turned off
     * here), or switching it on would fetch it straight back — which is the way
     * to get it again.
     */
    fun delete(pack: Pack) {
        if (pack === karaoke) Karaoke.setEnabled(false)
        synchronized(lock) {
            // Ready is published after the final file move. The producer coroutine can
            // still be returning when a listener immediately asks to reclaim the space.
            if (pack.job?.isActive == true && !ready(pack)) return
            for (model in pack.models) {
                fileFor(model)?.let {
                    runCatching { FileSystem.SYSTEM.delete(it) }
                    runCatching { FileSystem.SYSTEM.delete(partFor(it)) }
                }
            }
            refresh(pack)
        }
    }

    /** Settles [pack]'s state from the disk; true when it is all here. */
    private fun refresh(pack: Pack): Boolean {
        val ready = pack.models.all(::isPresent)
        pack.state.value = if (ready) State.Ready else State.Missing
        return ready
    }

    private fun fileFor(model: Model): Path? = directory?.resolve(model.fileName)

    private fun partFor(file: Path): Path = file.parent!!.resolve("${file.name}.part")

    /**
     * A file of exactly the published size is the model: every copy written here was
     * hash-checked before it was moved into place, and the copies older builds unpacked
     * from the app are the same bytes. A copy cut short is the wrong size.
     */
    private fun isPresent(model: Model): Boolean =
        fileFor(model)?.let { FileSystem.SYSTEM.metadataOrNull(it)?.size } == model.bytes

    private suspend fun fetchMissing(pack: Pack) {
        val missing = pack.models.filterNot(::isPresent)
        val total = missing.sumOf { it.bytes }.toFloat()
        var done = 0L
        pack.state.value = State.Downloading(0f)
        try {
            for (model in missing) {
                fetch(model) { read -> pack.state.value = State.Downloading(((done + read) / total).coerceIn(0f, 1f)) }
                done += model.bytes
            }
            refresh(pack)
            // Karaoke switched on while this ran is waiting on the model.
            if (pack === karaoke) com.music.laya.playback.karaoke.KaraokeStems.wake()
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            AnalysisLog.warn("Model download failed", error)
            pack.state.value = State.Failed
            // Karaoke switched on with no model would wait forever; let the switch say it didn't work.
            if (pack === karaoke) Karaoke.setEnabled(false)
        }
    }

    private suspend fun fetch(model: Model, progress: (Long) -> Unit) {
        var error: Throwable? = null
        for (source in sources) {
            try {
                return fetch(model, source, progress)
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                AnalysisLog.warn("${model.fileName} from $source failed", e)
                progress(0)
                error = e
            }
        }
        throw error ?: IOException("No source for ${model.fileName}")
    }

    private suspend fun fetch(model: Model, source: String, progress: (Long) -> Unit) {
        val target = fileFor(model) ?: return
        val part = partFor(target)
        var read = 0L
        val hash = client.prepareGet(source + model.fileName).execute { response ->
            if (!response.status.isSuccess()) throw IOException("HTTP ${response.status.value} for ${model.fileName}")
            val channel = response.bodyAsChannel()
            val hashing = HashingSink.sha256(FileSystem.SYSTEM.sink(part))
            hashing.buffer().use { out ->
                val buffer = ByteArray(64 * 1024)
                var reported = 0L
                while (true) {
                    val n = channel.readAvailable(buffer, 0, buffer.size)
                    if (n < 0) break
                    if (n == 0) continue
                    out.write(buffer, 0, n)
                    read += n
                    if (read > model.bytes) throw IOException("${model.fileName} is larger than expected")
                    if (read - reported >= 256 * 1024) {
                        reported = read
                        progress(read)
                    }
                }
            }
            hashing.hash.hex()
        }
        if (read != model.bytes || hash != model.sha256) {
            runCatching { FileSystem.SYSTEM.delete(part) }
            throw IOException("${model.fileName} failed verification ($read bytes, sha256 $hash)")
        }
        FileSystem.SYSTEM.atomicMove(part, target)
        progress(model.bytes)
    }
}
