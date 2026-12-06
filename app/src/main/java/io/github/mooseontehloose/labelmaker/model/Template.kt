package io.github.mooseontehloose.labelmaker.model

import java.time.LocalDate

/**
 * Fills in the fields in a label's text: `{n}` is the label's number (as
 * set in [Numbering]) and `{date}` is today's date, 2026-12-06. Anything
 * else, braces included, is printed as written.
 */
object Template {
    const val NUMBER = "{n}"
    const val DATE = "{date}"

    fun fill(text: String, numbering: Numbering, index: Int, today: LocalDate = LocalDate.now()): String =
        text.replace(NUMBER, numbering.format(index)).replace(DATE, today.toString())

    fun usesNumber(text: String) = NUMBER in text
}
