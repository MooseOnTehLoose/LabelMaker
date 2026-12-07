package io.github.mooseontehloose.labelmaker.barcode

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.Decoder
import io.github.mooseontehloose.labelmaker.model.Numbering
import io.github.mooseontehloose.labelmaker.model.Template
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrContentTest {
    private fun roundTrip(c: QrContent) = assertEquals(c, QrContent.parse(c.encode()))

    @Test
    fun wifi() {
        val c = QrContent.Wifi("Shop; \"back\"", "p:a,ss\\word", QrContent.Security.WPA, hidden = true)
        assertEquals("""WIFI:T:WPA;S:Shop\; \"back\";P:p\:a\,ss\\word;H:true;;""", c.encode())
        roundTrip(c)
        assertEquals("WIFI:T:nopass;S:Guest;;", QrContent.Wifi("Guest", "ignored", QrContent.Security.NONE).encode())
        assertEquals(QrContent.Wifi("Guest", "", QrContent.Security.NONE), QrContent.parse("WIFI:T:nopass;S:Guest;;"))
    }

    @Test
    fun contact() {
        val c = QrContent.Contact("Mary Ann Smith", "Smith, Jones & Co; Ltd", "+1 555 0100", "mary@example.com", "https://example.com")
        val text = c.encode()
        assertTrue(text, text.contains("N:Smith;Mary Ann;;;\nFN:Mary Ann Smith\nORG:Smith\\, Jones & Co\\; Ltd\nTEL:+1 555 0100"))
        roundTrip(c)
        roundTrip(QrContent.Contact("Cher"))
        assertEquals("Ann", (QrContent.parse("BEGIN:VCARD\nVERSION:3.0\nFN:Ann\nTEL;TYPE=CELL:123\nEND:VCARD") as QrContent.Contact).name)
    }

    @Test
    fun emailKeepsLabelFieldsAndEncodesTheRest() {
        val c = QrContent.Email("parts@example.com", "Box {n} & more", "Line one\nline two {date}")
        assertEquals("mailto:parts@example.com?subject=Box%20{n}%20%26%20more&body=Line%20one%0Aline%20two%20{date}", c.encode())
        roundTrip(c)
        roundTrip(QrContent.Email("a@b.c"))
        assertEquals("mailto:a@b.c", QrContent.Email("a@b.c").encode())
    }

    @Test
    fun phoneSmsLinkText() {
        assertEquals("tel:+15550100", QrContent.Phone("+1 555 0100").encode())
        assertEquals(QrContent.Phone("+15550100"), QrContent.parse("tel:+15550100"))
        val sms = QrContent.Sms("5550100", "Order {n}: ready")
        assertEquals("SMSTO:5550100:Order {n}: ready", sms.encode())
        roundTrip(sms)
        assertEquals("https://example.com/a/{n}", QrContent.Link("example.com/a/{n}").encode())
        roundTrip(QrContent.Link("https://example.com/a/{n}"))
        assertEquals(QrContent.Text("A-{n}"), QrContent.parse("A-{n}"))
        assertEquals(QrContent.Text("WIFI:garbage"), QrContent.parse("WIFI:garbage"))
    }

    @Test
    fun everyKindsFormGivesBackItsValues() {
        val samples = listOf(
            QrContent.Text("x"), QrContent.Link("https://x"), QrContent.Wifi("n", "p", QrContent.Security.WEP),
            QrContent.Contact("A B", "C", "1", "e@x", "https://w"), QrContent.Email("e@x", "s", "b"),
            QrContent.Phone("1"), QrContent.Sms("1", "m"),
        )
        assertEquals(QrKind.entries.toSet(), samples.map { it.kind }.toSet())
        for (c in samples) {
            assertEquals(c, c.kind.build(c.values()))
            assertEquals(c.kind.fields.map { it.key }.toSet(), c.values().keys)
        }
    }

    private fun decode(m: BitMatrix): String {
        val scale = 4
        val quiet = 4
        val size = (m.width + 2 * quiet) * scale
        val px = IntArray(size * size) { -1 }
        for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) {
            for (dy in 0 until scale) for (dx in 0 until scale) px[((y + quiet) * scale + dy) * size + (x + quiet) * scale + dx] = 0xFF000000.toInt()
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(size, size, px)))
        return QRCodeReader().decode(bitmap, mapOf(DecodeHintType.PURE_BARCODE to true)).text
    }

    @Test
    fun qrCodesScanBackIncludingUtf8() {
        val wifi = Template.fill(QrContent.Wifi("Café ☕ {n}", "secret").encode(), Numbering(start = 7), 0)
        assertEquals(wifi, decode(Barcodes.modules(BarcodeType.QR_CODE, wifi)))
        val contact = QrContent.Contact("Zoë Ünal", phone = "123").encode()
        assertEquals(contact, decode(Barcodes.modules(BarcodeType.QR_CODE, contact)))
        assertEquals("日本語", decode(Barcodes.modules(BarcodeType.QR_CODE, "日本語")))
    }

    @Test
    fun errorCorrectionIsApplied() {
        val text = "https://example.com/asset/0042"
        val low = Barcodes.modules(BarcodeType.QR_CODE, text, QrErrorCorrection.L)
        val high = Barcodes.modules(BarcodeType.QR_CODE, text, QrErrorCorrection.H)
        assertTrue("high ${high.width} > low ${low.width}", high.width > low.width)
        for ((level, m) in listOf("L" to low, "H" to high)) {
            val bits = com.google.zxing.common.BitMatrix(m.width, m.height).apply { for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) set(x, y) }
            assertEquals(level, Decoder().decode(bits).ecLevel)
        }
    }
}
