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
    /** The date check-ins count from: the New Hire Date when the sheet gives one, else the Hire Date. */
    val start: LocalDate,
    /** The sheet gave a New Hire Date: this person came back, and [start] is that date. */
    val rehire: Boolean = false,
    /** A rehire's original Hire Date. */
    val originalHire: LocalDate? = null,
    /** Termination Date, when it applies to this stint (on or after [start]). */
    val terminated: LocalDate? = null,
)

data class ImportResult(
    val hires: List<ParsedHire>,
    val skipped: List<String>,
    /** The header row found in the text, when it had one: worth remembering for a later paste without it. */
    val header: List<String>? = null,
    /** The text had no header row, and these column names were assumed for it. */
    val assumedHeader: List<String>? = null,
    /** What each column was read as, left to right: one of [HireImport.ROLES]. */
    val columns: List<String> = emptyList(),
    /** The first row's cells, as an example of each column. */
    val sample: List<String> = emptyList(),
)

/**
 * Turns whatever a new-hire list looks like into hires: rows copied out of
 * Excel (tabs), a CSV, a table pasted from an email, or lines typed by hand.
 * A header row is used when there is one; without it the columns are worked
 * out from what is in them (the date is the start date, an address is the
 * manager's email, the rest are name, department, manager in that order).
 *
 * The payroll export this was built around has the columns
 * `Name - Last`, `Name - First`, `Department Desc`, `Hire Date`,
 * `New Hire Date`, `Termination Date`. A New Hire Date means a rehire and
 * replaces the Hire Date as the date everything counts from. A Termination
 * Date earlier than that belongs to their first time here and is ignored.
 */
object HireImport {

    /** The payroll export's columns, in its order: what a paste without a header row is first tried as. */
    val PAYROLL_HEADER = listOf("Name - Last", "Name - First", "Department Desc", "Hire Date", "New Hire Date", "Termination Date")

    /** What a column can be told to hold, as shown in the column picker. The last means "skip it". */
    val ROLES = listOf(
        "Last name", "First name", "Full name", "Department", "Hire date", "New hire date", "Termination date",
        "Manager", "Manager email", IGNORE,
    )
    const val IGNORE = "(ignore)"

    private fun roleOf(col: Col): String = when (col) {
        Col.LAST -> "Last name"; Col.FIRST -> "First name"; Col.NAME -> "Full name"; Col.DEPARTMENT -> "Department"
        Col.START -> "Hire date"; Col.REHIRE -> "New hire date"; Col.TERMINATED -> "Termination date"
        Col.MANAGER -> "Manager"; Col.MANAGER_EMAIL -> "Manager email"
    }

    /**
     * Reads a list.
     *
     * - [forced] says outright what each column holds (one of [ROLES] per
     *   column, left to right), and is obeyed: this is what the column picker
     *   sets, and it is the answer when the app has read a sheet wrongly.
     * - Otherwise a header row is looked for in the first few lines (an export
     *   often has a title above it).
     * - Otherwise [remembered], the header of the last list that had one, is
     *   used when the rows fit it; then the payroll export's own order.
     * - Otherwise each row is worked out from what is in it.
     *
     * The result says what every column was taken to be, with a sample, so the
     * screen can show it and let it be corrected.
     */
    fun parse(text: String, today: LocalDate, remembered: List<String>? = null, forced: List<String>? = null): ImportResult {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            .map { it.trimEnd() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return ImportResult(emptyList(), emptyList())

        val delim = detectDelimiter(lines)
        val rows = lines.map { split(it, delim) }

        // A header in the first few lines; anything above it is a title, not a person.
        val headerAt = (0 until minOf(5, rows.size)).firstOrNull { isHeader(rows[it], today) }
        val found = headerAt?.let { rows[it] }
        val first = if (headerAt != null) headerAt + 1 else 0
        val body = rows.drop(first)

        // With no header, the payroll export's order (last, first, department, hire date, new hire
        // date, termination date) is what the rows are taken to be whenever they fit it. It is tried
        // before a remembered header: that sheet is what this is for, and reading it as anything
        // else puts a name in the department.
        val assumed = if (found != null || forced != null) null else when {
            fits(PAYROLL_HEADER, body, today, strict = true) -> PAYROLL_HEADER
            remembered != null && fits(remembered, body, today, strict = false) -> remembered
            else -> null
        }
        val header = (forced ?: found ?: assumed)?.let { mapHeader(it) }

        val hires = mutableListOf<ParsedHire>()
        val skipped = mutableListOf<String>()
        body.forEachIndexed { i, cells ->
            val raw = lines[i + first].trim()
            if (cells.all { it.isBlank() }) return@forEachIndexed
            val hire = if (header != null) fromHeader(cells, header, today) else infer(cells, today)
            when {
                hire == null -> skipped += "$raw (no start date found)"
                hire.name.isBlank() -> skipped += "$raw (no name found)"
                else -> hires += hire
            }
        }

        // What each column was taken to be, and the first row as an example of it.
        val width = maxOf(body.maxOfOrNull { it.size } ?: 0, forced?.size ?: 0)
        val sampleRow = body.firstOrNull { r -> r.any { it.isNotBlank() } }.orEmpty()
        val columns: List<String> = if (header != null) {
            val byIndex = header.entries.associate { (col, index) -> index to roleOf(col) }
            List(width) { byIndex[it] ?: IGNORE }
        } else {
            // No fixed columns: say how the first row was read, which is how the rest were too.
            var date = false; var email = false; var words = 0
            List(width) { i ->
                val c = sampleRow.getOrNull(i).orEmpty()
                when {
                    c.isBlank() -> IGNORE
                    !date && parseDate(c, today) != null -> { date = true; "Hire date" }
                    '@' in c && ' ' !in c -> if (!email) { email = true; "Manager email" } else IGNORE
                    else -> when (words++) { 0 -> "Full name"; 1 -> "Department"; 2 -> "Manager"; else -> IGNORE }
                }
            }
        }
        return ImportResult(
            shareManagerEmails(hires), skipped, header = found, assumedHeader = assumed,
            columns = columns, sample = List(width) { sampleRow.getOrNull(it).orEmpty() },
        )
    }

    /**
     * Whether rows with no header of their own look like they belong under
     * [header]: in most rows the name columns hold text and a date column holds
     * a date (extra columns past the last are simply not read). [strict] is for a layout
     * nobody has confirmed (the payroll default): there the first two columns
     * must also read as a surname and a given name, single words, so a list of
     * "full name, department, manager, date" is not mistaken for it.
     */
    private fun fits(header: List<String>, rows: List<List<String>>, today: LocalDate, strict: Boolean): Boolean {
        val cols = mapHeader(header)
        val names = listOfNotNull(cols[Col.NAME], cols[Col.LAST], cols[Col.FIRST])
        val dates = listOfNotNull(cols[Col.START], cols[Col.REHIRE])
        if (names.isEmpty() || dates.isEmpty()) return false
        val real = rows.filter { r -> r.any { it.isNotBlank() } }
        if (real.isEmpty()) return false
        fun ok(r: List<String>): Boolean {
            // A name is written in letters: not blank, not a date, not an employee number.
            if (names.any { i -> r.getOrNull(i).let { it.isNullOrBlank() || parseDate(it, today) != null || it.none { ch -> ch.isLetter() } } }) return false
            if (dates.none { i -> r.getOrNull(i)?.let { parseDate(it, today) } != null }) return false
            // For a layout nobody has confirmed, the hire date must be where that layout puts it.
            if (strict && cols[Col.START]?.let { i -> r.getOrNull(i)?.let { parseDate(it, today) } } == null) return false
            // A date where a text column should be means the columns are in some other order.
            if (listOfNotNull(cols[Col.DEPARTMENT], cols[Col.MANAGER]).any { i -> r.getOrNull(i)?.let { parseDate(it, today) } != null }) return false
            return true
        }
        if (real.count { ok(it) } < real.size * 0.7) return false
        if (strict) {
            val last = cols[Col.LAST]; val first = cols[Col.FIRST]
            if (last == null || first == null) return false
            // Only a first column that is nearly all two-word entries ("Dana Okafor") is taken as full
            // names, and so as some other list. Surnames like "De La Cruz" are common enough that a
            // sheet with a good share of them must still be read as the payroll sheet.
            if (real.count { r -> r.getOrNull(last)?.trim()?.contains(' ') == false } < real.size * 0.25) return false
        }
        return true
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

    private enum class Col { NAME, FIRST, LAST, DEPARTMENT, MANAGER, MANAGER_EMAIL, START, REHIRE, TERMINATED }

    private fun column(cell: String): Col? {
        val h = cell.lowercase().filter { it.isLetterOrDigit() }
        val aboutManager = listOf("manager", "supervisor", "mgr", "leader", "reportsto", "director").any { it in h }
        return when {
            h.isEmpty() -> null
            "mail" in h -> if (aboutManager) Col.MANAGER_EMAIL else null
            aboutManager -> Col.MANAGER
            // "Name - First", "First Name", "Name - Last", "Last Name".
            h in setOf("first", "firstname", "namefirst", "fname", "givenname", "preferredname") -> Col.FIRST
            h in setOf("last", "lastname", "namelast", "lname", "surname", "familyname") -> Col.LAST
            // Before the hire-date test: "Termination Date" and "New Hire Date" are dates of their own kind.
            listOf("terminat", "termdate", "separat", "lastday", "enddate").any { it in h } || h == "term" -> Col.TERMINATED
            listOf("newhiredate", "rehire", "newstart", "returndate").any { it in h } -> Col.REHIRE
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
        val hired = parseDate(at(Col.START), today)
        val rehired = parseDate(at(Col.REHIRE), today)
        // With no date column named at all, the first date in the row is the start date.
        val start = rehired ?: hired
            ?: (if (Col.START !in cols && Col.REHIRE !in cols) cells.firstNotNullOfOrNull { parseDate(it, today) } else null)
            ?: return null
        val name = at(Col.NAME).ifBlank { listOf(at(Col.FIRST), at(Col.LAST)).filter { it.isNotBlank() }.joinToString(" ") }
        // A termination before the date they (re)started was the end of an earlier stint.
        val terminated = parseDate(at(Col.TERMINATED), today)?.takeIf { !it.isBefore(start) }
        return ParsedHire(
            personName(name), at(Col.DEPARTMENT), personName(at(Col.MANAGER)), at(Col.MANAGER_EMAIL), start,
            // A New Hire Date that only repeats the Hire Date is not a return.
            rehire = rehired != null && rehired != hired,
            originalHire = hired.takeIf { rehired != null && it != rehired },
            terminated = terminated,
        )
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
