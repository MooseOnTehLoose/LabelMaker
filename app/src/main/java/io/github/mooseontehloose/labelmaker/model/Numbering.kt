package io.github.mooseontehloose.labelmaker.model

/**
 * The labels in one print run: [count] labels, numbered from [start] by
 * [step], written with at least [digits] digits ("00042"). Counting down
 * prints the same numbers in reverse, highest first.
 */
data class Numbering(
    val start: Long = 1,
    val step: Long = 1,
    val count: Int = 1,
    val digits: Int = 1,
    val down: Boolean = false,
    /** After printing, start the next run where this one ended. */
    val carryOn: Boolean = true,
) {
    init {
        require(count >= 1) { "count must be at least 1" }
        require(step >= 1) { "step must be at least 1" }
        require(digits in 1..MAX_DIGITS) { "digits must be 1..$MAX_DIGITS" }
    }

    /** The number on label [index] (0-based). */
    fun value(index: Int): Long = start + step * (if (down) count - 1 - index else index)

    /** The number on label [index], padded: 42 -> "00042". */
    fun format(index: Int): String = pad(value(index))

    fun pad(n: Long): String =
        if (n < 0) "-" + (-n).toString().padStart(digits, '0') else n.toString().padStart(digits, '0')

    /** The highest number printed. */
    val last: Long get() = start + step * (count - 1)

    /** The numbering for the next run, carrying on after this one. */
    fun next(): Numbering = copy(start = last + step)

    companion object {
        const val MAX_DIGITS = 12
        const val MAX_COUNT = 9999
    }
}
