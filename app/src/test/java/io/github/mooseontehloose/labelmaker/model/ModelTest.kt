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
