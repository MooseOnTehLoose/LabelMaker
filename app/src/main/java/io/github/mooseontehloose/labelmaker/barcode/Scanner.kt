package io.github.mooseontehloose.labelmaker.barcode

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.GenericMultipleBarcodeReader

/** A barcode read from a picture. */
data class ScannedCode(val format: BarcodeFormat, val text: String) {
    /** The label's barcode type for it, if the label can draw this kind. */
    val type: BarcodeType? get() = BarcodeType.entries.firstOrNull { it.format == format }

    /** Whether it's a kind of barcode the label can't draw, so it's made into [labelType] instead. */
    val converted: Boolean get() = type == null

    /** What it becomes on the label: itself, or a Code 128 or QR code holding the same text. */
    val labelType: BarcodeType
        get() = type ?: if (format in TWO_D) BarcodeType.QR_CODE else BarcodeType.CODE_128

    /** The format's name as people know it: "EAN-8", "PDF417". */
    val formatName: String get() = type?.label ?: NAMES[format] ?: format.name

    companion object {
        private val TWO_D = setOf(BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC, BarcodeFormat.PDF_417, BarcodeFormat.MAXICODE)
        private val NAMES = mapOf(
            BarcodeFormat.EAN_8 to "EAN-8", BarcodeFormat.UPC_E to "UPC-E", BarcodeFormat.CODE_93 to "Code 93",
            BarcodeFormat.ITF to "ITF", BarcodeFormat.CODABAR to "Codabar", BarcodeFormat.PDF_417 to "PDF417",
            BarcodeFormat.AZTEC to "Aztec", BarcodeFormat.MAXICODE to "MaxiCode",
            BarcodeFormat.RSS_14 to "GS1 DataBar", BarcodeFormat.RSS_EXPANDED to "GS1 DataBar Expanded",
        )
    }
}

/** Finds barcodes in a picture with ZXing. */
object Scanner {
    private val hints = mapOf<DecodeHintType, Any>(DecodeHintType.TRY_HARDER to true)

    /**
     * Every barcode in a [width] x [height] picture of ARGB [pixels], each
     * once. A picture taken sideways is also tried turned upright.
     */
    fun scan(width: Int, height: Int, pixels: IntArray): List<ScannedCode> {
        val found = find(width, height, pixels)
        if (found.isNotEmpty()) return found
        return find(height, width, turn(width, height, pixels))
    }

    private fun find(width: Int, height: Int, pixels: IntArray): List<ScannedCode> {
        val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(width, height, pixels)))
        val results = try {
            GenericMultipleBarcodeReader(MultiFormatReader()).decodeMultiple(image, hints).toList()
        } catch (e: NotFoundException) {
            // The multiple reader can miss a single code the plain one finds.
            try {
                listOf(MultiFormatReader().decode(image, hints))
            } catch (e: NotFoundException) {
                emptyList()
            }
        }
        return results.map { ScannedCode(it.barcodeFormat, it.text) }.distinct()
    }

    /** The picture turned a quarter clockwise. */
    private fun turn(width: Int, height: Int, pixels: IntArray): IntArray {
        val out = IntArray(pixels.size)
        for (y in 0 until height) {
            for (x in 0 until width) out[x * height + (height - 1 - y)] = pixels[y * width + x]
        }
        return out
    }
}
