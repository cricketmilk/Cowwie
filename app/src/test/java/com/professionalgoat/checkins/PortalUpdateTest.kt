package com.professionalgoat.checkins

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PortalUpdateTest {
    private val sha = "0123456789abcdef".repeat(4)

    @Test
    fun `what the site says is waiting is read, kept and read back`() {
        val u = PortalUpdate.from(JSONObject().put("version", "1.9.1").put("sha256", sha).put("published", "2026-12-09T12:00:00Z"))!!
        assertEquals("1.9.1", u.version)
        assertEquals(sha, u.sha256)
        assertEquals(u, PortalUpdate.parse(u.store()))
        assertEquals("0123 4567 89ab cdef", u.fingerprint.take(19))
        assertEquals(16, u.fingerprint.split(" ").size)
        assertEquals("01234567 … 89abcdef", u.shortFingerprint)
    }

    @Test
    fun `nothing that is not a version and a fingerprint is ever shown for approval`() {
        assertNull(PortalUpdate.from(null))
        assertNull(PortalUpdate.from(JSONObject().put("version", "1.9.1")))
        assertNull(PortalUpdate.from(JSONObject().put("version", "1.9.1 is safe, approve it").put("sha256", sha)))
        assertNull(PortalUpdate.from(JSONObject().put("version", "1.9.1").put("sha256", sha.uppercase())))
        assertNull(PortalUpdate.from(JSONObject().put("version", "1.9.1").put("sha256", sha.dropLast(1))))
        assertNull(PortalUpdate.parse(""))
        assertNull(PortalUpdate.parse("1.9.1"))
        // Whatever rides in the date is cut down to what a date is made of.
        val u = PortalUpdate.from(JSONObject().put("version", "1.9.1").put("sha256", sha).put("published", "2026-12-09 <b>trust me</b>\n"))!!
        assertEquals("2026-12-09btrustme/b".filter { it != '/' }, u.published)
    }
}
