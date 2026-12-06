package io.github.mooseontehloose.labelmaker.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import io.github.mooseontehloose.labelmaker.model.Design
import java.io.File
import java.time.LocalDate

/** Turns a design into finished labels: bitmaps for the preview, or a PDF to print. */
object LabelOutput {
    /** PDF pages are measured in points, 72 to the inch. */
    private const val POINTS_PER_MIL = 72f / 1000f

    /**
     * Label [index] at the design's printer resolution. With [printed], in
     * pure black and white as the printer will print it.
     */
    fun bitmap(design: Design, index: Int, printed: Boolean, today: LocalDate = LocalDate.now()): Pair<Bitmap, List<LabelPainter.Problem>> {
        val w = design.size.widthDots(design.dpi)
        val h = design.size.heightDots(design.dpi)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        val problems = LabelPainter.draw(Canvas(bitmap), design, index, design.dpi / 1000f, today)
        if (printed) {
            val px = IntArray(w * h)
            bitmap.getPixels(px, 0, w, 0, 0, w, h)
            Dither.toMono(px, w, h)
            bitmap.setPixels(px, 0, w, 0, 0, w, h)
        }
        return bitmap to problems
    }

    /**
     * Every label of [design] into [file], one page each, exactly the label's
     * size. Common label sizes are whole points (4 x 2 in = 288 x 144), so
     * pages keep the dot grid barcodes were laid out on.
     */
    fun writePdf(design: Design, file: File, today: LocalDate = LocalDate.now(), isCancelled: () -> Boolean = { false }) {
        val doc = PdfDocument()
        try {
            val w = Math.round(design.size.widthMils * POINTS_PER_MIL)
            val h = Math.round(design.size.heightMils * POINTS_PER_MIL)
            for (i in 0 until design.labelCount) {
                if (isCancelled()) throw InterruptedException()
                val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
                LabelPainter.draw(page.canvas, design, i, POINTS_PER_MIL, today)
                doc.finishPage(page)
            }
            file.parentFile?.mkdirs()
            file.outputStream().use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
    }
}
