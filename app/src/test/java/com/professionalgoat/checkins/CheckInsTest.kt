package com.professionalgoat.checkins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.professionalgoat.checkins.HireImport.IGNORE
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CheckInsTest {

    private val today = LocalDate.of(2026, 11, 29)
    private fun d(s: String) = LocalDate.parse(s)
    private fun hire(name: String, start: String, dept: String = "ICU", mgr: String = "Dana Okafor", email: String = "", vararg done: Milestone) =
        Hire(name, name, dept, mgr, email, d(start).toEpochDay(), done.associate { it.key to it.dueOn(d(start)).toEpochDay() })

    // ------------------------------------------------------------ milestones

    @Test
    fun `due dates count days then calendar months`() {
        val s = d("2026-08-31")
        assertEquals(d("2026-09-30"), Milestone.D30.dueOn(s))
        assertEquals(d("2026-10-30"), Milestone.D60.dueOn(s))
        assertEquals(d("2026-11-29"), Milestone.D90.dueOn(s))
        assertEquals(Milestone.D90.dueOn(s), Milestone.EVAL90.dueOn(s))
        assertEquals(d("2027-02-28"), Milestone.M6.dueOn(s))
        assertEquals(d("2027-08-31"), Milestone.Y1.dueOn(s))
    }

    @Test
    fun `status moves from upcoming to due soon to overdue and done wins`() {
        val h = hire("A", "2026-08-31")
        assertEquals(Status.OVERDUE, h.status(Milestone.D30, today))
        assertEquals(Status.DUE_SOON, h.status(Milestone.D90, today)) // due today
        assertEquals(Status.UPCOMING, h.status(Milestone.M6, today))
        assertEquals(Status.DUE_SOON, hire("B", "2026-11-13").status(Milestone.D30, today)) // 14 days out
        assertEquals(Status.UPCOMING, hire("C", "2026-11-14").status(Milestone.D30, today)) // 15 days out
        assertEquals(Status.DONE, hire("D", "2026-08-31", done = arrayOf(Milestone.D30)).status(Milestone.D30, today))
    }

    @Test
    fun `tally and completion`() {
        val hires = listOf(hire("A", "2026-08-31", done = arrayOf(Milestone.D30)), hire("B", "2026-11-20"))
        val t = Tally.of(hires, today)
        assertEquals(Tally(2, 1, 1, 2, 8), t)
        assertEquals(50, t.completionPercent)
        assertNull(Tally.of(listOf(hire("B", "2026-11-20")), today).completionPercent)
    }

    @Test
    fun `groups sort a to z with the blank heading last`() {
        val g = CheckIns.group(listOf(hire("A", "2026-09-01", dept = ""), hire("B", "2026-09-01", dept = "Pharmacy"), hire("C", "2026-08-01", dept = "ICU"), hire("D", "2026-07-01", dept = "ICU")), false)
        assertEquals(listOf("ICU", "Pharmacy", "No department"), g.map { it.first })
        assertEquals(listOf("D", "C"), g[0].second.map { it.name })
    }

    // ---------------------------------------------------------------- import

    @Test
    fun `excel paste with a header row`() {
        val r = HireImport.parse(
            "Employee Name\tEmp ID\tDepartment\tSupervisor\tSupervisor Email\tHire Date\n" +
                "Okafor, Dana\t1001\tICU\tLee, Sam\tsam.lee@hospital.org\t11/3/2026\n" +
                "Priya Shah\t1002\tICU\tLee, Sam\t\t11/10/26\n" +
                "No Date Person\t1003\tLab\tKim Park\t\tTBD\n",
            today,
        )
        assertEquals(
            listOf(
                ParsedHire("Dana Okafor", "ICU", "Sam Lee", "sam.lee@hospital.org", d("2026-11-03")),
                ParsedHire("Priya Shah", "ICU", "Sam Lee", "sam.lee@hospital.org", d("2026-11-10")),
            ),
            r.hires,
        )
        assertEquals(1, r.skipped.size)
        assertTrue(r.skipped[0].contains("no start date"))
    }

    /** The payroll export this is used with, header for header. */
    private val payroll = "Name - Last\tName - First\tDepartment Desc\tHire Date\tNew Hire Date\tTermination Date\n" +
        "Okafor\tDana\tICU\t11/3/2026\t\t\n" +                    // an ordinary new hire
        "Shah\tPriya\tICU\t3/14/2019\t10/5/2026\t6/30/2022\n" +    // left in 2022, came back in October
        "Bell\tMarcus\tPharmacy\t9/8/2026\t\t11/20/2026\n" +       // hired, then terminated
        "Liu\tGrace\tPharmacy\t8/1/2020\t9/21/2026\t11/12/2026\n" + // came back, then left again
        "Nguyen\tTom\tEmergency\t10/12/2026\t10/12/2026\t\n"         // New Hire Date only repeats the Hire Date

    @Test
    fun `the payroll export - names, rehires and terminations`() {
        val r = HireImport.parse(payroll, today)
        assertEquals(emptyList<String>(), r.skipped)
        assertEquals(
            listOf(
                ParsedHire("Dana Okafor", "ICU", "", "", d("2026-11-03")),
                // New Hire Date is the date that counts; the 2022 termination was the end of the first stint.
                ParsedHire("Priya Shah", "ICU", "", "", d("2026-10-05"), rehire = true, originalHire = d("2019-03-14")),
                ParsedHire("Marcus Bell", "Pharmacy", "", "", d("2026-09-08"), terminated = d("2026-11-20")),
                ParsedHire("Grace Liu", "Pharmacy", "", "", d("2026-09-21"), rehire = true, originalHire = d("2020-08-01"), terminated = d("2026-11-12")),
                ParsedHire("Tom Nguyen", "Emergency", "", "", d("2026-10-12")),
            ),
            r.hires,
        )
    }

    @Test
    fun `payroll rows copied without their header row are still read as last, first`() {
        // The same rows as above, minus the header: what a selection of cells in Excel gives.
        val rows = payroll.substringAfter("\n")
        val r = HireImport.parse(rows, today)
        assertEquals(HireImport.PAYROLL_HEADER, r.assumedHeader)
        assertNull(r.header)
        assertEquals(HireImport.parse(payroll, today).hires, r.hires)
        assertEquals(listOf("Dana Okafor", "Priya Shah", "Marcus Bell", "Grace Liu", "Tom Nguyen"), r.hires.map { it.name })
        assertEquals(listOf("ICU", "ICU", "Pharmacy", "Pharmacy", "Emergency"), r.hires.map { it.department })

        // Rows whose date cells past Hire Date are blank arrive shorter: still the same sheet.
        val short = HireImport.parse("Okafor\tDana\tICU\t11/3/2026\nVasquez\tElena\tICU\t11/2/2026", today)
        assertEquals(listOf("Dana Okafor", "Elena Vasquez"), short.hires.map { it.name })
        assertEquals("ICU", short.hires[0].department)

        // A two-word surname in one row does not throw the rest off.
        val mixed = HireImport.parse("De La Cruz\tMaria\tICU\t11/3/2026\nOkafor\tDana\tICU\t11/3/2026\nShah\tPriya\tLab\t11/4/2026", today)
        assertEquals(listOf("Maria De La Cruz", "Dana Okafor", "Priya Shah"), mixed.hires.map { it.name })

        // But a different kind of list (full name, department, manager, date) is not mistaken for payroll.
        val other = HireImport.parse("Dana Okafor\tICU\tSam Lee\t2026-11-03\nPriya Shah\tLab\tKim Park\t2026-11-04", today)
        assertNull(other.assumedHeader)
        assertEquals(ParsedHire("Dana Okafor", "ICU", "Sam Lee", "", d("2026-11-03")), other.hires[0])
    }

    @Test
    fun `each column is reported, and can be told what it is`() {
        // The payroll sheet as pasted: the result says how each column was read, with the first row as the example.
        val r = HireImport.parse(payroll, today)
        assertEquals(listOf("Last name", "First name", "Department", "Hire date", "New hire date", "Termination date"), r.columns)
        assertEquals(listOf("Okafor", "Dana", "ICU", "11/3/2026", "", ""), r.sample)

        // A sheet the app cannot place: an ID first, given name before surname, no header.
        val odd = "10231\tDana\tOkafor\tICU\t11/3/2026\n10232\tPriya\tShah\tLab\t11/4/2026"
        val guessed = HireImport.parse(odd, today)
        assertEquals("guessed wrongly, and says so", listOf("Full name", "Department", "Manager", IGNORE, "Hire date"), guessed.columns)
        assertEquals("10231", guessed.hires[0].name)
        // Told what the columns are, it reads them as told.
        val told = HireImport.parse(odd, today, forced = listOf(IGNORE, "First name", "Last name", "Department", "Hire date"))
        assertEquals(listOf(ParsedHire("Dana Okafor", "ICU", "", "", d("2026-11-03")), ParsedHire("Priya Shah", "Lab", "", "", d("2026-11-04"))), told.hires)
        assertEquals(listOf(IGNORE, "First name", "Last name", "Department", "Hire date"), told.columns)
        // Being told wins even over a header row that says otherwise.
        val overruled = HireImport.parse("Name\tDepartment\tStart\nICU\tDana Okafor\t11/3/2026", today, forced = listOf("Department", "Full name", "Hire date"))
        assertEquals(ParsedHire("Dana Okafor", "ICU", "", "", d("2026-11-03")), overruled.hires.single())
    }

    @Test
    fun `a title above the header and extra columns do not throw it off`() {
        val export = "New Hire Report\nRun 12/01/2026 by HRIS\n" + payroll.trimEnd().lines().joinToString("\n") { "$it\tActive" }.replaceFirst("\tActive", "\tStatus")
        val r = HireImport.parse(export, today)
        assertEquals(listOf("Dana Okafor", "Priya Shah", "Marcus Bell", "Grace Liu", "Tom Nguyen"), r.hires.map { it.name })
        assertEquals(emptyList<String>(), r.skipped)
        assertEquals("the extra column is passed over", IGNORE, r.columns.last())
        // A header remembered from some other list does not pull the payroll sheet off course.
        val other = listOf("Name", "Department", "Manager", "Start Date")
        val rows = "Okafor\tDana\tICU\t11/3/2026\t\t\nShah\tPriya\tLab\t3/14/2019\t10/5/2026\t6/30/2022"
        val r2 = HireImport.parse(rows, today, remembered = other)
        assertEquals(listOf("Dana Okafor", "Priya Shah"), r2.hires.map { it.name })
        assertEquals(listOf("ICU", "Lab"), r2.hires.map { it.department })
        // Nor does a sheet where half the surnames are two words.
        val r3 = HireImport.parse("De La Cruz\tMaria\tICU\t11/3/2026\nVan Dyke\tTom\tLab\t11/4/2026\nOkafor\tDana\tICU\t11/5/2026\nSt James\tAnn\tICU\t11/6/2026", today)
        assertEquals(listOf("Maria De La Cruz", "Tom Van Dyke", "Dana Okafor", "Ann St James"), r3.hires.map { it.name })
        assertEquals(listOf("ICU", "Lab", "ICU", "ICU"), r3.hires.map { it.department })
        // And with no header at all, an extra column on the end still leaves it the payroll sheet.
        val bare = HireImport.parse("Okafor\tDana\tICU\t11/3/2026\t\t\tActive\nShah\tPriya\tLab\t11/4/2026\t\t\tActive", today)
        assertEquals(listOf("Dana Okafor", "Priya Shah"), bare.hires.map { it.name })
        assertEquals(listOf("ICU", "Lab"), bare.hires.map { it.department })
    }

    @Test
    fun `a header seen once is remembered for later pastes without it`() {
        val withHeader = HireImport.parse("Department\tStart\tEmployee Name\nICU\t11/3/2026\tDana Okafor", today)
        assertEquals(listOf("Department", "Start", "Employee Name"), withHeader.header)
        // Later, rows from the same sheet with no header: read by the remembered columns, not guessed.
        val later = HireImport.parse("Lab\t11/10/2026\tPriya Shah", today, remembered = withHeader.header)
        assertEquals(ParsedHire("Priya Shah", "Lab", "", "", d("2026-11-10")), later.hires.single())
        assertEquals(withHeader.header, later.assumedHeader)
        // Rows that do not fit what was remembered fall back to working it out from their contents.
        val different = HireImport.parse("Priya Shah\tLab\tKim Park\t11/10/2026", today, remembered = withHeader.header)
        assertNull(different.assumedHeader)
        assertEquals("Priya Shah", different.hires.single().name)
    }

    @Test
    fun `nothing is owed for someone who has left`() {
        val gone = hire("Marcus Bell", "2026-09-08", dept = "Pharmacy", done = arrayOf(Milestone.D30)).copy(terminatedEpochDay = d("2026-11-20").toEpochDay())
        assertEquals(Status.DONE, gone.status(Milestone.D30, today))
        assertEquals(Status.CLOSED, gone.status(Milestone.D60, today)) // was due Nov 7: would be overdue
        assertEquals(Status.CLOSED, gone.status(Milestone.Y1, today))
        val t = Tally.of(listOf(gone, hire("Dana Okafor", "2026-11-03")), today)
        assertEquals(Tally(hires = 2, done = 1, overdue = 0, dueSoon = 1, upcoming = 5, terminated = 1), t)
        assertEquals(1, t.active)
        assertTrue(CheckIns.overdue(listOf(gone), today).isEmpty())
        assertTrue(CheckIns.comingDue(listOf(gone), today, 400).isEmpty())
        // Still on the list, after those who are employed.
        assertEquals(listOf("Zed Young", "Marcus Bell"), CheckIns.group(listOf(gone, hire("Zed Young", "2026-11-10", dept = "Pharmacy")), false)[0].second.map { it.name })
    }

    @Test
    fun `emails and trackers mark rehires and the terminated`() {
        val rehire = hire("Priya Shah", "2026-10-05").copy(rehire = true, firstHireEpochDay = d("2019-03-14").toEpochDay())
        val gone = hire("Marcus Bell", "2026-09-08").copy(terminatedEpochDay = d("2026-11-20").toEpochDay())
        val list = listOf(rehire, gone, hire("Dana Okafor", "2026-11-03"))
        val team = CheckInReport.Team("ICU", "Sam Lee", "sam.lee@hospital.org", list)

        val e = CheckInReport.teamEmail(team, today, Sender("Alex Rivera", ""), "alex@work.org")
        assertEquals("alex@work.org", e.to)
        assertTrue(e.body.startsWith("FORWARD TO: Sam Lee <sam.lee@hospital.org>"))
        assertTrue(e.body, e.body.contains("• Priya Shah (rehire): 30-day check-in, was due Nov 4"))
        assertTrue(e.body.contains("No longer with us, so nothing further is needed for this person:\n\n  • Marcus Bell: terminated Nov 20"))
        assertFalse("nothing is chased for someone who left", e.body.contains("Marcus Bell: 60-day"))

        // No name on file for the department: the group stands in for it, and the email opens plainly.
        val anon = CheckInReport.teamEmail(CheckInReport.Team("ICU", "", "", list), today, Sender(), "alex@work.org")
        assertTrue(anon.body.startsWith("FORWARD TO: ICU  (delete"))
        assertTrue(anon.body.contains("\n\nHello,\n"))

        val html = CheckInReport.teamHtml(team, today, Sender())
        assertTrue(html.contains("Priya Shah<span class=\"tag re\">Rehire</span>"))
        assertTrue(html.contains("first hired Mar 14, 2019"))
        assertTrue(html.contains("Marcus Bell<span class=\"tag gone\">Terminated Nov 20</span>"))
        assertTrue(html.contains("<tr class=\"left\">"))
        assertTrue(html.contains("2 new hires · 1 terminated"))

        // As the payroll export gives them: nobody has a manager.
        val lead = CheckInReport.leadershipHtml(list.map { it.copy(manager = "") }, today)
        assertTrue(lead.contains("Terminated during tracking"))
        assertFalse("no manager column in the sheet, none in the report", lead.contains("<th>Manager</th>") || lead.contains("By manager"))
    }

    @Test
    fun `first and last name columns and a quoted csv`() {
        val r = HireImport.parse(
            "First Name,Last Name,Unit,Manager,Start Date\nDana,Okafor,\"Med-Surg, 4 West\",Sam Lee,\"Nov 3, 2026\"\n",
            today,
        )
        assertEquals(listOf(ParsedHire("Dana Okafor", "Med-Surg, 4 West", "Sam Lee", "", d("2026-11-03"))), r.hires)
    }

    @Test
    fun `no header, columns worked out from their contents`() {
        val r = HireImport.parse("Dana Okafor\tICU\tSam Lee\t2026-11-03\n11/10\tPriya Shah\tPharmacy\tKim Park\tkim@h.org", today)
        assertEquals(ParsedHire("Dana Okafor", "ICU", "Sam Lee", "", d("2026-11-03")), r.hires[0])
        assertEquals(ParsedHire("Priya Shah", "Pharmacy", "Kim Park", "kim@h.org", d("2026-11-10")), r.hires[1])
    }

    @Test
    fun `typed by hand with wide spaces`() {
        val r = HireImport.parse("Dana Okafor   ICU   Sam Lee   Nov 3\nPriya Shah   Lab   Kim Park   12/1/2026", today)
        assertEquals(2, r.hires.size)
        assertEquals(d("2026-11-03"), r.hires[0].start)
        assertEquals("Lab", r.hires[1].department)
    }

    @Test
    fun `dates in every shape`() {
        for (s in listOf("2026-01-05", "1/5/2026", "01/05/26", "1-5-2026", "Jan 5, 2026", "January 5 2026", "5-Jan-26", "5 January 2026",
            "2026-01-05 00:00:00", "1/5/2026 12:00:00 AM", "46027", "46027.0", "Mon, Jan 5, 2026", "Jan 5th, 2026")) {
            assertEquals(s, d("2026-01-05"), HireImport.parseDate(s, today))
        }
        // No year: the nearest one. From late November, "Jan 5" is next January.
        assertEquals(d("2027-01-05"), HireImport.parseDate("Jan 5", today))
        assertEquals(d("2026-10-05"), HireImport.parseDate("10/5", today))
        for (s in listOf("", "ICU", "1001", "4 West", "13/45/2026", "Dana")) assertNull(s, HireImport.parseDate(s, today))
    }

    @Test
    fun `an employee email column is not the manager's`() {
        val r = HireImport.parse("Name,Email,Department,Manager,Start\nDana Okafor,dana@h.org,ICU,Sam Lee,11/3/2026", today)
        assertEquals("", r.hires[0].managerEmail)
    }

    @Test
    fun `xlsx first sheet becomes rows the importer reads`() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { z ->
            fun put(name: String, body: String) { z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray()); z.closeEntry() }
            put("xl/sharedStrings.xml", "<sst><si><t>Name</t></si><si><t>Department</t></si><si><t>Manager</t></si><si><t>Start Date</t></si>" +
                "<si><r><t>Dana </t></r><r><t>Okafor</t></r></si><si><t>ICU</t></si><si><t>Sam Lee &amp; Co</t></si></sst>")
            put("xl/worksheets/sheet2.xml", "<worksheet><sheetData><row><c t=\"inlineStr\"><is><t>wrong sheet</t></is></c></row></sheetData></worksheet>")
            put("xl/worksheets/sheet1.xml", "<worksheet><sheetData>" +
                "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c><c r=\"C1\" t=\"s\"><v>2</v></c><c r=\"D1\" t=\"s\"><v>3</v></c></row>" +
                "<row r=\"2\"><c r=\"A2\" t=\"s\"><v>4</v></c><c r=\"C2\" t=\"s\"><v>6</v></c><c r=\"D2\" s=\"1\"><v>46329</v></c></row>" +
                "</sheetData></worksheet>")
        }
        val tsv = XlsxReader.toTsv(ByteArrayInputStream(bytes.toByteArray()))
        assertEquals("Name\tDepartment\tManager\tStart Date\nDana Okafor\t\tSam Lee & Co\t46329", tsv)
        assertEquals(listOf(ParsedHire("Dana Okafor", "", "Sam Lee & Co", "", d("2026-11-03"))), HireImport.parse(tsv, today).hires)
    }

    // --------------------------------------------------------------- outputs

    private val team = listOf(
        hire("Dana Okafor", "2026-08-10", email = "sam.lee@hospital.org", mgr = "Sam Lee", done = arrayOf(Milestone.D30, Milestone.D60)),
        hire("Priya Shah", "2026-09-21", mgr = "Sam Lee", done = arrayOf(Milestone.D30)),
        hire("Marcus <Bell>", "2026-11-02", mgr = "Sam Lee"),
    )

    @Test
    fun `email nudges when something is overdue`() {
        val e = CheckInReport.managerEmail("Lee, Sam", team, today, Sender("Alex Rivera", "Mercy General HR"))
        assertEquals("sam.lee@hospital.org", e.to)
        assertEquals("Action needed: 3 new hire check-ins past due", e.subject)
        assertTrue(e.body.startsWith("Hi Sam,\n"))
        assertTrue(e.body.contains("• Dana Okafor: 90-day check-in, was due Nov 8 (21 days ago)"))
        assertTrue(e.body.contains("• Dana Okafor: 90-day evaluation, was due Nov 8"))
        assertTrue(e.body.contains("• Priya Shah: 60-day check-in, was due Nov 20 (9 days ago)"))
        assertTrue(e.body.contains("Also coming due in the next two weeks:"))
        assertTrue(e.body.contains("• Marcus <Bell>: 30-day check-in, due Dec 2"))
        assertTrue(e.body.endsWith("Thank you,\nAlex Rivera\nMercy General HR\n"))
    }

    @Test
    fun `email is a heads-up when things are only coming due, and a thank-you when all is in`() {
        val soon = CheckInReport.managerEmail("Sam Lee", listOf(team[2]), today)
        assertEquals("Upcoming: 1 new hire check-in due soon", soon.subject)
        assertTrue(soon.body.contains("check-in is coming due"))
        assertTrue(soon.body.endsWith("Thank you,\nHuman Resources\n"))

        val current = CheckInReport.managerEmail("", listOf(hire("New Person", "2026-11-25", mgr = "")), today)
        assertEquals("New hire check-ins: your team is current", current.subject)
        assertTrue(current.body.startsWith("Hello,\n"))
        assertTrue(current.body.contains("The next one is New Person's 30-day check-in, due Dec 25."))
    }

    @Test
    fun `drafts travel through the work inbox`() {
        val sender = Sender("Alex Rivera", "Mercy General HR")
        val direct = CheckInReport.managerEmail("Sam Lee", team, today, sender)
        val via = CheckInReport.viaWorkInbox(direct, "Sam Lee", "alex@mercygeneral.org")
        assertEquals("alex@mercygeneral.org", via.to)
        assertEquals(direct.subject, via.subject) // forwarding must not need a new subject
        assertTrue(via.body.startsWith("FORWARD TO: Sam Lee <sam.lee@hospital.org>  (delete this line and everything above it before sending)\n\nHi Sam,\n"))
        // No address on file: the name alone still says who it is for.
        assertTrue(CheckInReport.viaWorkInbox(direct.copy(to = ""), "Sam Lee", "").body.startsWith("FORWARD TO: Sam Lee  ("))

        val lead = CheckInReport.leadershipEmail(team, today, sender, "alex@mercygeneral.org")
        assertEquals("alex@mercygeneral.org", lead.to)
        assertEquals("New hire check-in report: Nov 29, 2026", lead.subject)
        assertTrue(lead.body.contains("50% of items due to date have been received; 3 items are past due."))

        val batch = CheckInReport.batchEmail(
            listOf(
                CheckInReport.Team("ICU", "Sam Lee", "sam.lee@hospital.org", team),
                CheckInReport.Team("Emergency", "Kim Park", "", listOf(hire("New Person", "2026-11-25", mgr = "Kim Park"))),
            ),
            "Trackers.xlsx", listOf("ICU", "Emergency"), today, sender, "alex@mercygeneral.org")
        assertEquals("alex@mercygeneral.org", batch.to)
        assertEquals("New hire check-in trackers to send: Nov 29, 2026 (2 departments)", batch.subject)
        assertTrue(batch.body.startsWith("Attached: Trackers.xlsx, with a Summary tab and one tab for each of 2 departments."))
        assertTrue(batch.body.contains("1 of 2 ━━━━━━━━━━\nTo: Sam Lee <sam.lee@hospital.org>\nSubject: Action needed: 3 new hire check-ins past due\nTab: ICU\n\nHi Sam,"))
        assertTrue(batch.body.contains("2 of 2 ━━━━━━━━━━\nTo: Kim Park\nSubject: New hire check-ins: your team is current\nTab: Emergency\n\nHi Kim,"))
    }

    // ---------------------------------------------------------- paste page

    @Test
    fun `decrypts what the real page encrypted in a browser`() {
        // Captured from wordpress/goat-drop-test/e2e.js: the page's own WebCrypto, in Chromium.
        val key = "nh6B854sDDUJqXCPDgqz9En3ZM8frpgH2kyazT9e1iU"
        val channel = "n3-KZ7bBJnOKg3jfHPdnNg"
        val iv = "snhVjqz1y7oBfzsX"
        val ct = "7ICCFyaBIPscm5dZ-wV8orhsPv3pF-37nN8gFLeP_Q1kjnn_cekpUpc_ruJ7Q2YXiEdR6wOJjliGraslmhANwsnLhNmrP_CEBgMRGDzimnogrDPpd6dpgw6n9fmVD334nFeqxT4jmVBbQxsDskyeHDRO0jfsYcXuoxIGpwx_FCiNtG4CbPwaPyLkoJlGHFAdLA-a50GvWITIyqRqIpuWMkXBnL18-7sqerSyI9MAzdnhmw"
        val text = Drop.decrypt(key, channel, iv, ct)
        assertTrue(text.startsWith("Name\tDepartment\tManager\tStart Date\nDana Okafor\tICU"))
        val hires = HireImport.parse(text, today).hires
        assertEquals(listOf("Dana Okafor", "Priya Shah", "José Núñez"), hires.map { it.name })
        assertEquals("Med-Surg, 4 West", hires[2].department)

        fun fails(block: () -> Unit) = try { block(); false } catch (_: Exception) { true }
        assertTrue("another key", fails { Drop.decrypt(Drop.newToken(Drop.KEY_BYTES), channel, iv, ct) })
        assertTrue("another channel", fails { Drop.decrypt(key, Drop.newToken(Drop.CHANNEL_BYTES), iv, ct) })
        assertTrue("one character changed", fails { Drop.decrypt(key, channel, iv, ct.replaceFirst('7', '8')) })
    }

    @Test
    fun `a passphrase derives the same key and channel as the page`() {
        // Expected values from Node's crypto.pbkdf2Sync (the same PBKDF2 the browser's WebCrypto runs):
        // pbkdf2Sync("velvet orbit canyon lantern maple thunder", "goat-drop/v1/k7m2p9", 600000, 48, "sha256")
        val d = Drop.derive("  Velvet  orbit-canyon LANTERN maple thunder ", "k7m2p9")
        assertEquals(Drop.Derived("SEyRkuoEhmHM9J9CiayEJw-rfzpv4BkLunRhnc3n8Y8", "i7vuVx-UnWxBaghyJ7oBLg"), d)
        assertFalse(d == Drop.derive("velvet orbit canyon lantern maple thunder", "another"))

        val words = File("src/main/assets/drop-words.txt").readLines().filter { it.isNotBlank() }
        assertEquals(2048, words.size)
        assertEquals(2048, words.toSet().size)
        assertTrue(words.all { w -> w.all { it in 'a'..'z' } })
        val p = Drop.newPassphrase(words)
        assertEquals(Drop.PASSPHRASE_WORDS, p.split(" ").size)
        assertTrue(p.split(" ").all { it in words })
        assertFalse(p == Drop.newPassphrase(words))
        assertEquals("llluminarium.com/?d=k7m2p9", Drop.doorAddress("https://llluminarium.com", "k7m2p9"))
    }

    @Test
    fun `tokens, links and site addresses`() {
        val key = Drop.newToken(Drop.KEY_BYTES)
        assertEquals(43, key.length) // the page accepts exactly this
        assertEquals(22, Drop.newToken(Drop.CHANNEL_BYTES).length)
        assertTrue(key.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertFalse(key == Drop.newToken(Drop.KEY_BYTES))
        val (iv, ct) = Drop.encrypt(key, "chan", "héllo")
        assertEquals("héllo", Drop.decrypt(key, "chan", iv, ct))

        assertEquals("https://llluminarium.com", Drop.normalizeSite(" llluminarium.com/ "))
        assertEquals("https://llluminarium.com", Drop.normalizeSite("https://LLLuminarium.com"))
        assertEquals("https://example.com/blog", Drop.normalizeSite("example.com/blog/"))
        assertEquals("http://127.0.0.1:8088", Drop.normalizeSite("http://127.0.0.1:8088"))
        for (bad in listOf("", "http://llluminarium.com", "ftp://x.com", "not a site", "localhostish", "https://x.com/?a=1", "https://u:p@x.com"))
            assertNull(bad, Drop.normalizeSite(bad))

        assertEquals("https://x.com/?goat-drop=slug#c.k", Drop.pageLink("https://x.com", "slug", "c", "k"))
        assertEquals("https://x.com/?rest_route=/goat-drop/v1/c/abc/take", Drop.apiUrl("https://x.com", "/c/abc/take"))
        assertEquals("9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08", Drop.sha256Hex("test"))
    }

    @Test
    fun `first names`() {
        assertEquals("Sam", CheckInReport.firstName("Lee, Sam"))
        assertEquals("Dana", CheckInReport.firstName("Dr. Dana Okafor"))
        assertEquals("", CheckInReport.firstName("No manager listed"))
    }

    @Test
    fun `reports escape what was typed and carry the numbers`() {
        val m = CheckInReport.managerHtml("Sam Lee", team, today, Sender("Alex Rivera", "Mercy General"))
        assertTrue(m.contains("Marcus &lt;Bell&gt;"))
        assertFalse(m.contains("<Bell>"))
        assertTrue(m.contains("Past due"))
        val l = CheckInReport.leadershipHtml(team, today)
        assertTrue(l.contains("50%")) // 3 received of 6 come due
        assertEquals("50% of items due to date have been received; 3 items are past due.", CheckInReport.summaryLine(team, Tally.of(team, today), listOf("ICU" to Tally.of(team, today)), today))
    }

    // -------------------------------------------------------------- workbook

    /** The cells of one tab, as rows of text: what the reader makes of what the writer wrote. */
    private fun tab(bytes: ByteArray, sheet: Int): List<List<String>> {
        val zip = java.util.zip.ZipInputStream(ByteArrayInputStream(bytes))
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            while (true) {
                val e = zip.nextEntry ?: break
                // Present the wanted sheet to the reader as the first one.
                val name = if (e.name == "xl/worksheets/sheet$sheet.xml") "xl/worksheets/sheet1.xml" else if (e.name.startsWith("xl/worksheets/")) continue else e.name
                z.putNextEntry(ZipEntry(name)); z.write(zip.readBytes()); z.closeEntry()
            }
        }
        return XlsxReader.toTsv(ByteArrayInputStream(out.toByteArray())).split("\n").map { it.split("\t") }
    }

    @Test
    fun `the workbook has a tab per department and shows what is in`() {
        val icu = listOf(
            hire("Dana Okafor", "2026-08-10", done = arrayOf(Milestone.D30, Milestone.D60)),
            hire("Priya Shah", "2026-10-05").copy(rehire = true),
            hire("Marcus Bell", "2026-09-08", done = arrayOf(Milestone.D30)).copy(terminatedEpochDay = d("2026-11-20").toEpochDay()),
        )
        val teams = listOf(
            CheckInReport.Team("ICU", "Sam Lee", "sam.lee@hospital.org", icu),
            CheckInReport.Team("Med/Surg: 4 West [Nights]", "", "", listOf(hire("Grace Liu", "2026-11-20", dept = "Med/Surg: 4 West [Nights]"))),
        )
        val built = TrackerWorkbook.build(teams, today, Sender("Alex Rivera", "Mercy General"))
        assertEquals("tab names are made legal for Excel", listOf("ICU", "Med Surg 4 West Nights"), built.tabs)

        val summary = tab(built.bytes, 1)
        assertEquals("New Hire Check-in Trackers", summary[0][0])
        val icuLine = summary.first { it[0] == "ICU" }
        // tab, goes to, new hires (still employed), received, past due, due in 14 days, terminated
        assertEquals(listOf("ICU", "Sam Lee  ·  sam.lee@hospital.org", "2", "3", "3", "1", "1"), icuLine.take(7))

        val sheet = tab(built.bytes, 2)
        assertEquals("New Hire Check-in Tracker: ICU", sheet[0][0])
        val excel = { date: String -> java.time.temporal.ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), d(date)).toString() }
        val dana = sheet.first { it[0] == "Dana Okafor" }
        // name, status, start, then Due and Received for each check-in
        assertEquals(listOf("Dana Okafor", "", excel("2026-08-10"), excel("2026-09-09"), excel("2026-09-09"), excel("2026-10-09"), excel("2026-10-09")), dana.take(7))
        assertEquals("90-day is past due: its date, and an empty box to fill", listOf(excel("2026-11-08"), ""), dana.subList(7, 9))
        assertEquals("Rehire", sheet.first { it[0] == "Priya Shah" }[1])
        val marcus = sheet.first { it[0] == "Marcus Bell" }
        assertEquals("Terminated Nov 20", marcus[1])
        assertEquals("what he turned in stays; the rest is not owed", listOf(excel("2026-10-08"), excel("2026-10-08"), "n/a", "n/a"), marcus.subList(3, 7))
        assertEquals("terminated rows come last", "Marcus Bell", sheet.last { it[0] in icu.map { h -> h.name } }[0])

        // Mark one more as received and build again: the next workbook shows it.
        val later = teams.map { t -> t.copy(hires = t.hires.map { if (it.name == "Dana Okafor") it.copy(done = it.done + ("90d" to d("2026-11-28").toEpochDay())) else it }) }
        val again = tab(TrackerWorkbook.build(later, today).bytes, 2).first { it[0] == "Dana Okafor" }
        assertEquals(listOf(excel("2026-11-08"), excel("2026-11-28")), again.subList(7, 9))
    }

    @Test
    fun `sheet names and cell references`() {
        val book = XlsxWorkbook()
        assertEquals("ICU", book.sheet("ICU").name)
        assertEquals("a second tab of the same name, whatever its capitals, is numbered", "icu (2)", book.sheet("icu").name)
        assertEquals(31, book.sheet("A department with a very long name indeed, far past the limit").name.length)
        assertEquals("Sheet", book.sheet("[]").name)
        assertEquals("A1", XlsxWorkbook.ref(0, 0))
        assertEquals("Z9", XlsxWorkbook.ref(8, 25))
        assertEquals("AB5", XlsxWorkbook.ref(4, 27))
    }

    /** Writes the two reports with a realistic roster so they can be opened and looked at. */
    @Test
    fun `sample reports`() {
        val roster = HireImport.parse(
            """
            Name	Department	Manager	Manager Email	Start Date
            Dana Okafor	ICU	Sam Lee	sam.lee@mercygeneral.org	12/1/2025
            Priya Shah	ICU	Sam Lee		6/8/2026
            Marcus Bell	ICU	Sam Lee		8/24/2026
            Elena Vasquez	ICU	Sam Lee		11/2/2026
            Tom Nguyen	Emergency	Kim Park		5/18/2026
            Aisha Rahman	Emergency	Kim Park		9/14/2026
            Jordan Wells	Emergency	Kim Park		10/26/2026
            Grace Liu	Med-Surg 4 West	Renee Carter		7/13/2026
            Owen Brooks	Med-Surg 4 West	Renee Carter		9/28/2026
            Hannah Schmidt	Pharmacy	Luis Ortega		8/31/2026
            Ben Adeyemi	Pharmacy	Luis Ortega		11/16/2026
            Sofia Rossi	Environmental Services	Mark Dunn		6/22/2026
            """.trimIndent(),
            today,
        ).hires.mapIndexed { i, p ->
            val h = Hire("h$i", p.name, p.department, p.manager, p.managerEmail, p.start.toEpochDay())
                .let { if (p.name == "Marcus Bell") it.copy(rehire = true, firstHireEpochDay = d("2021-02-01").toEpochDay()) else it }
                .let { if (p.name == "Jordan Wells") it.copy(terminatedEpochDay = d("2026-11-18").toEpochDay()) else it }
            // Most of what has come due is in; a few are not.
            val late = setOf("Priya Shah" to Milestone.D90, "Priya Shah" to Milestone.EVAL90, "Tom Nguyen" to Milestone.M6, "Aisha Rahman" to Milestone.D60, "Sofia Rossi" to Milestone.D90, "Sofia Rossi" to Milestone.EVAL90)
            h.copy(done = Milestone.entries.filter { it.dueOn(p.start).isBefore(today) && (p.name to it) !in late }
                .associate { it.key to it.dueOn(p.start).minusDays((i % 4).toLong()).toEpochDay() })
        }
        val out = File("build/sample-reports").apply { mkdirs() }
        val sender = Sender("Alex Rivera", "Mercy General Hospital")
        File(out, "leadership.html").writeText(CheckInReport.leadershipHtml(roster, today, sender))
        val sam = roster.filter { it.manager == "Sam Lee" }
        File(out, "manager.html").writeText(CheckInReport.managerHtml("Sam Lee", sam, today, sender))
        val teams = CheckIns.group(roster, byManager = false).map { (dept, list) ->
            CheckInReport.Team(dept, list.first().manager, list.firstOrNull { it.managerEmail.isNotBlank() }?.managerEmail.orEmpty(), list)
        }
        val built = TrackerWorkbook.build(teams, today, sender)
        File(out, "trackers.xlsx").writeBytes(built.bytes)
        File(out, "bulk-email.txt").writeText(CheckInReport.batchEmail(teams, "trackers.xlsx", built.tabs, today, sender, "alex@mercygeneral.org").let { "To: ${it.to}\nSubject: ${it.subject}\n\n${it.body}" })
        File(out, "email.txt").writeText(CheckInReport.managerEmail("Sam Lee", sam, today, sender).let { "To: ${it.to}\nSubject: ${it.subject}\n\n${it.body}" })
        assertEquals(12, roster.size)
    }
}
