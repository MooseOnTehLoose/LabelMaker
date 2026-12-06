package io.github.mooseontehloose.labelmaker.barcode

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import org.junit.Assert.assertEquals
import org.junit.Test

/** Every barcode type is drawn, then read back, as a scanner would. */
class BarcodesTest {
    private fun roundTrip(type: BarcodeType, contents: String): String {
        val m = Barcodes.modules(type, contents)
        // Scale each module to 4 pixels and add a quiet zone, as on a label.
        val scale = 4
        val quiet = 10 * scale
        val height = if (m.height == 1) 60 else m.height * scale
        val w = m.width * scale + 2 * quiet
        val h = height + 2 * quiet
        val pixels = IntArray(w * h) { 0xFFFFFF }
        for (y in 0 until height) for (x in 0 until m.width * scale) {
            val my = if (m.height == 1) 0 else y / scale
            if (m.get(x / scale, my)) pixels[(y + quiet) * w + x + quiet] = 0
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels)))
        val result = MultiFormatReader().decode(bitmap, mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(type.format)))
        assertEquals(type.format, result.barcodeFormat)
        return result.text
    }

    @Test
    fun everyTypeReadsBack() {
        assertEquals("TL-00042", roundTrip(BarcodeType.CODE_128, "TL-00042"))
        assertEquals("TL-00042", roundTrip(BarcodeType.CODE_39, "TL-00042"))
        assertEquals("4006381333931", roundTrip(BarcodeType.EAN_13, "4006381333931"))
        assertEquals("036000291452", roundTrip(BarcodeType.UPC_A, "036000291452"))
        assertEquals("https://example.com/tools/TL-00042", roundTrip(BarcodeType.QR_CODE, "https://example.com/tools/TL-00042"))
        assertEquals("TL-00042", roundTrip(BarcodeType.DATA_MATRIX, "TL-00042"))
    }

    @Test
    fun barcodesHaveNoQuietZoneOfTheirOwn() {
        val m = Barcodes.modules(BarcodeType.CODE_128, "TL-00042")
        assertEquals(true, m.get(0, 0))
        assertEquals(true, m.get(m.width - 1, 0))
    }
}
