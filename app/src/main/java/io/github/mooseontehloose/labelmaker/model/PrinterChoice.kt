package io.github.mooseontehloose.labelmaker.model

/** A printer saved in ZPL Label Print, as it describes it to other apps. */
data class Printer(
    val id: String,
    val name: String,
    val dpi: Int,
    /** The labels loaded in it. */
    val labelSize: LabelSize,
    val isDefault: Boolean,
)

/**
 * Which printer labels are laid out for: one saved in ZPL Label Print, or
 * just a resolution, when there's no printer app or no saved printer.
 */
sealed class PrinterChoice {
    abstract val dpi: Int

    data class Saved(val printer: Printer) : PrinterChoice() {
        override val dpi get() = printer.dpi
    }

    data class Manual(override val dpi: Int) : PrinterChoice()

    /** How the choice is remembered. */
    val key: String
        get() = when (this) {
            is Saved -> "printer:" + printer.id
            is Manual -> "dpi:$dpi"
        }

    companion object {
        val RESOLUTIONS = listOf(203, 300, 600)

        /**
         * The choice to use, given the one remembered ([key], may be null) and
         * the printers saved in the printer app (null if it isn't installed).
         * A remembered printer that's gone falls back to the default printer,
         * and with no printers to a remembered or the usual resolution.
         */
        fun resolve(key: String?, printers: List<Printer>?, fallbackDpi: Int = 203): PrinterChoice {
            val list = printers.orEmpty()
            if (key != null && key.startsWith("printer:")) {
                list.firstOrNull { "printer:" + it.id == key }?.let { return Saved(it) }
            }
            if (key != null && key.startsWith("dpi:")) {
                key.removePrefix("dpi:").toIntOrNull()?.takeIf { it in RESOLUTIONS }?.let { return Manual(it) }
            }
            val default = list.firstOrNull { it.isDefault } ?: list.firstOrNull()
            return if (default != null) Saved(default) else Manual(fallbackDpi.takeIf { it in RESOLUTIONS } ?: 203)
        }

        /** Every choice to offer: the saved printers, default first, then each resolution by itself. */
        fun options(printers: List<Printer>?): List<PrinterChoice> =
            printers.orEmpty().sortedByDescending { it.isDefault }.map { Saved(it) } + RESOLUTIONS.map { Manual(it) }
    }
}
