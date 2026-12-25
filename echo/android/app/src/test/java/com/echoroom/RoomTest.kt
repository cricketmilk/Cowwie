package com.echoroom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomTest {
    private val key = "0123456789abcdef".repeat(3)

    @Test fun `a pairing link is read however it arrives`() {
        val p = Room.parsePairing("  echoroom://pair?u=https%3A%2F%2Fexample.com%2F&k=$key \n")!!
        assertEquals("https://example.com/", p.site)
        assertEquals(key, p.key)
        assertEquals("https://example.com/blog/", Room.parsePairing("echoroom://pair?k=$key&u=https%3A%2F%2Fexample.com%2Fblog")!!.site)
    }

    @Test fun `anything else is not a pairing link`() {
        assertNull(Room.parsePairing(null))
        assertNull(Room.parsePairing("https://example.com/04"))
        assertNull(Room.parsePairing("echoroom://pair?u=https%3A%2F%2Fexample.com%2F&k=short"))
        assertNull(Room.parsePairing("echoroom://pair?u=javascript%3Aalert(1)&k=$key"))
        assertNull(Room.parsePairing("echoroom://pair?u=https%3A%2F%2Fexample.com%2F%3Fx%3D1&k=$key"))
        assertNull(Room.parsePairing("echoroom://pair?k=$key"))
    }

    @Test fun `the address is what goes on the hotspot`() {
        assertEquals("example.com/04", Room.address("https://example.com/", "04"))
        assertEquals("example.com/blog/night", Room.address("https://example.com/blog/", "/night/"))
        assertEquals(14, Room.ssidBytes("example.com/04"))
        assertTrue(Room.ssidBytes("a-very-long-domain-name-indeed.example/04") > 32)
    }

    @Test fun `the site's answer is read`() {
        val s = Room.parseStatus("""{"ok":true,"live":true,"slug":"night","tag":"PLATFORM 9","note":"hi","ttl":20,"open":false,"until":1700000000,"now":1699990000,"here":3,"said":7,"url":"https://example.com/night","problem":""}""")
        assertTrue(s.live)
        assertEquals(Details("night", "PLATFORM 9", "hi", 20, false), s.details)
        assertEquals(1700000000L, s.until)
        assertEquals(3, s.here)
        assertEquals(7, s.said)
    }

    @Test fun `the share card is a picture of the right size`() {
        val bmp = Card.draw(org.robolectric.RuntimeEnvironment.getApplication(), "example.com/04", "MIDNIGHT LINK")
        assertEquals(1080, bmp.width)
        assertEquals(1350, bmp.height)
        val out = File("build/outputs/card").apply { mkdirs() }
        FileOutputStream(File(out, "card.png")).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * The app's own client against the real plugin. Runs when ECHO_PAIR holds the pairing line of
     * a local WordPress with the plugin active:  ECHO_PAIR='echoroom://pair?...' ./gradlew testDebugUnitTest
     */
    @Test fun `launch, change and vanish against a real site`() {
        val p = Room.parsePairing(System.getenv("ECHO_PAIR"))
        assumeTrue("ECHO_PAIR not set", p != null)
        p!!
        assertFalse(Control.call(p, Control.VANISH).live)

        var s = Control.call(p, Control.LAUNCH, Details("from-phone", "phone room", "sent by the app", 30, true), 2.0)
        assertTrue(s.live)
        assertEquals(Details("from-phone", "PHONE ROOM", "sent by the app", 30, true), s.details)
        assertTrue(s.until > 0)
        assertEquals(p.site + "from-phone", s.url)

        s = Control.call(p, Control.SAVE, s.details.copy(slug = "not ok!"))
        assertTrue(s.problem.contains("address"))
        assertEquals("from-phone", s.details.slug)

        s = Control.call(p, Control.STATUS)
        assertTrue(s.live)
        assertFalse(Control.call(p, Control.VANISH).live)

        val wrong = runCatching { Control.call(p.copy(key = "f".repeat(48)), Control.STATUS) }.exceptionOrNull()
        assertTrue(wrong?.message, wrong?.message?.contains("does not know this phone") == true)
    }
}
