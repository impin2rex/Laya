package com.music.laya.playback.karaoke

import com.music.laya.playback.ModelDownloads

/**
 * The vocal-separation model: UVR-MDX-NET 9482 from Ultimate Vocal Remover's
 * public release (MIT), 30 MB. Downloaded when karaoke is first switched on;
 * see [ModelDownloads].
 */
object KaraokeModel {

    val model = MdxModel.MDX_9482

    val installed: Boolean get() = ModelDownloads.ready(ModelDownloads.karaoke)

    /** The model's file. Worker thread only; throws while it is not downloaded. */
    fun path(): String = requireNotNull(ModelDownloads.path(ModelDownloads.KARAOKE)) { "karaoke model not downloaded" }
}
