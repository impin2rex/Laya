package com.music.laya.ui.tv.auth

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Test

/** The TV's codes must scan: drawn as the view draws them (quiet zone, dark on white), then read back. */
class QrCodeGeneratorTest {

    @Test
    fun longLinksScan() {
        listOf(
            "https://together.layalisten.dpdns.org/invite/9TFHXN",
            "https://github.com/impin2rex/Laya/releases/tag/v1.9.8",
            "http://192.168.0.203:8080/",
        ).forEach { assertEquals(it, scan(QrCodeGenerator.encode(it))) }
    }

    private fun scan(matrix: Array<BooleanArray>, quiet: Int = 4, scale: Int = 4): String {
        val side = (matrix.size + quiet * 2) * scale
        val pixels = IntArray(side * side) { i ->
            val r = i / side / scale - quiet
            val c = i % side / scale - quiet
            val dark = r in matrix.indices && c in matrix.indices && matrix[r][c]
            if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))
        return QRCodeReader().decode(bitmap).text
    }
}
