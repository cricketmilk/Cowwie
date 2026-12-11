package com.professionalgoat.checkins

import com.professionalgoat.checkins.XlsxWorkbook.Style
import kotlin.math.ceil
import kotlin.math.max

/**
 * The check-in forms that ride at the end of every tracker workbook, one
 * printable tab per check-in, so the form always travels with the sheet.
 *
 * The wording here is the default. On the work computer the portal keeps its
 * wording in the workbook's Form text tab, where it can be edited in Excel;
 * this file mirrors the portal's defaults — keep the two in step
 * (wordpress/goat-drop/checkins.html, DEFAULT_FORMS).
 */
object CheckInForms {

    /** Where the job descriptions live on the shared drive, stated on every 90-day evaluation instruction. */
    const val JD_PATH = "PUBLIC DRIVE > HUMAN RESOURCES > JOB DESCRIPTIONS > [CHOOSE DEPT] > [CHOOSE JOB]"

    /** The 90-day evaluation instruction, path included. */
    const val EVAL =
        "For the 90-day evaluation, use the employee's job description as the evaluation form, " +
            "found on the shared drive at $JD_PATH."

    /** One line of a form: kind is title, note, heading, text, bullet, field, question, box or signature. */
    data class Line(val form: String, val kind: String, val text: String)

    val FORMS = listOf("30-day", "60-day", "90-day", "6-month", "1-year")

    private fun front(form: String, note: String): List<Line> = buildList {
        add(Line(form, "title", title(form)))
        add(Line(form, "note", note))
        listOf("Employee name", "Department / unit", "Supervisor", "Date").forEach { add(Line(form, "field", it)) }
    }

    private fun back(form: String): List<Line> = listOf(
        Line(form, "box", "Follow-ups agreed (what, who, by when)"),
        Line(form, "signature", "Employee signature"),
        Line(form, "signature", "Supervisor signature"),
    )

    private fun title(form: String) = when (form) {
        "30-day" -> "30-Day Check-In"
        "60-day" -> "60-Day Check-In"
        "90-day" -> "90-Day Check-In"
        "6-month" -> "6-Month Check-In"
        else -> "1-Year Check-In"
    }

    val DEFAULT: List<Line> = buildList {
        var f = "30-day"
        addAll(front(f, "Complete this with your team member around their 30th day and return it to HR. The conversation matters more than the paperwork — use the questions as a guide."))
        add(Line(f, "heading", "Settling in"))
        add(Line(f, "question", "How has your first month been? What stands out so far?"))
        add(Line(f, "question", "Is the job what you expected? If not, where does it differ?"))
        add(Line(f, "question", "How is training going? Is anything unclear or still needed?"))
        add(Line(f, "question", "Do you have the equipment, access and supplies you need?"))
        add(Line(f, "question", "How is the team? Do you know who to go to with questions?"))
        add(Line(f, "box", "Anything else on your mind (schedule, workload, concerns)"))
        add(Line(f, "heading", "For the supervisor"))
        add(Line(f, "question", "Wins to recognize, and anything to address early"))
        addAll(back(f))

        f = "60-day"
        addAll(front(f, "Complete this with your team member around their 60th day and return it to HR."))
        add(Line(f, "heading", "Finding a rhythm"))
        add(Line(f, "question", "What is going well? What has gotten easier since your 30-day?"))
        add(Line(f, "question", "Where do you still feel unsure, and what would help?"))
        add(Line(f, "question", "How are the workload and schedule working for you?"))
        add(Line(f, "question", "How are things with the team and the departments you work with?"))
        add(Line(f, "question", "Would more training or shadowing help in the next month?"))
        add(Line(f, "box", "Anything else to discuss"))
        add(Line(f, "heading", "For the supervisor"))
        add(Line(f, "question", "Progress against expectations, and anything to course-correct before the 90-day"))
        addAll(back(f))

        f = "90-day"
        addAll(front(f, "Complete this with your team member around their 90th day, together with the 90-day evaluation, and return both to HR."))
        add(Line(f, "heading", "Looking back"))
        add(Line(f, "question", "How do the first three months feel overall?"))
        add(Line(f, "question", "What do you enjoy most about the job? What is hardest?"))
        add(Line(f, "question", "Is there anything you need to be fully effective in your role?"))
        add(Line(f, "heading", "Looking ahead"))
        add(Line(f, "question", "What would you like to learn or work toward in the next six months?"))
        add(Line(f, "question", "What should we keep doing, and what should we change?"))
        add(Line(f, "box", "Anything else to discuss"))
        add(Line(f, "heading", "For the supervisor"))
        add(Line(f, "question", "Strengths observed, and areas to develop"))
        addAll(back(f))

        f = "6-month"
        addAll(front(f, "Complete this with your team member around their sixth month and return it to HR."))
        add(Line(f, "heading", "The half-year mark"))
        add(Line(f, "question", "How has the role developed since your 90-day? What has changed?"))
        add(Line(f, "question", "What accomplishment are you most proud of so far?"))
        add(Line(f, "question", "Is anything getting in the way of doing your best work?"))
        add(Line(f, "question", "How supported do you feel by your supervisor and team?"))
        add(Line(f, "question", "Is there cross-training or growth we should plan for?"))
        add(Line(f, "box", "Anything else to discuss"))
        add(Line(f, "heading", "For the supervisor"))
        add(Line(f, "question", "How the first half year has gone, in a few lines"))
        addAll(back(f))

        f = "1-year"
        addAll(front(f, "Complete this with your team member around their first anniversary and return it to HR."))
        add(Line(f, "heading", "The first year"))
        add(Line(f, "question", "Looking back on the year, how do you feel about joining us?"))
        add(Line(f, "question", "What went well this year? What was hardest?"))
        add(Line(f, "question", "What are your goals for year two?"))
        add(Line(f, "question", "What would make you want to stay and grow here?"))
        add(Line(f, "question", "Is there anything leadership should hear?"))
        add(Line(f, "box", "Anything else to discuss"))
        add(Line(f, "heading", "For the supervisor"))
        add(Line(f, "question", "A year in: how it has gone, and what is next for them"))
        addAll(back(f))
    }

    private const val NAVY = "1F3A5F"
    private const val MUTED = "6B7280"
    private const val WIDTH = 96

    /** Adds the five form tabs to a workbook, named "30-day form" and so on. */
    fun sheets(book: XlsxWorkbook, lines: List<Line> = DEFAULT) {
        FORMS.forEach { form ->
            if (lines.any { it.form == form }) sheet(book.sheet("$form form"), form, lines)
        }
    }

    private fun rowsFor(text: String, per: Int) = max(1.0, ceil(text.length / per.toDouble()))

    private fun sheet(s: XlsxWorkbook.Sheet, form: String, lines: List<Line>) {
        var r = 0
        var n = 0
        fun put(text: String, style: Style, per: Int = WIDTH, atLeast: Double = 0.0) {
            s.text(r, 0, text, style)
            s.height(r, max(atLeast, 15.5 * rowsFor(text, per) + 3))
            r++
        }
        s.width(0, (WIDTH + 4).toDouble())
        lines.filter { it.form == form }.forEach { line ->
            val t = line.text
            when (line.kind) {
                "title" -> { if (r > 0) r++; put(t, Style(bold = true, size = 15, color = NAVY, wrap = true), 60, 24.0) }
                "note" -> put(t, Style(size = 10, color = MUTED, italic = true, wrap = true), 110)
                "heading" -> { r++; put(t, Style(bold = true, color = "FFFFFF", fill = NAVY, wrap = true), WIDTH, 19.0); n = 0 }
                "bullet" -> put("•  $t", Style(wrap = true))
                "field" -> put(t.trimEnd(':', ' ', '_') + ":", Style(bold = true, border = true, wrap = true), WIDTH, 22.0)
                "question" -> {
                    n++
                    put("$n.  " + t.replace(Regex("^\\s*\\d+\\s*[.)]\\s*"), ""), Style(bold = true, wrap = true))
                    s.blank(r, 0, Style(border = true)); s.height(r, 46.0); r++
                }
                "box" -> {
                    put(t, Style(bold = true, fill = "E8EDF3", border = true, wrap = true), WIDTH, 19.0)
                    s.blank(r, 0, Style(border = true)); s.height(r, 62.0); r++
                }
                "signature" -> {
                    r++
                    put(t.trimEnd(':', ' ', '_') + ": ______________________________        Date: ______________", Style(bold = true), WIDTH, 26.0)
                }
                else -> put(t, Style(wrap = true))
            }
        }
        if (form == "90-day") {
            r++
            put(EVAL, Style(bold = true, wrap = true), WIDTH, 34.0)
        }
    }
}
