package io.github.mooseontehloose.labelmaker.model

import io.github.mooseontehloose.labelmaker.barcode.BarcodeType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ModelTest {
    @Test
    fun numbersCountUpFromStartByStep() {
        val n = Numbering(start = 42, step = 1, count = 50, digits = 5)
        assertEquals("00042", n.format(0))
        assertEquals("00091", n.format(49))
        assertEquals(91L, n.last)
        assertEquals(92L, n.next().start)
        val tens = Numbering(start = 100, step = 10, count = 3)
        assertEquals(listOf("100", "110", "120"), (0..2).map(tens::format))
    }

    @Test
    fun countingDownPrintsTheSameNumbersHighestFirst() {
        val n = Numbering(start = 1, count = 3, digits = 2, down = true)
        assertEquals(listOf("03", "02", "01"), (0..2).map(n::format))
        assertEquals(4L, n.next().start)
    }

    @Test
    fun negativeNumbersKeepTheirSignOutsideThePadding() {
        assertEquals("-007", Numbering(start = -7, digits = 3).format(0))
    }

    @Test
    fun templatesFillInTheNumberAndDate() {
        val n = Numbering(start = 7, digits = 3)
        val day = LocalDate.of(2026, 12, 6)
        assertEquals("TL-007 on 2026-12-06", Template.fill("TL-{n} on {date}", n, 0, day))
        assertEquals("{x} stays", Template.fill("{x} stays", n, 0, day))
    }

    @Test
    fun onlyNumberedDesignsPrintASeries() {
        val box = Box(0, 0, 1000, 500)
        val plain = Design(elements = listOf(Element.Text(box = box, text = "Hello")), numbering = Numbering(count = 20))
        assertFalse(plain.usesNumber)
        assertEquals(1, plain.labelCount)
        val numbered = plain.copy(elements = plain.elements + Element.Barcode(box = box, type = BarcodeType.CODE_128, data = "A{n}"))
        assertTrue(numbered.usesNumber)
        assertEquals(20, numbered.labelCount)
    }

    @Test
    fun designsSurviveSavingAndLoading() {
        val d = Design.sample(LabelSize(2250, 1250)).copy(
            dpi = 300,
            numbering = Numbering(start = 5, step = 2, count = 9, digits = 3, down = true, carryOn = false),
        )
        val back = Design.fromJson(JSONObject(d.toJson().toString()))
        assertEquals(d, back)
    }

    @Test
    fun unknownElementsFromANewerVersionAreSkipped() {
        val json = Design.sample().toJson()
        json.getJSONArray("elements").put(JSONObject().put("kind", "hologram").put("id", "x").put("box", JSONObject().put("x", 0).put("y", 0).put("w", 1).put("h", 1)))
        assertEquals(Design.sample().elements.size, Design.fromJson(json).elements.size)
    }

    @Test
    fun labelSizesInInches() {
        assertEquals("2.25 × 1.25 in", LabelSize(2250, 1250).label)
        assertEquals(812, LabelSize(4000, 2000).widthDots(203))
        assertEquals(1200, LabelSize(4000, 2000).widthDots(300))
        assertEquals(3500, LabelSize.parseInches("3.5"))
        assertEquals(1250, LabelSize.parseInches("1,25"))
        assertNull(LabelSize.parseInches("wide"))
    }
}

class PrinterChoiceTest {
    private val shipping = Printer("a", "Shipping", 203, LabelSize(4000, 6000), isDefault = true)
    private val desk = Printer("b", "Desk", 300, LabelSize(2250, 1250), isDefault = false)
    private val both = listOf(shipping, desk)

    @Test
    fun aRememberedPrinterIsUsed() {
        val c = PrinterChoice.resolve("printer:b", both)
        assertEquals(PrinterChoice.Saved(desk), c)
        assertEquals(300, c.dpi)
    }

    @Test
    fun withoutAChoiceTheDefaultPrinterIsUsed() {
        assertEquals(PrinterChoice.Saved(shipping), PrinterChoice.resolve(null, listOf(desk, shipping)))
    }

    @Test
    fun aPrinterThatWasDeletedFallsBackToTheDefault() {
        assertEquals(PrinterChoice.Saved(shipping), PrinterChoice.resolve("printer:gone", both))
    }

    @Test
    fun aChosenResolutionStaysChosen() {
        assertEquals(PrinterChoice.Manual(600), PrinterChoice.resolve("dpi:600", both))
    }

    @Test
    fun withoutThePrinterAppTheResolutionIsKept() {
        assertEquals(PrinterChoice.Manual(300), PrinterChoice.resolve(null, null, fallbackDpi = 300))
        assertEquals(PrinterChoice.Manual(203), PrinterChoice.resolve("printer:a", null, fallbackDpi = 123))
    }

    @Test
    fun optionsListPrintersDefaultFirstThenResolutions() {
        val keys = PrinterChoice.options(listOf(desk, shipping)).map { it.key }
        assertEquals(listOf("printer:a", "printer:b", "dpi:203", "dpi:300", "dpi:600"), keys)
        assertEquals(PrinterChoice.Saved(desk), PrinterChoice.resolve(PrinterChoice.Saved(desk).key, both))
    }
}

class QrErrorCorrectionSavingTest {
    @Test
    fun errorCorrectionIsSavedAndOldDesignsKeepLow() {
        val qr = io.github.mooseontehloose.labelmaker.model.Element.Barcode(
            box = Box(0, 0, 1000, 1000), type = io.github.mooseontehloose.labelmaker.barcode.BarcodeType.QR_CODE, data = "x",
            errorCorrection = io.github.mooseontehloose.labelmaker.barcode.QrErrorCorrection.H,
        )
        val d = Design(elements = listOf(qr))
        assertEquals(d, Design.fromJson(d.toJson()))
        val old = org.json.JSONObject(d.toJson().toString().replace(",\"ec\":\"H\"", ""))
        assertEquals(io.github.mooseontehloose.labelmaker.barcode.QrErrorCorrection.L, (Design.fromJson(old).elements[0] as io.github.mooseontehloose.labelmaker.model.Element.Barcode).errorCorrection)
    }
}

class PlacementTest {
    private val label = LabelSize(4000, 2000)

    private fun clear(box: Box, taken: List<Box>) {
        assertTrue("$box inside the margins", box.x >= Placement.MARGIN && box.y >= Placement.MARGIN &&
            box.right <= label.widthMils - Placement.MARGIN && box.bottom <= label.heightMils - Placement.MARGIN)
        assertTrue("$box clear of $taken", taken.none { Placement.overlaps(box, it) })
    }

    @Test
    fun anEmptyLabelStartsAtTheTopLeft() {
        assertEquals(Box(100, 100, 2400, 500), Placement.free(label, emptyList(), 2400, 500))
    }

    @Test
    fun theNextGoesBesideOrBelowWhatsThere() {
        val first = Box(100, 100, 2400, 500)
        val beside = Placement.free(label, listOf(first), 1000, 500)!!
        assertEquals(Box(2550, 100, 1000, 500), beside) // to its right, top edges lined up
        val below = Placement.free(label, listOf(first), 2400, 500)!!
        assertEquals(Box(100, 650, 2400, 500), below) // no room to the right, so under it, left edges lined up
    }

    @Test
    fun theSampleLabelHasRoomForText() {
        val taken = Design.sample().elements.map { it.box }
        val box = Placement.free(label, taken, 2400, 500)!!
        clear(box, taken)
    }

    @Test
    fun itShrinksToFitAndGivesUpWhenFull() {
        val taken = listOf(Box(100, 100, 3800, 1300))
        // 500 mils left at the bottom, less margins and gap: a 1000-high box is made 600 high or less.
        val box = Placement.free(label, taken, 1500, 1000)!!
        clear(box, taken)
        assertTrue(box.h < 1000 && box.w * 1000 / box.h in 1490..1510)
        assertNull(Placement.free(label, listOf(Box(0, 0, 4000, 2000)), 500, 500))
        assertEquals(Box(100, 100, 3500, 350), Placement.free(label, emptyList(), 5000, 500)) // too wide: made smaller
        assertNull(Placement.free(label, emptyList(), 12000, 500)) // too wide even at 40%
    }
}

class OrientationTest {
    private val wide = Design.sample(LabelSize(4000, 2000))

    @Test
    fun turningALabelToPortraitSwapsItsSidesAndScalesWhatsOnIt() {
        assertFalse(wide.portrait)
        val tall = wide.oriented(portrait = true)
        assertTrue(tall.turned)
        assertTrue(tall.portrait)
        // Still the labels loaded in the printer; designed the other way round.
        assertEquals(LabelSize(4000, 2000), tall.size)
        assertEquals(LabelSize(2000, 4000), tall.canvas)
        val before = wide.elements.first().box
        val after = tall.elements.first().box
        assertEquals(before.x / 2, after.x)
        assertEquals(before.y * 2, after.y)
        tall.elements.forEach { e ->
            assertTrue(e.box.right <= 2000 && e.box.bottom <= 4000)
        }
        assertEquals(wide.elements.map { it.id }, tall.elements.map { it.id })
    }

    @Test
    fun choosingTheWayItAlreadyIsChangesNothing() {
        assertEquals(wide, wide.oriented(portrait = false))
        val shipping = Design.sample(LabelSize(4000, 6000))
        assertTrue(shipping.portrait)
        assertFalse(shipping.oriented(portrait = true).turned)
        assertTrue(shipping.oriented(portrait = false).turned)
        assertEquals(LabelSize(6000, 4000), shipping.oriented(portrait = false).canvas)
    }

    @Test
    fun aSquareLabelIsNeverTurned() {
        val square = Design.sample(LabelSize(2000, 2000))
        assertFalse(square.oriented(portrait = true).turned)
        // Turned on other labels, then made square: no longer turned.
        assertFalse(wide.oriented(portrait = true).resized(LabelSize(2000, 2000)).turned)
    }

    @Test
    fun aNewSizeKeepsTheLabelTurned() {
        val tall = wide.oriented(portrait = true).resized(LabelSize(3000, 1000))
        assertTrue(tall.turned)
        assertEquals(LabelSize(1000, 3000), tall.canvas)
        tall.elements.forEach { assertTrue(it.box.w >= Design.MIN_ELEMENT && it.box.right <= 1000 + Design.MIN_ELEMENT) }
    }

    @Test
    fun turnedIsSavedAndOldDesignsArentTurned() {
        val tall = wide.oriented(portrait = true)
        assertEquals(tall, Design.fromJson(JSONObject(tall.toJson().toString())))
        val old = tall.toJson().apply { remove("turned") }
        assertFalse(Design.fromJson(old).turned)
    }

    @Test
    fun theFirstNumberedLineIsFilledIn() {
        assertEquals("A-0001", wide.numberedText(0))
        assertEquals("A-0010", wide.numberedText(9))
        assertEquals("1", Design().numberedText(0))
    }
}
