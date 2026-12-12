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
import io.github.mooseontehloose.labelmaker.model.Shading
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
        // Not PURE_BARCODE, even set to false: ZXing reads any value as "an upright
        // code alone in the picture", and then can't read a turned one.
        val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(type.format), DecodeHintType.TRY_HARDER to true)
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
        assertEquals(listOf(0), LabelOutput.writePdf(d, pdf).map { it.index })
        val bad = design(BarcodeType.EAN_13, "not digits")
        assertEquals(1, LabelOutput.writePdf(bad, pdf).size)
        assertTrue(LabelOutput.writePdf(Design.sample(), pdf).isEmpty())
    }

    @Test
    fun problemsSayWhichLabelOfASeries() {
        // Label 1 is "ABC1", which fits a 1 in box; "ABC1000000000" and on are too long to.
        val d = design(BarcodeType.CODE_128, "ABC{n}", size = LabelSize(1000, 1000), numbering = Numbering(start = 1, count = 3, step = 999_999_999))
        val problems = LabelOutput.writePdf(d, pdf).map { it.index }
        assertTrue(problems.isNotEmpty() && 0 !in problems)
    }

    /** The average darkness (0 white, 1 black) of a page. */
    private fun ink(page: Bitmap): Double {
        val px = IntArray(page.width * page.height)
        page.getPixels(px, 0, page.width, 0, 0, page.width, page.height)
        return px.sumOf { 1.0 - Color.luminance(it).toDouble() } / px.size
    }

    private fun textLabel(text: Element.Text, dpi: Int = 203): Bitmap {
        val d = Design(size = LabelSize(2000, 2000), dpi = dpi, elements = listOf(text))
        LabelOutput.writePdf(d, pdf)
        return pages(dpi, d.size).single()
    }

    private val star = Element.Text(box = Box(100, 100, 1800, 1800), text = "⭐")

    @Test
    fun darkerAndSolidEmojiPrintDarker() {
        val asDrawn = ink(textLabel(star))
        val darker = ink(textLabel(star.copy(shading = Shading.DARKER)))
        val solid = ink(textLabel(star.copy(shading = Shading.SOLID)))
        assertTrue("as drawn $asDrawn < darker $darker < solid $solid", asDrawn < darker && darker < solid)
    }

    @Test
    fun solidEmojiAreOnlyBlackAndWhiteOnTheDots() {
        for (dpi in listOf(203, 300)) {
            val page = textLabel(star.copy(shading = Shading.SOLID), dpi)
            val px = IntArray(page.width * page.height)
            page.getPixels(px, 0, page.width, 0, 0, page.width, page.height)
            assertEquals("gray pixels at $dpi dpi", 0, px.count { (it and 0xFF) in 40..215 })
        }
    }

    @Test
    fun whiteOnBlackFillsTheBox() {
        val box = Box(0, 0, 2000, 2000)
        val plain = ink(textLabel(Element.Text(box = box, text = "A")))
        val inverted = ink(textLabel(Element.Text(box = box, text = "A", inverted = true)))
        assertEquals(1.0 - plain, inverted, 0.03)
        // Shaded, it's drawn the same way.
        val shaded = ink(textLabel(Element.Text(box = box, text = "A", inverted = true, shading = Shading.DARKER)))
        assertEquals(inverted, shaded, 0.03)
    }

    @Test
    fun turnedTextRunsDownTheLabel() {
        // A long word in a tall box: turned, it's much larger and so inkier.
        val tall = Box(800, 0, 400, 2000)
        val across = ink(textLabel(Element.Text(box = tall, text = "WAREHOUSE")))
        val down = ink(textLabel(Element.Text(box = tall, text = "WAREHOUSE", rotation = 90)))
        assertTrue("across $across, down $down", down > across * 3)
    }

    @Test
    fun aLargestSizeKeepsTextSmall() {
        val box = Box(0, 0, 2000, 2000)
        val full = ink(textLabel(Element.Text(box = box, text = "X")))
        val small = ink(textLabel(Element.Text(box = box, text = "X", maxPoints = 12)))
        assertTrue("full $full, 12 pt $small", small < full / 20)
    }

    @Test
    fun aPortraitLabelIsTurnedOntoTheLoadedLabelsAndStillScans() {
        // Designed 2 in wide and 4 in tall on 4 x 2 in labels: a Code 128 down
        // the tall label, which prints across the loaded label.
        val size = LabelSize(4000, 2000)
        for (dpi in listOf(203, 300)) {
            val d = Design(
                size = size, dpi = dpi, turned = true,
                elements = listOf(Element.Barcode(box = Box(200, 200, 1600, 3600), type = BarcodeType.QR_CODE, data = "PORTRAIT-1", showText = false)),
            )
            assertEquals(LabelSize(2000, 4000), d.canvas)
            assertTrue(LabelOutput.writePdf(d, pdf).isEmpty())
            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r -> r.openPage(0).use { assertEquals(288 to 144, it.width to it.height) } }
            }
            val page = pages(dpi, size).single()
            assertEquals("PORTRAIT-1", scan(page, BarcodeType.QR_CODE))
            // Still on the printer's dots: pure black and white.
            val px = IntArray(page.width * page.height)
            page.getPixels(px, 0, page.width, 0, 0, page.width, page.height)
            assertEquals("gray pixels at $dpi dpi", 0, px.count { (it and 0xFF) in 40..215 })
        }
    }

    @Test
    fun theTopOfAPortraitLabelIsAtTheRightOfThePage() {
        // Ink only at the top of the tall design ends up at the page's right edge.
        val d = Design(
            size = LabelSize(4000, 2000), turned = true,
            elements = listOf(Element.Text(box = Box(0, 0, 2000, 1000), text = "X", inverted = true)),
        )
        LabelOutput.writePdf(d, pdf)
        val page = pages(203, d.size).single()
        val right = page.getPixel(page.width - 5, page.height / 2)
        val left = page.getPixel(5, page.height / 2)
        assertTrue("right edge is black", Color.luminance(right) < 0.2f)
        assertTrue("left edge is white", Color.luminance(left) > 0.8f)
    }
}
