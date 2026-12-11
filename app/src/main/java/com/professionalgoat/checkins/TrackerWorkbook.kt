package com.professionalgoat.checkins

import com.professionalgoat.checkins.XlsxWorkbook.Style
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Every department's tracker as one Excel workbook: a Summary tab, then a tab
 * per department that a manager can keep and work from. Each check-in has a
 * Due column, coloured by where it stands, and a Received column that shows
 * the date a form came in or is left as an empty box to fill.
 *
 * The workbook is built from the roster as it is at that moment, so whatever
 * has been marked received in the app since the last one was sent shows as
 * received in the next.
 */
object TrackerWorkbook {

    class Built(val bytes: ByteArray, /** The tab for each team, in the order the teams were given. */ val tabs: List<String>)

    private val long = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)
    private val short = DateTimeFormatter.ofPattern("MMM d", Locale.US)

    private const val NAVY = "1F3A5F"
    private const val MUTED = "6B7280"
    private const val GREY = "F3F4F6"

    private val title = Style(bold = true, size = 16, color = NAVY)
    private val sub = Style(size = 10, color = MUTED)
    private val strong = Style(bold = true)
    private val head = Style(bold = true, color = "FFFFFF", fill = NAVY, border = true, align = "center", wrap = true)
    private val headLeft = head.copy(align = "left")
    private val subHead = Style(bold = true, size = 10, color = "374151", fill = "E8EDF3", border = true, align = "center")
    private val cell = Style(border = true)
    private val cellCenter = cell.copy(align = "center")
    private val cellRight = cell.copy(align = "right")
    private val received = Style(color = "166534", fill = "DCFCE7", border = true, align = "center")
    private val pastDue = Style(bold = true, color = "B42318", fill = "FEE4E2", border = true, align = "center")
    private val dueSoon = Style(bold = true, color = "93500B", fill = "FEF0C7", border = true, align = "center")
    private val closed = Style(color = "9CA3AF", fill = GREY, border = true, align = "center")
    private val goneName = Style(italic = true, color = MUTED, fill = GREY, border = true)
    private val rehireTag = Style(bold = true, color = "1D4ED8", border = true)
    private val note = Style(size = 10, color = MUTED, wrap = true)

    private const val FIRST_MILESTONE_COL = 3
    private val lastCol = FIRST_MILESTONE_COL + Milestone.entries.size * 2 - 1

    fun build(teams: List<CheckInReport.Team>, today: LocalDate, sender: Sender = Sender()): Built {
        val book = XlsxWorkbook()
        val summary = book.sheet("Summary")
        val tabs = teams.map { team -> book.sheet(team.heading).also { teamSheet(it, team, today, sender) }.name }
        summarySheet(summary, teams, tabs, today, sender)
        // The check-in forms ride at the end, one printable tab each, so the
        // form always travels with the sheet.
        CheckInForms.sheets(book)
        return Built(book.bytes(), tabs)
    }

    // ------------------------------------------------------------ one department

    private fun teamSheet(s: XlsxWorkbook.Sheet, team: CheckInReport.Team, today: LocalDate, sender: Sender) {
        val tally = Tally.of(team.hires, today)
        s.width(0, 28.0); s.width(1, 22.0); s.width(2, 14.0)
        for (c in FIRST_MILESTONE_COL..lastCol) s.width(c, 13.5)

        s.text(0, 0, "New Hire Check-in Tracker: ${team.heading}", title); s.merge(0, 0, 0, lastCol); s.height(0, 26.0)
        s.text(1, 0, listOf(
            "As of ${today.format(long)}",
            team.contact.takeIf { it.isNotBlank() },
            sender.organization.ifBlank { null },
            sender.name.takeIf { it.isNotBlank() }?.let { "Prepared by $it" },
        ).filterNotNull().joinToString("   ·   "), sub)
        s.merge(1, 0, 1, lastCol)
        s.text(2, 0, listOfNotNull(
            "${tally.active} new ${if (tally.active == 1) "hire" else "hires"}",
            "${tally.overdue} past due",
            "${tally.dueSoon} due in the next 14 days",
            "${tally.done} received",
            "${tally.terminated} terminated".takeIf { tally.terminated > 0 },
        ).joinToString("   ·   "), strong)
        s.merge(2, 0, 2, lastCol)

        // Two header rows: what the check-in is, then its two columns.
        val h1 = 4; val h2 = 5
        listOf("Team member", "Status", "Start date").forEachIndexed { c, label ->
            s.text(h1, c, label, if (c == 0) headLeft else head); s.blank(h2, c, head); s.merge(h1, c, h2, c)
        }
        Milestone.entries.forEachIndexed { i, m ->
            val c = FIRST_MILESTONE_COL + i * 2
            s.text(h1, c, columnLabel(m), head); s.blank(h1, c + 1, head); s.merge(h1, c, h1, c + 1)
            s.text(h2, c, "Due", subHead); s.text(h2, c + 1, "Received", subHead)
        }
        s.height(h1, 20.0)

        var r = h2 + 1
        val ordered = team.hires.sortedWith(compareBy({ it.isTerminated }, { it.startEpochDay }, { it.name.lowercase() }))
        for (h in ordered) {
            s.text(r, 0, h.name, if (h.isTerminated) goneName else cell.copy(bold = true))
            val status = listOfNotNull(
                "Rehire".takeIf { h.rehire },
                h.terminatedOn?.let { "Terminated ${it.format(short)}" },
            ).joinToString(", ")
            s.text(r, 1, status, when { h.isTerminated -> goneName.copy(italic = false, bold = true); h.rehire -> rehireTag; else -> cell })
            s.date(r, 2, h.start, if (h.isTerminated) closed else cellCenter)
            Milestone.entries.forEachIndexed { i, m ->
                val c = FIRST_MILESTONE_COL + i * 2
                when (h.status(m, today)) {
                    Status.DONE -> { s.date(r, c, h.due(m), received); s.date(r, c + 1, h.doneOn(m)!!, received) }
                    Status.OVERDUE -> { s.date(r, c, h.due(m), pastDue); s.blank(r, c + 1, cellCenter) }
                    Status.DUE_SOON -> { s.date(r, c, h.due(m), dueSoon); s.blank(r, c + 1, cellCenter) }
                    Status.UPCOMING -> { s.date(r, c, h.due(m), cellCenter); s.blank(r, c + 1, cellCenter) }
                    Status.CLOSED -> { s.text(r, c, "n/a", closed); s.text(r, c + 1, "n/a", closed) }
                }
            }
            s.height(r, 19.0)
            r++
        }
        if (ordered.isEmpty()) { s.text(r, 0, "No new hires in this department.", sub); r++ }

        r++
        s.text(r, 0, "Key", strong)
        s.text(r, 1, "Received", received); s.text(r, 2, "Past due", pastDue)
        s.text(r, 3, "Due soon", dueSoon); s.text(r, 4, "Terminated", closed)
        r += 2
        s.text(r, 0, "How to use this: complete each check-in with your team member by its Due date and return the form to HR. " +
            "An empty Received box is still owed; write the date in it as you go to keep your own record. " +
            "The check-in forms are on the tabs at the end of this workbook. " +
            "The 90-day evaluation is due with the 90-day check-in; use the employee's job description as the evaluation form, " +
            "found at ${CheckInForms.JD_PATH}. For a rehire, dates count from the rehire date. " +
            "Each new copy of this workbook shows everything HR has received so far.", note)
        s.merge(r, 0, r, lastCol); s.height(r, 60.0)
        r += 1
        s.text(r, 0, "Confidential: personnel information.", sub); s.merge(r, 0, r, lastCol)

        s.freeze(h2 + 1, 1)
        s.printLandscape(h1..h2)
    }

    private fun columnLabel(m: Milestone) = when (m) {
        Milestone.D30 -> "30-day check-in"
        Milestone.D60 -> "60-day check-in"
        Milestone.D90 -> "90-day check-in"
        Milestone.EVAL90 -> "90-day evaluation"
        Milestone.M6 -> "6-month check-in"
        Milestone.Y1 -> "1-year check-in"
    }

    // ------------------------------------------------------------------ summary

    private fun summarySheet(s: XlsxWorkbook.Sheet, teams: List<CheckInReport.Team>, tabs: List<String>, today: LocalDate, sender: Sender) {
        val widths = listOf(30.0, 46.0, 12.0, 12.0, 12.0, 16.0, 13.0, 13.0)
        widths.forEachIndexed { c, w -> s.width(c, w) }
        val last = widths.size - 1
        s.text(0, 0, "New Hire Check-in Trackers", title); s.merge(0, 0, 0, last); s.height(0, 26.0)
        s.text(1, 0, listOfNotNull(
            "As of ${today.format(long)}", sender.organization.ifBlank { null }, sender.name.takeIf { it.isNotBlank() }?.let { "Prepared by $it" },
        ).joinToString("   ·   "), sub)
        s.merge(1, 0, 1, last)
        s.text(2, 0, "One tab per department follows. Each tab is that department's own list.", sub); s.merge(2, 0, 2, last)

        val h = 4
        listOf("Department (tab)", "Goes to", "New hires", "Received", "Past due", "Due in 14 days", "Terminated", "Completion")
            .forEachIndexed { c, label -> s.text(h, c, label, if (c < 2) headLeft else head) }
        s.height(h, 20.0)

        var r = h + 1
        val all = teams.flatMap { it.hires }
        fun line(row: Int, name: String, goesTo: String, t: Tally, bold: Boolean) {
            val base = if (bold) cell.copy(bold = true, fill = "E8EDF3") else cell
            val num = base.copy(align = "right")
            s.text(row, 0, name, base.copy(bold = true)); s.text(row, 1, goesTo, base)
            s.number(row, 2, t.active, num); s.number(row, 3, t.done, num)
            if (t.overdue > 0) s.number(row, 4, t.overdue, pastDue.copy(align = "right")) else s.number(row, 4, 0, num)
            if (t.dueSoon > 0) s.number(row, 5, t.dueSoon, dueSoon.copy(align = "right")) else s.number(row, 5, 0, num)
            s.number(row, 6, t.terminated, num)
            val pct = t.completionPercent
            if (pct == null) s.text(row, 7, "nothing due yet", base.copy(color = MUTED, align = "right"))
            else s.number(row, 7, pct / 100.0, num.copy(format = "0%"))
        }
        teams.forEachIndexed { i, team ->
            line(r, tabs[i], listOf(team.contact, team.email).filter { it.isNotBlank() }.joinToString("  ·  "), Tally.of(team.hires, today), false)
            r++
        }
        line(r, "All departments", "", Tally.of(all, today), true)
        r += 2
        s.text(r, 0, "Completion is what has been received out of everything that has reached its due date. " +
            "Nothing is counted as due for an employee who has been terminated.", note)
        s.merge(r, 0, r, last); s.height(r, 32.0)
        s.freeze(h + 1, 1)
        s.printLandscape(h..h)
    }
}
