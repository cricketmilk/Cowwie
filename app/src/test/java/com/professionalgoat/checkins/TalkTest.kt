package com.professionalgoat.checkins

import androidx.test.core.app.ApplicationProvider
import com.professionalgoat.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TalkTest {

    @Test
    fun `a file name from the other side is made safe to save under`() {
        assertEquals("passwd", TalkLine.safeName("../../etc/passwd"))
        assertEquals("report.xlsx", TalkLine.safeName("C:\\Users\\me\\report.xlsx"))
        assertEquals("a_b_c_.txt", TalkLine.safeName("a:b*c?.txt"))
        assertEquals("file", TalkLine.safeName("   "))
        assertEquals("file", TalkLine.safeName(".."))
        assertEquals(120, TalkLine.safeName("x".repeat(400)).length)
    }

    @Test
    fun `the conversation and its files are kept, in order, and cleared together`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val settings = Settings(context)
        val store = TalkStore(context, settings)
        store.clear()
        store.add(TalkLine("id-one-0000000000", mine = true, text = "first", state = "sending"))
        store.add(TalkLine("id-two-0000000000", mine = false, file = "scan.pdf", size = 5))
        store.putFile("id-two-0000000000", byteArrayOf(1, 2, 3, 4, 5))
        store.setState("id-one-0000000000", "")

        val again = TalkStore(context, settings).lines()
        assertEquals(listOf("first", ""), again.map { it.text })
        assertEquals("", again[0].state)
        assertTrue(again[1].isFile && !again[1].mine)
        assertTrue(byteArrayOf(1, 2, 3, 4, 5).contentEquals(store.file("id-two-0000000000")))
        assertTrue(store.has("id-two-0000000000"))
        assertNull("a file is bound to its own line", store.file("id-one-0000000000"))

        store.add(TalkLine("id-one-0000000000", mine = true, text = "first, again"))
        assertEquals("a line is never kept twice", 2, store.lines().size)

        store.clear()
        assertEquals(0, store.lines().size)
        assertNull(store.file("id-two-0000000000"))
    }

    @Test
    fun `an update is announced once for each version`() {
        val u = PortalUpdate.parse("1.12.0\n" + "a".repeat(64) + "\n2026-12-09")
        assertTrue(PortalWatch.shouldAnnounce(u, ""))
        assertTrue(PortalWatch.shouldAnnounce(u, "1.11.0"))
        assertFalse(PortalWatch.shouldAnnounce(u, "1.12.0"))
        assertFalse(PortalWatch.shouldAnnounce(null, ""))
    }

    @Test
    fun `what is sealed for one piece does not open as another`() {
        val key = Drop.newToken(32)
        val (iv, ct) = Drop.seal(key, Drop.pieceAad("chan", "file", 0), byteArrayOf(9, 9, 9))
        assertTrue(byteArrayOf(9, 9, 9).contentEquals(Drop.unseal(key, Drop.pieceAad("chan", "file", 0), iv, ct)))
        val moved = try { Drop.unseal(key, Drop.pieceAad("chan", "file", 1), iv, ct); true } catch (_: Exception) { false }
        assertFalse(moved)
    }
}
