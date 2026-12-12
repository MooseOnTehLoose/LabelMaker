package io.github.mooseontehloose.labelmaker

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import io.github.mooseontehloose.labelmaker.barcode.BarcodeType
import io.github.mooseontehloose.labelmaker.barcode.ScannedCode
import io.github.mooseontehloose.labelmaker.barcode.Scanner
import io.github.mooseontehloose.labelmaker.model.Box
import io.github.mooseontehloose.labelmaker.model.Design
import io.github.mooseontehloose.labelmaker.model.Element
import io.github.mooseontehloose.labelmaker.model.Font
import io.github.mooseontehloose.labelmaker.model.LabelSize
import io.github.mooseontehloose.labelmaker.model.Shading
import io.github.mooseontehloose.labelmaker.model.TemplateStore
import io.github.mooseontehloose.labelmaker.model.shadePixel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TextOptionsTest {
    @Test
    fun textOptionsAreSavedAndOldDesignsGetTheDefaults() {
        val t = Element.Text(
            box = Box(0, 0, 1000, 500), text = "Hi", font = Font.SERIF, italic = true, rotation = 270,
            maxPoints = 18, inverted = true, shading = Shading.SOLID,
        )
        val d = Design(elements = listOf(t))
        assertEquals(d, Design.fromJson(JSONObject(d.toJson().toString())))

        val old = JSONObject(d.toJson().toString())
        val o = old.getJSONArray("elements").getJSONObject(0)
        listOf("font", "italic", "rotation", "maxPoints", "inverted", "shading").forEach { o.remove(it) }
        val back = Design.fromJson(old).elements.single() as Element.Text
        assertEquals(Element.Text(id = t.id, box = t.box, text = "Hi"), back)
    }

    @Test
    fun oddValuesFallBackToTheDefaults() {
        val d = Design(elements = listOf(Element.Text(box = Box(0, 0, 10, 10), text = "x")))
        val json = d.toJson()
        json.getJSONArray("elements").getJSONObject(0).put("rotation", 45).put("font", "COMIC").put("maxPoints", 0)
        val t = Design.fromJson(json).elements.single() as Element.Text
        assertEquals(0, t.rotation)
        assertEquals(Font.SANS, t.font)
        assertNull(t.maxPoints)
    }

    private fun gray(argb: Int) = argb and 0xFF

    @Test
    fun shadingDarkensColoursAndSolidFillsThem() {
        val yellow = 0xFFFFD700.toInt()
        val asDrawn = gray(shadePixel(yellow, Shading.AS_DRAWN, false))
        val darker = gray(shadePixel(yellow, Shading.DARKER, false))
        assertTrue("$darker darker than $asDrawn", darker < asDrawn * 0.6)
        assertEquals(0, gray(shadePixel(yellow, Shading.SOLID, false)))
        // Transparent stays paper white; inverted, black.
        assertEquals(255, gray(shadePixel(0, Shading.SOLID, false)))
        assertEquals(0, gray(shadePixel(0, Shading.DARKER, true)))
        // Black text on black is white.
        assertEquals(255, gray(shadePixel(0xFF000000.toInt(), Shading.DARKER, true)))
        // A faint edge (a quarter covered) is dropped by Solid.
        assertEquals(255, gray(shadePixel(0x40000000, Shading.SOLID, false)))
    }
}

class TemplateStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun templatesAreKeptByNameInOrder() {
        val store = TemplateStore(folder.newFolder("templates"))
        assertTrue(store.list().isEmpty())
        val tag = Design.sample()
        val small = Design(size = LabelSize(2000, 1000))
        store.save("  Shelf   tag ", small)
        store.save("asset tag", tag)
        assertEquals(listOf("asset tag", "Shelf tag"), store.list().map { it.name })
        assertEquals(tag, store.find("ASSET TAG")!!.design)
    }

    @Test
    fun savingUnderATakenNameReplacesIt() {
        val store = TemplateStore(folder.newFolder("templates"))
        val sample = Design.sample()
        val first = store.save("Bins", Design())
        val second = store.save("bins", sample)
        assertEquals(first.id, second.id)
        assertEquals(1, store.list().size)
        assertEquals(sample, store.list().single().design)
    }

    @Test
    fun renamingAndDeleting() {
        val store = TemplateStore(folder.newFolder("templates"))
        val a = store.save("A", Design())
        store.save("B", Design())
        assertFalse("B is taken", store.rename(a.id, "b"))
        assertTrue(store.rename(a.id, "a")) // its own name, in another case
        assertTrue(store.rename(a.id, "C"))
        assertEquals(listOf("B", "C"), store.list().map { it.name })
        store.delete(a.id)
        assertEquals(listOf("B"), store.list().map { it.name })
    }

    @Test
    fun aSavedLabelIsUpdatedInPlaceAndKeepsItsName() {
        var clock = 1000L
        val store = TemplateStore(folder.newFolder("templates")) { clock }
        val t = store.save("Bins", Design())
        assertEquals(1000L, t.modified)
        clock = 2000L
        val sample = Design.sample()
        val updated = store.update(t.id, sample)!!
        assertEquals(t.id, updated.id)
        assertEquals("Bins", updated.name)
        assertEquals(2000L, store.get(t.id)!!.modified)
        assertEquals(sample, store.get(t.id)!!.design)
        store.delete(t.id)
        assertNull(store.get(t.id))
        assertNull(store.update(t.id, sample))
        assertNull(store.get("../../etc"))
    }

    @Test
    fun copiesGetTheNextFreeNumber() {
        val store = TemplateStore(folder.newFolder("templates"))
        val a = store.save("Shelf", Design.sample())
        val b = store.duplicate(a.id)!!
        assertEquals("Shelf (2)", b.name)
        assertEquals(a.design, b.design)
        assertEquals("Shelf (3)", store.duplicate(b.id)!!.name)
        assertEquals(listOf("Shelf", "Shelf (2)", "Shelf (3)"), store.list().map { it.name })
    }

    @Test
    fun labelsSavedBeforeTimesWereKeptUseTheFileTime() {
        val dir = folder.newFolder("templates")
        val store = TemplateStore(dir) { 5000L }
        val t = store.save("Old", Design())
        val f = dir.resolve("${t.id}.json")
        f.writeText(JSONObject(f.readText()).apply { remove("modified") }.toString())
        f.setLastModified(123_000L)
        assertEquals(123_000L, store.get(t.id)!!.modified)
    }

    @Test
    fun aDamagedFileIsSkipped() {
        val dir = folder.newFolder("templates")
        val store = TemplateStore(dir)
        store.save("Good", Design())
        dir.resolve("0000.json").writeText("{not json")
        assertEquals(listOf("Good"), store.list().map { it.name })
    }
}

class ScannerTest {
    /** A picture of a barcode: black on white, with a margin, [scale] pixels a module. */
    private fun picture(format: BarcodeFormat, text: String, scale: Int = 4, height: Int = 120): Triple<Int, Int, IntArray> {
        val m = MultiFormatWriter().encode(text, format, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
        val linear = m.height == 1
        val margin = 20 * scale
        val w = m.width * scale + 2 * margin
        val h = (if (linear) height else m.height * scale) + 2 * margin
        val px = IntArray(w * h) { -1 }
        for (y in 0 until h - 2 * margin) for (x in 0 until w - 2 * margin) {
            if (m.get(x / scale, if (linear) 0 else y / scale)) px[(y + margin) * w + x + margin] = 0xFF000000.toInt()
        }
        return Triple(w, h, px)
    }

    private fun sideways(p: Triple<Int, Int, IntArray>): Triple<Int, Int, IntArray> {
        val (w, h, px) = p
        val out = IntArray(px.size)
        for (y in 0 until h) for (x in 0 until w) out[(w - 1 - x) * h + y] = px[y * w + x]
        return Triple(h, w, out)
    }

    private fun scan(p: Triple<Int, Int, IntArray>) = Scanner.scan(p.first, p.second, p.third)

    @Test
    fun eachKindTheLabelDrawsIsReadAsItself() {
        val samples = mapOf(
            BarcodeFormat.CODE_128 to "A-0042", BarcodeFormat.CODE_39 to "A-0042", BarcodeFormat.EAN_13 to "4006381333931",
            BarcodeFormat.QR_CODE to "WIFI:T:WPA;S:Home;P:secret;;", BarcodeFormat.DATA_MATRIX to "PART 7",
        )
        for ((format, text) in samples) {
            val code = scan(picture(format, text)).single()
            assertEquals(ScannedCode(format, text), code)
            assertFalse(code.converted)
            assertEquals(format, code.labelType.format)
        }
    }

    @Test
    fun aUpcAIsReadAsUpcA() {
        assertEquals(BarcodeType.UPC_A, scan(picture(BarcodeFormat.UPC_A, "036000291452")).single().type)
    }

    @Test
    fun aPictureTakenSidewaysIsRead() {
        assertEquals("SIDEWAYS-1", scan(sideways(picture(BarcodeFormat.CODE_128, "SIDEWAYS-1"))).single().text)
    }

    @Test
    fun kindsTheLabelCantDrawBecomeCode128OrQr() {
        val ean8 = scan(picture(BarcodeFormat.EAN_8, "96385074")).single()
        assertTrue(ean8.converted)
        assertEquals("EAN-8", ean8.formatName)
        assertEquals(BarcodeType.CODE_128, ean8.labelType)
        val pdf = ScannedCode(BarcodeFormat.PDF_417, "x")
        assertEquals(BarcodeType.QR_CODE, pdf.labelType)
        assertEquals("PDF417", pdf.formatName)
    }

    @Test
    fun aBlankPictureHasNoCodes() {
        assertTrue(Scanner.scan(200, 100, IntArray(200 * 100) { -1 }).isEmpty())
    }
}
