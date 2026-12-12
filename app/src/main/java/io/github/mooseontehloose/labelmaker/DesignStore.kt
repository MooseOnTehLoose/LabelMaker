package io.github.mooseontehloose.labelmaker

import android.content.Context
import io.github.mooseontehloose.labelmaker.model.Design
import io.github.mooseontehloose.labelmaker.model.Numbering
import org.json.JSONObject
import java.io.File

/** Keeps the design being worked on, so it's still there next time. */
class DesignStore(context: Context) {
    private val file = File(context.filesDir, "design.json")
    private val prefs = context.getSharedPreferences("labelmaker", Context.MODE_PRIVATE)

    fun load(): Design =
        runCatching { Design.fromJson(JSONObject(file.readText())) }.getOrNull() ?: Design.sample()

    fun save(design: Design) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(design.toJson().toString())
        tmp.renameTo(file)
    }

    /** The printer chosen to lay labels out for (a PrinterChoice key). */
    var printerKey: String?
        get() = prefs.getString("printer", null)
        set(v) = prefs.edit().putString("printer", v).apply()

    /** The library label being edited (a [io.github.mooseontehloose.labelmaker.model.SavedTemplate] id), or null. */
    var libraryId: String?
        get() = prefs.getString("libraryId", null)
        set(v) = prefs.edit().putString("libraryId", v).apply()

    /**
     * After a numbered print, the numbering it replaced, so the move on to
     * the next numbers can be undone (if the print was cancelled, say).
     */
    var undoNumbering: Numbering?
        get() {
            if (!prefs.contains("undo.start")) return null
            return runCatching {
                Numbering(
                    start = prefs.getLong("undo.start", 1), step = prefs.getLong("undo.step", 1),
                    count = prefs.getInt("undo.count", 1), digits = prefs.getInt("undo.digits", 1),
                    down = prefs.getBoolean("undo.down", false), carryOn = prefs.getBoolean("undo.carryOn", true),
                )
            }.getOrNull()
        }
        set(n) {
            val e = prefs.edit()
            if (n == null) {
                listOf("start", "step", "count", "digits", "down", "carryOn").forEach { e.remove("undo.$it") }
            } else {
                e.putLong("undo.start", n.start).putLong("undo.step", n.step).putInt("undo.count", n.count)
                    .putInt("undo.digits", n.digits).putBoolean("undo.down", n.down).putBoolean("undo.carryOn", n.carryOn)
            }
            e.apply()
        }
}
