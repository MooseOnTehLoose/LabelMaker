package io.github.mooseontehloose.labelmaker.model

import java.math.BigDecimal

/** A label's size, in mils (thousandths of an inch). */
data class LabelSize(val widthMils: Int, val heightMils: Int) {
    val label: String get() = "${inches(widthMils)} × ${inches(heightMils)} in"

    /** The same label turned a quarter: width and height swapped. */
    fun turned() = LabelSize(heightMils, widthMils)

    /** Width and height in printer dots. */
    fun widthDots(dpi: Int) = dots(widthMils, dpi)
    fun heightDots(dpi: Int) = dots(heightMils, dpi)

    companion object {
        /** The sizes offered first; anything else is a custom size. */
        val COMMON = listOf(
            LabelSize(4000, 2000), LabelSize(4000, 1000), LabelSize(4000, 3000), LabelSize(4000, 6000),
            LabelSize(2000, 1000), LabelSize(2250, 1250), LabelSize(3000, 1000), LabelSize(3000, 2000),
        )
        val DEFAULT = COMMON[0]

        /** What a 4-inch label printer can take. */
        val WIDTH_MILS = 500..4500
        val HEIGHT_MILS = 250..22000

        fun dots(mils: Int, dpi: Int): Int = Math.round(mils * dpi / 1000.0).toInt()

        /** 3500 -> "3.5", 4000 -> "4". */
        fun inches(mils: Int): String = BigDecimal(mils).movePointLeft(3).stripTrailingZeros().toPlainString()

        /** "3.5" (inches) -> 3500 mils, or null. */
        fun parseInches(text: String): Int? =
            text.trim().replace(',', '.').toBigDecimalOrNull()?.movePointRight(3)?.toInt()
    }
}
