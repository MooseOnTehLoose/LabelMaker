package io.github.mooseontehloose.labelmaker.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.google.zxing.WriterException
import io.github.mooseontehloose.labelmaker.barcode.Barcodes
import io.github.mooseontehloose.labelmaker.model.Align
import io.github.mooseontehloose.labelmaker.model.Design
import io.github.mooseontehloose.labelmaker.model.Element
import io.github.mooseontehloose.labelmaker.model.Shading
import io.github.mooseontehloose.labelmaker.model.shadePixel
import io.github.mooseontehloose.labelmaker.model.Template
import java.time.LocalDate
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws one label of a [Design] onto a canvas, where one mil (a thousandth
 * of an inch) is `unitsPerMil` canvas units: points for a PDF page, pixels
 * for a bitmap or the editor's view.
 *
 * Barcodes are laid out in whole dots of the design's printer resolution,
 * so each bar is an exact number of dots wide when printed: a barcode with
 * bars that are 2.5 dots wide prints unevenly and may not scan.
 */
object LabelPainter {
    /** A problem drawing an element, such as a barcode that doesn't fit its box. */
    data class Problem(val elementId: String, val message: String)

    fun draw(
        canvas: Canvas,
        design: Design,
        index: Int,
        unitsPerMil: Float,
        today: LocalDate = LocalDate.now(),
    ): List<Problem> {
        val problems = mutableListOf<Problem>()
        for (e in design.elements) {
            val problem = when (e) {
                is Element.Text -> {
                    drawText(canvas, e, Template.fill(e.text, design.numbering, index, today), unitsPerMil, design.dpi)
                    null
                }
                is Element.Barcode -> drawBarcode(
                    canvas, e, Template.fill(e.data, design.numbering, index, today), unitsPerMil, design.dpi,
                )
            }
            if (problem != null) problems += Problem(e.id, problem)
        }
        return problems
    }

    private val black = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }

    /** Sets [paint]'s size so [lines] fill a [w] x [h] box as far as they can. */
    private fun fit(paint: Paint, lines: List<String>, w: Float, h: Float) {
        paint.textSize = 100f
        val widest = lines.maxOf { paint.measureText(it) }.coerceAtLeast(1f)
        val fm = paint.fontMetrics
        val lineHeight = fm.descent - fm.ascent
        paint.textSize = 100f * min(w / widest, h / (lineHeight * lines.size))
    }

    fun drawText(canvas: Canvas, e: Element.Text, text: String, u: Float, dpi: Int) {
        val lines = text.split('\n')
        if (lines.all { it.isBlank() } && !e.inverted) return
        if (e.shading != Shading.AS_DRAWN) return drawShaded(canvas, e, lines, u, dpi)
        val l = e.box.x * u
        val t = e.box.y * u
        if (e.inverted) canvas.drawRect(l, t, e.box.right * u, e.box.bottom * u, black)
        canvas.save()
        canvas.translate(l, t)
        layOut(canvas, e, lines, e.box.w * u, e.box.h * u, u, if (e.inverted) Color.WHITE else Color.BLACK)
        canvas.restore()
    }

    /**
     * Sets [lines] in a [w] x [h] box with its top left at the origin,
     * turned as [e] says, as large as fits (or [Element.Text.maxPoints]).
     */
    private fun layOut(canvas: Canvas, e: Element.Text, lines: List<String>, w: Float, h: Float, u: Float, color: Int) {
        val style = when {
            e.bold && e.italic -> Typeface.BOLD_ITALIC
            e.bold -> Typeface.BOLD
            e.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            typeface = Typeface.create(e.font.family, style)
        }
        // Turned a quarter, the text runs along the box's height.
        val sideways = e.rotation == 90 || e.rotation == 270
        val tw = if (sideways) h else w
        val th = if (sideways) w else h
        when (e.rotation) {
            90 -> { canvas.translate(w, 0f); canvas.rotate(90f) }
            180 -> { canvas.translate(w, h); canvas.rotate(180f) }
            270 -> { canvas.translate(0f, h); canvas.rotate(270f) }
        }
        fit(paint, lines, tw, th)
        e.maxPoints?.let { paint.textSize = min(paint.textSize, it * MILS_PER_POINT * u) }
        val fm = paint.fontMetrics
        val lineHeight = fm.descent - fm.ascent
        var baseline = (th - lineHeight * lines.size) / 2 - fm.ascent
        for (line in lines) {
            val lw = paint.measureText(line)
            val x = when (e.align) {
                Align.LEFT -> 0f
                Align.CENTER -> (tw - lw) / 2
                Align.RIGHT -> tw - lw
            }
            canvas.drawText(line, x, baseline, paint)
            baseline += lineHeight
        }
    }

    /**
     * Text whose colours are darkened, drawn as the printer will print it:
     * in whole dots of its resolution, then placed on the dot grid.
     */
    private fun drawShaded(canvas: Canvas, e: Element.Text, lines: List<String>, u: Float, dpi: Int) {
        val bx = kotlin.math.ceil(e.box.x * dpi / 1000.0).toInt()
        val by = kotlin.math.ceil(e.box.y * dpi / 1000.0).toInt()
        val bw = floor(e.box.right * dpi / 1000.0).toInt() - bx
        val bh = floor(e.box.bottom * dpi / 1000.0).toInt() - by
        if (bw < 1 || bh < 1) return
        val key = ShadedKey(lines, e.copy(id = "", box = e.box.copy(x = 0, y = 0)), bw, bh, dpi)
        val drawn = synchronized(shadedCache) { shadedCache[key] } ?: shade(e, lines, bw, bh, dpi).let {
            if (e.shading == Shading.SOLID) blackRuns(it) else it
        }.also { synchronized(shadedCache) { shadedCache[key] = it } }
        val dot = u * 1000f / dpi
        when (drawn) {
            is Bitmap -> canvas.drawBitmap(drawn, null, RectF(bx * dot, by * dot, (bx + bw) * dot, (by + bh) * dot), unsmoothed)
            is Path -> {
                canvas.save()
                canvas.translate(bx * dot, by * dot)
                canvas.scale(dot, dot)
                canvas.drawPath(drawn, unsmoothed)
                canvas.restore()
            }
        }
    }

    /**
     * The black dots of a black and white bitmap as rectangles, a row's run
     * at a time, so a PDF draws them sharp, as it does barcodes; a picture
     * in a PDF is smoothed at its edges when it's printed.
     */
    private fun blackRuns(bitmap: Bitmap): Path {
        val w = bitmap.width
        val px = IntArray(w)
        val path = Path()
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(px, 0, w, 0, y, w, 1)
            var x = 0
            while (x < w) {
                if (px[x] and 0xFF < 128) {
                    var end = x
                    while (end < w && px[end] and 0xFF < 128) end++
                    path.addRect(x.toFloat(), y.toFloat(), end.toFloat(), (y + 1).toFloat(), Path.Direction.CW)
                    x = end
                } else {
                    x++
                }
            }
        }
        return path
    }

    private fun shade(e: Element.Text, lines: List<String>, w: Int, h: Int, dpi: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        layOut(Canvas(bitmap), e, lines, w.toFloat(), h.toFloat(), dpi / 1000f, Color.BLACK)
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) px[i] = shadePixel(px[i], e.shading, e.inverted)
        bitmap.setPixels(px, 0, w, 0, 0, w, h)
        return bitmap
    }

    /** Dots stay sharp: one bitmap pixel is one printer dot. */
    private val unsmoothed = Paint().apply { isFilterBitmap = false; color = Color.BLACK }

    private data class ShadedKey(val lines: List<String>, val e: Element.Text, val w: Int, val h: Int, val dpi: Int)

    /** The last few shaded elements, as the editor draws them again on every move. */
    private val shadedCache = object : LinkedHashMap<ShadedKey, Any>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ShadedKey, Any>?) = size > 24
    }

    /** A point is 1/72 in. */
    private const val MILS_PER_POINT = 1000f / 72f

    /** Draws the barcode, or a placeholder and returns why it can't be drawn. */
    fun drawBarcode(canvas: Canvas, e: Element.Barcode, data: String, u: Float, dpi: Int): String? {
        val modules = try {
            Barcodes.modules(e.type, data, e.errorCorrection)
        } catch (x: WriterException) {
            return placeholder(canvas, e, u, "${e.type.label} can't hold \"$data\"")
        } catch (x: IllegalArgumentException) {
            return placeholder(canvas, e, u, "${e.type.label} can't hold \"$data\": ${x.message}")
        }
        // Everything below is in printer dots, inside the element's box.
        val dot = u * 1000f / dpi
        val bx = kotlin.math.ceil(e.box.x * dpi / 1000.0).toInt()
        val by = kotlin.math.ceil(e.box.y * dpi / 1000.0).toInt()
        val bw = floor(e.box.right * dpi / 1000.0).toInt() - bx
        val bh = floor(e.box.bottom * dpi / 1000.0).toInt() - by
        val quiet = e.type.quietZone
        val linear = modules.height == 1

        if (linear) {
            val module = bw / (modules.width + 2 * quiet)
            if (module < 1) return placeholder(canvas, e, u, "Too long for its box: make the box wider or the data shorter")
            val textH = if (e.showText) max(6, (bh * 0.22).roundToInt()) else 0
            val barsH = bh - textH
            if (barsH < 4) return placeholder(canvas, e, u, "The box is too short for a barcode")
            val x0 = bx + (bw - module * modules.width) / 2
            var x = 0
            while (x < modules.width) {
                if (modules.get(x, 0)) {
                    var end = x
                    while (end < modules.width && modules.get(end, 0)) end++
                    canvas.drawRect((x0 + x * module) * dot, by * dot, (x0 + end * module) * dot, (by + barsH) * dot, black)
                    x = end
                } else {
                    x++
                }
            }
            if (e.showText) {
                val paint = Paint(black).apply { typeface = Typeface.MONOSPACE }
                val textW = module * modules.width * dot
                fit(paint, listOf(data), textW, textH * dot * 0.95f)
                val fm = paint.fontMetrics
                val tw = paint.measureText(data)
                canvas.drawText(data, (x0 * dot) + (textW - tw) / 2, (by + barsH) * dot + textH * dot / 2 - (fm.ascent + fm.descent) / 2, paint)
            }
        } else {
            val module = min(bw / (modules.width + 2 * quiet), bh / (modules.height + 2 * quiet))
            if (module < 1) return placeholder(canvas, e, u, "Too much data for its box: make the box bigger")
            val x0 = bx + (bw - module * modules.width) / 2
            val y0 = by + (bh - module * modules.height) / 2
            for (y in 0 until modules.height) {
                var x = 0
                while (x < modules.width) {
                    if (modules.get(x, y)) {
                        var end = x
                        while (end < modules.width && modules.get(end, y)) end++
                        canvas.drawRect((x0 + x * module) * dot, (y0 + y * module) * dot, (x0 + end * module) * dot, (y0 + (y + 1) * module) * dot, black)
                        x = end
                    } else {
                        x++
                    }
                }
            }
        }
        return null
    }

    /** A crossed-out box where a barcode can't be drawn. */
    private fun placeholder(canvas: Canvas, e: Element, u: Float, message: String): String {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            style = Paint.Style.STROKE
            strokeWidth = max(1f, 8f * u)
        }
        val l = e.box.x * u
        val t = e.box.y * u
        val r = e.box.right * u
        val b = e.box.bottom * u
        canvas.drawRect(l, t, r, b, paint)
        canvas.drawLine(l, t, r, b, paint)
        canvas.drawLine(l, b, r, t, paint)
        return message
    }
}
