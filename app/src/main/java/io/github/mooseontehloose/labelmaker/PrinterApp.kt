package io.github.mooseontehloose.labelmaker

import android.content.Intent
import android.net.Uri
import io.github.mooseontehloose.labelmaker.model.LabelSize

/**
 * Hands finished labels to ZPL Label Print, which previews and prints them.
 * The other half of this is PrintLabelsIntent in ZPL Label Print.
 */
object PrinterApp {
    const val PACKAGE = "io.github.mooseontehloose.zplprint"
    private const val ACTION = "io.github.mooseontehloose.zplprint.action.PRINT_LABELS"
    private const val EXTRA_WIDTH_MILS = "io.github.mooseontehloose.zplprint.extra.WIDTH_MILS"
    private const val EXTRA_HEIGHT_MILS = "io.github.mooseontehloose.zplprint.extra.HEIGHT_MILS"
    const val RELEASES = "https://github.com/MooseOnTehLoose/ZplLabelPrint/releases"

    fun printIntent(pdf: Uri, size: LabelSize): Intent = Intent(ACTION)
        .setPackage(PACKAGE)
        .setDataAndType(pdf, "application/pdf")
        .putExtra(EXTRA_WIDTH_MILS, size.widthMils)
        .putExtra(EXTRA_HEIGHT_MILS, size.heightMils)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /** For any other app: the PDF through the share sheet. */
    fun shareIntent(pdf: Uri): Intent = Intent.createChooser(
        Intent(Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, pdf)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        null,
    )
}
