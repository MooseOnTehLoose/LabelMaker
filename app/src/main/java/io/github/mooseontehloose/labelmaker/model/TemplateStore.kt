package io.github.mooseontehloose.labelmaker.model

import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A label design kept under a name, to start new labels from. */
data class SavedTemplate(val id: String, val name: String, val design: Design)

/**
 * Saved templates, one JSON file each in [dir]. Names are unique, ignoring
 * case: saving under a name that's taken replaces that template.
 */
class TemplateStore(private val dir: File) {
    fun list(): List<SavedTemplate> =
        (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull(::read)
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    fun find(name: String): SavedTemplate? = list().firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    fun save(name: String, design: Design): SavedTemplate {
        val clean = clean(name)
        val t = SavedTemplate(find(clean)?.id ?: UUID.randomUUID().toString(), clean, design)
        write(t)
        return t
    }

    /** False if another template already has [name]. */
    fun rename(id: String, name: String): Boolean {
        val clean = clean(name)
        val t = list().firstOrNull { it.id == id } ?: return false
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
        SavedTemplate(f.name.removeSuffix(".json"), o.getString("name"), Design.fromJson(o.getJSONObject("design")))
    }.getOrNull()

    private fun write(t: SavedTemplate) {
        dir.mkdirs()
        val f = fileFor(t.id)
        val tmp = File(dir, "${t.id}.tmp")
        tmp.writeText(JSONObject().put("version", 1).put("name", t.name).put("design", t.design.toJson()).toString())
        if (!tmp.renameTo(f)) {
            tmp.delete()
            error("Couldn't save the template")
        }
    }
}
