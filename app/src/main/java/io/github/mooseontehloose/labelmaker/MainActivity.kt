package io.github.mooseontehloose.labelmaker

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.provider.MediaStore
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import io.github.mooseontehloose.labelmaker.barcode.BarcodeType
import io.github.mooseontehloose.labelmaker.barcode.Barcodes
import io.github.mooseontehloose.labelmaker.barcode.QrContent
import io.github.mooseontehloose.labelmaker.barcode.QrErrorCorrection
import io.github.mooseontehloose.labelmaker.barcode.QrKind
import io.github.mooseontehloose.labelmaker.barcode.ScannedCode
import io.github.mooseontehloose.labelmaker.barcode.Scanner
import io.github.mooseontehloose.labelmaker.model.Align
import io.github.mooseontehloose.labelmaker.model.Box
import io.github.mooseontehloose.labelmaker.model.Design
import io.github.mooseontehloose.labelmaker.model.Element
import io.github.mooseontehloose.labelmaker.model.Font
import io.github.mooseontehloose.labelmaker.model.LabelSize
import io.github.mooseontehloose.labelmaker.model.Numbering
import io.github.mooseontehloose.labelmaker.model.Placement
import io.github.mooseontehloose.labelmaker.model.Printer
import io.github.mooseontehloose.labelmaker.model.PrinterChoice
import io.github.mooseontehloose.labelmaker.model.SavedTemplate
import io.github.mooseontehloose.labelmaker.model.Shading
import io.github.mooseontehloose.labelmaker.model.TemplateStore
import io.github.mooseontehloose.labelmaker.model.Template
import io.github.mooseontehloose.labelmaker.render.LabelOutput
import io.github.mooseontehloose.labelmaker.render.LabelProblem
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors

/** The label editor. */
class MainActivity : Activity() {
    private lateinit var store: DesignStore
    private lateinit var labelView: LabelView
    private var design = Design()
    private val worker = Executors.newSingleThreadExecutor()
    /** ZPL Label Print's saved printers, or null if it isn't installed. */
    private var printers: List<Printer>? = null
    private var choice: PrinterChoice = PrinterChoice.Manual(203)
    private var choices: List<PrinterChoice> = emptyList()
    /** True while controls are being set from the design, so their listeners don't save. */
    private var binding = false

    private lateinit var updates: UpdateCheck
    private lateinit var templates: TemplateStore
    private lateinit var emoji: EmojiPicker
    /** The library label being edited, as it was last saved there, or null for a label not in the library. */
    private var linked: SavedTemplate? = null

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, MENU_LIBRARY, 1, R.string.library).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(Menu.NONE, MENU_SAVE, 2, R.string.save).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(Menu.NONE, MENU_SAVE_AS, 3, R.string.save_as_new)
        updates.addTo(menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        // A label from the library is saved back to it; Save as new keeps a copy instead.
        menu.findItem(MENU_SAVE)?.isEnabled = linked == null || changed()
        menu.findItem(MENU_SAVE_AS)?.isVisible = linked != null
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        MENU_LIBRARY -> { openLibrary(); true }
        MENU_SAVE -> { saveToLibrary(); true }
        MENU_SAVE_AS -> { saveAs(); true }
        else -> updates.onItem(item) || super.onOptionsItemSelected(item)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = DesignStore(this)
        // Loaded now, not only in onResume: views put back after the screen is
        // rebuilt (dark mode switched, say) call their listeners before then.
        design = store.load()
        templates = TemplateStore(File(filesDir, "templates"))
        emoji = EmojiPicker(this, worker)
        updates = UpdateCheck(this, "MooseOnTehLoose/LabelMaker")
        // Opened from the launcher, not to print something: see if there's a newer release.
        if (savedInstanceState == null && intent?.action == Intent.ACTION_MAIN) updates.checkIfDue()
        labelView = findViewById(R.id.label_view)

        labelView.onSelect = { id -> findViewById<View>(R.id.selection_row).visibility = if (id != null) View.VISIBLE else View.GONE }
        labelView.onChange = { update(it) }
        labelView.onEdit = { editElement(it) }

        bindSizes()
        findViewById<RadioGroup>(R.id.orientation).setOnCheckedChangeListener { _, id ->
            val portrait = id == R.id.portrait
            if (!binding && portrait != design.portrait) update(design.oriented(portrait))
        }
        bindPrinters()
        button(R.id.use_printer_size) { (choice as? PrinterChoice.Saved)?.let { resize(it.printer.labelSize) } }
        button(R.id.edit_element) { selected()?.let { editElement(it) } }
        button(R.id.delete_element) { selected()?.let { update(design.remove(it.id)) } }
        button(R.id.add_text) { add(newText(getString(R.string.new_text)), edit = true) }
        button(R.id.add_barcode) { add(newBarcode(BarcodeType.CODE_128), edit = true) }
        button(R.id.add_qr) { add(newBarcode(BarcodeType.QR_CODE), edit = true) }
        button(R.id.add_emoji) { emoji.show { add(newText(it, square = true)) } }
        button(R.id.add_number) { add(newText(Template.NUMBER, bold = true)) }
        button(R.id.add_date) { add(newText(Template.DATE)) }
        button(R.id.scan) { scan() }
        button(R.id.numbering) { editNumbering() }
        button(R.id.undo) { undoCarryOn() }
        button(R.id.print) { makePdf { pdf, problems -> confirmProblems(problems) { print(pdf) } } }
        button(R.id.share) { makePdf { pdf, _ -> startActivity(PrinterApp.shareIntent(pdf)) } }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        // The printers may have changed in ZPL Label Print.
        design = store.load()
        // The library label being edited, unless it's been deleted.
        linked = store.libraryId?.let { templates.get(it) }
        if (linked == null) store.libraryId = null
        loadPrinters()
        show(design)
        val undo = store.undoNumbering
        findViewById<View>(R.id.undo_row).visibility = if (undo != null) View.VISIBLE else View.GONE
        if (undo != null) findViewById<TextView>(R.id.undo_text).text = getString(R.string.carried_on, design.numberedText(0))
    }

    // ---- Printing ----

    /** Writes every label to a PDF, then hands it and anything that couldn't be drawn to [then]. */
    private fun makePdf(then: (Uri, List<LabelProblem>) -> Unit) {
        val status = findViewById<TextView>(R.id.status)
        val buttons = listOf(findViewById<Button>(R.id.print), findViewById<Button>(R.id.share))
        val d = design
        status.setText(R.string.making_pdf)
        buttons.forEach { it.isEnabled = false }
        worker.execute {
            val result = runCatching {
                val folder = LabelFileProvider.folder(this)
                folder.listFiles()?.forEach { it.delete() } // only the latest is kept
                val file = File(folder, "labels-${System.currentTimeMillis()}.pdf")
                val problems = LabelOutput.writePdf(d, file, LocalDate.now())
                LabelFileProvider.uriFor(file) to problems
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                buttons.forEach { it.isEnabled = true }
                result.onSuccess { (pdf, problems) ->
                    status.text = ""
                    then(pdf, problems)
                }.onFailure { status.text = getString(R.string.pdf_failed, it.message ?: it.toString()) }
            }
        }
    }

    /** Asks before printing labels that can't be drawn in full, such as a number too long for its barcode. */
    private fun confirmProblems(problems: List<LabelProblem>, go: () -> Unit) {
        if (problems.isEmpty()) return go()
        val shown = 5
        val count = design.labelCount
        val lines = problems.take(shown).map { getString(R.string.series_problem_line, it.index + 1, count, it.problem.message) } +
            if (problems.size > shown) listOf(resources.getQuantityString(R.plurals.series_problems_more, problems.size - shown, problems.size - shown)) else emptyList()
        AlertDialog.Builder(this)
            .setTitle(R.string.series_problems_title)
            .setMessage(lines.joinToString("\n"))
            .setPositiveButton(R.string.print_anyway) { _, _ -> go() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun print(pdf: Uri) {
        try {
            // Print on the printer the labels were laid out for, if one was chosen.
            startActivityForResult(PrinterApp.printIntent(pdf, design.size, (choice as? PrinterChoice.Saved)?.printer?.id), REQUEST_PRINT)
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
        }
    }

    /**
     * Back from ZPL Label Print: if it printed the labels, the next run starts
     * after these numbers, which can be undone. One that doesn't say whether
     * it printed (an older version) is taken to have printed them.
     */
    private fun printed(result: Intent?) {
        if (PrinterApp.printed(result) == 0) return
        // The design printed, as saved; this may be a new screen, after the phone ran low on memory.
        design = store.load()
        linked = store.libraryId?.let { templates.get(it) }
        if (design.usesNumber && design.numbering.carryOn) {
            store.undoNumbering = design.numbering
            val next = design.numbering.next()
            store.save(design.copy(numbering = next))
            // The library label carries on too, so printing it again doesn't repeat numbers.
            linked = linked?.let { templates.update(it.id, it.design.copy(numbering = next)) }
        }
    }

    private fun selected(): Element? = design.elements.firstOrNull { it.id == labelView.selectedId }

    /** Saves a change and shows it. */
    private fun update(d: Design) {
        store.save(d)
        show(d)
    }

    private fun show(d: Design) {
        design = d
        labelView.design = d
        actionBar?.subtitle = linked?.let { if (changed()) getString(R.string.editing_changed, it.name) else it.name }
        binding = true
        val sizes = findViewById<Spinner>(R.id.label_size)
        val common = LabelSize.COMMON.indexOf(d.size)
        @Suppress("UNCHECKED_CAST")
        (sizes.adapter as ArrayAdapter<String>).apply {
            setNotifyOnChange(false)
            clear()
            addAll(LabelSize.COMMON.map { it.label })
            // A custom size is listed after the common ones, then "Custom size…".
            if (common < 0) add(d.size.label)
            add(getString(R.string.custom_size))
            notifyDataSetChanged()
        }
        sizes.setSelection(if (common < 0) LabelSize.COMMON.size else common)
        findViewById<Spinner>(R.id.printer).setSelection(choices.indexOf(choice).coerceAtLeast(0))
        // A square label is the same either way round.
        val orientation = findViewById<RadioGroup>(R.id.orientation)
        orientation.visibility = if (d.size.widthMils == d.size.heightMils) View.GONE else View.VISIBLE
        orientation.check(if (d.portrait) R.id.portrait else R.id.landscape)
        // A tall label gets a taller view, so it isn't tiny.
        val viewHeight = ((if (d.portrait) 380 else 260) * resources.displayMetrics.density).toInt()
        if (labelView.layoutParams.height != viewHeight) labelView.layoutParams = labelView.layoutParams.apply { height = viewHeight }
        binding = false

        // A printer with other labels loaded: offer its size.
        val printer = (choice as? PrinterChoice.Saved)?.printer
        val mismatch = printer != null && printer.labelSize != d.size
        findViewById<View>(R.id.size_note_row).visibility = if (mismatch) View.VISIBLE else View.GONE
        if (mismatch) {
            findViewById<TextView>(R.id.size_note).text = getString(R.string.size_mismatch, printer!!.name, printer.labelSize.label)
            findViewById<Button>(R.id.use_printer_size).text = getString(R.string.use_size, printer.labelSize.label)
        }

        val n = d.numbering
        findViewById<TextView>(R.id.numbering_summary).text = if (d.usesNumber) {
            resources.getQuantityString(R.plurals.numbering_summary, n.count, n.count, d.numberedText(0), d.numberedText(n.count - 1))
        } else {
            getString(R.string.numbering_unused)
        }
        findViewById<Button>(R.id.print).text =
            resources.getQuantityString(R.plurals.print_n, d.labelCount, d.labelCount)

        // Problems show once the view has drawn the label.
        labelView.post {
            val problems = labelView.problems
            findViewById<TextView>(R.id.problems).apply {
                visibility = if (problems.isEmpty()) View.GONE else View.VISIBLE
                text = getString(R.string.problems_title, problems.joinToString("; ") { it.message })
            }
        }
    }

    // ---- Label size and resolution ----

    private fun bindSizes() {
        val sizes = findViewById<Spinner>(R.id.label_size)
        sizes.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, mutableListOf<String>())
        sizes.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (binding) return
                when {
                    position < LabelSize.COMMON.size -> resize(LabelSize.COMMON[position])
                    position == sizes.adapter.count - 1 -> customSize()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    // ---- Printer ----

    private fun bindPrinters() {
        val spinner = findViewById<Spinner>(R.id.printer)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, mutableListOf<String>())
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (binding) return
                val picked = choices.getOrNull(position) ?: return
                choice = picked
                store.printerKey = picked.key
                // Barcodes are laid out again for this printer's resolution.
                update(design.copy(dpi = picked.dpi))
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }

    /** Reads ZPL Label Print's printers and settles which one labels are for. */
    private fun loadPrinters() {
        printers = PrinterApp.printers(this)
        choices = PrinterChoice.options(printers)
        choice = PrinterChoice.resolve(store.printerKey, printers, design.dpi)
        if (design.dpi != choice.dpi) {
            design = design.copy(dpi = choice.dpi)
            store.save(design)
        }
        @Suppress("UNCHECKED_CAST")
        (findViewById<Spinner>(R.id.printer).adapter as ArrayAdapter<String>).apply {
            setNotifyOnChange(false)
            clear()
            addAll(choices.map {
                when (it) {
                    is PrinterChoice.Saved -> getString(R.string.printer_item, it.printer.name, it.dpi, it.printer.labelSize.label)
                    is PrinterChoice.Manual -> getString(R.string.printer_manual, it.dpi)
                }
            })
            notifyDataSetChanged()
        }
        val list = printers
        findViewById<TextView>(R.id.printer_note).apply {
            visibility = if (list.isNullOrEmpty()) View.VISIBLE else View.GONE
            setText(if (list == null) R.string.printer_app_none else R.string.printer_app_empty)
        }
    }

    /** Changes the label size, scaling everything on it to match. */
    private fun resize(size: LabelSize) {
        if (size != design.size) update(design.resized(size))
    }

    private fun customSize() {
        val width = numberField(LabelSize.inches(design.size.widthMils), decimal = true)
        val height = numberField(LabelSize.inches(design.size.heightMils), decimal = true)
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.custom_size_title)
            .setView(form(R.string.custom_width to width, R.string.custom_height to height))
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { show(design) }
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val w = LabelSize.parseInches(width.text.toString())
            val h = LabelSize.parseInches(height.text.toString())
            if (w == null || h == null || w !in LabelSize.WIDTH_MILS || h !in LabelSize.HEIGHT_MILS) {
                width.error = getString(R.string.custom_size_invalid)
                return@setOnClickListener
            }
            resize(LabelSize(w, h))
            dialog.dismiss()
        }
    }

    // ---- Adding things ----

    /**
     * A new element's box, a fraction of the label: in free space if there's
     * any (made smaller if need be), else centered on top of the rest.
     */
    private fun centered(wFrac: Double, hFrac: Double, square: Boolean = false): Box {
        val size = design.canvas
        var w = (size.widthMils * wFrac).toInt()
        var h = (size.heightMils * hFrac).toInt()
        if (square) {
            w = minOf(w, h); h = w
        }
        return Placement.free(size, design.elements.map { it.box }, w, h)
            ?: Box((size.widthMils - w) / 2, (size.heightMils - h) / 2, w, h)
    }

    private fun newText(text: String, bold: Boolean = false, square: Boolean = false) =
        Element.Text(box = if (square) centered(0.4, 0.4, square = true) else centered(0.6, 0.25), text = text, bold = bold)

    private fun newBarcode(type: BarcodeType) = Element.Barcode(
        box = if (type.isLinear) centered(0.8, 0.5) else centered(0.6, 0.7, square = true),
        type = type,
        data = if (design.usesNumber || type.isLinear) Template.NUMBER else "https://",
    )

    private fun add(e: Element, edit: Boolean = false) {
        if (design.elements.any { Placement.overlaps(e.box, it.box) }) {
            Toast.makeText(this, R.string.no_free_space, Toast.LENGTH_LONG).show()
        }
        update(design.copy(elements = design.elements + e))
        labelView.selectedId = e.id
        if (edit) editElement(e)
    }

    // ---- Editing things ----

    private fun editElement(e: Element) = when (e) {
        is Element.Text -> editText(e)
        is Element.Barcode -> editBarcode(e)
    }

    private fun editText(e: Element.Text) {
        val text = EditText(this).apply {
            setText(e.text)
            hint = getString(R.string.text_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 2
        }
        val bold = CheckBox(this).apply { setText(R.string.bold); isChecked = e.bold }
        val aligns = listOf(Align.LEFT to R.string.align_left, Align.CENTER to R.string.align_center, Align.RIGHT to R.string.align_right)
        val align = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            aligns.forEachIndexed { i, (a, label) ->
                addView(RadioButton(context).apply { id = ALIGN_ID + i; setText(label); isChecked = a == e.align })
            }
        }
        val inserts = row(
            insertButton(R.string.insert_number, text, Template.NUMBER),
            insertButton(R.string.insert_date, text, Template.DATE),
        )
        val italic = CheckBox(this).apply { setText(R.string.italic); isChecked = e.italic }
        val fonts = Font.entries
        val font = spinner(fonts, fonts.indexOf(e.font))
        val turns = resources.getStringArray(R.array.rotations).toList()
        val rotation = spinner(turns, Design.ROTATIONS.indexOf(e.rotation).coerceAtLeast(0))
        val maxSize = numberField(e.maxPoints?.toString() ?: "").apply { hint = getString(R.string.max_size_hint) }
        val inverted = CheckBox(this).apply { setText(R.string.inverted); isChecked = e.inverted }
        val shadings = Shading.entries
        val shading = spinner(shadings, shadings.indexOf(e.shading))
        val content = column(
            text, inserts, row(bold, italic), align,
            caption(R.string.font), font, caption(R.string.rotation), rotation,
            caption(R.string.max_size), maxSize, inverted,
            caption(R.string.shading), shading, TextView(this).apply { setText(R.string.shading_note) },
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.edit_text_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val a = aligns.getOrNull(align.checkedRadioButtonId - ALIGN_ID)?.first ?: e.align
                update(design.replace(e.copy(
                    text = text.text.toString(), bold = bold.isChecked, align = a,
                    italic = italic.isChecked, font = fonts[font.selectedItemPosition],
                    rotation = Design.ROTATIONS[rotation.selectedItemPosition],
                    maxPoints = maxSize.text.toString().toIntOrNull()?.takeIf { it > 0 },
                    inverted = inverted.isChecked, shading = shadings[shading.selectedItemPosition],
                )))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun editBarcode(e: Element.Barcode) {
        val types = BarcodeType.entries
        val type = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, types)
            setSelection(types.indexOf(e.type))
        }
        val hint = TextView(this)
        // Insert number goes into whichever field was typed in last.
        var target: EditText? = null
        fun focusTarget(f: EditText) = f.setOnFocusChangeListener { v, has -> if (has) target = v as EditText }
        val data = EditText(this).apply {
            setText(e.data)
            this.hint = getString(R.string.barcode_data_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        focusTarget(data)
        target = data
        val check = TextView(this)
        val showText = CheckBox(this).apply { setText(R.string.show_text); isChecked = e.showText }

        // A QR code is filled in through a form for what it holds.
        val kinds = QrKind.entries
        var values = mutableMapOf<String, String>()
        var readers = mapOf<String, () -> String>()
        val kind = Spinner(this).apply { adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, kinds) }
        val qrForm = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val levels = QrErrorCorrection.entries
        val level = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, levels)
            setSelection(levels.indexOf(e.errorCorrection))
        }
        val qrViews = listOf(caption(R.string.qr_contents), kind, qrForm, caption(R.string.qr_error_correction), level)
        var shownKind: QrKind? = null

        fun isQr() = types[type.selectedItemPosition] == BarcodeType.QR_CODE
        fun qrText() = kinds[kind.selectedItemPosition].build(values + readers.mapValues { it.value() }).encode()
        fun encoded() = if (isQr()) qrText() else data.text.toString()

        lateinit var validate: () -> Unit
        fun buildForm(k: QrKind) {
            values.putAll(readers.mapValues { it.value() }) // carry matching fields over, such as a phone number
            shownKind = k
            qrForm.removeAllViews()
            val r = mutableMapOf<String, () -> String>()
            var password: View? = null
            var passwordCaption: View? = null
            for (f in k.fields) {
                val v = values[f.key] ?: ""
                when (f.input) {
                    QrKind.Input.CHECK -> {
                        val box = CheckBox(this).apply { text = f.label; isChecked = v == "true"; setOnCheckedChangeListener { _, _ -> validate() } }
                        qrForm.addView(box)
                        r[f.key] = { box.isChecked.toString() }
                    }
                    QrKind.Input.SECURITY -> {
                        val options = QrContent.Security.entries
                        val spinner = Spinner(this).apply {
                            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, options)
                            setSelection(options.indexOfFirst { it.name == v }.coerceAtLeast(0))
                        }
                        qrForm.addView(caption(f.label)); qrForm.addView(spinner)
                        r[f.key] = { options[spinner.selectedItemPosition].name }
                        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                                val open = options[position] == QrContent.Security.NONE
                                password?.visibility = if (open) View.GONE else View.VISIBLE
                                passwordCaption?.visibility = password?.visibility ?: View.VISIBLE
                                validate()
                            }
                            override fun onNothingSelected(parent: AdapterView<*>?) {}
                        }
                    }
                    else -> {
                        val field = EditText(this).apply {
                            setText(v)
                            inputType = when (f.input) {
                                QrKind.Input.MULTILINE -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                                QrKind.Input.URL -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                                QrKind.Input.PHONE -> InputType.TYPE_CLASS_PHONE
                                QrKind.Input.EMAIL -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                                // Shown: it's printed on the label anyway.
                                QrKind.Input.PASSWORD -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                                else -> InputType.TYPE_CLASS_TEXT
                            }
                            addTextChangedListener(watcher { validate() })
                        }
                        focusTarget(field)
                        val c = caption(f.label)
                        qrForm.addView(c); qrForm.addView(field)
                        if (f.input == QrKind.Input.PASSWORD) { password = field; passwordCaption = c }
                        r[f.key] = { field.text.toString() }
                    }
                }
            }
            readers = r
            target = (0 until qrForm.childCount).map { qrForm.getChildAt(it) }.filterIsInstance<EditText>().firstOrNull() ?: data
        }

        validate = {
            val t = types[type.selectedItemPosition]
            hint.text = t.hint
            showText.visibility = if (t.isLinear) View.VISIBLE else View.GONE
            data.visibility = if (isQr()) View.GONE else View.VISIBLE
            qrViews.forEach { it.visibility = if (isQr()) View.VISIBLE else View.GONE }
            val value = Template.fill(encoded(), design.numbering, 0)
            val ok = runCatching { Barcodes.modules(t, value, levels[level.selectedItemPosition]) }.isSuccess
            check.text = if (ok) getString(R.string.barcode_ok, value) else getString(R.string.barcode_bad, t.label, value)
            check.setTextColor(if (ok) hint.currentTextColor else ERROR_COLOR)
        }

        // Start the form from what the code holds now.
        fun startForm(text: String) {
            val content = QrContent.parse(text)
            values = content.values().toMutableMap()
            readers = emptyMap()
            kind.setSelection(kinds.indexOf(content.kind))
            buildForm(content.kind)
        }
        startForm(e.data)
        var wasQr = isQr()

        type.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                // Switching between a QR code and another type keeps what it encodes.
                if (isQr() && !wasQr) startForm(data.text.toString())
                if (!isQr() && wasQr) data.setText(qrText())
                wasQr = isQr()
                validate()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        kind.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (kinds[position] != shownKind) buildForm(kinds[position])
                validate()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        level.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = validate()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        data.addTextChangedListener(watcher { validate() })
        validate()

        val insert = Button(this).apply {
            setText(R.string.insert_number)
            setOnClickListener { target?.let { it.text.insert(it.selectionStart.coerceAtLeast(0), Template.NUMBER) } }
        }
        val content = column(type, hint, data, *qrViews.toTypedArray(), insert, check, showText)
        AlertDialog.Builder(this)
            .setTitle(R.string.edit_barcode_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                update(design.replace(e.copy(
                    type = types[type.selectedItemPosition],
                    data = encoded(),
                    showText = showText.isChecked,
                    errorCorrection = levels[level.selectedItemPosition],
                )))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun caption(label: Int) = caption(getString(label))

    private fun caption(label: String) = TextView(this).apply { text = label; setPadding(0, pad / 2, 0, 0) }

    // ---- Scanning a barcode ----

    private fun scan() {
        AlertDialog.Builder(this)
            .setTitle(R.string.scan_title)
            .setMessage(R.string.scan_message)
            .setPositiveButton(R.string.scan_camera) { _, _ -> takePhoto() }
            .setNeutralButton(R.string.scan_picture) { _, _ -> pickPicture() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** The camera app takes the photo, so no camera permission is needed. */
    private fun takePhoto() {
        val (_, uri) = LabelFileProvider.photoFile(this)
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            .putExtra(MediaStore.EXTRA_OUTPUT, uri)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri("", uri)
        try {
            startActivityForResult(intent, REQUEST_PHOTO)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.scan_no_camera, Toast.LENGTH_LONG).show()
        }
    }

    private fun pickPicture() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try {
            startActivityForResult(intent, REQUEST_PICTURE)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.scan_no_picker, Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // Cancelled or not, ZPL Label Print says how many it printed (or, before
        // it said, nothing at all).
        if (requestCode == REQUEST_PRINT) return printed(data)
        if (resultCode != RESULT_OK) return
        if (requestCode == REQUEST_LIBRARY) return fromLibrary(data ?: return)
        val source = when (requestCode) {
            REQUEST_PHOTO -> File(File(cacheDir, LabelFileProvider.SCAN_FOLDER), "photo.jpg")
                .takeIf { it.length() > 0 }?.let { ImageDecoder.createSource(it) }
            REQUEST_PICTURE -> data?.data?.let { ImageDecoder.createSource(contentResolver, it) }
            else -> return
        } ?: return
        readCodes(source)
    }

    /** Finds the barcodes in a picture, away from the screen, then offers them. */
    private fun readCodes(source: ImageDecoder.Source) {
        val status = findViewById<TextView>(R.id.status)
        status.setText(R.string.scanning)
        worker.execute {
            val result = runCatching {
                val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val longest = maxOf(w, h)
                    // Big enough for a small code, small enough to read quickly.
                    if (longest > SCAN_PIXELS) decoder.setTargetSize(w * SCAN_PIXELS / longest, h * SCAN_PIXELS / longest)
                }.copy(Bitmap.Config.ARGB_8888, false)
                val px = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                Scanner.scan(bitmap.width, bitmap.height, px)
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                status.text = ""
                result.onSuccess { codes ->
                    when (codes.size) {
                        0 -> AlertDialog.Builder(this)
                            .setTitle(R.string.scan_none_title)
                            .setMessage(R.string.scan_none)
                            .setPositiveButton(R.string.scan_again) { _, _ -> scan() }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                        1 -> addScanned(codes.single())
                        else -> AlertDialog.Builder(this)
                            .setTitle(R.string.scan_which)
                            .setItems(codes.map { "${it.formatName}: ${it.text.lineSequence().first()}" }.toTypedArray()) { _, i -> addScanned(codes[i]) }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    }
                }.onFailure { status.text = getString(R.string.scan_failed, it.message ?: it.toString()) }
            }
        }
    }

    private fun addScanned(code: ScannedCode) {
        if (code.converted) {
            Toast.makeText(this, getString(R.string.scan_converted, code.formatName, code.labelType.label), Toast.LENGTH_LONG).show()
        }
        add(newBarcode(code.labelType).copy(data = code.text), edit = true)
    }

    // ---- Library ----

    /** Whether the label has changed since it was last saved in the library. */
    private fun changed(): Boolean {
        val saved = linked?.design ?: return false
        // Laid out for another printer is still the same label.
        return saved.copy(dpi = 0) != design.copy(dpi = 0)
    }

    private fun openLibrary() {
        val intent = Intent(this, LibraryActivity::class.java)
            .putExtra(LibraryActivity.EXTRA_DPI, choice.dpi)
            .putExtra(LibraryActivity.EXTRA_OPEN_ID, linked?.id)
        startActivityForResult(intent, REQUEST_LIBRARY)
    }

    /** Opens, or opens and prints, what was chosen in the library. */
    private fun fromLibrary(data: Intent) {
        val id = data.getStringExtra(LibraryActivity.EXTRA_ID)
        when (data.getStringExtra(LibraryActivity.EXTRA_ACTION)) {
            LibraryActivity.ACTION_BLANK -> confirmReplace(getString(R.string.template_blank), Design(size = design.size), null)
            LibraryActivity.ACTION_EXAMPLE -> confirmReplace(getString(R.string.template_example), Design.sample(design.size), null)
            LibraryActivity.ACTION_EDIT, LibraryActivity.ACTION_PRINT -> {
                val t = id?.let { templates.get(it) } ?: return
                val printing = data.getStringExtra(LibraryActivity.EXTRA_ACTION) == LibraryActivity.ACTION_PRINT
                confirmReplace(t.name, t.design, t) {
                    if (printing) makePdf { pdf, problems -> confirmProblems(problems) { print(pdf) } }
                }
            }
        }
    }

    /**
     * Opening a label replaces the one being worked on, so ask first, unless
     * it's empty or saved in the library as it is. [from] is the library
     * label opened, if it is one; [then] runs once it's open.
     */
    private fun confirmReplace(name: String, d: Design, from: SavedTemplate?, then: () -> Unit = {}) {
        val open = {
            store.undoNumbering = null
            findViewById<View>(R.id.undo_row).visibility = View.GONE
            labelView.selectedId = null
            linked = from
            store.libraryId = from?.id
            // Laid out for the printer chosen now, not the one it was saved with.
            update(d.copy(dpi = choice.dpi))
            then()
        }
        val unsaved = design.elements.isNotEmpty() && (linked == null || changed())
        if (!unsaved) return open()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.template_open_title, name))
            .setMessage(R.string.template_open_message)
            .setPositiveButton(R.string.open) { _, _ -> open() }
            .setNeutralButton(R.string.save_first) { _, _ -> saveToLibrary { open() } }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Saves the label back to the library, or under a new name if it isn't from there. */
    private fun saveToLibrary(then: () -> Unit = {}) {
        val t = linked ?: return saveAs(then)
        val saved = templates.update(t.id, design) ?: return saveAs(then)
        linked = saved
        Toast.makeText(this, getString(R.string.template_saved, saved.name), Toast.LENGTH_SHORT).show()
        show(design)
        then()
    }

    /** Saves the label in the library under a name, and goes on editing that. */
    private fun saveAs(then: () -> Unit = {}) {
        val name = EditText(this).apply {
            hint = getString(R.string.template_name)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (linked == null) R.string.save_template_title else R.string.save_as_new_title)
            .setView(column(name, TextView(this).apply { setText(R.string.save_template_note) }))
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = name.text.toString().trim()
            if (n.isEmpty()) {
                name.error = getString(R.string.template_name_needed)
                return@setOnClickListener
            }
            fun save() {
                val t = templates.save(n, design)
                linked = t
                store.libraryId = t.id
                Toast.makeText(this, getString(R.string.template_saved, t.name), Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                show(design)
                then()
            }
            val taken = templates.find(n)
            if (taken == null || taken.id == linked?.id) return@setOnClickListener save()
            AlertDialog.Builder(this)
                .setMessage(getString(R.string.template_replace, taken.name))
                .setPositiveButton(R.string.replace) { _, _ -> save() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    // ---- Numbering ----

    private fun editNumbering() {
        val n = design.numbering
        val start = numberField(n.start.toString(), signed = true)
        val count = numberField(n.count.toString())
        val step = numberField(n.step.toString())
        val digits = numberField(n.digits.toString())
        val down = CheckBox(this).apply { setText(R.string.numbering_down); isChecked = n.down }
        val carryOn = CheckBox(this).apply { setText(R.string.numbering_carry_on); isChecked = n.carryOn }
        val summary = TextView(this).apply { textSize = 16f }

        fun read(): Numbering? = runCatching {
            Numbering(
                start = start.text.toString().toLong(),
                count = count.text.toString().toInt().also { require(it <= Numbering.MAX_COUNT) },
                step = step.text.toString().toLong(),
                digits = digits.text.toString().toInt(),
                down = down.isChecked,
                carryOn = carryOn.isChecked,
            )
        }.getOrNull()

        fun refresh() {
            val r = read()
            summary.text = if (r == null) {
                getString(R.string.numbering_invalid)
            } else {
                val d = design.copy(numbering = r)
                resources.getQuantityString(R.plurals.numbering_summary, r.count, r.count, d.numberedText(0), d.numberedText(r.count - 1))
            }
        }
        listOf(start, count, step, digits).forEach { it.addTextChangedListener(watcher { refresh() }) }
        down.setOnCheckedChangeListener { _, _ -> refresh() }
        refresh()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(form(
                R.string.numbering_start to start, R.string.numbering_count to count,
                R.string.numbering_step to step, R.string.numbering_digits to digits,
            ))
            addView(column(down, carryOn, summary))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.numbering_title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val r = read() ?: return@setOnClickListener
            store.undoNumbering = null
            findViewById<View>(R.id.undo_row).visibility = View.GONE
            update(design.copy(numbering = r))
            dialog.dismiss()
        }
    }

    private fun undoCarryOn() {
        val previous = store.undoNumbering ?: return
        store.undoNumbering = null
        findViewById<View>(R.id.undo_row).visibility = View.GONE
        linked = linked?.let { templates.update(it.id, it.design.copy(numbering = previous)) }
        update(design.copy(numbering = previous))
    }

    // ---- Small view helpers ----

    private fun numberField(value: String, decimal: Boolean = false, signed: Boolean = false) = EditText(this).apply {
        setText(value)
        inputType = InputType.TYPE_CLASS_NUMBER or
            (if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0) or
            (if (signed) InputType.TYPE_NUMBER_FLAG_SIGNED else 0)
    }

    private fun insertButton(label: Int, into: EditText, field: String) = Button(this).apply {
        setText(label)
        setOnClickListener { into.text.insert(into.selectionStart.coerceAtLeast(0), field) }
    }

    private fun watcher(onChange: () -> Unit) = object : TextWatcher {
        override fun afterTextChanged(s: Editable?) = onChange()
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
    }

    private val pad get() = (20 * resources.displayMetrics.density).toInt()

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
        views.forEach { addView(it) }
    }

    /** Fields with a caption above each, as hints vanish once a field is filled in. */
    private fun form(vararg fields: Pair<Int, EditText>) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, pad / 2, pad, 0)
        for ((label, field) in fields) {
            val caption = TextView(context).apply { setText(label); setPadding(0, pad / 2, 0, 0) }
            caption.labelFor = View.generateViewId().also { field.id = it }
            addView(caption)
            addView(field)
        }
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        views.forEach { addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
    }

    private fun <T> spinner(items: List<T>, selected: Int) = Spinner(this).apply {
        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected.coerceAtLeast(0))
    }

    private fun button(id: Int, onClick: () -> Unit) = findViewById<Button>(id).setOnClickListener { onClick() }

    companion object {
        private const val ALIGN_ID = 0x7f0a1000
        private const val ERROR_COLOR = 0xFFC62828.toInt()
        private const val MENU_LIBRARY = 0x75801
        private const val MENU_SAVE = 0x75802
        private const val MENU_SAVE_AS = 0x75803
        private const val REQUEST_PHOTO = 1
        private const val REQUEST_PICTURE = 2
        private const val REQUEST_LIBRARY = 3
        private const val REQUEST_PRINT = 4
        /** The longest side a picture is read at. */
        private const val SCAN_PIXELS = 2400
    }
}
