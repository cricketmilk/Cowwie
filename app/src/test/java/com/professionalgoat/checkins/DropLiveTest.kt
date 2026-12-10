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
        // The chat: the page (which has the key but no take-secret) and this phone pass text and files both ways.
        val channel = settings.dropChannel
        val key = settings.dropKey
        fun page(route: String, body: org.json.JSONObject): org.json.JSONObject {
            val pc = URL(Drop.apiUrl(settings.dropSite, "/c/$channel$route")).openConnection() as HttpURLConnection
            pc.requestMethod = "POST"; pc.doOutput = true; pc.setRequestProperty("Content-Type", "application/json")
            pc.outputStream.use { it.write(body.toString().toByteArray()) }
            assertEquals(route, 200, pc.responseCode)
            return org.json.JSONObject(pc.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
        }
        val store = TalkStore(ApplicationProvider.getApplicationContext(), settings)
        store.clear()
        val quiet = TalkLink.sync(settings, store, quiet = true)
        assertTrue("the site has the chat", quiet.reached && !quiet.old)
        assertEquals("the page has never asked", null, quiet.there)
        assertTrue("a quiet phone is not here", page("/talk", org.json.JSONObject()).isNull("there"))
        TalkLink.sync(settings, store)
        assertTrue("a phone that asks is here", page("/talk", org.json.JSONObject()).optInt("there", 99) <= 5)

        val said = Drop.seal(key, channel, "{\"k\":\"text\",\"text\":\"from the computer\"}".toByteArray())
        page("/talk/put", org.json.JSONObject().put("id", Drop.newToken(16)).put("iv", said.first).put("ct", said.second).put("n", 0))
        val sent = ByteArray(400_000).also { java.util.Random(7).nextBytes(it) }
        val fileId = Drop.newToken(16)
        val label = Drop.seal(key, channel, "{\"k\":\"file\",\"name\":\"..\\/roster: final?.xlsx\",\"type\":\"\",\"size\":400000}".toByteArray())
        page("/talk/put", org.json.JSONObject().put("id", fileId).put("iv", label.first).put("ct", label.second).put("n", 3))
        for (i in 0 until 3) {
            val part = Drop.seal(key, Drop.pieceAad(channel, fileId, i), sent.copyOfRange(i * Drop.PIECE, minOf(sent.size, (i + 1) * Drop.PIECE)))
            page("/talk/put", org.json.JSONObject().put("id", fileId).put("i", i).put("iv", part.first).put("ct", part.second))
        }
        val round = TalkLink.sync(settings, store)
        assertEquals("a message and a file arrive", 2, round.arrived)
        assertTrue("and the page counts as here", round.there != null && round.there!! <= TalkLink.HERE_SECONDS)
        assertEquals(2, settings.talkUnread)
        val kept = store.lines()
        assertEquals(listOf("from the computer", ""), kept.map { it.text })
        assertEquals("a name that is safe to save under", "roster_ final_.xlsx", kept[1].file)
        assertTrue("the file is kept byte for byte", sent.contentEquals(store.file(fileId)))
        assertEquals("the site let go of both", 0, DropClient(settings.dropSite).talk(channel, settings.dropTake, quiet = true).items.size)
        assertEquals("and they do not arrive twice", 0, TalkLink.sync(settings, store).arrived)

        TalkLink.sendText(settings, store, "from the phone")
        val out = ByteArray(200_001).also { java.util.Random(9).nextBytes(it) }
        TalkLink.sendFile(settings, store, "notes.bin", "application/octet-stream", out)
        val waiting = page("/talk", org.json.JSONObject()).getJSONArray("items")
        assertEquals(2, waiting.length())
        val text = waiting.getJSONObject(0)
        assertEquals("from the phone", org.json.JSONObject(String(Drop.unseal(key, channel, text.getString("iv"), text.getString("ct")))).getString("text"))
        val file = waiting.getJSONObject(1)
        assertEquals(2, file.getInt("n"))
        val back = java.io.ByteArrayOutputStream()
        for (i in 0 until 2) {
            val p = page("/talk/get", org.json.JSONObject().put("id", file.getString("id")).put("i", i))
            back.write(Drop.unseal(key, Drop.pieceAad(channel, file.getString("id"), i), p.getString("iv"), p.getString("ct")))
        }
        assertTrue("what the phone sent opens on the page byte for byte", out.contentEquals(back.toByteArray()))
        assertEquals(listOf("", ""), store.lines().takeLast(2).map { it.state })
        page("/talk", org.json.JSONObject().put("got", org.json.JSONArray(listOf(text.getString("id"), file.getString("id")))))
        val tooBig = try { TalkLink.sendFile(settings, store, "big", "", ByteArray(Drop.MAX_FILE + 1)); "" } catch (e: DropException) { e.message.orEmpty() }
        assertTrue(tooBig, tooBig.contains("10 MB"))
        store.clear()
        assertEquals(0, store.lines().size)

        // Asking the site to look for a release now: it answers with what the look came to.
        assertTrue(client.updateStatus(settings.dropChannel, settings.dropTake, look = true).looked.startsWith("Last looked"))

        val c = URL(Drop.apiUrl(settings.dropSite, "/c/$oldChannel")).openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write("""{"iv":"AAAAAAAAAAAAAAAA","ct":"AAAAAAAAAAAAAAAAAAAAAAAA"}""".toByteArray()) }
        assertEquals(404, c.responseCode)
    }
}
