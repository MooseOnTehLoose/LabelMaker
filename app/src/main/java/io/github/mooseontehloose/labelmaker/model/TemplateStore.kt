package io.github.mooseontehloose.labelmaker.model

import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * A label kept in the library under a name, to print again, edit, or start
 * new labels from. [modified] is when it was last saved, in milliseconds.
 */
data class SavedTemplate(val id: String, val name: String, val design: Design, val modified: Long = 0)

/**
 * The library: saved labels, one JSON file each in [dir]. Names are unique,
 * ignoring case: saving under a name that's taken replaces that label.
 */
class TemplateStore(private val dir: File, private val now: () -> Long = System::currentTimeMillis) {
    fun list(): List<SavedTemplate> =
        (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull(::read)
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    fun find(name: String): SavedTemplate? = list().firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    /** The label with [id], or null if it's been deleted. */
    fun get(id: String): SavedTemplate? = runCatching { fileFor(id) }.getOrNull()?.takeIf { it.isFile }?.let(::read)

    fun save(name: String, design: Design): SavedTemplate {
        val clean = clean(name)
        val t = SavedTemplate(find(clean)?.id ?: UUID.randomUUID().toString(), clean, design, now())
        write(t)
        return t
    }

    /** Saves [design] over the label with [id], keeping its name; null if it's gone. */
    fun update(id: String, design: Design): SavedTemplate? {
        val t = get(id)?.copy(design = design, modified = now()) ?: return null
        write(t)
        return t
    }

    /** A copy of the label with [id], named "Name (2)" or the next free number. */
    fun duplicate(id: String): SavedTemplate? {
        val t = get(id) ?: return null
        val base = t.name.replace(Regex(" \\(\\d+\\)$"), "")
        val taken = list().map { it.name.lowercase() }.toSet()
        val name = (2..Int.MAX_VALUE).asSequence().map { "$base ($it)" }.first { it.lowercase() !in taken }
        val copy = SavedTemplate(UUID.randomUUID().toString(), name, t.design, now())
        write(copy)
        return copy
    }

    /** False if another label already has [name]. */
    fun rename(id: String, name: String): Boolean {
        val clean = clean(name)
        val t = get(id) ?: return false
        val taken = find(clean)
        if (taken != null && taken.id != id) return false
        write(t.copy(name = clean))
        return true
    }

    fun delete(id: String) {
        fileFor(id).delete()
    }

    private fun clean(name: String): String = name.trim().replace(Regex("\\s+"), " ").also {
        require(it.isNotEmpty()) { "A template needs a name" }
    }

    private fun fileFor(id: String): File {
        require(id.matches(Regex("[0-9a-f-]+"))) { "Bad template id" }
        return File(dir, "$id.json")
    }

    private fun read(f: File): SavedTemplate? = runCatching {
        val o = JSONObject(f.readText())
        SavedTemplate(
            f.name.removeSuffix(".json"), o.getString("name"), Design.fromJson(o.getJSONObject("design")),
            // Saved before this was kept: when the file was written.
            o.optLong("modified", f.lastModified()),
        )
    }.getOrNull()

    private fun write(t: SavedTemplate) {
        dir.mkdirs()
        val f = fileFor(t.id)
        val tmp = File(dir, "${t.id}.tmp")
        tmp.writeText(
            JSONObject().put("version", 1).put("name", t.name).put("modified", t.modified)
                .put("design", t.design.toJson()).toString(),
        )
        if (!tmp.renameTo(f)) {
            tmp.delete()
            error("Couldn't save the template")
        }
    }
}
