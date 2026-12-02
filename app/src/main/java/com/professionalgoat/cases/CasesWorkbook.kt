package com.professionalgoat.cases

import com.professionalgoat.checkins.Sender
import com.professionalgoat.checkins.XlsxWorkbook
import com.professionalgoat.checkins.XlsxWorkbook.Style
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The cases as an Excel workbook: a Loss Prevention tab and an LOA tab, the
 * way the monthly report carries them. Open cases first, then those closed
 * since [closedSince]. People appear under their placeholders; real names are
 * put in afterwards, on the work computer, by the site's "fill in names" page.
 */
object CasesWorkbook {

    const val LOSS_TAB = "Loss Prevention"
    const val LOA_TAB = "LOA"

    private val long = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)

    private const val NAVY = "1F3A5F"
    private const val MUTED = "6B7280"
    private val title = Style(bold = true, size = 16, color = NAVY)
    private val sub = Style(size = 10, color = MUTED)
    private val head = Style(bold = true, color = "FFFFFF", fill = NAVY, border = true, align = "center", wrap = true)
    private val headLeft = head.copy(align = "left")
    private val cell = Style(border = true, wrap = true)
    private val center = cell.copy(align = "center")
    private val name = cell.copy(bold = true)
    private val shut = Style(color = "166534", fill = "DCFCE7", border = true, align = "center")
    private val light = Style(bold = true, color = "93500B", fill = "FEF0C7", border = true, align = "center")
    private val off = Style(bold = true, color = "B42318", fill = "FEE4E2", border = true, align = "center")
    private val late = Style(bold = true, color = "B42318", border = true, align = "center")

    fun build(cases: List<Case>, today: LocalDate, sender: Sender = Sender(), closedSince: LocalDate = today.minusDays(45)): ByteArray {
        val book = XlsxWorkbook()
        fun shown(kind: Kind) = cases.filter { it.kind == kind && (it.isOpen || !it.closed!!.isBefore(closedSince)) }
            .sortedWith(compareBy({ !it.isOpen }, { it.startEpochDay }, { it.person.lowercase() }))
        injuries(book.sheet(LOSS_TAB), shown(Kind.INJURY), today, sender)
        leaves(book.sheet(LOA_TAB), shown(Kind.LEAVE), today, sender)
        return book.bytes()
    }

    private fun yesNo(b: Boolean?) = when (b) { true -> "Yes"; false -> "No"; null -> "" }

    private fun top(s: XlsxWorkbook.Sheet, heading: String, counts: String, today: LocalDate, sender: Sender, labels: List<String>, widths: List<Double>): Int {
        widths.forEachIndexed { c, w -> s.width(c, w) }
        val last = labels.size - 1
        s.text(0, 0, heading, title); s.merge(0, 0, 0, last); s.height(0, 26.0)
        s.text(1, 0, listOfNotNull(
            "As of ${today.format(long)}", counts, sender.organization.ifBlank { null }, sender.name.takeIf { it.isNotBlank() }?.let { "Prepared by $it" },
        ).joinToString("   ·   "), sub)
        s.merge(1, 0, 1, last)
        labels.forEachIndexed { c, label -> s.text(3, c, label, if (c == 0) headLeft else head) }
        s.height(3, 32.0)
        s.freeze(4, 1)
        s.printLandscape(3..3)
        return 4
    }

    private fun injuries(s: XlsxWorkbook.Sheet, cases: List<Case>, today: LocalDate, sender: Sender) {
        val labels = listOf(
            "Employee", "Unit", "Date of incident", "What happened", "Medical treatment sought", "Lost time", "Work release",
            "Restrictions", "Temporary assignment", "Next doctor visit", "Date cleared", "Status",
        )
        val open = cases.count { it.isOpen }
        var r = top(s, "Loss Prevention", "$open open · ${cases.size - open} cleared", today, sender, labels,
            listOf(22.0, 14.0, 13.0, 34.0, 13.0, 12.0, 13.0, 30.0, 26.0, 13.0, 13.0, 13.0))
        for (c in cases) {
            s.text(r, 0, c.person, name); s.text(r, 1, c.unit, cell); s.date(r, 2, c.start, center); s.text(r, 3, c.what, cell)
            s.text(r, 4, yesNo(c.treatment), center)
            s.text(r, 5, when { c.lostTime == true && c.lostDays != null -> "Yes (${c.lostDays} ${if (c.lostDays == 1) "day" else "days"})"; else -> yesNo(c.lostTime) }, center)
            s.text(r, 6, c.duty?.label.orEmpty(), when (c.duty) { Duty.LIGHT -> light; Duty.OFF -> off; else -> center })
            s.text(r, 7, c.restrictions, cell); s.text(r, 8, c.assignment, cell)
            val visit = c.nextVisit
            if (visit != null && c.isOpen) s.date(r, 9, visit, if (visit.isBefore(today)) late else center) else s.blank(r, 9, center)
            c.closed?.let { s.date(r, 10, it, shut) } ?: s.blank(r, 10, center)
            s.text(r, 11, c.status(today), if (c.isOpen) center else shut)
            r++
        }
        if (cases.isEmpty()) { s.text(r, 0, "No open cases.", sub); r++ }
        s.text(r + 1, 0, "Confidential: employee injury information.", sub); s.merge(r + 1, 0, r + 1, labels.size - 1)
    }

    private fun leaves(s: XlsxWorkbook.Sheet, cases: List<Case>, today: LocalDate, sender: Sender) {
        val labels = listOf("Employee", "Department", "Leave type", "Start", "Expected return", "Actual return", "Continuous or intermittent", "Status", "Notes")
        val open = cases.count { it.isOpen }
        var r = top(s, "Leaves of Absence", "$open open · ${cases.size - open} returned", today, sender, labels,
            listOf(22.0, 16.0, 18.0, 13.0, 13.0, 13.0, 15.0, 13.0, 44.0))
        for (c in cases) {
            s.text(r, 0, c.person, name); s.text(r, 1, c.unit, cell); s.text(r, 2, c.what, cell); s.date(r, 3, c.start, center)
            val back = c.expectedReturn
            if (back != null) s.date(r, 4, back, if (c.isOpen && back.isBefore(today)) late else center) else s.blank(r, 4, center)
            c.closed?.let { s.date(r, 5, it, shut) } ?: s.blank(r, 5, center)
            s.text(r, 6, when (c.intermittent) { true -> "Intermittent"; false -> "Continuous"; null -> "" }, center)
            s.text(r, 7, c.status(today), if (c.isOpen) center else shut)
            // The latest thing said about it, as the note.
            s.text(r, 8, c.timeline.lastOrNull()?.text.orEmpty(), cell)
            r++
        }
        if (cases.isEmpty()) { s.text(r, 0, "No leaves.", sub); r++ }
        s.text(r + 1, 0, "Confidential: employee leave information.", sub); s.merge(r + 1, 0, r + 1, labels.size - 1)
    }
}
