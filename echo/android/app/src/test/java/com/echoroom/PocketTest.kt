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
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

/** The phone that is the room, as plain code: no phone needed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PocketTest {
    private val key = "0123456789abcdef".repeat(3)
    private val page = File("../../echo-room/room.php").readText().replace(Regex("^<\\?php[^\n]*\n"), "")

    private fun get(url: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        val code = c.responseCode
        return code to ((if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
    }

    @Test fun `the other phone's app runs the room on this one`() {
        val room = PocketRoom(key)
        val server = PocketServer(8043, room, page)
        try {
            val p = Pairing("http://127.0.0.1:8043/", key)
            assertEquals("nothing is there before launch", 404, get(p.site).first)
            assertEquals(404, get(p.site + "api/echo?s=x").first)

            var s = Control.call(p, Control.LAUNCH, Details("04", "back room <b>", "mind the cat", 30, true), 2.0)
            assertTrue(s.live && s.pocket)
            assertEquals(Details("04", "BACK ROOM", "mind the cat", 30, true), s.details)
            assertTrue(s.until > 0)

            val (code, html) = get(p.site + "anything/at/all")
            assertEquals(200, code)
            assertTrue("the page, with nothing left of the site's guard line", html.startsWith("<!doctype html>") && html.contains("nonce="))
            val (c2, json) = get(p.site + "api/echo?s=" + "a".repeat(32))
            assertEquals(200, c2)
            assertTrue(json, json.contains("\"tag\":\"BACK ROOM\"") && json.contains("\"here\":1"))

            s = Control.call(p, Control.SAVE, s.details.copy(open = false))
            assertFalse(s.details.open)
            s = Control.call(p, Control.STATUS)
            assertEquals(1, s.here)
            assertFalse(Control.call(p, Control.VANISH).live)
            assertEquals("gone again", 404, get(p.site).first)

            val wrong = runCatching { Control.call(p.copy(key = "f".repeat(48)), Control.STATUS) }.exceptionOrNull()
            assertTrue(wrong?.message, wrong?.message?.contains("no longer paired") == true)
        } finally { server.stop() }
    }

    @Test fun `a phone checking whether it is online is sent to the room`() {
        val room = PocketRoom(key).apply { launch(0.0) }
        val server = PocketServer(8044, room, page)
        try {
            // Said by hand, so that the name asked for is another site's.
            val answer = java.net.Socket("127.0.0.1", 8044).use {
                it.getOutputStream().write("GET /generate_204 HTTP/1.1\r\nHost: connectivitycheck.gstatic.com\r\n\r\n".toByteArray())
                it.getInputStream().readBytes().toString(Charsets.UTF_8)
            }
            assertTrue(answer, answer.startsWith("HTTP/1.1 302 ") && answer.contains("Location: http://127.0.0.1:8044/\r\n"))
        } finally { server.stop() }
    }

    @Test fun `every name is answered with this phone`() {
        val dns = PocketDns(5354, "192.168.43.1")
        try {
            fun ask(type: Int): ByteArray {
                val q = byteArrayOf(0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 7) + "captive".toByteArray() + byteArrayOf(5) + "apple".toByteArray() +
                    byteArrayOf(3) + "com".toByteArray() + byteArrayOf(0, 0, type.toByte(), 0, 1)
                DatagramSocket().use { s ->
                    s.soTimeout = 3000
                    s.send(DatagramPacket(q, q.size, InetAddress.getByName("127.0.0.1"), 5354))
                    val p = DatagramPacket(ByteArray(512), 512)
                    s.receive(p)
                    return p.data.copyOf(p.length)
                }
            }
            val a = ask(1)
            assertEquals(1, a[7].toInt())
            assertEquals(listOf(192, 168, 43, 1), a.takeLast(4).map { it.toInt() and 0xff })
            assertEquals("no address of the newer kind is offered", 0, ask(28)[7].toInt())
            assertNull(PocketDns.answer(byteArrayOf(1, 2, 3), "192.168.43.1"))
        } finally { dns.stop() }
    }

    @Test fun `a guest who says no is left alone, and a wipe forgets it`() {
        val room = PocketRoom(key).apply { launch(0.0) }
        assertFalse(room.turnedAway("192.168.43.7"))
        room.turnAway("192.168.43.7")
        assertTrue(room.turnedAway("192.168.43.7"))
        assertFalse(room.turnedAway("192.168.43.8"))
        room.wipe()
        assertFalse(room.turnedAway("192.168.43.7"))
    }

    /** The whole start path a phone takes: the service comes up, the room opens, and stopping it ends the room. */
    @Test fun `the service starts the room with no network at all and ends it when stopped`() {
        val service = org.robolectric.Robolectric.buildService(PocketService::class.java).create()
        service.startCommand(0, 1)
        val until = System.currentTimeMillis() + 8000
        while (!Pocket.status.running && Pocket.status.problem.isEmpty() && System.currentTimeMillis() < until) Thread.sleep(50)
        assertTrue(Pocket.status.problem, Pocket.status.running)
        assertEquals(200, (java.net.URL("http://127.0.0.1:${Pocket.PORT}/").openConnection() as java.net.HttpURLConnection).responseCode)
        service.destroy()
        assertFalse(Pocket.status.running)
    }

    /**
     * Holds the room open for the outside tests (test/api-test.js, test/browser-test.js):
     *   ECHO_POCKET_SERVE=240 ECHO_GAP_MS=600 ./gradlew testDebugUnitTest --tests '*PocketTest*'
     */
    @Test fun `serve for the outside tests`() {
        val seconds = System.getenv("ECHO_POCKET_SERVE")?.toLongOrNull()
        assumeTrue("ECHO_POCKET_SERVE not set", seconds != null)
        val room = PocketRoom(key).apply { gap = System.getenv("ECHO_GAP_MS")?.toLongOrNull() ?: 3000; apply(Details(note = "the last train has gone")); launch(0.0) }
        val server = PocketServer(8042, room, page)
        try { Thread.sleep(seconds!! * 1000) } finally { server.stop() }
    }
}
