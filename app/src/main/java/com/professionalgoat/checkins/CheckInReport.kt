package com.professionalgoat.checkins

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Who is sending: goes under emails and on report headers. Both may be blank. */
data class Sender(val name: String = "", val organization: String = "")

data class EmailDraft(val to: String, val subject: String, val body: String)

/**
 * Everything that leaves the phone about check-ins: the tracker a manager
 * gets, the email that carries it, and the report leadership asks for. Pure
 * text in, HTML and plain text out, so all of it is unit-tested.
 */
object CheckInReport {

    private val short = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val long = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US)
    private val medium = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    /** Leadership's "coming due" window. */
    const val LOOKAHEAD_DAYS = 30L

    // ------------------------------------------------------------- the email

    /**
     * The right email for where this manager's team stands: a nudge when
     * something is overdue, a heads-up when something is coming due, a short
     * thank-you when everything is in.
     */
    fun managerEmail(
        manager: String, hires: List<Hire>, today: LocalDate, sender: Sender = Sender(), to: String? = null,
        /** What the message says is attached: the PDF "tracker", or the Excel "workbook". */
        attachment: String = "tracker",
    ): EmailDraft {
        // In the lists a rehire is marked, so "new hire" is not read as "first time here".
        fun who(h: Hire) = if (h.rehire) "${h.name} (rehire)" else h.name
        val overdue = CheckIns.overdue(hires, today)
        val soon = CheckIns.comingDue(hires, today, DUE_SOON_DAYS)
        val first = firstName(manager)
        val b = StringBuilder()
        b.append(if (first.isBlank()) "Hello,\n\n" else "Hi $first,\n\n")

        val subject: String
        when {
            overdue.isNotEmpty() -> {
                subject = "Action needed: ${plural(overdue.size, "new hire check-in")} past due"
                b.append("A quick reminder that the following new hire ${if (overdue.size == 1) "check-in is" else "check-ins are"} past due. ")
                b.append("Please complete and return ${if (overdue.size == 1) "it" else "them"} to HR as soon as you can:\n\n")
                overdue.forEach { b.append("  • ${who(it.hire)}: ${it.milestone.label}, was due ${it.due.format(short)} (${plural(it.daysOverdue(today).toInt(), "day")} ago)\n") }
                if (soon.isNotEmpty()) {
                    b.append("\nAlso coming due in the next two weeks:\n\n")
                    soon.forEach { b.append("  • ${who(it.hire)}: ${it.milestone.label}, due ${it.due.format(short)}\n") }
                }
            }
            soon.isNotEmpty() -> {
                subject = "Upcoming: ${plural(soon.size, "new hire check-in")} due soon"
                b.append("A heads-up that the following new hire ${if (soon.size == 1) "check-in is" else "check-ins are"} coming due in the next two weeks:\n\n")
                soon.forEach { b.append("  • ${who(it.hire)}: ${it.milestone.label}, due ${it.due.format(short)}\n") }
                b.append("\nPlease return ${if (soon.size == 1) "it" else "each one"} to HR once it is complete.\n")
            }
            else -> {
                subject = "New hire check-ins: your team is current"
                b.append("Thank you: every new hire check-in due for your team so far has been received. Nothing is needed from you right now.\n")
                CheckIns.comingDue(hires, today, 366).firstOrNull()?.let {
                    b.append("\nThe next one is ${it.hire.name}'s ${it.milestone.label}, due ${it.due.format(short)}.\n")
                }
            }
        }
        val left = hires.filter { it.isTerminated }.sortedBy { it.name.lowercase() }
        if (left.isNotEmpty()) {
            b.append("\nNo longer with us, so nothing further is needed for ${if (left.size == 1) "this person" else "these"}:\n\n")
            left.forEach { b.append("  • ${it.name}: terminated ${it.terminatedOn!!.format(short)}\n") }
        }
        if (attachment == "workbook") {
            b.append("\nThe attached workbook lists every check-in for your new ${if (hires.size == 1) "hire" else "hires"} with its due date, and shows what HR has received so far. An empty Received box is still owed; you can fill them in as you go to keep your own record. The check-in forms are on the tabs at the end of the workbook — print the one you need.\n")
        } else {
            b.append("\nThe attached tracker shows every milestone for your new ${if (hires.size == 1) "hire" else "hires"}, so you can see what is ahead.\n")
        }
        if ((overdue + soon).any { it.milestone == Milestone.EVAL90 }) {
            b.append("\n${CheckInForms.EVAL}\n")
        }
        b.append("\nThank you,\n")
        b.append(listOf(sender.name, sender.organization).filter { it.isNotBlank() }.joinToString("\n").ifBlank { "Human Resources" })
        b.append("\n")
        return EmailDraft(to ?: hires.firstOrNull { it.managerEmail.isNotBlank() }?.managerEmail.orEmpty(), subject, b.toString())
    }

    /** The line that heads a draft on its way through the work inbox. Deleted before forwarding. */
    const val FORWARD_PREFIX = "FORWARD TO: "

    /**
     * The same email, routed the way it really travels: drafted to your own
     * work address, then forwarded from there to whoever it is for. The first
     * line says who that is. A forward quotes the original's From/To header
     * block directly above it, and that block carries the personal address
     * the draft was sent from, so the line asks for itself and everything
     * above it to be deleted: one selection, and the manager sees neither.
     * The subject is already the one the recipient should see.
     */
    fun viaWorkInbox(draft: EmailDraft, recipientName: String, workEmail: String): EmailDraft {
        val who = when {
            recipientName.isBlank() || recipientName.startsWith("No manager") -> draft.to
            draft.to.isBlank() -> recipientName
            else -> "$recipientName <${draft.to}>"
        }.ifBlank { "(recipient)" }
        return EmailDraft(workEmail, draft.subject, "$FORWARD_PREFIX$who  (delete this line and everything above it before sending)\n\n${draft.body}")
    }

    /** The cover note for the leadership report, on its way through the work inbox. */
    fun leadershipEmail(hires: List<Hire>, today: LocalDate, sender: Sender, workEmail: String): EmailDraft {
        val tally = Tally.of(hires, today)
        val byDept = CheckIns.group(hires, byManager = false).map { it.first to Tally.of(it.second, today) }
        val body = "Hello,\n\nAttached is the new hire check-in and evaluation report as of ${today.format(long)}.\n\n" +
            summaryLine(hires, tally, byDept, today) + "\n\nThank you,\n" +
            listOf(sender.name, sender.organization).filter { it.isNotBlank() }.joinToString("\n").ifBlank { "Human Resources" } + "\n"
        return viaWorkInbox(EmailDraft("", "New hire check-in report: ${today.format(medium)}", body), "", workEmail)
    }

    /**
     * One list and who it goes to. [heading] is what the hires are grouped
     * under (a department, or a manager); [contact] is the person's name when
     * that is known, [email] their address.
     */
    data class Team(val heading: String, val contact: String, val email: String, val hires: List<Hire>) {
        /** How the recipient is named on a forward line: the person if known, else the group. */
        val recipient: String get() = contact.ifBlank { heading }
    }

    /** The email for one team, on its way through the work inbox. */
    fun teamEmail(team: Team, today: LocalDate, sender: Sender, workEmail: String): EmailDraft =
        viaWorkInbox(managerEmail(team.contact, team.hires, today, sender, to = team.email), team.recipient, workEmail)

    /** The tracker for one team. Headed by the person when known, and always by what the list is of. */
    fun teamHtml(team: Team, today: LocalDate, sender: Sender): String = managerHtml(team.recipient, team.hires, today, sender)

    /**
     * The cover email for the bulk send: one workbook attached, a tab per
     * department, on its way through the work inbox. Each block below it is
     * that department's own message, ready to copy into a new email at work.
     * [tabs] are the workbook's tab names in the same order as [teams].
     */
    fun batchEmail(teams: List<Team>, workbookName: String, tabs: List<String>, today: LocalDate, sender: Sender, workEmail: String): EmailDraft {
        val b = StringBuilder()
        b.append("Attached: $workbookName, with a Summary tab and one tab for each of ${plural(teams.size, "department")}. ")
        b.append("It shows everything received as of ${today.format(medium)}.\n\n")
        b.append("To send a department its own list: in Excel, right-click that tab, choose Move or Copy, pick (new book) and tick Create a copy, then save it and attach it to the message below.\n")
        teams.forEachIndexed { i, team ->
            val d = managerEmail(team.contact, team.hires, today, sender, to = team.email, attachment = "workbook")
            b.append("\n━━━━━━━━━━ ${i + 1} of ${teams.size} ━━━━━━━━━━\n")
            b.append("To: ${if (d.to.isBlank()) team.recipient else "${team.recipient} <${d.to}>"}\n")
            b.append("Subject: ${d.subject}\n")
            b.append("Tab: ${tabs.getOrElse(i) { team.heading }}\n\n")
            b.append(d.body)
        }
        return EmailDraft(workEmail, "New hire check-in trackers to send: ${today.format(medium)} (${plural(teams.size, "department")})", b.toString())
    }

    /** "Okafor, Dana" and "Dr. Dana Okafor" are both Dana. */
    internal fun firstName(manager: String): String {
        val n = HireImport.personName(manager).trim()
        val parts = n.split(' ').filter { it.isNotBlank() }
        val titles = setOf("dr", "dr.", "mr", "mr.", "mrs", "mrs.", "ms", "ms.", "mx", "mx.")
        return parts.firstOrNull { it.lowercase() !in titles }.orEmpty().takeIf { manager.isNotBlank() && !manager.startsWith("No manager") }.orEmpty()
    }

    private fun plural(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"

    // ---------------------------------------------------- the manager's page

    fun managerHtml(manager: String, hires: List<Hire>, today: LocalDate, sender: Sender = Sender()): String {
        val tally = Tally.of(hires, today)
        // Those still employed first, in start order; those who have left after them, greyed.
        val rows = hires.sortedWith(compareBy({ it.isTerminated }, { it.startEpochDay }, { it.name.lowercase() })).joinToString("") { h ->
            val dept = if (hires.map { it.department }.distinct().size > 1 && h.department.isNotBlank()) "<small>${esc(h.department)}</small>" else ""
            "<tr${if (h.isTerminated) " class=\"left\"" else ""}><th scope=\"row\">${esc(h.name)}${tags(h)}$dept</th>" +
                "<td class=\"num\">${h.start.format(medium)}${h.firstHire?.let { "<small>first hired ${it.format(medium)}</small>" }.orEmpty()}</td>" +
                Milestone.entries.joinToString("") { cell(h, it, today) } + "</tr>"
        }
        val depts = hires.map { it.department }.filter { it.isNotBlank() }.distinct()
        val sub = listOfNotNull(
            depts.singleOrNull()?.takeIf { !it.equals(manager, ignoreCase = true) },
            plural(tally.active, "new hire"),
            "${tally.terminated} terminated".takeIf { tally.terminated > 0 },
        ).joinToString(" · ")
        return page(
            title = "New Hire Check-in Tracker",
            eyebrow = sender.organization.ifBlank { "Human Resources" },
            heading = "New Hire Check-in Tracker",
            sub = "${esc(manager)} · ${esc(sub)}",
            today = today,
            sender = sender,
            body = """
<section class="tiles">
  ${tile(tally.overdue.toString(), "Past due", if (tally.overdue > 0) "bad" else "")}
  ${tile(tally.dueSoon.toString(), "Due in the next 14 days", if (tally.dueSoon > 0) "warn" else "")}
  ${tile(tally.done.toString(), "Received", "")}
</section>
<section>
  <h2>Your new hires</h2>
  <div class="scroll"><table class="grid">
    <thead><tr><th>Team member</th><th>Start date</th>${Milestone.entries.joinToString("") { "<th>${esc(headerLabel(it))}</th>" }}</tr></thead>
    <tbody>$rows</tbody>
  </table></div>
  <p class="legend"><span class="pill done">Received</span><span class="pill bad">Past due</span><span class="pill warn">Due soon</span><span class="muted">A plain date is the upcoming due date.</span>${if (hires.any { it.rehire }) "<span class=\"tag re\">Rehire</span><span class=\"muted\">Dates count from the rehire date.</span>" else ""}${if (tally.terminated > 0) "<span class=\"tag gone\">Terminated</span><span class=\"muted\">Nothing further is needed.</span>" else ""}</p>
</section>
<section class="note">
  <h2>What to do</h2>
  <p>Complete each check-in with your team member by its due date and return the form to HR. The forms are on the tabs at the end of the attached workbook. The 90-day evaluation is due at the same time as the 90-day check-in: use the employee's job description as the evaluation form, found at ${CheckInForms.JD_PATH}.</p>
</section>""",
        )
    }

    private fun headerLabel(m: Milestone) = when (m) {
        Milestone.D30 -> "30 day"
        Milestone.D60 -> "60 day"
        Milestone.D90 -> "90 day"
        Milestone.EVAL90 -> "90-day eval"
        Milestone.M6 -> "6 month"
        Milestone.Y1 -> "1 year"
    }

    private fun cell(h: Hire, m: Milestone, today: LocalDate): String {
        val due = h.due(m).format(short)
        return when (h.status(m, today)) {
            Status.DONE -> "<td><span class=\"pill done\">Received</span><small>${h.doneOn(m)!!.format(short)}</small></td>"
            Status.OVERDUE -> "<td><span class=\"pill bad\">Past due</span><small>Due $due</small></td>"
            Status.DUE_SOON -> "<td><span class=\"pill warn\">Due soon</span><small>$due</small></td>"
            Status.UPCOMING -> "<td class=\"muted num\">$due</td>"
            Status.CLOSED -> "<td class=\"muted\">–</td>"
        }
    }

    /** The marks that follow a name: came back, has left. */
    private fun tags(h: Hire): String {
        val re = if (h.rehire) "<span class=\"tag re\">Rehire</span>" else ""
        val gone = h.terminatedOn?.let { "<span class=\"tag gone\">Terminated ${it.format(short)}</span>" }.orEmpty()
        return re + gone
    }

    // ------------------------------------------------- the leadership report

    fun leadershipHtml(hires: List<Hire>, today: LocalDate, sender: Sender = Sender()): String {
        val tally = Tally.of(hires, today)
        val overdue = CheckIns.overdue(hires, today)
        val coming = CheckIns.comingDue(hires, today, LOOKAHEAD_DAYS)

        fun breakdown(title: String, first: String, groups: List<Pair<String, Tally>>, showHires: Boolean) = """
<section>
  <h2>$title</h2>
  <div class="scroll"><table>
    <thead><tr><th>$first</th>${if (showHires) "<th class=\"r\">New hires</th>" else ""}<th class="r">Received</th><th class="r">Past due</th><th class="r">Due soon</th><th class="wide">Completion</th></tr></thead>
    <tbody>${groups.joinToString("") { (name, t) ->
            "<tr><th scope=\"row\">${esc(name)}</th>${if (showHires) "<td class=\"r num\">${t.hires}</td>" else ""}<td class=\"r num\">${t.done}</td>" +
                "<td class=\"r num${if (t.overdue > 0) " badtext" else ""}\">${t.overdue}</td><td class=\"r num\">${t.dueSoon}</td><td class=\"wide\">${meter(t.completionPercent)}</td></tr>"
        }}</tbody>
  </table></div>
</section>"""

        val byDept = CheckIns.group(hires, byManager = false).map { it.first to Tally.of(it.second, today) }
        val byManager = CheckIns.group(hires, byManager = true).map { it.first to Tally.of(it.second, today) }
        val byMilestone = Milestone.entries.map { it.label.replaceFirstChar { c -> c.uppercase() } to Tally.of(hires, today, it) }

        // A sheet with no manager column should not print a column of "No manager listed".
        val managers = hires.any { it.manager.isNotBlank() }
        val mgrOpen = if (managers) "<td>" else "<!--"
        val mgrClose = if (managers) "</td>" else "-->"
        val mgrHead = if (managers) "<th>Manager</th>" else ""
        val left = hires.filter { it.isTerminated }.sortedWith(compareBy({ it.departmentOrNone.lowercase() }, { it.name.lowercase() }))
        val leftRows = left.joinToString("") { h ->
            "<tr><th scope=\"row\">${esc(h.name)}${if (h.rehire) "<span class=\"tag re\">Rehire</span>" else ""}</th><td>${esc(h.departmentOrNone)}</td>" +
                "<td class=\"num\">${h.start.format(medium)}</td><td class=\"num\">${h.terminatedOn!!.format(medium)}</td>" +
                "<td class=\"r num\">${h.done.size} of ${Milestone.entries.size}</td></tr>"
        }

        val overdueRows = overdue.joinToString("") {
            "<tr><th scope=\"row\">${esc(it.hire.name)}${tags(it.hire)}</th><td>${esc(it.hire.departmentOrNone)}</td>$mgrOpen${esc(it.hire.managerOrNone)}$mgrClose" +
                "<td>${esc(it.milestone.label)}</td><td class=\"num\">${it.due.format(medium)}</td><td class=\"r num badtext\">${it.daysOverdue(today)}</td></tr>"
        }
        val comingRows = coming.joinToString("") {
            "<tr><th scope=\"row\">${esc(it.hire.name)}${tags(it.hire)}</th><td>${esc(it.hire.departmentOrNone)}</td>$mgrOpen${esc(it.hire.managerOrNone)}$mgrClose" +
                "<td>${esc(it.milestone.label)}</td><td class=\"num\">${it.due.format(medium)}</td><td class=\"r num\">${it.daysUntil(today)}</td></tr>"
        }

        return page(
            title = "New Hire Check-in Report",
            eyebrow = sender.organization.ifBlank { "Human Resources" },
            heading = "New Hire Check-in &amp; Evaluation Report",
            sub = "30, 60 and 90-day check-ins, 90-day evaluations, 6-month and 1-year check-ins",
            today = today,
            sender = sender,
            body = """
<section class="tiles four">
  ${tile(tally.active.toString(), if (tally.terminated > 0) "New hires tracked (${tally.terminated} more terminated)" else "New hires tracked", "")}
  ${tile(tally.completionPercent?.let { "$it%" } ?: "–", "Completion of items due to date", "")}
  ${tile(tally.overdue.toString(), "Past due", if (tally.overdue > 0) "bad" else "")}
  ${tile(coming.size.toString(), "Due in the next $LOOKAHEAD_DAYS days", "")}
</section>
<p class="summary">${esc(summaryLine(hires, tally, byDept, today))}</p>
${breakdown("By department", "Department", byDept, true)}
${if (managers) breakdown("By manager", "Manager", byManager, true) else ""}
${breakdown("By milestone", "Milestone", byMilestone, false)}
<section>
  <h2>Past due</h2>
  ${if (overdue.isEmpty()) "<p class=\"empty\">Nothing is past due.</p>" else """<div class="scroll"><table>
    <thead><tr><th>Employee</th><th>Department</th>$mgrHead<th>Item</th><th>Due</th><th class="r">Days past due</th></tr></thead>
    <tbody>$overdueRows</tbody>
  </table></div>"""}
</section>
<section>
  <h2>Due in the next $LOOKAHEAD_DAYS days</h2>
  ${if (coming.isEmpty()) "<p class=\"empty\">Nothing comes due in this window.</p>" else """<div class="scroll"><table>
    <thead><tr><th>Employee</th><th>Department</th>$mgrHead<th>Item</th><th>Due</th><th class="r">Days out</th></tr></thead>
    <tbody>$comingRows</tbody>
  </table></div>"""}
</section>
${if (left.isEmpty()) "" else """<section>
  <h2>Terminated during tracking</h2>
  <div class="scroll"><table>
    <thead><tr><th>Employee</th><th>Department</th><th>Start date</th><th>Terminated</th><th class="r">Received before leaving</th></tr></thead>
    <tbody>$leftRows</tbody>
  </table></div>
</section>"""}
<p class="method">Completion is the share of items received out of all items that have reached their due date (items received early count as received). Past due means not received by the due date. Nothing is counted as due or past due for an employee who has been terminated. For a rehire, dates count from the rehire date. Check-ins fall 30, 60 and 90 days, 6 months and 1 year after the start date; the 90-day evaluation falls with the 90-day check-in.</p>""",
        )
    }

    /** The one sentence a reader takes away. */
    internal fun summaryLine(hires: List<Hire>, tally: Tally, byDept: List<Pair<String, Tally>>, today: LocalDate): String {
        if (hires.isEmpty()) return "No new hires are being tracked."
        val pct = tally.completionPercent
        val head = when {
            pct == null -> "No check-ins have come due yet for the ${plural(hires.size, "new hire")} being tracked."
            tally.overdue == 0 -> "All ${plural(tally.done, "item")} due to date across ${plural(hires.size, "new hire")} have been received."
            else -> "$pct% of items due to date have been received; ${plural(tally.overdue, "item")} ${if (tally.overdue == 1) "is" else "are"} past due."
        }
        val worst = byDept.filter { it.second.overdue > 0 }.maxByOrNull { it.second.overdue }
        val tail = if (worst != null && byDept.size > 1) " ${worst.first} has the most outstanding (${worst.second.overdue})." else ""
        return head + tail
    }

    // --------------------------------------------------------------- pieces

    private fun tile(value: String, label: String, tone: String) =
        "<div class=\"tile $tone\"><div class=\"v\">$value</div><div class=\"l\">$label</div></div>"

    private fun meter(pct: Int?): String =
        if (pct == null) "<span class=\"muted\">Nothing due yet</span>"
        else "<span class=\"meter\"><span class=\"bar\"><i style=\"width:$pct%\"></i></span><b class=\"num\">$pct%</b></span>"

    internal fun esc(s: String): String = buildString(s.length) {
        for (c in s) when (c) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;"); '"' -> append("&quot;"); '\'' -> append("&#39;")
            else -> append(c)
        }
    }

    private fun page(title: String, eyebrow: String, heading: String, sub: String, today: LocalDate, sender: Sender, body: String): String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${esc(title)}</title>
<style>
:root{--ink:#111827;--body:#374151;--muted:#6b7280;--line:#e5e7eb;--soft:#f6f7f9;--brand:#1f3a5f;
--done:#166534;--done-bg:#dcfce7;--bad:#b42318;--bad-bg:#fee4e2;--warn:#93500b;--warn-bg:#fef0c7}
*{box-sizing:border-box}
html{-webkit-text-size-adjust:100%}
body{margin:0;background:#fff;color:var(--body);font:14px/1.5 -apple-system,"Segoe UI",Roboto,"Helvetica Neue",Arial,sans-serif}
.sheet{max-width:960px;margin:0 auto;padding:32px 28px 40px}
header{border-bottom:3px solid var(--brand);padding-bottom:16px;margin-bottom:24px;display:flex;justify-content:space-between;align-items:flex-end;gap:16px;flex-wrap:wrap}
.eyebrow{font-size:11px;letter-spacing:.12em;text-transform:uppercase;color:var(--brand);font-weight:700}
h1{margin:4px 0 4px;font-size:24px;line-height:1.2;color:var(--ink);font-weight:700;letter-spacing:-.01em}
.sub{color:var(--muted);font-size:13px}
.stamp{color:var(--muted);font-size:12px;text-align:right;white-space:nowrap}
.stamp b{display:block;color:var(--ink);font-size:13px}
h2{font-size:12px;letter-spacing:.08em;text-transform:uppercase;color:var(--ink);margin:0 0 10px;font-weight:700}
section{margin-bottom:28px}
.tiles{display:grid;grid-template-columns:repeat(3,1fr);gap:12px}
.tiles.four{grid-template-columns:repeat(4,1fr)}
.tile{border:1px solid var(--line);border-radius:10px;padding:14px 16px;break-inside:avoid}
.tile .v{font-size:28px;line-height:1.1;font-weight:700;color:var(--ink);font-variant-numeric:tabular-nums}
.tile .l{font-size:12px;color:var(--muted);margin-top:4px}
.tile.bad{border-color:#f3b7b0;background:#fff8f7}.tile.bad .v{color:var(--bad)}
.tile.warn{border-color:#f2d58a;background:#fffbf0}.tile.warn .v{color:var(--warn)}
.summary{font-size:15px;color:var(--ink);margin:-8px 0 28px;padding:12px 16px;background:var(--soft);border-left:3px solid var(--brand);border-radius:0 8px 8px 0}
.scroll{overflow-x:auto;border:1px solid var(--line);border-radius:10px}
table{width:100%;border-collapse:collapse;font-size:13px}
thead th{background:var(--soft);color:var(--muted);font-size:11px;letter-spacing:.06em;text-transform:uppercase;font-weight:600;text-align:left;padding:9px 12px;border-bottom:1px solid var(--line);white-space:nowrap}
tbody th,tbody td{padding:10px 12px;border-bottom:1px solid var(--line);text-align:left;vertical-align:middle}
tbody tr:last-child th,tbody tr:last-child td{border-bottom:0}
tbody tr{break-inside:avoid}
tbody th{color:var(--ink);font-weight:600}
tbody th small{display:block;color:var(--muted);font-weight:400;font-size:12px}
.r{text-align:right}.num{font-variant-numeric:tabular-nums;white-space:nowrap}
.muted{color:var(--muted)}.badtext{color:var(--bad);font-weight:600}
.grid td{white-space:nowrap}
.grid td small{display:block;color:var(--muted);font-size:11px;margin-top:2px}
.pill{display:inline-block;font-size:11px;font-weight:600;padding:2px 8px;border-radius:999px;white-space:nowrap}
.pill.done{color:var(--done);background:var(--done-bg)}
.pill.bad{color:var(--bad);background:var(--bad-bg)}
.pill.warn{color:var(--warn);background:var(--warn-bg)}
.tag{display:inline-block;font-size:10px;font-weight:700;letter-spacing:.04em;text-transform:uppercase;padding:1px 6px;border-radius:4px;margin-left:8px;vertical-align:1px;white-space:nowrap}
.tag.re{color:#1d4ed8;background:#dbeafe}
.tag.gone{color:#fff;background:#4b5563}
.legend .tag{margin-left:8px}
tr.left th,tr.left td{background:#f6f7f9;color:var(--muted)}
tr.left th{font-weight:500}
.legend{display:flex;gap:8px;align-items:center;flex-wrap:wrap;font-size:12px;margin:10px 0 0}
.wide{min-width:170px}
.meter{display:flex;align-items:center;gap:10px}
.meter .bar{flex:1;height:8px;background:var(--line);border-radius:999px;overflow:hidden;min-width:80px}
.meter .bar i{display:block;height:100%;background:var(--brand);border-radius:999px}
.meter b{font-weight:600;color:var(--ink);width:40px;text-align:right}
.note p,.method,.empty{margin:0;color:var(--muted);font-size:13px}
.note p{color:var(--body)}
.empty{padding:14px 16px;border:1px dashed var(--line);border-radius:10px}
.method{font-size:12px;border-top:1px solid var(--line);padding-top:14px}
footer{margin-top:24px;color:var(--muted);font-size:11px;display:flex;justify-content:space-between;gap:12px;flex-wrap:wrap}
@media (max-width:640px){.sheet{padding:20px 16px 28px}.tiles,.tiles.four{grid-template-columns:repeat(2,1fr)}h1{font-size:20px}.stamp{text-align:left}}
@media print{@page{margin:.5in}.sheet{max-width:none;padding:0}.scroll{overflow:visible}body{-webkit-print-color-adjust:exact;print-color-adjust:exact}}
</style></head>
<body><div class="sheet">
<header>
  <div><div class="eyebrow">${esc(eyebrow)}</div><h1>$heading</h1><div class="sub">$sub</div></div>
  <div class="stamp"><b>As of ${today.format(long)}</b>${if (sender.name.isNotBlank()) "Prepared by ${esc(sender.name)}" else ""}</div>
</header>
$body
<footer><span>Confidential: personnel information. For the named recipient only.</span><span>${esc(listOf(sender.organization, "Human Resources").filter { it.isNotBlank() }.distinct().joinToString(" · "))}</span></footer>
</div></body></html>
"""
}
