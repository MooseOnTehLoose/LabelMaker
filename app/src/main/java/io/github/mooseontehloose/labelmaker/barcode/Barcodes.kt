package io.github.mooseontehloose.labelmaker.barcode

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** The barcode types a label can hold. */
enum class BarcodeType(
    val format: BarcodeFormat,
    val label: String,
    /** Blank modules needed on each side for scanners to find the code. */
    val quietZone: Int,
    val hint: String,
) {
    CODE_128(BarcodeFormat.CODE_128, "Code 128", 10, "Letters and numbers. Most scanners read it."),
    CODE_39(BarcodeFormat.CODE_39, "Code 39", 10, "Capital letters, digits and - . \$ / + % and space."),
    EAN_13(BarcodeFormat.EAN_13, "EAN-13", 10, "Retail products: 12 digits (the 13th is worked out)."),
    UPC_A(BarcodeFormat.UPC_A, "UPC-A", 10, "US retail: 11 digits (the 12th is worked out)."),
    QR_CODE(BarcodeFormat.QR_CODE, "QR code", 4, "Phones scan it: links open, Wi-Fi networks join, contacts save."),
    DATA_MATRIX(BarcodeFormat.DATA_MATRIX, "Data Matrix", 1, "A small square code for parts and tools."),
    ;

    val isLinear: Boolean get() = this != QR_CODE && this != DATA_MATRIX

    override fun toString() = label
}

/** Draws barcodes with ZXing. */
object Barcodes {
    /**
     * The barcode's modules (narrowest bars or squares), one per cell, with
     * no quiet zone: the caller scales them to whole printer dots so bars
     * keep exact widths and scan reliably.
     */
    fun modules(type: BarcodeType, contents: String, errorCorrection: QrErrorCorrection = QrErrorCorrection.M): BitMatrix {
        val hints = mutableMapOf<EncodeHintType, Any>(EncodeHintType.MARGIN to 0)
        if (type == BarcodeType.QR_CODE) {
            hints[EncodeHintType.ERROR_CORRECTION] = ErrorCorrectionLevel.valueOf(errorCorrection.name)
            // Latin-1 is the QR default; anything else (emoji, most scripts) as UTF-8, or it'd come out as "?".
            if (!Charsets.ISO_8859_1.newEncoder().canEncode(contents)) hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
        }
        return MultiFormatWriter().encode(contents, type.format, 0, 0, hints)
    }
}
