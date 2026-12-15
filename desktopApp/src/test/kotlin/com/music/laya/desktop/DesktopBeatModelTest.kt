package com.music.laya.desktop

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.music.laya.playback.smart.BeatTracker
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Whether the Beat This! */
class DesktopBeatModelTest {

    @Test
    fun `the beat model loads in this build`() {
        DesktopAnalysisRuntime.ensureStarted()
        if (!DesktopAnalysisRuntime.available) {
            println("analysis library unavailable — skipping")
            return
        }
        val model = File(testBeatModel() ?: return)

        val outcome = runCatching {
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            OrtEnvironment.getEnvironment().createSession(model.absolutePath, options).use { session ->
                session.inputNames.first()
            }
        }
        outcome.exceptionOrNull()?.let { println("beat model load failed: ${it.message}") }
        assertTrue(
            outcome.isSuccess,
            "the beat model would not load, so Automix has no meter: ${outcome.exceptionOrNull()?.message}",
        )
    }
}

/**
 * The beat model for tests, or null to skip: it is downloaded, not in the repo. Put
 * `beat_this_int8.onnx` (from the `models-v1` release) in a `models/` folder at the repo root.
 */
internal fun testBeatModel(): String? =
    File("../models/${BeatTracker.MODEL_ASSET}").takeIf { it.isFile }?.absolutePath
        ?: null.also { println("models/${BeatTracker.MODEL_ASSET} not present — skipping") }
