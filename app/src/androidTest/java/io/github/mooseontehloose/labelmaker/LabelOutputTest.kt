package io.github.mooseontehloose.labelmaker

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import io.github.mooseontehloose.labelmaker.barcode.BarcodeType
import io.github.mooseontehloose.labelmaker.model.Box
import io.github.mooseontehloose.labelmaker.model.Design
import io.github.mooseontehloose.labelmaker.model.Element
import io.github.mooseontehloose.labelmaker.model.LabelSize
import io.github.mooseontehloose.labelmaker.model.Numbering
import io.github.mooseontehloose.labelmaker.render.LabelOutput
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Makes label PDFs, renders their pages the way ZPL Label Print does
 * (page scaled to the label's dots, not trimmed or turned), and scans the
 * barcodes back.
 */
@RunWith(AndroidJUnit4::class)
class LabelOutputTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val pdf = File(context.cacheDir, "test-labels.pdf")

    @After
    fun cleanUp() {
        pdf.delete()
    }

    /** Every page, rasterized at [dpi] as the printer app does it. */
    private fun pages(dpi: Int, size: LabelSize): List<Bitmap> =
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                (0 until r.pageCount).map { i ->
                    r.openPage(i).use { page ->
                        val w = size.widthDots(dpi)
                        val h = size.heightDots(dpi)
                        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, Matrix().apply { setScale(w.toFloat() / page.width, h.toFloat() / page.height) }, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        bitmap
                    }
                }
            }
        }

    private fun scan(bitmap: Bitmap, type: BarcodeType): String {
        val px = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, px)
        val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(type.format), DecodeHintType.PURE_BARCODE to false, DecodeHintType.TRY_HARDER to true)
        return MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text
    }

    private fun design(type: BarcodeType, data: String, size: LabelSize = LabelSize(4000, 2000), dpi: Int = 203, numbering: Numbering = Numbering()) =
        Design(
            size = size,
            dpi = dpi,
            numbering = numbering,
            elements = listOf(Element.Barcode(box = Box(200, 200, size.widthMils - 400, size.heightMils - 400), type = type, data = data, showText = false)),
        )

    @Test
    fun aNumberedSeriesScansAsItsNumbers() {
        val d = design(BarcodeType.CODE_128, "TL-{n}", numbering = Numbering(start = 42, count = 3, digits = 5))
        LabelOutput.writePdf(d, pdf)
        val labels = pages(203, d.size)
        assertEquals(3, labels.size)
        assertEquals(listOf("TL-00042", "TL-00043", "TL-00044"), labels.map { scan(it, BarcodeType.CODE_128) })
    }

    @Test
    fun everyBarcodeTypeScans() {
        val samples = mapOf(
            BarcodeType.CODE_128 to "A-0001",
            BarcodeType.CODE_39 to "A-0001",
            BarcodeType.EAN_13 to "400638133393",
            BarcodeType.UPC_A to "03600029145",
            BarcodeType.QR_CODE to "https://example.com/tools/A-0001",
            BarcodeType.DATA_MATRIX to "A-0001",
        )
        for ((type, data) in samples) {
            val d = design(type, data)
            LabelOutput.writePdf(d, pdf)
            val text = scan(pages(203, d.size).single(), type)
            // EAN-13 and UPC-A gain their check digit.
            assertTrue("$type: $text", text.startsWith(data))
        }
    }

    @Test
    fun barsAreWholeDotsSoThePageIsPureBlackAndWhite() {
        // At the resolution it was laid out for, a barcode-only label has no
        // gray pixels: every bar edge falls on a dot boundary.
        for (dpi in listOf(203, 300)) {
            val d = design(BarcodeType.CODE_128, "A-0001", dpi = dpi)
            LabelOutput.writePdf(d, pdf)
            val page = pages(dpi, d.size).single()
            val px = IntArray(page.width * page.height)
            page.getPixels(px, 0, page.width, 0, 0, page.width, page.height)
            val gray = px.count { val g = it and 0xFF; g in 40..215 }
            assertEquals("gray pixels at $dpi dpi", 0, gray)
        }
    }

    @Test
    fun pagesAreExactlyTheLabelSize() {
        val d = design(BarcodeType.QR_CODE, "x", size = LabelSize(2250, 1250))
        LabelOutput.writePdf(d, pdf)
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                r.openPage(0).use { assertEquals(162 to 90, it.width to it.height) }
            }
        }
    }

    @Test
    fun aBarcodeThatCantFitIsReported() {
        val d = design(BarcodeType.CODE_128, "THIS IS FAR TOO LONG FOR A ONE INCH LABEL AT ALL", size = LabelSize(1000, 1000))
        val (_, problems) = LabelOutput.bitmap(d, 0, printed = true)
        assertEquals(1, problems.size)
        val bad = design(BarcodeType.EAN_13, "not digits")
        assertEquals(1, LabelOutput.bitmap(bad, 0, printed = true).second.size)
    }

    @Test
    fun thePrintedPreviewIsPureBlackAndWhite() {
        val d = Design.sample()
        val (bitmap, problems) = LabelOutput.bitmap(d, 0, printed = true)
        assertTrue(problems.isEmpty())
        assertEquals(812 to 406, bitmap.width to bitmap.height)
        val px = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        assertTrue(px.all { it == Color.BLACK || it == Color.WHITE })
        assertEquals("A-0001", scan(bitmap, BarcodeType.CODE_128))
    }
}
