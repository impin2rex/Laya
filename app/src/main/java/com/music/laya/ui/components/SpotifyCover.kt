package com.music.laya.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.music.laya.ui.crop.fitSpotifyCover
import java.io.ByteArrayOutputStream

/** Plenty for the cropper to zoom into a 640px cover without decoding a full-size camera photo. */
private const val PHOTO_PX = 1600

/** The picked photo, upright, its shorter side at most [PHOTO_PX]: what the cover cropper shows. Null if unreadable. */
fun loadCoverPhoto(context: Context, uri: Uri): ImageBitmap? = runCatching {
    val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        // ImageDecoder applies the photo's EXIF rotation, so a portrait shot isn't shown sideways.
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val shortest = minOf(info.size.width, info.size.height)
            if (shortest > PHOTO_PX) {
                val scale = PHOTO_PX.toFloat() / shortest
                decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
            }
        }
    } else {
        // ponytail: Android 8 ignores EXIF rotation here; ExifInterface if anyone still on 8 complains.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PHOTO_PX) sample *= 2
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
    decoded?.asImageBitmap()
}.getOrNull()

/** The cropped cover as Spotify takes it (see [fitSpotifyCover]). */
fun spotifyCoverJpeg(cover: ImageBitmap): ByteArray? = runCatching {
    val bitmap = cover.asAndroidBitmap()
    fitSpotifyCover { quality ->
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
    }
}.getOrNull()
