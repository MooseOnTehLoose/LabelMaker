package io.github.mooseontehloose.labelmaker

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import io.github.mooseontehloose.labelmaker.model.Design
import io.github.mooseontehloose.labelmaker.model.PrinterChoice
import io.github.mooseontehloose.labelmaker.render.LabelOutput
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors

/** Every label of the design, and printing them through ZPL Label Print. */
class PreviewActivity : Activity() {
    private lateinit var store: DesignStore
    private lateinit var design: Design
    private val today = LocalDate.now()
    private val worker = Executors.newSingleThreadExecutor()
    private var index = 0
    private var printed = true
    private var generation = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_preview)
        setTitle(R.string.preview_title)
        store = DesignStore(this)
        design = store.load()
        index = savedInstanceState?.getInt("index") ?: 0
        printed = savedInstanceState?.getBoolean("printed") ?: true

        findViewById<Button>(R.id.show_printed).text = getString(R.string.preview_printed, design.dpi)
        findViewById<Button>(R.id.show_design).setOnClickListener { printed = false; showLabel() }
        findViewById<Button>(R.id.show_printed).setOnClickListener { printed = true; showLabel() }
        findViewById<Button>(R.id.prev).setOnClickListener { index--; showLabel() }
        findViewById<Button>(R.id.next).setOnClickListener { index++; showLabel() }
        findViewById<Button>(R.id.print).apply {
            text = resources.getQuantityString(R.plurals.print_n, design.labelCount, design.labelCount)
            setOnClickListener { makePdf { print(it) } }
        }
        findViewById<Button>(R.id.share).setOnClickListener { makePdf { startActivity(PrinterApp.shareIntent(it)) } }
        showLabel()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("index", index)
        outState.putBoolean("printed", printed)
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun showLabel() {
        val count = design.labelCount
        index = index.coerceIn(0, count - 1)
        findViewById<Button>(R.id.prev).isEnabled = index > 0
        findViewById<Button>(R.id.next).isEnabled = index < count - 1
        findViewById<View>(R.id.prev).visibility = if (count > 1) View.VISIBLE else View.INVISIBLE
        findViewById<View>(R.id.next).visibility = if (count > 1) View.VISIBLE else View.INVISIBLE
        findViewById<TextView>(R.id.info).text = getString(R.string.preview_info, index + 1, count, design.size.label)
        findViewById<Button>(R.id.show_design).setTypeface(null, if (printed) Typeface.NORMAL else Typeface.BOLD)
        findViewById<Button>(R.id.show_printed).setTypeface(null, if (printed) Typeface.BOLD else Typeface.NORMAL)

        val g = ++generation
        val i = index
        val p = printed
        worker.execute {
            val (bitmap, problems) = LabelOutput.bitmap(design, i, p, today)
            runOnUiThread {
                if (g != generation || isDestroyed) return@runOnUiThread
                // Printer dots are shown as sharp squares, not blurred.
                findViewById<ImageView>(R.id.image).setImageDrawable(BitmapDrawable(resources, bitmap).apply { isFilterBitmap = false })
                findViewById<TextView>(R.id.problems).apply {
                    visibility = if (problems.isEmpty()) View.GONE else View.VISIBLE
                    text = getString(R.string.problems_title, problems.joinToString("; ") { it.message })
                }
            }
        }
    }

    /** Writes every label to a PDF, then hands its address to [then]. */
    private fun makePdf(then: (Uri) -> Unit) {
        val status = findViewById<TextView>(R.id.status)
        val buttons = listOf(findViewById<Button>(R.id.print), findViewById<Button>(R.id.share))
        status.setText(R.string.making_pdf)
        buttons.forEach { it.isEnabled = false }
        worker.execute {
            val result = runCatching {
                val folder = LabelFileProvider.folder(this)
                folder.listFiles()?.forEach { it.delete() } // only the latest is kept
                val file = File(folder, "labels-${System.currentTimeMillis()}.pdf")
                LabelOutput.writePdf(design, file, today)
                LabelFileProvider.uriFor(file)
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                buttons.forEach { it.isEnabled = true }
                result.onSuccess {
                    status.text = ""
                    then(it)
                }.onFailure { status.text = getString(R.string.pdf_failed, it.message ?: it.toString()) }
            }
        }
    }

    private fun print(pdf: Uri) {
        try {
            // Print on the printer the labels were laid out for, if one was chosen.
            val choice = PrinterChoice.resolve(store.printerKey, PrinterApp.printers(this), design.dpi)
            startActivity(PrinterApp.printIntent(pdf, design.size, (choice as? PrinterChoice.Saved)?.printer?.id))
        } catch (e: ActivityNotFoundException) {
            AlertDialog.Builder(this)
                .setTitle(R.string.printer_app_missing_title)
                .setMessage(R.string.printer_app_missing)
                .setPositiveButton(R.string.get_printer_app) { _, _ ->
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PrinterApp.RELEASES)))
                }
                .setNeutralButton(R.string.share_pdf) { _, _ -> startActivity(PrinterApp.shareIntent(pdf)) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }
        // Handed over: start the next run after these numbers, which the
        // editor offers to undo.
        if (design.usesNumber && design.numbering.carryOn) {
            store.undoNumbering = design.numbering
            design = design.copy(numbering = design.numbering.next())
            store.save(design)
        }
        finish()
    }
}
