package com.professionalgoat.cases

import androidx.test.core.app.ApplicationProvider
import com.professionalgoat.checkins.Drop
import com.professionalgoat.checkins.XlsxReader
import com.professionalgoat.data.Backup
import com.professionalgoat.data.CaseRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Lines typed in a hurry, and what becomes of them. Every person here is a made-up placeholder. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CasesTest {

    private val today = LocalDate.of(2026, 12, 5)
    private fun d(m: Int, day: Int, y: Int = 2026) = LocalDate.of(y, m, day)
    private val units = listOf("ICU", "Emergency", "Med Surg", "Pharmacy")

    /** Types [lines] one after another, each applied to whatever the last left. */
    private fun type(vararg lines: String, from: List<Case> = emptyList(), on: LocalDate = today): List<Case> {
        var cases = from
        for (line in lines) {
            val r = QuickLine.read(line, on, cases, units)!!
            val target = QuickLine.target(r, cases)
            val next = QuickLine.apply(r, target, on)
            cases = if (target == null) cases + next else cases.map { if (it.id == next.id) next else it }
        }
        return cases
    }

    // ------------------------------------------------------------ a new injury

    @Test
    fun `one line opens an injury case with everything in its place`() {
        val c = type("maple lantern ICU back strain 12/3, saw dr, light duty, no lifting over 10, next dr 12/17").single()
        assertEquals(Kind.INJURY, c.kind)
        assertEquals("Maple Lantern", c.person)
        assertEquals("ICU", c.unit)
        assertEquals("Back strain", c.what)
        assertEquals(d(12, 3), c.start)
        assertEquals(true, c.treatment)
        assertEquals(Duty.LIGHT, c.duty)
        assertEquals("no lifting over 10", c.restrictions)
        assertEquals(d(12, 17), c.nextVisit)
        assertTrue(c.isOpen)
        assertEquals("the line itself is kept", "maple lantern ICU back strain 12/3, saw dr, light duty, no lifting over 10, next dr 12/17", c.timeline.single().text)
    }

    @Test
    fun `phrased other ways, the same things are found`() {
        val a = type("Velvet Canyon - slipped on wet floor in Med Surg hallway yesterday; declined treatment; no lost time").single()
        assertEquals("Velvet Canyon", a.person)
        assertEquals(d(12, 4), a.start)
        assertEquals(false, a.treatment)
        assertEquals(false, a.lostTime)
        assertTrue(a.what, a.what.contains("Slipped on wet floor", ignoreCase = true))

        val b = type("orbit thunder: Emergency, needlestick Dec 1, sent to occ health, full duty, follow-up appt Dec 15").single()
        assertEquals("Emergency", b.unit)
        assertEquals(d(12, 1), b.start)
        assertEquals(true, b.treatment)
        assertEquals(Duty.FULL, b.duty)
        assertEquals(d(12, 15), b.nextVisit)

        val c = type("harbor wren Pharmacy cut hand 11/30, urgent care, off work, missed 3 days, restrictions: splint on left hand, assigned to front desk").single()
        assertEquals("Pharmacy", c.unit)
        assertEquals(Duty.OFF, c.duty)
        assertEquals(true, c.lostTime)
        assertEquals(3, c.lostDays)
        assertEquals("splint on left hand", c.restrictions)
        assertEquals("front desk", c.assignment)
    }

    @Test
    fun `with no date the incident is today, and a one-word placeholder works`() {
        val c = type("Falcon twisted ankle on stairs, light duty").single()
        assertEquals("Falcon", c.person)
        assertEquals(today, c.start)
        assertEquals(Duty.LIGHT, c.duty)
    }

    // ------------------------------------------------------------ it adjusts itself

    @Test
    fun `a later line updates the same case, and cleared closes it`() {
        var cases = type("maple lantern ICU back strain 12/3, saw dr, light duty, no lifting over 10, next dr 12/17")
        cases = type("Maple  Lantern now assigned to screener desk", from = cases, on = d(12, 8))
        assertEquals("still one case", 1, cases.size)
        assertEquals("screener desk", cases[0].assignment)
        assertEquals("what happened is not overwritten by an update", "Back strain", cases[0].what)
        assertEquals(Duty.LIGHT, cases[0].duty)

        cases = type("maple lantern saw dr 12/17, still light duty, no lifting over 25 lbs, next visit 1/7", from = cases, on = d(12, 17))
        assertEquals("the newest restrictions replace the old", "no lifting over 25 lbs", cases[0].restrictions)
        assertEquals("the next visit rolls into the new year", d(1, 7, 2027), cases[0].nextVisit)

        cases = type("maple lantern cleared full duty 1/7", from = cases, on = d(1, 8, 2027))
        val c = cases.single()
        assertFalse(c.isOpen)
        assertEquals(d(1, 7, 2027), c.closed)
        assertEquals(Duty.FULL, c.duty)
        assertEquals("restrictions end with a full release", "", c.restrictions)
        assertEquals("", c.assignment)
        assertNull("no visit is pending on a closed case", c.nextVisit)
        assertEquals("every line is in the timeline, in order", 4, c.timeline.size)
        assertEquals("Cleared", c.status(d(1, 8, 2027)))
    }

    @Test
    fun `a new line after a case has closed opens a new case`() {
        var cases = type("falcon cut finger 11/2, first aid only", "falcon cleared 11/3")
        cases = type("falcon burn on forearm 12/4, urgent care", from = cases)
        assertEquals(2, cases.size)
        assertEquals(1, cases.count { it.isOpen })
    }

    // ------------------------------------------------------------ leaves

    @Test
    fun `a leave is told from an injury and its dates are read`() {
        val c = type("river stone FMLA starts 12/8, back 1/19").single()
        assertEquals(Kind.LEAVE, c.kind)
        assertEquals("River Stone", c.person)
        assertEquals("FMLA", c.what)
        assertEquals(d(12, 8), c.start)
        assertEquals(d(1, 19, 2027), c.expectedReturn)
        assertEquals("Upcoming", c.status(today))
        assertEquals("On leave", c.status(d(12, 9)))
    }

    @Test
    fun `leave ranges, types, intermittent, extensions and returns`() {
        val a = type("amber fjord Med Surg maternity leave 11/2 - 1/25, continuous").single()
        assertEquals("Med Surg", a.unit)
        assertEquals("Maternity", a.what)
        assertEquals(d(11, 2), a.start)
        assertEquals(d(1, 25, 2027), a.expectedReturn)
        assertEquals(false, a.intermittent)

        var cases = type("cedar finch: intermittent FMLA from 10/1 through 3/31/2027")
        assertEquals(true, cases[0].intermittent)
        assertEquals(d(3, 31, 2027), cases[0].expectedReturn)
        cases = type("cedar finch leave extended to 4/30/2027", from = cases)
        assertEquals(1, cases.size)
        assertEquals(d(4, 30, 2027), cases[0].expectedReturn)
        cases = type("cedar finch returned 4/28/2027", from = cases, on = d(4, 28, 2027))
        assertFalse(cases[0].isOpen)
        assertEquals("Returned", cases[0].status(d(4, 28, 2027)))
    }

    @Test
    fun `someone can have a leave and an injury at once, and lines find the right one`() {
        var cases = type("maple lantern ICU back strain 12/3, light duty", "maple lantern FMLA starts 12/10, back 1/5")
        assertEquals(2, cases.size)
        cases = type("maple lantern leave extended to 1/12", from = cases)
        assertEquals(d(1, 12, 2027), cases.first { it.kind == Kind.LEAVE }.expectedReturn)
        cases = type("maple lantern no lifting over 20 lbs", from = cases)
        assertEquals("no lifting over 20 lbs", cases.first { it.kind == Kind.INJURY }.restrictions)
        assertEquals(2, cases.size)
    }

    @Test
    fun `a line that shows no kind is left for the user to say`() {
        val r = QuickLine.read("pine comet called in, will update later", today)!!
        assertEquals("Pine Comet", r.person)
        assertNull(r.kind)
        assertFalse(r.known)
        assertNull(QuickLine.read("   ", today))
    }

    // ------------------------------------------------------------ what needs attention

    @Test
    fun `visits, returns and quiet cases surface, most pressing first`() {
        val cases = type(
            "maple lantern ICU back strain 12/3, light duty, next dr 12/9",
            "river stone FMLA starts 11/1, back 12/2",
            "amber fjord personal leave starts 12/1, back 3/1",
        ) + type("falcon sprain 10/1, light duty", on = d(10, 1))
        val a = Cases.attention(cases, today)
        assertEquals(listOf("River Stone", "Maple Lantern", "Falcon"), a.map { it.case.person })
        assertTrue("a return date that passed asks what happened", a[0].overdue(today) && a[0].what.contains("did they return"))
        assertEquals("Doctor visit", a[1].what)
        assertTrue(a[2].what.startsWith("No update in"))
    }

    @Test
    fun `a placeholder that is really a name on the hire list is noticed`() {
        val names = listOf("Dana Okafor", "Priya Shah")
        assertTrue(Cases.looksLikeRealName("okafor dana", names))
        assertTrue(Cases.looksLikeRealName("Priya Shah", names))
        assertFalse(Cases.looksLikeRealName("Maple Lantern", names))
        assertFalse("one shared word is not a name", Cases.looksLikeRealName("Dana", names))
    }

    // ------------------------------------------------------------ kept, backed up, exported

    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun `cases survive a save, are sealed on disk, and ride in the backup`() {
        val repo = CaseRepository(context)
        type("maple lantern ICU back strain 12/3, saw dr, light duty, no lifting over 10, next dr 12/17", "river stone FMLA starts 12/8, back 1/19").forEach { repo.save(it) }
        val back = CaseRepository(context).load()
        assertEquals(2, back.size)
        assertEquals(back, CaseRepository.parse(CaseRepository.toJson(back)))
        val updated = back[0].copy(assignment = "screener desk")
        repo.save(updated)
        assertEquals("saving a case with the same id replaces it", listOf("screener desk", ""), repo.load().map { it.assignment })

        val bundle = Backup.bundle(context)
        assertTrue(bundle.contains("Maple Lantern"))
        repo.delete(back[0].id); repo.delete(back[1].id)
        assertTrue(repo.load().isEmpty())
        Backup.restore(context, bundle)
        assertEquals("restoring brings the cases back", 2, CaseRepository(context).load().size)
    }

    @Test
    fun `an older backup with no cases does not erase the ones on the phone`() {
        val repo = CaseRepository(context)
        type("falcon sprain 12/1").forEach { repo.save(it) }
        Backup.restore(context, """{"app":"shachiku","version":1,"hires":[],"tasks":[]}""")
        assertEquals(1, repo.load().size)
    }

    @Test
    fun `the workbook has a tab for each, open first, under placeholders`() {
        val cases = type(
            "maple lantern ICU back strain 12/3, saw dr, light duty, no lifting over 10, assigned to screener desk, next dr 12/17",
            "falcon cut finger 11/2, first aid only", "falcon cleared 11/20",
            "river stone FMLA starts 12/8, back 1/19, continuous",
            "old oak sprain 6/1", "old oak cleared 6/10",
        )
        val bytes = CasesWorkbook.build(cases, today)
        val file = File(context.cacheDir, "cases.xlsx").apply { writeBytes(bytes) }
        // For the site's "fill in names" page test, which wants a real workbook from the app.
        System.getenv("CASES_OUT")?.let { File(it).writeBytes(bytes) }
        val text = file.inputStream().use { XlsxReader.toTsv(it) }
        // The reader gives the first sheet: Loss Prevention.
        val rows = text.lines().map { it.split('\t') }
        val header = rows.first { it.firstOrNull() == "Employee" }
        assertEquals(listOf("Employee", "Unit", "Date of incident", "What happened", "Medical treatment sought", "Lost time", "Work release",
            "Restrictions", "Temporary assignment", "Next doctor visit", "Date cleared", "Status"), header)
        val body = rows.drop(rows.indexOf(header) + 1).filter { it.size >= 12 }
        assertEquals("open first, then recently cleared; a case closed long ago is left out", listOf("Maple Lantern", "Falcon"), body.map { it[0] })
        assertEquals(listOf("ICU", "Back strain", "Yes"), listOf(body[0][1], body[0][3], body[0][4]))
        assertEquals(listOf("Light duty", "no lifting over 10", "screener desk"), body[0].subList(6, 9))
        assertEquals("Cleared", body[1][11])
        assertEquals("No", body[1][4])

        val zip = java.util.zip.ZipInputStream(bytes.inputStream())
        val sheets = generateSequence { zip.nextEntry }.map { it.name to zip.readBytes().toString(Charsets.UTF_8) }.toList().toMap()
        assertTrue(sheets["xl/workbook.xml"]!!.contains("name=\"Loss Prevention\"") && sheets["xl/workbook.xml"]!!.contains("name=\"LOA\""))
        val loa = sheets["xl/worksheets/sheet2.xml"]!!
        assertTrue(loa.contains("River Stone") && loa.contains("FMLA") && loa.contains("Continuous") && !loa.contains("Maple Lantern"))
    }

    // ------------------------------------------------------------ from the other computer

    @Test
    fun `a note sent from the paste page is told from a hire list`() {
        val note = "#case\nmaple lantern cleared full duty 12/20\n\nriver stone back 1/26\n"
        assertTrue(Drop.isNote(note))
        assertEquals("maple lantern cleared full duty 12/20\nriver stone back 1/26", Drop.noteText(note))
        assertFalse(Drop.isNote("Okafor\tDana\tICU\t11/3/2026"))
        assertFalse(Drop.isNote("Name\tDepartment\n#case"))
        assertNotNull(QuickLine.read(Drop.noteText(note).lines()[0], today))
    }
}
