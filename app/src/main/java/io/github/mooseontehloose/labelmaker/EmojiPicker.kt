package io.github.mooseontehloose.labelmaker

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Paint
import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.Executor

/** One emoji: what's typed to show it, and its name, to search by. */
data class Emoji(val text: String, val name: String)

/**
 * Every emoji this phone can draw, read from Android itself: the Unicode
 * data built into Android (ICU) says which characters are emoji and what
 * they're called, and the system font says which of them it can draw, so
 * the list grows as Android updates its emoji. Flags are made from the
 * countries Android knows.
 */
object SystemEmoji {
    /** Where emoji are found in Unicode, roughly as they're grouped there. */
    enum class Group(val label: Int, vararg val ranges: IntRange) {
        FACES(R.string.emoji_faces, 0x1F600..0x1F64F, 0x1F910..0x1F92F, 0x1F970..0x1F97F),
        PEOPLE(R.string.emoji_people, 0x1F440..0x1F4AF, 0x1F930..0x1F94F, 0x1F9B0..0x1F9FF),
        NATURE(R.string.emoji_nature, 0x1F300..0x1F33F, 0x1F400..0x1F43F),
        FOOD(R.string.emoji_food, 0x1F340..0x1F37F, 0x1F950..0x1F96F),
        ACTIVITIES(R.string.emoji_activities, 0x1F380..0x1F3FF, 0x1FA70..0x1FAAF),
        TRAVEL(R.string.emoji_travel, 0x1F680..0x1F6FF),
        OBJECTS(R.string.emoji_objects, 0x1F4B0..0x1F5FF, 0x1F980..0x1F9AF, 0x1FAB0..0x1FAFF),
        SYMBOLS(R.string.emoji_symbols, 0x00A9..0x00AE, 0x203C..0x3299, 0x1F000..0x1F2FF, 0x1F7E0..0x1F7FF),
        FLAGS(R.string.emoji_flags),
        ;

        fun holds(cp: Int) = ranges.any { cp in it }
    }

    @Volatile
    private var loaded: Map<Group, List<Emoji>>? = null

    /** The emoji, by group; slow the first time (a few hundred milliseconds), so not on the main thread. */
    fun all(): Map<Group, List<Emoji>> = loaded ?: synchronized(this) {
        loaded ?: scan().also { loaded = it }
    }

    /** Already read, or null. */
    fun ifLoaded(): Map<Group, List<Emoji>>? = loaded

    private fun scan(): Map<Group, List<Emoji>> {
        val paint = Paint()
        val groups = Group.entries.associateWith { mutableListOf<Emoji>() }
        val ranges = listOf(0x00A9..0x00AE, 0x203C..0x3299, 0x1F000..0x1FAFF)
        for (range in ranges) for (cp in range) {
            if (!UCharacter.hasBinaryProperty(cp, UProperty.EMOJI)) continue
            // Skin tones, flag letters, hair styles and the like: parts of other emoji.
            if (UCharacter.hasBinaryProperty(cp, UProperty.EMOJI_COMPONENT)) continue
            val chars = String(Character.toChars(cp))
            // Ones shown as plain symbols unless asked for in colour, such as ❤.
            val text = if (UCharacter.hasBinaryProperty(cp, UProperty.EMOJI_PRESENTATION)) chars else chars + "️"
            if (!paint.hasGlyph(text)) continue
            val group = Group.entries.firstOrNull { it.holds(cp) } ?: Group.SYMBOLS
            groups.getValue(group) += Emoji(text, nameOf(cp))
        }
        for (country in Locale.getISOCountries()) {
            val flag = country.uppercase(Locale.ROOT).map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
            if (!paint.hasGlyph(flag)) continue
            val place = Locale.Builder().setRegion(country).build().displayCountry
            groups.getValue(Group.FLAGS) += Emoji(flag, "Flag: $place")
        }
        groups.getValue(Group.FLAGS).sortBy { it.name }
        return groups
    }

    /** "BLACK UNIVERSAL RECYCLING SYMBOL" -> "Black universal recycling symbol". */
    private fun nameOf(cp: Int): String =
        (UCharacter.getName(cp) ?: "").lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }

    /** The emoji whose names hold every word of [query], in any order. */
    fun search(query: String): List<Emoji> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return all().values.flatten().filter { e -> words.all { it in e.name.lowercase() } }
    }

    /** Whether [text] holds an emoji, as typed from the keyboard's emoji panel, say. */
    fun hasEmoji(text: String): Boolean =
        text.codePoints().anyMatch { it > 0x7F && UCharacter.hasBinaryProperty(it, UProperty.EMOJI) }
}

/**
 * Chooses an emoji: the ones most used on labels and the last few chosen,
 * every emoji the phone has by group, a search by name, or any emoji typed
 * from the keyboard (skin tones and families included).
 */
class EmojiPicker(private val activity: Activity, private val worker: Executor) {
    private val prefs = activity.getSharedPreferences("labelmaker", Context.MODE_PRIVATE)

    /** The last emoji chosen, most recent first. */
    private var recent: List<String>
        get() = prefs.getString(RECENT, "")!!.split('\n').filter { it.isNotEmpty() }
        set(v) = prefs.edit().putString(RECENT, v.take(MAX_RECENT).joinToString("\n")).apply()

    private fun suggested(): List<Emoji> =
        (recent + SUGGESTED).distinct().map { Emoji(it, "") }

    fun show(onPick: (String) -> Unit) {
        val density = activity.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val note = TextView(activity).apply { setText(R.string.emoji_note) }
        val search = EditText(activity).apply {
            hint = activity.getString(R.string.emoji_search)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
        }
        val groups = listOf(null) + SystemEmoji.Group.entries
        val group = Spinner(activity).apply {
            adapter = ArrayAdapter(
                activity, android.R.layout.simple_spinner_dropdown_item,
                groups.map { activity.getString(it?.label ?: R.string.emoji_suggested) },
            )
        }
        val status = TextView(activity).apply { visibility = View.GONE }
        val cells = EmojiAdapter()
        val grid = GridView(activity).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = (52 * density).toInt()
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            adapter = cells
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(note)
            addView(search)
            addView(group)
            addView(status)
            // A fixed height, so the dialog doesn't jump about as the list changes.
            addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (320 * density).toInt()))
        }

        fun refresh() {
            val query = search.text.toString().trim()
            val all = SystemEmoji.ifLoaded()
            val list: List<Emoji>
            if (query.isNotEmpty()) {
                group.visibility = View.GONE
                // Typed from the keyboard: that, as it is, then any it matches by name.
                val typed = if (SystemEmoji.hasEmoji(query)) listOf(Emoji(query, "")) else emptyList()
                list = typed + if (all != null) SystemEmoji.search(query) else emptyList()
                status.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                status.setText(if (all == null) R.string.emoji_loading else R.string.emoji_none)
            } else {
                group.visibility = View.VISIBLE
                val g = groups[group.selectedItemPosition]
                list = if (g == null) suggested() else all?.get(g).orEmpty()
                status.visibility = if (g != null && all == null) View.VISIBLE else View.GONE
                status.setText(R.string.emoji_loading)
            }
            cells.items = list
            grid.setSelection(0)
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = refresh()
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
        group.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = refresh()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        refresh()
        if (SystemEmoji.ifLoaded() == null) {
            worker.execute {
                runCatching { SystemEmoji.all() }
                activity.runOnUiThread { if (!activity.isDestroyed) refresh() }
            }
        }

        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.pick_emoji)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        grid.setOnItemClickListener { _, _, position, _ ->
            val e = cells.items[position]
            recent = listOf(e.text) + recent.filterNot { it == e.text }
            dialog.dismiss()
            onPick(e.text)
        }
        grid.setOnItemLongClickListener { _, _, position, _ ->
            cells.items[position].name.takeIf { it.isNotEmpty() }?.let {
                Toast.makeText(activity, it, Toast.LENGTH_SHORT).show()
            }
            true
        }
    }

    private inner class EmojiAdapter : BaseAdapter() {
        var items: List<Emoji> = emptyList()
            set(v) {
                field = v
                notifyDataSetChanged()
            }

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val cell = convertView as? TextView ?: TextView(activity).apply {
                textSize = 28f
                gravity = Gravity.CENTER
                minHeight = (52 * resources.displayMetrics.density).toInt()
            }
            val e = items[position]
            cell.text = e.text
            cell.contentDescription = e.name.ifEmpty { e.text }
            return cell
        }
    }

    companion object {
        private const val RECENT = "emoji.recent"
        private const val MAX_RECENT = 18

        /** Emoji often wanted on labels, offered first. */
        val SUGGESTED = listOf(
            "📦", "⚠️", "🔧", "🔨", "⚡", "🔥", "❄️", "☂️", "🍷", "⬆️", "➡️", "✅",
            "❌", "⭐", "❤️", "🏠", "🚚", "✉️", "🎁", "🔋", "💡", "🧪", "🌱", "🐾",
            "☕", "🍎", "🧊", "🧴", "🧰", "🪛", "📁", "📚", "🎂", "🎉", "♻️", "🚫",
        )
    }
}
