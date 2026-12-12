package io.github.mooseontehloose.labelmaker

import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.mooseontehloose.labelmaker.model.LabelSize
import io.github.mooseontehloose.labelmaker.model.Printer

/**
 * Hands finished labels to ZPL Label Print, which previews and prints them.
 * The other half of this is PrintLabelsIntent in ZPL Label Print.
 */
object PrinterApp {
    const val PACKAGE = "io.github.mooseontehloose.zplprint"
    private const val ACTION = "io.github.mooseontehloose.zplprint.action.PRINT_LABELS"
    private const val EXTRA_WIDTH_MILS = "io.github.mooseontehloose.zplprint.extra.WIDTH_MILS"
    private const val EXTRA_HEIGHT_MILS = "io.github.mooseontehloose.zplprint.extra.HEIGHT_MILS"
    private const val EXTRA_PRINTER_ID = "io.github.mooseontehloose.zplprint.extra.PRINTER_ID"
    private const val EXTRA_PRINTED = "io.github.mooseontehloose.zplprint.extra.PRINTED"
    /** ZPL Label Print's saved printers: see PrintersProvider there. */
    private val PRINTERS: Uri = Uri.parse("content://io.github.mooseontehloose.zplprint.printers/printers")
    const val RELEASES = "https://github.com/MooseOnTehLoose/ZplLabelPrint/releases"

    fun printIntent(pdf: Uri, size: LabelSize, printerId: String?): Intent = Intent(ACTION)
        .setPackage(PACKAGE)
        .setDataAndType(pdf, "application/pdf")
        .putExtra(EXTRA_WIDTH_MILS, size.widthMils)
        .putExtra(EXTRA_HEIGHT_MILS, size.heightMils)
        .apply { if (printerId != null) putExtra(EXTRA_PRINTER_ID, printerId) }
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /**
     * How many labels ZPL Label Print printed, from the result it returns,
     * or null if it didn't say (versions before 0.1.0-beta.6 don't).
     */
    fun printed(result: Intent?): Int? =
        result?.takeIf { it.hasExtra(EXTRA_PRINTED) }?.getIntExtra(EXTRA_PRINTED, 0)

    /**
     * The printers saved in ZPL Label Print, default first, or null if it
     * isn't installed (or is a version from before it shared them).
     */
    fun printers(context: Context): List<Printer>? = runCatching {
        context.contentResolver.query(PRINTERS, null, null, null, null)?.use { c ->
            val id = c.getColumnIndexOrThrow("id")
            val name = c.getColumnIndexOrThrow("name")
            val dpi = c.getColumnIndexOrThrow("dpi")
            val w = c.getColumnIndexOrThrow("width_mils")
            val h = c.getColumnIndexOrThrow("height_mils")
            val isDefault = c.getColumnIndexOrThrow("is_default")
            buildList {
                while (c.moveToNext()) {
                    add(Printer(c.getString(id), c.getString(name), c.getInt(dpi), LabelSize(c.getInt(w), c.getInt(h)), c.getInt(isDefault) == 1))
                }
            }
        }
    }.getOrNull()

    /** For any other app: the PDF through the share sheet. */
    fun shareIntent(pdf: Uri): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, pdf)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        null,
    )
}
