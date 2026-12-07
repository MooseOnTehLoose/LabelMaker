package io.github.mooseontehloose.labelmaker.model

import io.github.mooseontehloose.labelmaker.barcode.BarcodeType
import io.github.mooseontehloose.labelmaker.barcode.QrErrorCorrection
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Where an element sits on the label, in mils from the top left. */
data class Box(val x: Int, val y: Int, val w: Int, val h: Int) {
    val right get() = x + w
    val bottom get() = y + h
    fun contains(px: Float, py: Float) = px >= x && px <= right && py >= y && py <= bottom
}

enum class Align { LEFT, CENTER, RIGHT }

/** One thing on a label. Text may hold [Template] fields such as `{n}`. */
sealed class Element {
    abstract val id: String
    abstract val box: Box
    abstract fun moved(box: Box): Element

    /** Text, or emoji, made as large as fits its box. */
    data class Text(
        override val id: String = newId(),
        override val box: Box,
        val text: String,
        val bold: Boolean = false,
        val align: Align = Align.CENTER,
    ) : Element() {
        override fun moved(box: Box) = copy(box = box)
    }

    data class Barcode(
        override val id: String = newId(),
        override val box: Box,
        val type: BarcodeType,
        val data: String,
        /** Print the data as text under a 1D barcode. */
        val showText: Boolean = true,
        /** For a QR code. */
        val errorCorrection: QrErrorCorrection = QrErrorCorrection.M,
    ) : Element() {
        override fun moved(box: Box) = copy(box = box)
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()
    }
}

/** A label design: its size, what's on it, and how its copies are numbered. */
data class Design(
    val size: LabelSize = LabelSize.DEFAULT,
    val elements: List<Element> = emptyList(),
    val numbering: Numbering = Numbering(),
    /** The resolution barcodes are laid out for, so their bars are whole dots. */
    val dpi: Int = 203,
) {
    val usesNumber: Boolean
        get() = elements.any {
            when (it) {
                is Element.Text -> Template.usesNumber(it.text)
                is Element.Barcode -> Template.usesNumber(it.data)
            }
        }

    /** How many labels a print makes: one per number, or a single label if nothing is numbered. */
    val labelCount: Int get() = if (usesNumber) numbering.count else 1

    fun replace(e: Element) = copy(elements = elements.map { if (it.id == e.id) e else it })
    fun remove(id: String) = copy(elements = elements.filterNot { it.id == id })

    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("width", size.widthMils).put("height", size.heightMils).put("dpi", dpi)
        .put("numbering", JSONObject()
            .put("start", numbering.start).put("step", numbering.step).put("count", numbering.count)
            .put("digits", numbering.digits).put("down", numbering.down).put("carryOn", numbering.carryOn))
        .put("elements", JSONArray().apply { elements.forEach { put(elementJson(it)) } })

    companion object {
        /** A starting design: an asset tag with a number and its barcode. */
        fun sample(size: LabelSize = LabelSize.DEFAULT): Design {
            val w = size.widthMils
            val h = size.heightMils
            return Design(
                size = size,
                elements = listOf(
                    Element.Text(box = Box(w / 20, h / 10, w * 9 / 20, h * 22 / 100), text = "ASSET TAG", bold = true, align = Align.LEFT),
                    Element.Text(box = Box(w / 20, h * 36 / 100, w * 9 / 20, h * 34 / 100), text = "A-{n}", bold = true, align = Align.LEFT),
                    Element.Barcode(box = Box(w * 54 / 100, h / 10, w * 42 / 100, h * 8 / 10), type = BarcodeType.CODE_128, data = "A-{n}"),
                ),
                numbering = Numbering(start = 1, count = 10, digits = 4),
            )
        }

        fun fromJson(o: JSONObject): Design {
            val n = o.getJSONObject("numbering")
            val list = o.getJSONArray("elements")
            return Design(
                size = LabelSize(o.getInt("width"), o.getInt("height")),
                dpi = o.optInt("dpi", 203),
                numbering = Numbering(
                    start = n.getLong("start"), step = n.getLong("step"), count = n.getInt("count"),
                    digits = n.getInt("digits"), down = n.getBoolean("down"), carryOn = n.optBoolean("carryOn", true),
                ),
                elements = (0 until list.length()).mapNotNull { elementFrom(list.getJSONObject(it)) },
            )
        }

        private fun boxJson(b: Box) = JSONObject().put("x", b.x).put("y", b.y).put("w", b.w).put("h", b.h)
        private fun boxFrom(o: JSONObject) = Box(o.getInt("x"), o.getInt("y"), o.getInt("w"), o.getInt("h"))

        private fun elementJson(e: Element): JSONObject = when (e) {
            is Element.Text -> JSONObject().put("kind", "text").put("text", e.text).put("bold", e.bold).put("align", e.align.name)
            is Element.Barcode -> JSONObject().put("kind", "barcode").put("type", e.type.name).put("data", e.data).put("showText", e.showText).put("ec", e.errorCorrection.name)
        }.put("id", e.id).put("box", boxJson(e.box))

        /** Null for an element this version doesn't know, so newer designs still open. */
        private fun elementFrom(o: JSONObject): Element? {
            val id = o.getString("id")
            val box = boxFrom(o.getJSONObject("box"))
            return when (o.getString("kind")) {
                "text" -> Element.Text(id, box, o.getString("text"), o.optBoolean("bold"),
                    runCatching { Align.valueOf(o.getString("align")) }.getOrDefault(Align.CENTER))
                "barcode" -> runCatching { BarcodeType.valueOf(o.getString("type")) }.getOrNull()?.let {
                    // Designs saved before this was chosen used ZXing's default, Low.
                    val ec = runCatching { QrErrorCorrection.valueOf(o.optString("ec", "L")) }.getOrDefault(QrErrorCorrection.M)
                    Element.Barcode(id, box, it, o.getString("data"), o.optBoolean("showText", true), ec)
                }
                else -> null
            }
        }
    }
}
