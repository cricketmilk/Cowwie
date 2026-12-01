package com.professionalgoat.ui

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import com.professionalgoat.ReportActivity
import com.professionalgoat.checkins.EmailDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * What the app hands to a mail app when a workbook is sent. This cannot show
 * that a particular mail app keeps the attachment; it shows that what leaves
 * the app is a plain "send this file" addressed to the mail app itself, with
 * the file on it and permission to read it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SendEmailTest {

    private val xlsx = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    /**
     * The file provider remembers each app folder's location for the life of
     * the process, and every test here gets fresh app storage somewhere new:
     * make it look again. (On a phone the folders never move.)
     */
    @org.junit.Before
    fun forgetProviderPaths() {
        val cache = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null)
        @Suppress("UNCHECKED_CAST") (cache as MutableMap<Any, Any>).clear()
    }

    private fun installMailApp(activity: ComponentActivity, pkg: String) {
        val pm = shadowOf(activity.packageManager)
        val compose = ComponentName(pkg, "$pkg.Compose")
        pm.addActivityIfNotPresent(compose)
        pm.addIntentFilterForActivity(compose, IntentFilter(Intent.ACTION_SENDTO).apply { addCategory(Intent.CATEGORY_DEFAULT); addDataScheme("mailto") })
        pm.addIntentFilterForActivity(compose, IntentFilter(Intent.ACTION_SEND).apply { addCategory(Intent.CATEGORY_DEFAULT); addDataType("*/*") })
    }

    @Test
    fun `a workbook goes to the mail app as a plain send, with the file and leave to read it`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        installMailApp(activity, "mail.app")
        val file = ReportActivity.reportFile(activity, "New Hire Check-in Trackers - 2026-12-01", "xlsx").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        sendEmail(activity, EmailDraft("me@work.org", "Trackers", "body"), listOf(file), xlsx)

        val sent = shadowOf(activity).nextStartedActivity
        assertNotNull("something was started", sent)
        assertEquals(Intent.ACTION_SEND, sent.action)
        assertEquals("addressed to the mail app itself", "mail.app", sent.`package`)
        assertNull("no mailto selector: that is what sent it to a screen that drops attachments", sent.selector)
        val stream = IntentCompat.getParcelableExtra(sent, Intent.EXTRA_STREAM, Uri::class.java)
        assertNotNull("the file is on the intent", stream)
        assertTrue(stream.toString(), stream.toString().startsWith("content://") && stream.toString().endsWith(".xlsx"))
        assertEquals("and in its clip, which is what carries the grant", stream, sent.clipData?.getItemAt(0)?.uri)
        assertTrue("with leave to read it", sent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(listOf("me@work.org"), sent.getStringArrayExtra(Intent.EXTRA_EMAIL)?.toList())
        assertEquals("Trackers", sent.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals("body", sent.getStringExtra(Intent.EXTRA_TEXT))
        // The file can really be opened through that address.
        assertEquals(3, activity.contentResolver.openInputStream(stream!!)!!.use { it.readBytes().size })
        // And when no mail app answers for that address form, the ordinary share sheet is used instead.
        shadowOf(activity.packageManager).removeActivity(ComponentName("mail.app", "mail.app.Compose"))
        sendEmail(activity, EmailDraft("", "s", "b"), listOf(file), xlsx)
        val fallback = shadowOf(activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, fallback.action)
        val inner = IntentCompat.getParcelableExtra(fallback, Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, inner.action)
        assertNotNull(IntentCompat.getParcelableExtra(inner, Intent.EXTRA_STREAM, Uri::class.java))
    }
}
