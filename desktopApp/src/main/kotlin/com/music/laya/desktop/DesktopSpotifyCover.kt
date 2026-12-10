package com.music.laya.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.music.laya.ui.crop.fitSpotifyCover
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.imageio.ImageIO
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

/**
 * The system's open-file dialog for one image, read for the cover cropper; null if cancelled or unreadable.
 * ponytail: ImageIO ignores EXIF rotation, so a phone photo may show sideways; read the Orientation tag if it bites.
 */
internal fun pickCoverPhoto(): ImageBitmap? {
    val dialog = FileDialog(null as Frame?, "Cover photo", FileDialog.LOAD).apply {
        setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "gif", "bmp") }
        isVisible = true
    }
    val name = dialog.file ?: return null
    return runCatching { ImageIO.read(File(dialog.directory, name))?.toComposeImageBitmap() }.getOrNull()
}

/** The cropped cover as Spotify takes it (see [fitSpotifyCover]). */
internal fun spotifyCoverJpeg(cover: ImageBitmap): ByteArray? = runCatching {
    val image = Image.makeFromBitmap(cover.asSkiaBitmap())
    fitSpotifyCover { quality -> image.encodeToData(EncodedImageFormat.JPEG, quality)?.bytes }
}.getOrNull()
