package com.professionalgoat.checkins

import androidx.test.core.app.ApplicationProvider
import com.professionalgoat.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * The phone's code against a real site running the Goat Drop plugin. Skipped
 * unless GOAT_DROP_SITE and GOAT_DROP_CODE are set (a local WordPress and the
 * setup code from its settings screen), because it needs one to talk to.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DropLiveTest {

    @Test
    fun `pair, receive what a browser would send, review, reset`() {
        val site = System.getenv("GOAT_DROP_SITE").orEmpty()
        val code = System.getenv("GOAT_DROP_CODE").orEmpty()
        assumeTrue("no site to test against", site.isNotBlank() && code.isNotBlank())
        val settings = Settings(ApplicationProvider.getApplicationContext())

        val words = java.io.File("src/main/assets/drop-words.txt").readLines().filter { it.isNotBlank() }
        val wrong = try { DropInbox.pair(settings, site, "wrongwrongwr", words); "" } catch (e: DropException) { e.message.orEmpty() }
        assertTrue(wrong, wrong.contains("setup code"))
        assertFalse(settings.dropPaired)

        DropInbox.pair(settings, site, code, words)
        val link = DropInbox.link(settings)
        assertTrue(settings.dropPaired)
        // The passphrase alone leads to this phone's channel and key: that is what typing it on the page relies on.
        assertEquals(6, settings.dropPassphrase.split(" ").size)
        assertEquals(Drop.Derived(settings.dropKey, settings.dropChannel), Drop.derive(settings.dropPassphrase, settings.dropDoor))
        System.getenv("GOAT_DROP_OUT")?.let { java.io.File(it).writeText("${settings.dropDoor}\n${settings.dropPassphrase}\n${settings.dropChannel}\n${settings.dropKey}\n${settings.dropTake}\n") }
        assertTrue(link, link.startsWith("$site/?goat-drop=") && link.endsWith("#${settings.dropChannel}.${settings.dropKey}"))
        assertFalse("nothing waiting yet", DropInbox.collect(settings))

        // What the page does: encrypt with the key from the link, post the ciphertext.
        fun send(text: String) {
            val (iv, ct) = Drop.encrypt(settings.dropKey, settings.dropChannel, text)
            val c = URL(Drop.apiUrl(settings.dropSite, "/c/${settings.dropChannel}")).openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write("""{"iv":"$iv","ct":"$ct"}""".toByteArray()) }
            assertEquals(200, c.responseCode)
        }
        send("Name\tDepartment\tManager\tStart Date\nDana Okafor\tICU\tSam Lee\t11/3/2026")
        send("Priya Shah\tPharmacy\tKim Park\t11/10/2026")

        assertTrue(DropInbox.collect(settings))
        val hires = HireImport.parse(settings.dropPending, LocalDate.of(2026, 11, 30)).hires
        assertEquals(listOf("Dana Okafor", "Priya Shah"), hires.map { it.name })
        assertFalse("the site handed them over once", DropInbox.collect(settings))

        // Reset link: a new channel and key, no setup code needed, and the old channel is dead.
        val oldChannel = settings.dropChannel
        val oldPassphrase = settings.dropPassphrase
        DropInbox.pair(settings, site, null, words)
        assertFalse(DropInbox.link(settings) == link)
        assertFalse(settings.dropPassphrase == oldPassphrase)
        System.getenv("GOAT_DROP_OUT")?.let { java.io.File(it).writeText("${settings.dropDoor}\n${settings.dropPassphrase}\n${settings.dropChannel}\n${settings.dropKey}\n${settings.dropTake}\n") }

        // An update to the plugin: the site holds it, and this phone's say is what lets it be installed.
        // Run with a stand-in release being served (wordpress/goat-drop-test/stand-in-release.js) to exercise it.
        val client = DropClient(settings.dropSite)
        val expect = System.getenv("GOAT_DROP_EXPECT_UPDATE").orEmpty()
        if (expect.isBlank()) {
            assertEquals(null, client.updateStatus(settings.dropChannel, settings.dropTake, look = false).waiting)
        } else {
            val waiting = client.updateStatus(settings.dropChannel, settings.dropTake, look = true).waiting
            assertEquals(expect, waiting?.version)
            DropInbox.collect(settings)
            assertEquals("the phone hears of it when it collects", waiting, PortalUpdate.parse(settings.dropUpdate))
            val other = waiting!!.copy(sha256 = "0".repeat(64))
            val refused = try { client.decide(settings.dropChannel, settings.dropTake, other, approve = true); "" } catch (e: DropException) { e.message.orEmpty() }
            assertTrue(refused, refused.contains("no longer the one shown"))
            client.decide(settings.dropChannel, settings.dropTake, waiting, approve = true)
            val after = client.updateStatus(settings.dropChannel, settings.dropTake, look = false)
            assertEquals(expect, after.approved)
            assertEquals(null, after.waiting)
            DropInbox.collect(settings)
            assertEquals("once approved it is no longer asked about", "", settings.dropUpdate)
        }
        val c = URL(Drop.apiUrl(settings.dropSite, "/c/$oldChannel")).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write("""{"iv":"AAAAAAAAAAAAAAAA","ct":"AAAAAAAAAAAAAAAAAAAAAAAA"}""".toByteArray()) }
        assertEquals(404, c.responseCode)
    }
}
