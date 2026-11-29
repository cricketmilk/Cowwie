package com.professionalgoat.checkins

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Reads the first worksheet of an .xlsx workbook as tab-separated text, which
 * is what [HireImport] already understands. An .xlsx is a zip of XML; this
 * reads the shared strings and one sheet and nothing else (no styles, so a
 * date arrives as Excel's day number, which HireImport knows how to read).
 */
object XlsxReader {

    private const val MAX_ENTRY_BYTES = 20 * 1024 * 1024

    fun toTsv(input: InputStream): String {
        var strings: ByteArray? = null
        var sheet: ByteArray? = null
        var sheetName = ""
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val name = e.name
                when {
                    name == "xl/sharedStrings.xml" -> strings = readCapped(zip)
                    name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") &&
                        (sheet == null || sheetOrder(name) < sheetOrder(sheetName)) -> {
                        sheet = readCapped(zip); sheetName = name
                    }
                }
            }
        }
        val data = sheet ?: throw IllegalArgumentException("No worksheet in this file")
        val shared = strings?.let { parseSharedStrings(it) } ?: emptyList()
        return parseSheet(data, shared)
    }

    private fun sheetOrder(name: String): Int =
        name.removePrefix("xl/worksheets/sheet").removeSuffix(".xml").toIntOrNull() ?: Int.MAX_VALUE

    private fun readCapped(zip: ZipInputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = zip.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_ENTRY_BYTES) throw IllegalArgumentException("This workbook is too large")
        }
        return out.toByteArray()
    }

    private fun parser() = SAXParserFactory.newInstance().apply {
        // A workbook from outside must not pull in anything else.
        for (f in listOf(
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
        )) try { setFeature(f.first, f.second) } catch (_: Exception) { }
    }.newSAXParser()

    private fun parseSharedStrings(xml: ByteArray): List<String> {
        val out = mutableListOf<String>()
        parser().parse(ByteArrayInputStream(xml), object : DefaultHandler() {
            val cur = StringBuilder()
            var inT = false
            var inPhonetic = false
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes?) {
                when (q) { "si" -> cur.clear(); "t" -> inT = true; "rPh" -> inPhonetic = true }
            }
            override fun endElement(uri: String?, local: String?, q: String) {
                when (q) { "si" -> out += cur.toString(); "t" -> inT = false; "rPh" -> inPhonetic = false }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inT && !inPhonetic) cur.append(ch, start, length)
            }
        })
        return out
    }

    private fun parseSheet(xml: ByteArray, shared: List<String>): String {
        val rows = mutableListOf<List<String>>()
        parser().parse(ByteArrayInputStream(xml), object : DefaultHandler() {
            var row = mutableListOf<String>()
            var col = 0
            var type = ""
            val value = StringBuilder()
            var capture = false
            override fun startElement(uri: String?, local: String?, q: String, a: Attributes?) {
                when (q) {
                    "row" -> { row = mutableListOf(); col = 0 }
                    "c" -> {
                        type = a?.getValue("t").orEmpty()
                        a?.getValue("r")?.let { ref -> col = columnIndex(ref) }
                        value.clear()
                    }
                    "v", "t" -> capture = true
                }
            }
            override fun endElement(uri: String?, local: String?, q: String) {
                when (q) {
                    "v", "t" -> capture = false
                    "c" -> {
                        val raw = value.toString()
                        val text = if (type == "s") shared.getOrElse(raw.trim().toIntOrNull() ?: -1) { "" } else raw
                        while (row.size < col) row += ""
                        row += text.replace('\t', ' ').replace('\n', ' ').trim()
                        col = row.size
                    }
                    "row" -> if (row.any { it.isNotBlank() }) rows += row
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (capture) value.append(ch, start, length)
            }
        })
        return rows.joinToString("\n") { it.joinToString("\t") }
    }

    /** "C7" → 2. */
    private fun columnIndex(ref: String): Int {
        var n = 0
        for (c in ref) { if (!c.isLetter()) break; n = n * 26 + (c.uppercaseChar() - 'A' + 1) }
        return (n - 1).coerceAtLeast(0)
    }
}
