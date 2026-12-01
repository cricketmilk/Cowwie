package com.professionalgoat.checkins

import androidx.test.core.app.ApplicationProvider
import com.professionalgoat.data.Backup
import com.professionalgoat.data.HireRepository
import com.professionalgoat.data.SafeFile
import com.professionalgoat.data.TaskRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** The ways a list could be lost, and that each one no longer loses it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DurabilityTest {

    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val today = LocalDate.of(2026, 12, 1)
    private fun roster() = HireRepository(context).also {
        it.addAll(HireImport.parse("Name\tDepartment\tStart Date\nDana Okafor\tICU\t11/3/2026\nPriya Shah\tICU\t10/5/2026", today).hires, false, today)
    }

    @Test
    fun `a damaged file is set aside and the last good copy is used`() {
        val repo = roster()
        repo.setDone(repo.load()[0].id, Milestone.D30, today) // a second write: the first version is now the previous one
        val file = File(context.filesDir, "hires.json")
        file.writeText("{ this is not the roster")

        val back = HireRepository(context).load()
        assertEquals("nobody is lost", listOf("Dana Okafor", "Priya Shah"), back.map { it.name })
        assertTrue("the damaged file is kept for inspection, out of the way", context.filesDir.listFiles()!!.any { it.name.startsWith("hires.json.corrupt-") })
        // And the next save builds on what was recovered, not on nothing.
        HireRepository(context).setDone(back[1].id, Milestone.D30, today)
        assertEquals(2, HireRepository(context).load().size)
    }

    @Test
    fun `a write cut short leaves the old version`() {
        val dir = File(context.filesDir, "t").apply { mkdirs() }
        val f = File(dir, "x.json")
        val safe = SafeFile(f)
        safe.write("[1]")
        File(dir, "x.json.tmp").writeText("[1,2") // the process died mid-write of the next version
        assertEquals("[1]", safe.load { require(it.endsWith("]")); it })
        f.delete() // and if the real file had been lost as well, the previous version is what comes back
        safe.write("[1]"); safe.write("[1,2]"); f.delete(); File(dir, "x.json.tmp").delete()
        assertEquals("[1]", safe.load { it })
        assertNull(SafeFile(File(dir, "never.json")).load { it })
    }

    @Test
    fun `each day keeps the version it started with`() {
        val dir = File(context.filesDir, "d").apply { mkdirs() }
        var day = LocalDate.of(2026, 12, 1)
        val safe = SafeFile(File(dir, "x.json"), keepDays = 2) { day }
        safe.write("monday-1"); safe.write("monday-2")
        day = day.plusDays(1); safe.write("tuesday-1"); safe.write("tuesday-2")
        day = day.plusDays(1); safe.write("wednesday")
        day = day.plusDays(1); safe.write("thursday")
        val kept = File(dir, "backups").listFiles()!!.map { it.name to it.readText() }.toMap()
        assertEquals("the last version before today", "wednesday", kept["x.json.prev"])
        assertEquals("what Thursday started with", "wednesday", kept["x.json.2026-12-04"])
        assertEquals("what Wednesday started with", "tuesday-2", kept["x.json.2026-12-03"])
        assertFalse("older days are pruned", kept.containsKey("x.json.2026-12-02"))
    }

    @Test
    fun `a backup brings everything back to an empty app`() {
        val repo = roster()
        repo.setDone(repo.load()[0].id, Milestone.D30, today)
        repo.setContact("ICU", "Sam Lee", "sam.lee@hospital.org")
        TaskRepository(context).add("Call Kim back", today)
        val backup = Backup.bundle(context)
        assertTrue(Backup.hasData(context))

        // The app is uninstalled and installed again: nothing is there.
        context.filesDir.listFiles()!!.forEach { it.deleteRecursively() }
        assertTrue(HireRepository(context).load().isEmpty())
        assertFalse("an empty app has nothing to back up, so it never replaces a good backup", Backup.hasData(context))

        val r = Backup.restore(context, backup)
        assertEquals(2, r.hires); assertEquals(1, r.followUps)
        val hires = HireRepository(context).load()
        assertEquals(listOf("Dana Okafor", "Priya Shah"), hires.map { it.name })
        assertEquals("what was marked received is still marked", setOf("30d"), hires[0].done.keys)
        assertEquals("Sam Lee", HireRepository(context).contact("ICU")?.name)
        assertEquals("Call Kim back", TaskRepository(context).load().single().text)

        val wrong = try { Backup.restore(context, "{\"hello\":1}"); "" } catch (e: IllegalArgumentException) { e.message.orEmpty() }
        assertTrue(wrong.contains("isn't a Shachiku backup"))
        assertEquals("a wrong file changes nothing", 2, HireRepository(context).load().size)
    }
}
