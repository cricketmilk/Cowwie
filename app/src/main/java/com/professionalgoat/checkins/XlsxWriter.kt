package com.professionalgoat.checkins

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes an .xlsx workbook: just enough of the format for a formatted,
 * multi-tab tracker (fonts, fills, borders, dates, merged cells, frozen
 * panes, column widths, landscape printing). An .xlsx is a zip of XML, so
 * this needs no library. [XlsxReader] is its counterpart for reading.
 */
class XlsxWorkbook {

    /** How a cell looks. Equal styles are written once and shared. */
    data class Style(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val size: Int = 11,
        /** Text colour, RRGGBB. */
        val color: String = "111827",
        /** Background, RRGGBB, or null for none. */
        val fill: String? = null,
        val border: Boolean = false,
        val align: String = "left",
        val wrap: Boolean = false,
        /** An Excel number format, e.g. "mmm d, yyyy"; null for general. */
        val format: String? = null,
    )

    class Sheet internal constructor(val name: String, private val book: XlsxWorkbook) {
        internal val rows = sortedMapOf<Int, MutableMap<Int, String>>()
        internal val heights = mutableMapOf<Int, Double>()
        internal val widths = mutableMapOf<Int, Double>()
        internal val merges = mutableListOf<String>()
        internal var freezeRows = 0
        internal var freezeCols = 0
        internal var landscape = false
        internal var repeatRows: IntRange? = null

        /** Rows and columns count from 0. */
        fun text(row: Int, col: Int, value: String, style: Style = Style()) {
            put(row, col, "<c r=\"${ref(row, col)}\" s=\"${book.styleId(style)}\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(value)}</t></is></c>")
        }

        fun number(row: Int, col: Int, value: Number, style: Style = Style(align = "right")) {
            put(row, col, "<c r=\"${ref(row, col)}\" s=\"${book.styleId(style)}\"><v>$value</v></c>")
        }

        /** A real date cell (it sorts and filters as one), shown in [style]'s format. */
        fun date(row: Int, col: Int, value: LocalDate, style: Style) {
            val serial = ChronoUnit.DAYS.between(EXCEL_EPOCH, value)
            put(row, col, "<c r=\"${ref(row, col)}\" s=\"${book.styleId(style.copy(format = style.format ?: "mmm d, yyyy"))}\"><v>$serial</v></c>")
        }

        /** An empty cell that still carries a look: a box to write in. */
        fun blank(row: Int, col: Int, style: Style) {
            put(row, col, "<c r=\"${ref(row, col)}\" s=\"${book.styleId(style)}\"/>")
        }

        fun merge(row: Int, col: Int, toRow: Int, toCol: Int) { merges += "${ref(row, col)}:${ref(toRow, toCol)}" }
        fun width(col: Int, chars: Double) { widths[col] = chars }
        fun height(row: Int, points: Double) { heights[row] = points }

        /** Keeps the first [rows] rows and [cols] columns in view while scrolling. */
        fun freeze(rows: Int, cols: Int) { freezeRows = rows; freezeCols = cols }

        /** Prints sideways, one page wide, with [headerRows] repeated on every page. */
        fun printLandscape(headerRows: IntRange? = null) { landscape = true; repeatRows = headerRows }

        private fun put(row: Int, col: Int, xml: String) { rows.getOrPut(row) { sortedMapOf() }[col] = xml }
    }

    private val sheets = mutableListOf<Sheet>()
    private val styles = mutableListOf(Style()) // index 0 is the default look

    /** Adds a tab. The name is made legal for Excel (31 characters, none of []:*?/\) and unique. */
    fun sheet(name: String): Sheet {
        val base = name.replace(Regex("[\\[\\]:*?/\\\\]"), " ").replace(Regex("\\s+"), " ").trim().trim('\'').ifBlank { "Sheet" }.take(31)
        var unique = base
        var n = 2
        while (sheets.any { it.name.equals(unique, ignoreCase = true) }) {
            val tail = " ($n)"; n++
            unique = base.take(31 - tail.length) + tail
        }
        return Sheet(unique, this).also { sheets += it }
    }

    val sheetNames: List<String> get() = sheets.map { it.name }

    internal fun styleId(style: Style): Int {
        val at = styles.indexOf(style)
        if (at >= 0) return at
        styles += style
        return styles.size - 1
    }

    fun bytes(): ByteArray {
        require(sheets.isNotEmpty()) { "a workbook needs at least one sheet" }
        val sheetXml = sheets.map { sheetXml(it) } // first: writing cells is what registers their styles
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(path: String, body: String) {
                zip.putNextEntry(ZipEntry(path)); zip.write(body.toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
            put("[Content_Types].xml", HEAD + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
                sheets.indices.joinToString("") { "<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" } +
                "</Types>")
            put("_rels/.rels", HEAD + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
                "</Relationships>")
            put("xl/workbook.xml", workbookXml())
            put("xl/_rels/workbook.xml.rels", HEAD + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                sheets.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>" } +
                "<Relationship Id=\"rId${sheets.size + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>" +
                "</Relationships>")
            put("xl/styles.xml", stylesXml())
            sheetXml.forEachIndexed { i, xml -> put("xl/worksheets/sheet${i + 1}.xml", xml) }
        }
        return out.toByteArray()
    }

    private fun workbookXml(): String {
        val names = sheets.mapIndexedNotNull { i, s ->
            s.repeatRows?.let { r ->
                "<definedName name=\"_xlnm.Print_Titles\" localSheetId=\"$i\">'${esc(s.name.replace("'", "''"))}'!$${r.first + 1}:$${r.last + 1}</definedName>"
            }
        }
        return HEAD + "<workbook xmlns=\"$MAIN\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
            "<sheets>" + sheets.mapIndexed { i, s -> "<sheet name=\"${esc(s.name)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets>" +
            (if (names.isEmpty()) "" else "<definedNames>${names.joinToString("")}</definedNames>") +
            "</workbook>"
    }

    private fun sheetXml(s: Sheet): String {
        val b = StringBuilder(HEAD)
        b.append("<worksheet xmlns=\"$MAIN\">")
        if (s.landscape) b.append("<sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr>")
        b.append("<sheetViews><sheetView workbookViewId=\"0\" showGridLines=\"0\">")
        if (s.freezeRows > 0 || s.freezeCols > 0) {
            val pane = when { s.freezeRows > 0 && s.freezeCols > 0 -> "bottomRight"; s.freezeRows > 0 -> "bottomLeft"; else -> "topRight" }
            b.append("<pane")
            if (s.freezeCols > 0) b.append(" xSplit=\"${s.freezeCols}\"")
            if (s.freezeRows > 0) b.append(" ySplit=\"${s.freezeRows}\"")
            b.append(" topLeftCell=\"${ref(s.freezeRows, s.freezeCols)}\" activePane=\"$pane\" state=\"frozen\"/>")
        }
        b.append("</sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"16\"/>")
        if (s.widths.isNotEmpty()) {
            b.append("<cols>")
            s.widths.toSortedMap().forEach { (c, w) -> b.append("<col min=\"${c + 1}\" max=\"${c + 1}\" width=\"$w\" customWidth=\"1\"/>") }
            b.append("</cols>")
        }
        b.append("<sheetData>")
        val rowNumbers = (s.rows.keys + s.heights.keys).toSortedSet()
        for (r in rowNumbers) {
            b.append("<row r=\"${r + 1}\"")
            s.heights[r]?.let { b.append(" ht=\"$it\" customHeight=\"1\"") }
            b.append(">")
            s.rows[r]?.values?.forEach { b.append(it) }
            b.append("</row>")
        }
        b.append("</sheetData>")
        if (s.merges.isNotEmpty()) {
            b.append("<mergeCells count=\"${s.merges.size}\">")
            s.merges.forEach { b.append("<mergeCell ref=\"$it\"/>") }
            b.append("</mergeCells>")
        }
        b.append("<pageMargins left=\"0.4\" right=\"0.4\" top=\"0.5\" bottom=\"0.5\" header=\"0.3\" footer=\"0.3\"/>")
        if (s.landscape) b.append("<pageSetup orientation=\"landscape\" fitToWidth=\"1\" fitToHeight=\"0\"/>")
        b.append("</worksheet>")
        return b.toString()
    }

    private fun stylesXml(): String {
        val formats = styles.mapNotNull { it.format }.distinct()
        data class Font(val bold: Boolean, val italic: Boolean, val size: Int, val color: String)
        val fonts = styles.map { Font(it.bold, it.italic, it.size, it.color) }.distinct()
        val fills = styles.mapNotNull { it.fill }.distinct()
        val b = StringBuilder(HEAD)
        b.append("<styleSheet xmlns=\"$MAIN\">")
        if (formats.isNotEmpty()) {
            b.append("<numFmts count=\"${formats.size}\">")
            formats.forEachIndexed { i, f -> b.append("<numFmt numFmtId=\"${164 + i}\" formatCode=\"${esc(f)}\"/>") }
            b.append("</numFmts>")
        }
        b.append("<fonts count=\"${fonts.size}\">")
        fonts.forEach { f ->
            b.append("<font>")
            if (f.bold) b.append("<b/>")
            if (f.italic) b.append("<i/>")
            b.append("<sz val=\"${f.size}\"/><color rgb=\"FF${f.color}\"/><name val=\"Calibri\"/><family val=\"2\"/></font>")
        }
        b.append("</fonts>")
        // Excel reserves the first two fills: none, and its grey dots.
        b.append("<fills count=\"${fills.size + 2}\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>")
        fills.forEach { b.append("<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF$it\"/><bgColor indexed=\"64\"/></patternFill></fill>") }
        b.append("</fills>")
        val edge = "<color rgb=\"FFD1D5DB\"/>"
        b.append("<borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border>" +
            "<border><left style=\"thin\">$edge</left><right style=\"thin\">$edge</right><top style=\"thin\">$edge</top><bottom style=\"thin\">$edge</bottom><diagonal/></border></borders>")
        b.append("<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>")
        b.append("<cellXfs count=\"${styles.size}\">")
        styles.forEach { st ->
            val font = fonts.indexOf(Font(st.bold, st.italic, st.size, st.color))
            val fill = st.fill?.let { fills.indexOf(it) + 2 } ?: 0
            val fmt = st.format?.let { 164 + formats.indexOf(it) } ?: 0
            b.append("<xf numFmtId=\"$fmt\" fontId=\"$font\" fillId=\"$fill\" borderId=\"${if (st.border) 1 else 0}\" xfId=\"0\" applyFont=\"1\"")
            if (fill != 0) b.append(" applyFill=\"1\"")
            if (st.border) b.append(" applyBorder=\"1\"")
            if (fmt != 0) b.append(" applyNumberFormat=\"1\"")
            b.append(" applyAlignment=\"1\"><alignment horizontal=\"${st.align}\" vertical=\"center\"${if (st.wrap) " wrapText=\"1\"" else ""}/></xf>")
        }
        b.append("</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>")
        return b.toString()
    }

    companion object {
        private const val HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        private val EXCEL_EPOCH: LocalDate = LocalDate.of(1899, 12, 30)

        /** (0, 0) → "A1"; (4, 27) → "AB5". */
        fun ref(row: Int, col: Int): String {
            var c = col + 1
            val letters = StringBuilder()
            while (c > 0) { val r = (c - 1) % 26; letters.insert(0, 'A' + r); c = (c - 1) / 26 }
            return "$letters${row + 1}"
        }

        /** XML text, with the control characters XML cannot carry dropped. */
        internal fun esc(s: String): String = buildString(s.length) {
            for (ch in s) when {
                ch == '&' -> append("&amp;")
                ch == '<' -> append("&lt;")
                ch == '>' -> append("&gt;")
                ch == '"' -> append("&quot;")
                ch < ' ' && ch != '\t' && ch != '\n' -> {}
                else -> append(ch)
            }
        }
    }
}
