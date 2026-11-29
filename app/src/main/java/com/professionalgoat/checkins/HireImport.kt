package com.professionalgoat.checkins

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

data class ParsedHire(
    val name: String,
    val department: String,
    val manager: String,
    val managerEmail: String,
    val start: LocalDate,
)

data class ImportResult(val hires: List<ParsedHire>, val skipped: List<String>)

/**
 * Turns whatever a new-hire list looks like into hires: rows copied out of
 * Excel (tabs), a CSV, a table pasted from an email, or lines typed by hand.
 * A header row is used when there is one; without it the columns are worked
 * out from what is in them (the date is the start date, an address is the
 * manager's email, the rest are name, department, manager in that order).
 */
object HireImport {

    fun parse(text: String, today: LocalDate): ImportResult {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            .map { it.trimEnd() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return ImportResult(emptyList(), emptyList())

        val delim = detectDelimiter(lines)
        val rows = lines.map { split(it, delim) }

        val header = rows.first().takeIf { isHeader(it, today) }?.let { mapHeader(it) }
        val body = if (header != null) rows.drop(1) else rows

        val hires = mutableListOf<ParsedHire>()
        val skipped = mutableListOf<String>()
        body.forEachIndexed { i, cells ->
            val raw = lines[i + if (header != null) 1 else 0].trim()
            if (cells.all { it.isBlank() }) return@forEachIndexed
            val hire = if (header != null) fromHeader(cells, header, today) else infer(cells, today)
            when {
                hire == null -> skipped += "$raw (no start date found)"
                hire.name.isBlank() -> skipped += "$raw (no name found)"
                else -> hires += hire
            }
        }
        return ImportResult(shareManagerEmails(hires), skipped)
    }

    // ------------------------------------------------------------- splitting

    /** A tab if any line has one, else whichever of , ; | most lines carry, else runs of 2+ spaces. */
    private fun detectDelimiter(lines: List<String>): String {
        if (lines.any { '\t' in it }) return "\t"
        val best = listOf(",", ";", "|").maxByOrNull { d -> lines.count { d in it } }!!
        if (lines.count { best in it } * 2 >= lines.size) return best
        return "  "
    }

    internal fun split(line: String, delim: String): List<String> {
        if (delim == "  ") return line.trim().split(Regex("\\s{2,}")).map { clean(it) }
        val d = delim[0]
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == d && !quoted -> { out += clean(cur.toString()); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        out += clean(cur.toString())
        return out
    }

    private fun clean(s: String) = s.trim().trim('"').trim().replace(Regex("\\s+"), " ")

    // --------------------------------------------------------------- headers

    private enum class Col { NAME, FIRST, LAST, DEPARTMENT, MANAGER, MANAGER_EMAIL, START }

    private fun column(cell: String): Col? {
        val h = cell.lowercase().filter { it.isLetterOrDigit() }
        val aboutManager = listOf("manager", "supervisor", "mgr", "leader", "reportsto", "director").any { it in h }
        return when {
            h.isEmpty() -> null
            "mail" in h -> if (aboutManager) Col.MANAGER_EMAIL else null
            aboutManager -> Col.MANAGER
            h in setOf("first", "firstname", "fname", "givenname", "preferredname") -> Col.FIRST
            h in setOf("last", "lastname", "lname", "surname", "familyname") -> Col.LAST
            listOf("start", "hiredate", "dateofhire", "doh", "hired", "orientation").any { it in h } || h == "date" -> Col.START
            listOf("dept", "department", "unit", "costcenter", "division", "area", "team").any { it in h } &&
                "member" !in h -> Col.DEPARTMENT
            listOf("name", "employee", "newhire", "hire", "associate", "staff", "teammember").any { it in h } &&
                "id" != h.takeLast(2) && "number" !in h -> Col.NAME
            else -> null
        }
    }

    private fun isHeader(cells: List<String>, today: LocalDate): Boolean =
        cells.count { column(it) != null } >= 2 && cells.none { parseDate(it, today) != null }

    /** The first column claiming each role wins. */
    private fun mapHeader(cells: List<String>): Map<Col, Int> {
        val map = mutableMapOf<Col, Int>()
        cells.forEachIndexed { i, c -> column(c)?.let { map.putIfAbsent(it, i) } }
        return map
    }

    private fun fromHeader(cells: List<String>, cols: Map<Col, Int>, today: LocalDate): ParsedHire? {
        fun at(c: Col) = cols[c]?.let { cells.getOrNull(it) }.orEmpty()
        val start = parseDate(at(Col.START), today) ?: cells.firstNotNullOfOrNull { parseDate(it, today) } ?: return null
        val name = at(Col.NAME).ifBlank { listOf(at(Col.FIRST), at(Col.LAST)).filter { it.isNotBlank() }.joinToString(" ") }
        return ParsedHire(personName(name), at(Col.DEPARTMENT), personName(at(Col.MANAGER)), at(Col.MANAGER_EMAIL), start)
    }

    // ------------------------------------------------------------- no header

    private fun infer(cells: List<String>, today: LocalDate): ParsedHire? {
        var start: LocalDate? = null
        var email = ""
        val words = mutableListOf<String>()
        for (c in cells) {
            if (c.isBlank()) continue
            val d = if (start == null) parseDate(c, today) else null
            when {
                d != null -> start = d
                '@' in c && ' ' !in c -> if (email.isBlank()) email = c
                else -> words += c
            }
        }
        if (start == null) return null
        return ParsedHire(
            name = personName(words.getOrElse(0) { "" }),
            department = words.getOrElse(1) { "" },
            manager = personName(words.getOrElse(2) { "" }),
            managerEmail = email,
            start = start,
        )
    }

    /** "Okafor, Dana" is how payroll writes Dana Okafor. */
    internal fun personName(s: String): String {
        val parts = s.split(',').map { it.trim() }
        return if (parts.size == 2 && parts.all { it.isNotBlank() }) "${parts[1]} ${parts[0]}" else s.trim()
    }

    /** A manager's address given on one row is their address on every row. */
    private fun shareManagerEmails(hires: List<ParsedHire>): List<ParsedHire> {
        val known = hires.filter { it.manager.isNotBlank() && it.managerEmail.isNotBlank() }
            .associate { it.manager.lowercase() to it.managerEmail }
        return hires.map { if (it.managerEmail.isBlank()) it.copy(managerEmail = known[it.manager.lowercase()].orEmpty()) else it }
    }

    // ----------------------------------------------------------------- dates

    private fun fmt(pattern: String): DateTimeFormatter =
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern).toFormatter(Locale.US)

    private val full = listOf(
        "uuuu-M-d", "uuuu/M/d", "M/d/uuuu", "M-d-uuuu", "M.d.uuuu", "M/d/uu", "M-d-uu", "M.d.uu",
        "MMM d, uuuu", "MMMM d, uuuu", "MMM d uuuu", "MMMM d uuuu", "d MMM uuuu", "d MMMM uuuu",
        "d-MMM-uuuu", "d-MMM-uu", "MMM. d, uuuu",
    ).map { fmt(it) }

    private val noYear = listOf("M/d", "MMM d", "MMMM d", "d MMM", "d-MMM").map { p ->
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(p)
            .parseDefaulting(java.time.temporal.ChronoField.YEAR, 2000).toFormatter(Locale.US)
    }

    private val excelEpoch: LocalDate = LocalDate.of(1899, 12, 30)

    /**
     * A start date however it was written. A bare number in Excel's range is a
     * spreadsheet day count; a date with no year is the one nearest today.
     */
    fun parseDate(raw: String, today: LocalDate): LocalDate? {
        var s = raw.trim().trim('"').trim()
        if (s.isEmpty() || s.length > 40) return null
        // "2026-01-05 00:00:00" and "1/5/2026 12:00:00 AM": the day is what matters.
        s = s.replace(Regex("[ T]\\d{1,2}:\\d{2}(:\\d{2})?(\\.\\d+)?( ?[AaPp][Mm])?Z?$"), "")
        // "Mon, Jan 5, 2026" → "Jan 5, 2026"; "5th" → "5".
        s = s.replace(Regex("^[A-Za-z]{3,9},\\s+(?=[A-Za-z])"), "")
            .replace(Regex("(?<=\\d)(st|nd|rd|th)\\b", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")

        Regex("^(\\d{5})(\\.0+)?$").matchEntire(s)?.let { m ->
            val n = m.groupValues[1].toLong()
            return if (n in 20000..80000) excelEpoch.plusDays(n) else null
        }
        for (f in full) {
            try {
                val d = LocalDate.parse(s, f)
                if (d.year in 1950..2100) return d
            } catch (_: Exception) {
            }
        }
        for (f in noYear) {
            try {
                val md = LocalDate.parse(s, f)
                return (-1..1).map { runCatching { md.withYear(today.year + it) }.getOrNull() }
                    .filterNotNull().minByOrNull { abs(ChronoUnit.DAYS.between(today, it)) }
            } catch (_: Exception) {
            }
        }
        return null
    }
}
