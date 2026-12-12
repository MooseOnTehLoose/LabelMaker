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

/** The typeface text is set in. */
enum class Font(val family: String, val label: String) {
    SANS("sans-serif", "Sans serif"),
    SERIF("serif", "Serif"),
    MONO("monospace", "Monospace"),
    CONDENSED("sans-serif-condensed", "Condensed"),
    ;

    override fun toString() = label
}

/**
 * How colours (emoji, mostly) are turned into black. The printer prints
 * black dots only, so a colour is printed as a pattern of dots: a light
 * one, such as a yellow star, comes out faint.
 */
enum class Shading(val label: String) {
    /** Shades of black, as light or dark as the colours are. */
    AS_DRAWN("Shades of black, as drawn"),
    /** Every colour twice as dark, so light emoji still show. */
    DARKER("Darker shades"),
    /** All black: an outline filled in. */
    SOLID("Solid black"),
    ;

    override fun toString() = label
}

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
        val font: Font = Font.SANS,
        val italic: Boolean = false,
        /** Turned clockwise: 0, 90, 180 or 270 degrees. */
        val rotation: Int = 0,
        /** The largest the text may be, in points; null to fill the box. */
        val maxPoints: Int? = null,
        /** White text on a black box. */
        val inverted: Boolean = false,
        val shading: Shading = Shading.AS_DRAWN,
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

/**
 * A label design: its size, what's on it, and how its copies are numbered.
 * [size] is the labels as they're loaded in the printer; when [turned], the
 * label is designed turned a quarter (a 4 x 2 in label designed 2 in wide
 * and 4 in tall), and element boxes are on that turned label, [canvas].
 */
data class Design(
    val size: LabelSize = LabelSize.DEFAULT,
    val elements: List<Element> = emptyList(),
    val numbering: Numbering = Numbering(),
    /** The resolution barcodes are laid out for, so their bars are whole dots. */
    val dpi: Int = 203,
    /** Designed turned a quarter from the way the labels come out of the printer. */
    val turned: Boolean = false,
) {
    /** The label as it's designed: [size], or [size] turned a quarter. */
    val canvas: LabelSize get() = if (turned) size.turned() else size

    /** Designed taller than it's wide. */
    val portrait: Boolean get() = canvas.heightMils > canvas.widthMils

    /**
     * Designed [portrait] or landscape, everything on it scaled to match. A
     * square label is never turned, as both ways round are the same.
     */
    fun oriented(portrait: Boolean): Design {
        val square = size.widthMils == size.heightMils
        val stockPortrait = size.heightMils > size.widthMils
        return reshaped(size, turned = !square && portrait != stockPortrait)
    }

    /** On labels of [newSize], turned as before, everything on it scaled to match. */
    fun resized(newSize: LabelSize): Design =
        reshaped(newSize, turned = turned && newSize.widthMils != newSize.heightMils)

    private fun reshaped(newSize: LabelSize, turned: Boolean): Design {
        val from = canvas
        val to = if (turned) newSize.turned() else newSize
        val sx = to.widthMils.toDouble() / from.widthMils
        val sy = to.heightMils.toDouble() / from.heightMils
        val moved = if (from == to) elements else elements.map { e ->
            val b = e.box
            e.moved(Box(
                (b.x * sx).toInt(), (b.y * sy).toInt(),
                (b.w * sx).toInt().coerceAtLeast(MIN_ELEMENT), (b.h * sy).toInt().coerceAtLeast(MIN_ELEMENT),
            ))
        }
        return copy(size = newSize, turned = turned, elements = moved)
    }

    val usesNumber: Boolean
        get() = elements.any {
            when (it) {
                is Element.Text -> Template.usesNumber(it.text)
                is Element.Barcode -> Template.usesNumber(it.data)
            }
        }

    /** How many labels a print makes: one per number, or a single label if nothing is numbered. */
    val labelCount: Int get() = if (usesNumber) numbering.count else 1

    /** What the first numbered line says on label [index], such as "A-0042", for summaries. */
    fun numberedText(index: Int, today: java.time.LocalDate = java.time.LocalDate.now()): String {
        val numbered = elements.firstNotNullOfOrNull {
            when (it) {
                is Element.Text -> it.text.takeIf(Template::usesNumber)
                is Element.Barcode -> it.data.takeIf(Template::usesNumber)
            }
        } ?: Template.NUMBER
        return Template.fill(numbered.lineSequence().first { Template.usesNumber(it) }, numbering, index, today)
    }

    fun replace(e: Element) = copy(elements = elements.map { if (it.id == e.id) e else it })
    fun remove(id: String) = copy(elements = elements.filterNot { it.id == id })

    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("width", size.widthMils).put("height", size.heightMils).put("dpi", dpi).put("turned", turned)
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
                turned = o.optBoolean("turned"),
                numbering = Numbering(
                    start = n.getLong("start"), step = n.getLong("step"), count = n.getInt("count"),
                    digits = n.getInt("digits"), down = n.getBoolean("down"), carryOn = n.optBoolean("carryOn", true),
                ),
                elements = (0 until list.length()).mapNotNull { elementFrom(list.getJSONObject(it)) },
            )
        }

        /** The smallest an element's box is made, in mils. */
        const val MIN_ELEMENT = 100

        /** The turns text can have. */
        val ROTATIONS = listOf(0, 90, 180, 270)

        private inline fun <reified T : Enum<T>> enumOr(o: JSONObject, key: String, default: T): T =
            runCatching { enumValueOf<T>(o.getString(key)) }.getOrDefault(default)

        private fun boxJson(b: Box) = JSONObject().put("x", b.x).put("y", b.y).put("w", b.w).put("h", b.h)
        private fun boxFrom(o: JSONObject) = Box(o.getInt("x"), o.getInt("y"), o.getInt("w"), o.getInt("h"))

        private fun elementJson(e: Element): JSONObject = when (e) {
            is Element.Text -> JSONObject().put("kind", "text").put("text", e.text).put("bold", e.bold).put("align", e.align.name)
                .put("font", e.font.name).put("italic", e.italic).put("rotation", e.rotation)
                .put("maxPoints", e.maxPoints ?: JSONObject.NULL).put("inverted", e.inverted).put("shading", e.shading.name)
            is Element.Barcode -> JSONObject().put("kind", "barcode").put("type", e.type.name).put("data", e.data).put("showText", e.showText).put("ec", e.errorCorrection.name)
        }.put("id", e.id).put("box", boxJson(e.box))

        /** Null for an element this version doesn't know, so newer designs still open. */
        private fun elementFrom(o: JSONObject): Element? {
            val id = o.getString("id")
            val box = boxFrom(o.getJSONObject("box"))
            return when (o.getString("kind")) {
                "text" -> Element.Text(
                    id, box, o.getString("text"), o.optBoolean("bold"),
                    enumOr(o, "align", Align.CENTER),
                    font = enumOr(o, "font", Font.SANS),
                    italic = o.optBoolean("italic"),
                    rotation = o.optInt("rotation").takeIf { it in ROTATIONS } ?: 0,
                    maxPoints = if (o.isNull("maxPoints")) null else o.optInt("maxPoints").takeIf { it > 0 },
                    inverted = o.optBoolean("inverted"),
                    shading = enumOr(o, "shading", Shading.AS_DRAWN),
                )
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

/**
 * One pixel of text drawn on a transparent background (ARGB, not
 * premultiplied) as the opaque grey it's printed as: on white, or the
 * other way round on black when [inverted].
 */
fun shadePixel(argb: Int, shading: Shading, inverted: Boolean): Int {
    var a = (argb ushr 24) / 255f
    var lum = (0.299f * (argb shr 16 and 0xFF) + 0.587f * (argb shr 8 and 0xFF) + 0.114f * (argb and 0xFF)) / 255f
    when (shading) {
        Shading.AS_DRAWN -> {}
        Shading.DARKER -> lum *= 0.5f
        Shading.SOLID -> { a = if (a >= 0.5f) 1f else 0f; lum = 0f }
    }
    var v = 1f - a * (1f - lum)
    if (inverted) v = 1f - v
    val g = (v * 255f + 0.5f).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (g shl 16) or (g shl 8) or g
}
