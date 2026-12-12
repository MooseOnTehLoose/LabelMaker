package io.github.mooseontehloose.labelmaker

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import io.github.mooseontehloose.labelmaker.model.Design
import io.github.mooseontehloose.labelmaker.model.SavedTemplate
import io.github.mooseontehloose.labelmaker.model.TemplateStore
import io.github.mooseontehloose.labelmaker.render.LabelPainter
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.min

/**
 * The library of saved labels, each shown as it looks: print one again,
 * open it to edit, copy, rename or delete it, or start a new label. What to
 * open or print goes back to the editor, which does it.
 */
class LibraryActivity : Activity() {
    private lateinit var templates: TemplateStore
    private val worker = Executors.newSingleThreadExecutor()
    private val thumbnails = LruCache<String, Bitmap>(64)
    private val density by lazy { resources.displayMetrics.density }
    private val pad by lazy { (16 * density).toInt() }

    private var all: List<SavedTemplate> = emptyList()
    private lateinit var adapter: LabelAdapter
    private lateinit var search: EditText
    private lateinit var empty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.library_title)
        templates = TemplateStore(File(filesDir, "templates"))

        val blank = Button(this).apply { setText(R.string.template_blank); setOnClickListener { finishWith(ACTION_BLANK) } }
        val example = Button(this).apply { setText(R.string.template_example); setOnClickListener { finishWith(ACTION_EXAMPLE) } }
        val starters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(blank, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(example, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        search = EditText(this).apply {
            hint = getString(R.string.library_search)
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) = filter()
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            })
        }
        empty = TextView(this).apply { setPadding(0, pad, 0, 0) }
        adapter = LabelAdapter()
        val list = ListView(this).apply {
            adapter = this@LibraryActivity.adapter
            setOnItemClickListener { _, _, position, _ -> actions(this@LibraryActivity.adapter.items[position]) }
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(context).apply { setText(R.string.library_new); setTextAppearance(android.R.style.TextAppearance_Small) })
            addView(starters)
            addView(search)
            addView(empty)
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        // Kept clear of the status and navigation bars (its own padding would be replaced).
        setContentView(android.widget.FrameLayout(this).apply { fitsSystemWindows = true; addView(page) })
    }

    /** Back to the editor as it was. */
    override fun onNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun reload() {
        all = templates.list()
        filter()
    }

    private fun filter() {
        val q = search.text.toString().trim()
        adapter.items = if (q.isEmpty()) all else all.filter { it.name.contains(q, ignoreCase = true) }
        search.visibility = if (all.size > 4) View.VISIBLE else View.GONE
        empty.visibility = if (adapter.items.isEmpty()) View.VISIBLE else View.GONE
        empty.setText(if (all.isEmpty()) R.string.library_empty else R.string.library_no_match)
    }

    private fun finishWith(action: String, id: String? = null) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_ACTION, action).putExtra(EXTRA_ID, id))
        finish()
    }

    private fun actions(t: SavedTemplate) {
        val items = arrayOf(
            getString(R.string.library_print), getString(R.string.library_edit), getString(R.string.library_duplicate),
            getString(R.string.rename), getString(R.string.delete),
        )
        AlertDialog.Builder(this)
            .setTitle(t.name)
            .setItems(items) { _, i ->
                when (i) {
                    0 -> finishWith(ACTION_PRINT, t.id)
                    1 -> finishWith(ACTION_EDIT, t.id)
                    2 -> { templates.duplicate(t.id); reload() }
                    3 -> rename(t)
                    4 -> AlertDialog.Builder(this)
                        .setMessage(getString(R.string.template_delete, t.name))
                        .setPositiveButton(R.string.delete) { _, _ -> templates.delete(t.id); reload() }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun rename(t: SavedTemplate) {
        val name = EditText(this).apply { setText(t.name); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        val box = LinearLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.rename)
            .setView(box)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = name.text.toString().trim()
            when {
                n.isEmpty() -> name.error = getString(R.string.template_name_needed)
                !templates.rename(t.id, n) -> name.error = getString(R.string.template_name_taken)
                else -> { dialog.dismiss(); reload() }
            }
        }
    }

    /** What's on the label, in a line. */
    private fun details(t: SavedTemplate): String {
        val d = t.design
        val shape = getString(if (d.portrait) R.string.portrait else R.string.landscape)
        val parts = mutableListOf(getString(R.string.library_size, d.size.label, shape.lowercase()))
        if (d.usesNumber) {
            parts += resources.getQuantityString(R.plurals.library_numbered, d.numbering.count, d.numbering.count, d.numberedText(0))
        }
        val now = System.currentTimeMillis()
        parts += if (now - t.modified < DateUtils.MINUTE_IN_MILLIS) {
            getString(R.string.library_saved_now)
        } else {
            getString(R.string.library_saved, DateUtils.getRelativeTimeSpanString(t.modified, now, DateUtils.MINUTE_IN_MILLIS))
        }
        if (t.id == intent.getStringExtra(EXTRA_OPEN_ID)) parts += getString(R.string.library_open_now)
        return parts.joinToString(" · ")
    }

    private inner class LabelAdapter : BaseAdapter() {
        var items: List<SavedTemplate> = emptyList()
            set(v) {
                field = v
                notifyDataSetChanged()
            }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? Row ?: Row(this@LibraryActivity)
            val t = items[position]
            row.name.text = t.name
            row.details.text = details(t)
            row.print.setOnClickListener { finishWith(ACTION_PRINT, t.id) }
            row.print.contentDescription = getString(R.string.library_print_named, t.name)
            showThumbnail(row.picture, t)
            return row
        }
    }

    private inner class Row(context: Context) : LinearLayout(context) {
        val picture = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundResource(R.drawable.backdrop)
            val p = (4 * density).toInt()
            setPadding(p, p, p, p)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val name = TextView(context).apply { setTextAppearance(android.R.style.TextAppearance_Medium) }
        val details = TextView(context).apply { setTextAppearance(android.R.style.TextAppearance_Small) }
        val print = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
            setText(R.string.library_print)
            // So the row itself can still be tapped.
            isFocusable = false
        }

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, pad / 2, 0, pad / 2)
            addView(picture, LayoutParams((THUMB_W * density).toInt(), (THUMB_H * density).toInt()))
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(pad, 0, pad / 2, 0)
                addView(name)
                addView(details)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(print)
        }
    }

    /** Draws the label's first copy, away from the screen, and shows it once it's drawn. */
    private fun showThumbnail(view: ImageView, t: SavedTemplate) {
        val dpi = intent.getIntExtra(EXTRA_DPI, t.design.dpi)
        val key = "${t.id}:${t.modified}:$dpi"
        view.tag = key
        thumbnails.get(key)?.let { return view.setImageBitmap(it) }
        view.setImageDrawable(null)
        val w = ((THUMB_W - 8) * density).toInt()
        val h = ((THUMB_H - 8) * density).toInt()
        val design = t.design.copy(dpi = dpi)
        worker.execute {
            val bitmap = runCatching { thumbnail(design, w, h) }.getOrNull() ?: return@execute
            runOnUiThread {
                thumbnails.put(key, bitmap)
                if (view.tag == key) view.setImageBitmap(bitmap)
            }
        }
    }

    companion object {
        const val EXTRA_ACTION = "action"
        const val EXTRA_ID = "id"
        /** The label open in the editor, to mark it. */
        const val EXTRA_OPEN_ID = "openId"
        /** The resolution labels are laid out for now. */
        const val EXTRA_DPI = "dpi"
        const val ACTION_EDIT = "edit"
        const val ACTION_PRINT = "print"
        const val ACTION_BLANK = "blank"
        const val ACTION_EXAMPLE = "example"
        private const val THUMB_W = 104
        private const val THUMB_H = 72

        /** The first label of [design], as large as fits [w] x [h] pixels. */
        fun thumbnail(design: Design, w: Int, h: Int): Bitmap {
            val c = design.canvas
            val scale = min(w.toFloat() / c.widthMils, h.toFloat() / c.heightMils)
            val bw = (c.widthMils * scale).toInt().coerceAtLeast(1)
            val bh = (c.heightMils * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            LabelPainter.draw(Canvas(bitmap), design, 0, scale)
            return bitmap
        }
    }
}
