package io.github.mooseontehloose.labelmaker.render

import android.graphics.pdf.PdfDocument
import io.github.mooseontehloose.labelmaker.model.Design
import java.io.File
import java.time.LocalDate

/** Turns a design into finished labels: a PDF to print. */
object LabelOutput {
    /** PDF pages are measured in points, 72 to the inch. */
    private const val POINTS_PER_MIL = 72f / 1000f

    /**
     * Every label of [design] into [file], one page each, exactly the label's
     * size. Common label sizes are whole points (4 x 2 in = 288 x 144), so
     * pages keep the dot grid barcodes were laid out on. Returns what
     * couldn't be drawn on each label, if anything.
     *
     * A design that's [Design.turned] is drawn turned a quarter clockwise
     * onto the page, which is the labels as they're loaded in the printer.
     */
    fun writePdf(design: Design, file: File, today: LocalDate = LocalDate.now(), isCancelled: () -> Boolean = { false }): List<LabelProblem> {
        val doc = PdfDocument()
        val problems = mutableListOf<LabelProblem>()
        try {
            val w = Math.round(design.size.widthMils * POINTS_PER_MIL)
            val h = Math.round(design.size.heightMils * POINTS_PER_MIL)
            for (i in 0 until design.labelCount) {
                if (isCancelled()) throw InterruptedException()
                val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
                if (design.turned) {
                    // The designed label's left edge runs down the page's right
                    // edge, at a whole number of dots across, so barcodes laid out
                    // in dots stay on the printer's dot grid.
                    val across = design.size.widthDots(design.dpi) * 72f / design.dpi
                    page.canvas.translate(across, 0f)
                    page.canvas.rotate(90f)
                }
                LabelPainter.draw(page.canvas, design, i, POINTS_PER_MIL, today).mapTo(problems) { LabelProblem(i, it) }
                doc.finishPage(page)
            }
            file.parentFile?.mkdirs()
            file.outputStream().use { doc.writeTo(it) }
            return problems
        } finally {
            doc.close()
        }
    }
}

/** Something that couldn't be drawn on label [index] (counting from 0). */
data class LabelProblem(val index: Int, val problem: LabelPainter.Problem)
