package com.music.laya.ui.tv.auth

import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/**
 * QR matrices for the TV's codes, from ZXing (as the phone's QrCode does). The hand-rolled encoder this replaced
 * skipped block interleaving and version info, so anything past ~42 bytes (an invite link, a release URL) drew a
 * code no scanner could read.
 */
object QrCodeGenerator {

    /** The code's modules, true = dark, without a quiet zone (the view adds one). */
    fun encode(text: String): Array<BooleanArray> {
        val matrix = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
        return Array(matrix.height) { r -> BooleanArray(matrix.width) { c -> matrix.get(c, r).toInt() == 1 } }
    }
}
