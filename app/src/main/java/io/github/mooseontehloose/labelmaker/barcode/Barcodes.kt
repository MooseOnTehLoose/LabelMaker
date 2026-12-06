package io.github.mooseontehloose.labelmaker.barcode

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix

/** The barcode types a label can hold. */
enum class BarcodeType(val format: BarcodeFormat, val label: String) {
    CODE_128(BarcodeFormat.CODE_128, "Code 128"),
    CODE_39(BarcodeFormat.CODE_39, "Code 39"),
    EAN_13(BarcodeFormat.EAN_13, "EAN-13"),
    UPC_A(BarcodeFormat.UPC_A, "UPC-A"),
    QR_CODE(BarcodeFormat.QR_CODE, "QR code"),
    DATA_MATRIX(BarcodeFormat.DATA_MATRIX, "Data Matrix"),
}

/** Draws barcodes with ZXing. */
object Barcodes {
    /**
     * The barcode's modules (narrowest bars or squares), one per cell, with
     * no quiet zone: the caller scales them to whole printer dots so bars
     * keep exact widths and scan reliably.
     */
    fun modules(type: BarcodeType, contents: String): BitMatrix =
        MultiFormatWriter().encode(contents, type.format, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
}
