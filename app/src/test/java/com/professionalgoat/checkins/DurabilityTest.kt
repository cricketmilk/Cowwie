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

    // ------------------------------------------------------------ encryption

    /** A key of our own for the test: the phone's secure hardware is not here. */
    private fun withKey(block: () -> Unit) {
        val before = com.professionalgoat.data.Vault.keySource
        val key = javax.crypto.spec.SecretKeySpec(ByteArray(32) { (it * 7 + 3).toByte() }, "AES")
        com.professionalgoat.data.Vault.keySource = { key }
        try { block() } finally { com.professionalgoat.data.Vault.keySource = before }
    }

    @Test
    fun `what is stored on the phone is sealed, and files from before are still read`() {
        // Saved by an earlier version, in the clear.
        val repo = roster()
        val file = File(context.filesDir, "hires.json")
        assertTrue("written before there was a key: plain", file.readText().contains("Dana Okafor"))

        withKey {
            // Read as it is, then sealed by the next save.
            assertEquals(listOf("Dana Okafor", "Priya Shah"), HireRepository(context).load().map { it.name })
            HireRepository(context).setDone(repo.load()[0].id, Milestone.D30, today)
            val onDisk = file.readText()
            assertTrue(onDisk, onDisk.startsWith("SHK1:"))
            assertFalse("no name is readable in the file", onDisk.contains("Okafor") || onDisk.contains("Dana"))
            assertFalse("nor in the copy kept of the previous version, once it has turned over", File(context.filesDir, "backups/hires.json.prev").let { f ->
                HireRepository(context).setDone(repo.load()[0].id, Milestone.D60, today); f.readText().contains("Okafor")
            })
            val back = HireRepository(context).load()
            assertEquals(listOf("Dana Okafor", "Priya Shah"), back.map { it.name })
            assertEquals(setOf("30d", "60d"), back[0].done.keys)
            // Two saves of the same list do not look alike on disk.
            val a = com.professionalgoat.data.Vault.seal("same"); val b = com.professionalgoat.data.Vault.seal("same")
            assertFalse(a == b); assertEquals("same", com.professionalgoat.data.Vault.open(b))
        }

        // Nothing from before is left in the clear either: not the live file, not any kept copy.
        val everything = context.filesDir.walkTopDown().filter { it.isFile }.toList()
        assertTrue(everything.size >= 3)
        assertTrue(everything.joinToString { it.name }, everything.none { it.readText().contains("Okafor") })

        // Without the key (another phone, or the files copied off this one) nothing can be read,
        // and the unreadable file is kept, not overwritten with an empty list.
        val sealed = file.readText()
        assertTrue(HireRepository(context).load().isEmpty())
        assertTrue(context.filesDir.listFiles()!!.any { it.name.startsWith("hires.json.corrupt-") && it.readText() == sealed })
    }

    @Test
    fun `the backup that leaves the app is sealed with the passphrase`() {
        val repo = roster()
        repo.setDone(repo.load()[0].id, Milestone.D30, today)
        TaskRepository(context).add("Call Kim back", today)
        assertNull("no passphrase, no backup outside the app", Backup.sealedBundle(context))
        assertFalse(Backup.protected(context))

        Backup.setPassphrase(context, "correct horse battery")
        assertTrue(Backup.protected(context))
        val file = Backup.sealedBundle(context)!!
        assertTrue(Backup.isSealed(file))
        assertFalse("nothing readable in the file", file.contains("Okafor") || file.contains("Kim") || file.contains("hires"))
        assertFalse("each backup is sealed afresh", file == Backup.sealedBundle(context))

        // A new phone: nothing on it, and none of this phone's keys.
        context.filesDir.listFiles()!!.forEach { it.deleteRecursively() }
        context.getSharedPreferences("cowwie", 0).edit().clear().commit()

        val missing = try { Backup.restore(context, file); "restored" } catch (e: Backup.NeedsPassphrase) { "asks" }
        assertEquals("asks", missing)
        val wrong = try { Backup.restore(context, file, "not the passphrase"); "" } catch (e: IllegalArgumentException) { e.message.orEmpty() }
        assertTrue(wrong, wrong.contains("doesn't open"))
        assertTrue("a wrong passphrase changes nothing", HireRepository(context).load().isEmpty())
        val tampered = try { Backup.restore(context, file.replaceFirst("\"ct\": \"", "\"ct\": \"A"), "correct horse battery"); "" } catch (e: IllegalArgumentException) { e.message.orEmpty() }
        assertTrue("an altered file is refused", tampered.isNotEmpty())

        val r = Backup.restore(context, file, "correct horse battery")
        assertEquals(2, r.hires); assertEquals(1, r.followUps)
        assertEquals(setOf("30d"), HireRepository(context).load().first { it.name == "Dana Okafor" }.done.keys)
    }
}
