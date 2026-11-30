package com.professionalgoat.checkins

import androidx.test.core.app.ApplicationProvider
import com.professionalgoat.data.HireRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The same payroll export pasted week after week: what the roster does with each change in it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HireRepositoryTest {

    private val today = LocalDate.of(2026, 11, 29)
    private fun d(s: String) = LocalDate.parse(s)
    private val header = "Name - Last\tName - First\tDepartment Desc\tHire Date\tNew Hire Date\tTermination Date\n"
    private fun paste(repo: HireRepository, rows: String) = repo.addAll(HireImport.parse(header + rows, today).hires, false, today)

    @Test
    fun `a later paste updates people rather than doubling them`() {
        val repo = HireRepository(ApplicationProvider.getApplicationContext())
        assertEquals(2, paste(repo, "Okafor\tDana\tICU\t11/3/2026\t\t\nBell\tMarcus\tPharmacy\t9/8/2026\t\t\n"))
        repo.setDone(repo.load().first { it.name == "Marcus Bell" }.id, Milestone.D30, d("2026-10-08"))

        // Next week: Marcus has been terminated and Dana has moved to Emergency.
        assertEquals(0, paste(repo, "Okafor\tDana\tEmergency\t11/3/2026\t\t\nBell\tMarcus\tPharmacy\t9/8/2026\t\t11/20/2026\n"))
        val all = repo.load()
        assertEquals(2, all.size)
        val marcus = all.first { it.name == "Marcus Bell" }
        assertEquals(d("2026-11-20"), marcus.terminatedOn)
        assertEquals("what was turned in before he left is kept", setOf("30d"), marcus.done.keys)
        assertEquals("the sheet's department is the one that decides who gets the list", "Emergency", all.first { it.name == "Dana Okafor" }.department)

        // A blank Termination Date does not undo a mark made in the app.
        repo.setTerminated(all.first { it.name == "Dana Okafor" }.id, d("2026-11-25"))
        paste(repo, "Okafor\tDana\tEmergency\t11/3/2026\t\t\n")
        assertEquals(d("2026-11-25"), repo.load().first { it.name == "Dana Okafor" }.terminatedOn)
        repo.setTerminated(repo.load().first { it.name == "Dana Okafor" }.id, null)
        assertNull(repo.load().first { it.name == "Dana Okafor" }.terminatedOn)
    }

    @Test
    fun `someone who left and came back starts over as a rehire`() {
        val repo = HireRepository(ApplicationProvider.getApplicationContext())
        paste(repo, "Bell\tMarcus\tPharmacy\t9/8/2026\t\t10/20/2026\n")
        repo.setDone(repo.load()[0].id, Milestone.D30, d("2026-10-08"))
        assertTrue(repo.load()[0].isTerminated)

        // He is rehired: the sheet now carries a New Hire Date, and still shows the old termination.
        assertEquals(0, paste(repo, "Bell\tMarcus\tPharmacy\t9/8/2026\t11/16/2026\t10/20/2026\n"))
        val h = repo.load().single()
        assertTrue(h.rehire)
        assertEquals(d("2026-11-16"), h.start)
        assertEquals(d("2026-09-08"), h.firstHire)
        assertFalse("the old termination was the end of the first stint", h.isTerminated)
        assertTrue("check-ins start over from the rehire date", h.done.isEmpty())
        assertEquals(d("2026-12-16"), h.due(Milestone.D30))
    }

    @Test
    fun `who gets each department's list is remembered, whatever the capitals`() {
        val repo = HireRepository(ApplicationProvider.getApplicationContext())
        assertNull(repo.contact("ICU"))
        repo.setContact("ICU", " Sam Lee ", "sam.lee@hospital.org")
        repo.setContact("Pharmacy", "Luis Ortega", "")
        assertEquals(HireRepository.Contact("Sam Lee", "sam.lee@hospital.org"), repo.contact(" icu "))
        assertEquals("Luis Ortega", HireRepository(ApplicationProvider.getApplicationContext()).contact("PHARMACY")?.name)
    }
}
