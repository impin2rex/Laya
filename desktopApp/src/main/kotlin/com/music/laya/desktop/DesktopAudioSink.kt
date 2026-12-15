package com.music.laya.desktop

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine

/** The speakers, and the negotiation to reach them. */
internal class DesktopAudioSink {

    private var line: SourceDataLine? = null

    /** True while the Windows shared-mode sink owns the output instead of Java Sound. */
    private var windowsOutput = false

    private var windowsBufferBytes = 0

    /** The selection for which [line] was opened, including the blank system-default choice. */
    private var openedForSelection: String? = null

    /** Reused conversion buffer; only the playback thread touches it. */
    private var staging = ByteArray(0)

    /** Kept short: enough to distinguish real samples from a pipeline producing silence. */
    private var diagnosticBlocks = 0

    /** The format the mixer accepted, valid once [open] has succeeded. */
    var format: DesktopPcmFormat = DesktopPcmFormat(44_100, 2, 2)
        private set

    /** Playback gain, applied to the samples rather than to a mixer control. */
    @Volatile
    var gain: Float = 1f

    val isOpen: Boolean get() = windowsOutput || line != null

    /** Whether the live line already belongs to the choice currently shown in the player. */
    fun isUsingSelection(id: String): Boolean = isOpen && openedForSelection == id

    /** What the samples go through to reach the device, for the pipeline readout. */
    var outputApi: String = "javax.sound"
        private set

    /**
     * True while nothing between here and the DAC converts the samples: WASAPI exclusive on
     * Windows, or a macOS device switched to the track's rate.
     */
    val isExclusive: Boolean get() = outputApi == EXCLUSIVE || outputApi == MAC_RATE_MATCHED

    /**
     * Opens the best line the mixer will give for [requested]. [exclusive] asks Windows for
     * exclusive mode, and macOS to switch the device to the track's rate; anything that refuses
     * plays through the system mixer instead.
     */
    fun open(requested: DesktopPcmFormat, exclusive: Boolean = false): Result<DesktopPcmFormat> = runCatching {
        val selectedDevice = DesktopAudioDevices.selected.value
        if (DesktopPlatform.isWindows) {
            val native = DesktopWindowsAudio.open(selectedDevice, requested, exclusive)
            if (native.isSuccess) {
                val actual = DesktopWindowsAudio.outputFormat()
                val opened = if (actual?.exclusive == true) {
                    requested.copy(bytesPerSample = actual.bytesPerSample, isFloat = false)
                } else {
                    requested
                }
                if (exclusive && actual?.exclusive != true) {
                    DesktopTrackLog.log("WASAPI exclusive refused; playing shared: ${DesktopWindowsAudio.lastError()}")
                }
                val previous = line
                line = null
                windowsOutput = true
                windowsBufferBytes = native.getOrThrow()
                // Read live from the native side instead: it moves the stream itself when the
                // Windows default changes or a chosen device is unplugged.
                openedOn = null
                openedForSelection = selectedDevice
                format = opened
                outputApi = if (actual?.exclusive == true) EXCLUSIVE else "WASAPI shared"
                diagnosticBlocks = 0
                closeLine(previous)
                DesktopTrackLog.log(
                    "audio output opened: ${deviceName ?: "Windows system default"} · " +
                        "${opened.sampleRate} Hz · ${opened.channels} ch · " +
                        (actual?.takeIf { it.exclusive }?.let { "${it.validBits}-bit in ${it.bytesPerSample * 8} · " } ?: "") +
                        outputApi,
                )
                return@runCatching opened
            }
            DesktopTrackLog.log("WASAPI output unavailable; trying Java Sound: ${native.exceptionOrNull()?.message}")
        }

        if (windowsOutput) {
            DesktopWindowsAudio.close()
            windowsOutput = false
            windowsBufferBytes = 0
        }
        // macOS: Java Sound takes 16- or 24-bit integers only, never float, so a matched rate goes
        // out as 24-bit — enough for every source bit, where 16 would truncate hi-res.
        val rateMatched = exclusive && DesktopPlatform.isMac &&
            DesktopMacAudio.matchRate(selectedDevice, requested.sampleRate)
        val ladder = buildList {
            if (rateMatched) add(requested.copy(bytesPerSample = 3, isFloat = false))
            add(requested)
            if (requested.isFloat) add(requested.copy(bytesPerSample = 3, isFloat = false))
            if (requested.isFloat) add(requested.copy(bytesPerSample = 2, isFloat = false))
            // A device that will not take the source's own rate is rare, but a 44.1k-only or
            // 48k-only card does exist and silence is not the right answer for it.
            for (rate in intArrayOf(48_000, 44_100)) {
                if (rate != requested.sampleRate) {
                    add(requested.copy(sampleRate = rate))
                    add(requested.copy(sampleRate = rate, bytesPerSample = 2, isFloat = false))
                }
            }
            if (requested.channels != 2) add(requested.copy(channels = 2, bytesPerSample = 2, isFloat = false))
        }

        // The chosen device, when there is one and it is still plugged in; otherwise whatever the
        // system calls the default.
        val mixer = DesktopAudioDevices.mixerFor(selectedDevice)
        val supports: (DesktopPcmFormat) -> Boolean = { candidate ->
            if (mixer == null) {
                AudioSystem.isLineSupported(infoFor(candidate))
            } else {
                runCatching { mixer.isLineSupported(infoFor(candidate)) }.getOrDefault(false)
            }
        }
        val accepted = ladder.firstOrNull(supports)
            ?: error("no audio line for any supported format")

        val opened = if (mixer == null) {
            AudioSystem.getLine(infoFor(accepted)) as SourceDataLine
        } else {
            mixer.getLine(infoFor(accepted)) as SourceDataLine
        }
        try {
            // Roughly a fifth of a second in the device's hands.
            opened.open(accepted.toAudioFormat(), accepted.byteRate / 5)
            opened.start()
        } catch (failure: Throwable) {
            runCatching { opened.close() }
            throw failure
        }

        // Do not tear down the working route until its replacement is known to have opened. A
        // Bluetooth device can disappear between enumeration and this call; that must not turn a
        // failed switch into silent playback on every other device too.
        val previous = line
        line = opened
        openedOn = mixer?.mixerInfo?.name
        openedForSelection = selectedDevice
        format = accepted
        outputApi = if (rateMatched && accepted.sampleRate == requested.sampleRate) MAC_RATE_MATCHED else "javax.sound"
        diagnosticBlocks = 0
        closeLine(previous)
        DesktopTrackLog.log(
            "audio output opened: ${deviceName ?: "system default"} · " +
                "${accepted.sampleRate} Hz · ${accepted.channels} ch · " +
                (if (accepted.isFloat) "32-bit float" else "${accepted.bytesPerSample * 8}-bit PCM"),
        )
        accepted
    }

    /**
     * What the samples are actually being written to.
     *
     * The mixer's own name, not `lineInfo`, which describes the line's capabilities — "interface
     * SourceDataLine supporting 36 audio formats" is not a device.
     */
    val deviceName: String?
        get() = runCatching {
            if (windowsOutput) {
                DesktopWindowsAudio.deviceName()
            } else {
                line?.let { openedOn ?: AudioSystem.getMixer(null).mixerInfo?.name?.takeIf(String::isNotBlank) }
            }
        }.getOrNull()

    /** The mixer this line was actually opened on, when it was not the system default. */
    private var openedOn: String? = null

    /** How much audio the device is holding, in bytes; 0 before the line is open. */
    val bufferBytes: Int
        get() = if (windowsOutput) windowsBufferBytes else runCatching { line?.bufferSize ?: 0 }.getOrDefault(0)

    /** Writes [count] interleaved samples, blocking until the device takes them. */
    fun write(samples: FloatArray, count: Int): Int {
        if (windowsOutput) {
            val written = DesktopWindowsAudio.write(samples, count, gain)
            diagnose(samples, count, written)
            return written
        }
        val target = line ?: return 0
        if (count <= 0) return 0
        val bytes = convert(samples, count)
        val written = target.write(bytes, 0, count * format.bytesPerSample)
        diagnose(samples, count, written)
        return written
    }

    private fun diagnose(samples: FloatArray, count: Int, written: Int) {
        if (diagnosticBlocks < DIAGNOSTIC_BLOCK_LIMIT) {
            diagnosticBlocks++
            val peak = (0 until minOf(count, samples.size)).maxOfOrNull { kotlin.math.abs(samples[it]) } ?: 0f
            if (peak > AUDIBLE_SIGNAL_FLOOR || diagnosticBlocks == DIAGNOSTIC_BLOCK_LIMIT) {
                DesktopTrackLog.log(
                    "audio output signal: peak=${"%.4f".format(java.util.Locale.ROOT, peak)} " +
                        "gain=${"%.2f".format(java.util.Locale.ROOT, gain)} wrote=$written bytes",
                )
                diagnosticBlocks = DIAGNOSTIC_BLOCK_LIMIT
            }
        }
    }

    /** Floats to whatever the device accepted, scaled by [gain]. */
    private fun convert(samples: FloatArray, count: Int): ByteArray {
        val current = format
        val volume = gain
        val bytes = count * current.bytesPerSample
        if (staging.size < bytes) staging = ByteArray(bytes)
        val out = staging

        when {
            current.isFloat -> for (index in 0 until count) {
                writeIntLe(out, index * 4, (samples[index] * volume).toRawBits())
            }
            // Power-of-two scales: a 16- or 24-bit sample the decoder made a float comes back out
            // bit for bit at full volume.
            current.bytesPerSample == 4 -> for (index in 0 until count) {
                val scaled = (samples[index] * volume).toDouble() * 2_147_483_648.0
                writeIntLe(out, index * 4, Math.rint(scaled.coerceIn(-2_147_483_648.0, 2_147_483_647.0)).toInt())
            }
            current.bytesPerSample == 3 -> for (index in 0 until count) {
                val scaled = (samples[index] * volume).toDouble() * 8_388_608.0
                val value = Math.rint(scaled.coerceIn(-8_388_608.0, 8_388_607.0)).toInt()
                val at = index * 3
                out[at] = value.toByte()
                out[at + 1] = (value shr 8).toByte()
                out[at + 2] = (value shr 16).toByte()
            }
            else -> for (index in 0 until count) {
                val scaled = (samples[index] * volume).toDouble() * 32_768.0
                val value = Math.rint(scaled.coerceIn(-32_768.0, 32_767.0)).toInt()
                val at = index * 2
                out[at] = value.toByte()
                out[at + 1] = (value shr 8).toByte()
            }
        }
        return out
    }

    private fun writeIntLe(buffer: ByteArray, at: Int, value: Int) {
        buffer[at] = value.toByte()
        buffer[at + 1] = (value shr 8).toByte()
        buffer[at + 2] = (value shr 16).toByte()
        buffer[at + 3] = (value shr 24).toByte()
    }

    /** Frames the device has actually rendered — the honest playback position. */
    fun framesPlayed(): Long =
        if (windowsOutput) DesktopWindowsAudio.framesPlayed() else line?.longFramePosition ?: 0L

    fun pause() {
        if (windowsOutput) DesktopWindowsAudio.pause() else line?.stop()
    }

    fun resume() {
        if (windowsOutput) DesktopWindowsAudio.resume() else line?.start()
    }

    /** Throws away what is queued, so a seek is heard at once. */
    fun flush() {
        if (windowsOutput) DesktopWindowsAudio.flush() else line?.flush()
    }

    /** Waits for the queue to finish, so the end of a track is not clipped. */
    fun drain() {
        if (windowsOutput) DesktopWindowsAudio.drain() else runCatching { line?.drain() }
    }

    fun close() {
        if (windowsOutput) {
            DesktopWindowsAudio.close()
            windowsOutput = false
            windowsBufferBytes = 0
            openedOn = null
            openedForSelection = null
            diagnosticBlocks = 0
            return
        }
        val target = line ?: return
        line = null
        openedOn = null
        openedForSelection = null
        diagnosticBlocks = 0
        closeLine(target)
    }

    private fun closeLine(target: SourceDataLine?) {
        if (target == null) return
        runCatching {
            target.stop()
            target.flush()
            target.close()
        }
    }

    private fun infoFor(candidate: DesktopPcmFormat) =
        DataLine.Info(SourceDataLine::class.java, candidate.toAudioFormat())

    private companion object {
        const val EXCLUSIVE = "WASAPI exclusive"
        const val MAC_RATE_MATCHED = "CoreAudio · rate matched"
        const val DIAGNOSTIC_BLOCK_LIMIT = 50
        const val AUDIBLE_SIGNAL_FLOOR = 0.001f
    }
}

/** The same format in JavaSound's vocabulary. */
internal fun DesktopPcmFormat.toAudioFormat(): AudioFormat = AudioFormat(
    if (isFloat) AudioFormat.Encoding.PCM_FLOAT else AudioFormat.Encoding.PCM_SIGNED,
    sampleRate.toFloat(),
    bytesPerSample * 8,
    channels,
    frameBytes,
    sampleRate.toFloat(),
    false,
)
