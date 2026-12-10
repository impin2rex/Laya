package com.music.laya.ui.crop

// Compiled into both :sharedUi (phone, tablet) and :desktopApp, which share no UI module, so it takes its labels as
// arguments instead of reading either one's string resources.

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.music.laya.data.spotify.SpotifyAccount
import kotlin.math.roundToInt

private const val MAX_ZOOM = 5f

/**
 * Choosing the square of [image] a cover keeps: the frame shows exactly what will be used. Drag to move; pinch, the
 * slider or the scroll wheel to zoom. [onDone] gets that square at [outputPx] across, and where it lies in [image]
 * (pixels), for a platform that would rather cut the original itself.
 */
@Composable
fun CoverCropDialog(
    image: ImageBitmap,
    title: String,
    cancelLabel: String,
    doneLabel: String,
    onCancel: () -> Unit,
    onDone: (cropped: ImageBitmap, square: IntRect) -> Unit,
    outputPx: Int = 640,
) {
    var zoom by remember(image) { mutableFloatStateOf(1f) }
    // Where the image's centre sits from the frame's centre, in screen pixels.
    var offset by remember(image) { mutableStateOf(Offset.Zero) }
    var frame by remember { mutableFloatStateOf(1f) }
    val shortest = minOf(image.width, image.height).toFloat()
    // Screen pixels per image pixel; at zoom 1 the shorter side just fills the frame.
    fun scale() = frame / shortest * zoom
    // Keeps the frame covered: the image may never be moved so far that a gap shows.
    fun clamp(o: Offset): Offset {
        val maxX = (image.width * scale() - frame) / 2
        val maxY = (image.height * scale() - frame) / 2
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }
    fun zoomTo(z: Float) {
        zoom = z.coerceIn(1f, MAX_ZOOM)
        offset = clamp(offset)
    }

    Dialog(onDismissRequest = onCancel) {
        Column(
            Modifier.background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(14.dp))
            Canvas(
                Modifier.size(280.dp).clip(RoundedCornerShape(8.dp))
                    .onSizeChanged { frame = it.width.toFloat().coerceAtLeast(1f) }
                    .pointerInput(image) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            zoomTo(zoom * gestureZoom)
                            offset = clamp(offset + pan)
                        }
                    }
                    .pointerInput(image) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type != PointerEventType.Scroll) continue
                                zoomTo(zoom * (1f - event.changes.first().scrollDelta.y * 0.1f))
                                event.changes.forEach { it.consume() }
                            }
                        }
                    },
            ) {
                val w = image.width * scale()
                val h = image.height * scale()
                drawImage(
                    image,
                    dstOffset = IntOffset(((size.width - w) / 2 + offset.x).roundToInt(), ((size.height - h) / 2 + offset.y).roundToInt()),
                    dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                    filterQuality = FilterQuality.High,
                )
                // Thirds, to line the subject up by.
                val grid = Color.White.copy(alpha = 0.35f)
                for (i in 1..2) {
                    val at = size.width * i / 3
                    drawLine(grid, Offset(at, 0f), Offset(at, size.height), 1f)
                    drawLine(grid, Offset(0f, at), Offset(size.width, at), 1f)
                }
            }
            Slider(value = zoom, onValueChange = ::zoomTo, valueRange = 1f..MAX_ZOOM, modifier = Modifier.width(280.dp))
            Row(Modifier.width(280.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text(cancelLabel) }
                TextButton(onClick = {
                    val s = scale()
                    val side = (frame / s).coerceAtMost(shortest)
                    val left = (image.width / 2f - (frame / 2 + offset.x) / s).coerceIn(0f, image.width - side)
                    val top = (image.height / 2f - (frame / 2 + offset.y) / s).coerceIn(0f, image.height - side)
                    val square = IntRect(IntOffset(left.roundToInt(), top.roundToInt()), IntSize(side.roundToInt(), side.roundToInt()))
                    onDone(cropSquare(image, square.left, square.top, square.width, outputPx), square)
                }) { Text(doneLabel) }
            }
        }
    }
}

/** The [side]-pixel square of [image] at ([left], [top]), drawn [outputPx] across on white (JPEG has no transparency). */
private fun cropSquare(image: ImageBitmap, left: Int, top: Int, side: Int, outputPx: Int): ImageBitmap {
    val out = ImageBitmap(outputPx, outputPx)
    Canvas(out).apply {
        drawRect(0f, 0f, outputPx.toFloat(), outputPx.toFloat(), Paint().apply { color = Color.White })
        drawImageRect(
            image,
            srcOffset = IntOffset(left, top),
            srcSize = IntSize(side.coerceAtMost(image.width - left), side.coerceAtMost(image.height - top)),
            dstSize = IntSize(outputPx, outputPx),
            paint = Paint().apply { filterQuality = FilterQuality.High },
        )
    }
    return out
}

/** The best JPEG [encode] (given a 0–100 quality) makes whose base64 fits [SpotifyAccount.MAX_COVER_BASE64]. */
fun fitSpotifyCover(encode: (quality: Int) -> ByteArray?): ByteArray? =
    (90 downTo 30 step 10).firstNotNullOfOrNull { quality ->
        encode(quality)?.takeIf { (it.size + 2) / 3 * 4 <= SpotifyAccount.MAX_COVER_BASE64 }
    }
