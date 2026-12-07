package io.github.mooseontehloose.labelmaker.barcode

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * What a QR code holds, in the forms phones understand when they scan it: a
 * link opens, a Wi-Fi network can be joined, a contact saved, and so on.
 * Each is written as the usual QR text ([encode]) and read back from it
 * ([parse]), so a QR code on a label can be edited in its form again.
 *
 * Label fields ({n}, {date}) may go in any field; they're filled in per
 * label after encoding, so they're kept as they are, never escaped.
 */
sealed class QrContent {
    abstract val kind: QrKind
    abstract fun encode(): String

    /** The form's values by field key; see [QrKind.fields]. */
    abstract fun values(): Map<String, String>

    data class Text(val text: String) : QrContent() {
        override val kind get() = QrKind.TEXT
        override fun encode() = text
        override fun values() = mapOf("text" to text)
    }

    data class Link(val url: String) : QrContent() {
        override val kind get() = QrKind.LINK
        override fun encode(): String {
            val u = url.trim()
            // "example.com" is a link to it, not text.
            return if (u.isEmpty() || SCHEME.containsMatchIn(u)) u else "https://$u"
        }
        override fun values() = mapOf("url" to url)
    }

    enum class Security(val code: String, val label: String) {
        WPA("WPA", "WPA/WPA2/WPA3"), WEP("WEP", "WEP"), NONE("nopass", "None (open)");
        override fun toString() = label
    }

    data class Wifi(val ssid: String, val password: String, val security: Security = Security.WPA, val hidden: Boolean = false) : QrContent() {
        override val kind get() = QrKind.WIFI
        override fun encode() = buildString {
            append("WIFI:T:").append(security.code)
            append(";S:").append(escapeWifi(ssid))
            if (security != Security.NONE) append(";P:").append(escapeWifi(password))
            if (hidden) append(";H:true")
            append(";;")
        }
        override fun values() = mapOf("ssid" to ssid, "password" to password, "security" to security.name, "hidden" to hidden.toString())
    }

    data class Contact(val name: String, val organization: String = "", val phone: String = "", val email: String = "", val website: String = "") : QrContent() {
        override val kind get() = QrKind.CONTACT
        override fun encode() = buildString {
            append("BEGIN:VCARD\nVERSION:3.0\n")
            // N is surname;given names. Guess it from the full name.
            val parts = name.trim().split(Regex("\\s+"))
            val family = if (parts.size > 1) parts.last() else ""
            val given = if (parts.size > 1) parts.dropLast(1).joinToString(" ") else parts.first()
            append("N:").append(escapeVcard(family)).append(';').append(escapeVcard(given)).append(";;;\n")
            append("FN:").append(escapeVcard(name.trim())).append('\n')
            if (organization.isNotBlank()) append("ORG:").append(escapeVcard(organization.trim())).append('\n')
            if (phone.isNotBlank()) append("TEL:").append(escapeVcard(phone.trim())).append('\n')
            if (email.isNotBlank()) append("EMAIL:").append(escapeVcard(email.trim())).append('\n')
            if (website.isNotBlank()) append("URL:").append(escapeVcard(website.trim())).append('\n')
            append("END:VCARD")
        }
        override fun values() = mapOf("name" to name, "organization" to organization, "phone" to phone, "email" to email, "website" to website)
    }

    data class Email(val to: String, val subject: String = "", val body: String = "") : QrContent() {
        override val kind get() = QrKind.EMAIL
        override fun encode(): String {
            val query = listOf("subject" to subject, "body" to body)
                .filter { it.second.isNotEmpty() }
                .joinToString("&") { (k, v) -> "$k=" + percentEncode(v) }
            return "mailto:" + to.trim() + if (query.isEmpty()) "" else "?$query"
        }
        override fun values() = mapOf("to" to to, "subject" to subject, "body" to body)
    }

    data class Phone(val number: String) : QrContent() {
        override val kind get() = QrKind.PHONE
        override fun encode() = "tel:" + number.filterNot { it == ' ' }
        override fun values() = mapOf("number" to number)
    }

    data class Sms(val number: String, val message: String = "") : QrContent() {
        override val kind get() = QrKind.SMS
        override fun encode() = "SMSTO:" + number.filterNot { it == ' ' } + ":" + message
        override fun values() = mapOf("number" to number, "message" to message)
    }

    companion object {
        private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")
        private val FIELD = Regex("\\{n\\}|\\{date\\}")

        /** Reads QR text back into the form it was made with; anything else is [Text]. */
        fun parse(text: String): QrContent = runCatching {
            when {
                text.startsWith("WIFI:") -> parseWifi(text)
                text.startsWith("BEGIN:VCARD") -> parseVcard(text)
                text.startsWith("mailto:", ignoreCase = true) -> parseMailto(text)
                text.startsWith("tel:", ignoreCase = true) -> Phone(text.substring(4))
                text.startsWith("SMSTO:", ignoreCase = true) -> text.substring(6).split(':', limit = 2).let { Sms(it[0], it.getOrElse(1) { "" }) }
                text.startsWith("http://") || text.startsWith("https://") -> Link(text)
                else -> null
            }
        }.getOrNull() ?: Text(text)

        private fun parseWifi(text: String): QrContent? {
            val fields = splitUnescaped(text.removePrefix("WIFI:"), ';')
                .filter { it.length >= 2 && it[1] == ':' }
                .associate { it[0] to unescapeWifi(it.substring(2)) }
            val security = Security.entries.firstOrNull { it.code.equals(fields['T'] ?: "nopass", ignoreCase = true) } ?: return null
            return Wifi(fields['S'] ?: return null, fields['P'] ?: "", security, fields['H'] == "true")
        }

        private fun parseVcard(text: String): QrContent {
            val lines = text.split(Regex("\r?\n")).associate { line ->
                val colon = line.indexOf(':')
                // TEL;TYPE=CELL:... is TEL.
                if (colon < 0) "" to "" else line.substring(0, colon).substringBefore(';').uppercase() to unescapeVcard(line.substring(colon + 1))
            }
            return Contact(lines["FN"] ?: "", lines["ORG"] ?: "", lines["TEL"] ?: "", lines["EMAIL"] ?: "", lines["URL"] ?: "")
        }

        private fun parseMailto(text: String): QrContent {
            val rest = text.substring(7)
            val to = rest.substringBefore('?')
            val query = rest.substringAfter('?', "").split('&').filter { '=' in it }
                .associate { it.substringBefore('=').lowercase() to percentDecode(it.substringAfter('=')) }
            return Email(to, query["subject"] ?: "", query["body"] ?: "")
        }

        private fun escapeWifi(s: String) = s.replace(Regex("""([\\;,:"])"""), """\\$1""")
        private fun unescapeWifi(s: String) = s.replace(Regex("""\\(.)"""), "$1")

        private fun escapeVcard(s: String) = s.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\n", "\\n")
        private fun unescapeVcard(s: String) = s.replace(Regex("""\\(.)""")) { if (it.groupValues[1] == "n" || it.groupValues[1] == "N") "\n" else it.groupValues[1] }

        /** Splits at [sep] except where it's escaped with a backslash. */
        private fun splitUnescaped(s: String, sep: Char): List<String> {
            val out = mutableListOf<String>()
            val cur = StringBuilder()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) { cur.append(c).append(s[i + 1]); i += 2; continue }
                if (c == sep) { out += cur.toString(); cur.clear() } else cur.append(c)
                i++
            }
            out += cur.toString()
            return out
        }

        /** Percent-encodes for a URL, leaving label fields as they are. */
        private fun percentEncode(s: String): String {
            val out = StringBuilder()
            var last = 0
            for (m in FIELD.findAll(s)) {
                out.append(encodePart(s.substring(last, m.range.first))).append(m.value)
                last = m.range.last + 1
            }
            return out.append(encodePart(s.substring(last))).toString()
        }

        private fun encodePart(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        private fun percentDecode(s: String) = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    }
}

/** A kind of QR content and the fields of its form. */
enum class QrKind(val label: String) {
    TEXT("Text"), LINK("Link"), WIFI("Wi-Fi network"), CONTACT("Contact"), EMAIL("Email"), PHONE("Phone number"), SMS("Text message (SMS)");

    enum class Input { TEXT, MULTILINE, URL, PHONE, EMAIL, PASSWORD, SECURITY, CHECK }

    data class Field(val key: String, val label: String, val input: Input)

    val fields: List<Field>
        get() = when (this) {
            TEXT -> listOf(Field("text", "Text", Input.MULTILINE))
            LINK -> listOf(Field("url", "Web address", Input.URL))
            WIFI -> listOf(
                Field("ssid", "Network name", Input.TEXT),
                Field("security", "Security", Input.SECURITY),
                Field("password", "Password", Input.PASSWORD),
                Field("hidden", "Hidden network", Input.CHECK),
            )
            CONTACT -> listOf(
                Field("name", "Name", Input.TEXT),
                Field("organization", "Company", Input.TEXT),
                Field("phone", "Phone", Input.PHONE),
                Field("email", "Email", Input.EMAIL),
                Field("website", "Website", Input.URL),
            )
            EMAIL -> listOf(Field("to", "To", Input.EMAIL), Field("subject", "Subject", Input.TEXT), Field("body", "Message", Input.MULTILINE))
            PHONE -> listOf(Field("number", "Phone number", Input.PHONE))
            SMS -> listOf(Field("number", "Phone number", Input.PHONE), Field("message", "Message", Input.MULTILINE))
        }

    /** Builds the content from the form's values by field key. */
    fun build(v: Map<String, String>): QrContent {
        fun s(k: String) = v[k] ?: ""
        return when (this) {
            TEXT -> QrContent.Text(s("text"))
            LINK -> QrContent.Link(s("url"))
            WIFI -> QrContent.Wifi(s("ssid"), s("password"), runCatching { QrContent.Security.valueOf(s("security")) }.getOrDefault(QrContent.Security.WPA), s("hidden") == "true")
            CONTACT -> QrContent.Contact(s("name"), s("organization"), s("phone"), s("email"), s("website"))
            EMAIL -> QrContent.Email(s("to"), s("subject"), s("body"))
            PHONE -> QrContent.Phone(s("number"))
            SMS -> QrContent.Sms(s("number"), s("message"))
        }
    }

    override fun toString() = label
}

/** How much of a QR code can be damaged and still scan. More needs a bigger code. */
enum class QrErrorCorrection(val label: String) {
    L("Low: 7% can be damaged"),
    M("Medium: 15% (usual)"),
    Q("Quartile: 25%"),
    H("High: 30%, for labels that get scuffed"),
    ;

    override fun toString() = label
}
