package io.github.mooseontehloose.labelmaker.model

/** Finds free space on a label for a new element. */
object Placement {
    /** Kept clear at the label's edges, in mils: printers can't print right to the edge. */
    const val MARGIN = 100
    /** Kept between elements. */
    const val GAP = 50
    /** The smallest a new element is made to fit, as a fraction of its usual size. */
    const val MIN_SCALE = 0.4

    /**
     * A box of [w] x [h] mils (or as near as fits, keeping its shape) that
     * overlaps nothing in [taken], or null if there's no room even at
     * [MIN_SCALE]. Of the places that fit, the topmost then leftmost is
     * chosen, lined up with the margins and with the edges of what's there.
     */
    fun free(size: LabelSize, taken: List<Box>, w: Int, h: Int): Box? {
        var scale = 1.0
        while (scale >= MIN_SCALE - 1e-9) {
            val sw = (w * scale).toInt()
            val sh = (h * scale).toInt()
            if (sw <= 0 || sh <= 0) return null
            spot(size, taken, sw, sh)?.let { return it }
            scale -= 0.1
        }
        return null
    }

    private fun spot(size: LabelSize, taken: List<Box>, w: Int, h: Int): Box? {
        val maxX = size.widthMils - MARGIN - w
        val maxY = size.heightMils - MARGIN - h
        if (maxX < MARGIN || maxY < MARGIN) return null
        // Where an element can sit flush with a margin or next to another one.
        val xs = (listOf(MARGIN, maxX) + taken.flatMap { listOf(it.right + GAP, it.x - GAP - w, it.x) })
            .filter { it in MARGIN..maxX }.distinct().sorted()
        val ys = (listOf(MARGIN, maxY) + taken.flatMap { listOf(it.bottom + GAP, it.y - GAP - h, it.y) })
            .filter { it in MARGIN..maxY }.distinct().sorted()
        for (y in ys) for (x in xs) {
            val box = Box(x, y, w, h)
            if (taken.none { overlaps(box, it) }) return box
        }
        return null
    }

    /** Whether [a] and [b] are closer than [GAP]. */
    fun overlaps(a: Box, b: Box) =
        a.x < b.right + GAP && b.x < a.right + GAP && a.y < b.bottom + GAP && b.y < a.bottom + GAP
}
