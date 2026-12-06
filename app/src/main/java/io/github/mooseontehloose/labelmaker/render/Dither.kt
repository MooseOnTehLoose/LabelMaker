package io.github.mooseontehloose.labelmaker.render

/**
 * Grayscale to 1-bit exactly as ZPL Label Print does it (a port of LPrint's
 * dithering), so the preview shows what the printer will print:
 * near-white and near-black pixels are clamped, and the grays between get a
 * 16x16 ordered dither.
 */
object Dither {
    private const val WHITE = 16
    private const val BLACK = 240

    private val thresholds: IntArray = run {
        var size = 1
        var m = intArrayOf(0)
        while (size < 16) {
            val n = size * 2
            val next = IntArray(n * n)
            for (y in 0 until size) for (x in 0 until size) {
                val v = 4 * m[y * size + x]
                next[y * n + x] = v
                next[y * n + x + size] = v + 2
                next[(y + size) * n + x] = v + 3
                next[(y + size) * n + x + size] = v + 1
            }
            m = next
            size = n
        }
        IntArray(256) { WHITE + m[it] * (BLACK - WHITE) / 256 }
    }

    /** Turns ARGB [pixels] (white background) into pure black and white, in place. */
    fun toMono(pixels: IntArray, width: Int, height: Int) {
        for (y in 0 until height) {
            val row = (y and 15) * 16
            for (x in 0 until width) {
                val i = y * width + x
                val c = pixels[i]
                val gray = (299 * ((c shr 16) and 255) + 587 * ((c shr 8) and 255) + 114 * (c and 255)) / 1000
                val ink = 255 - gray
                val black = when {
                    ink <= WHITE -> false
                    ink >= BLACK -> true
                    else -> ink > thresholds[row + (x and 15)]
                }
                pixels[i] = if (black) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
    }
}
