package com.professionalgoat.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.professionalgoat.checkins.HireImport
import com.professionalgoat.data.HireRepository
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Renders the real screens to PNGs under app/build/outputs/roborazzi so they
 * can be looked at without a phone. Not a pixel comparison: nothing is
 * asserted about the images, they are there to be opened.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    /** With a dialog up there are two windows; this captures the screen as a person would see it. */
    private fun screenShot(name: String) = captureScreenRoboImage("build/outputs/roborazzi/$name.png")

    /** Taps without waiting for the UI to settle: a focused text field's cursor never does. */
    private fun tap(text: String) {
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(text).performClick()
        compose.mainClock.advanceTimeBy(600)
    }

    private fun seedHires() {
        val today = LocalDate.now()
        fun ago(days: Long) = today.minusDays(days).toString()
        // The payroll export's own columns: no manager, a rehire, and someone who has left.
        val parsed = HireImport.parse(
            "Name - Last\tName - First\tDepartment Desc\tHire Date\tNew Hire Date\tTermination Date\n" +
                "Nguyen\tTom\tEmergency\t${ago(195)}\t\t\n" +
                "Rahman\tAisha\tEmergency\t${ago(1500)}\t${ago(76)}\t${ago(900)}\n" +
                "Wells\tJordan\tEmergency\t${ago(50)}\t\t${ago(9)}\n" +
                "Okafor\tDana\tICU\t${ago(363)}\t\t\n" +
                "Shah\tPriya\tICU\t${ago(174)}\t\t\n" +
                "Bell\tMarcus\tICU\t${ago(97)}\t\t\n" +
                "Vasquez\tElena\tICU\t${ago(27)}\t\t\n" +
                "Liu\tGrace\tMed-Surg 4 West\t${ago(139)}\t\t\n" +
                "Adeyemi\tBen\tPharmacy\t${ago(13)}\t\t\n",
            today,
        ).hires
        val repo = HireRepository(ApplicationProvider.getApplicationContext())
        repo.setContact("Emergency", "Kim Park", "kim.park@mercygeneral.org")
        repo.addAll(parsed, markPastAsDone = true, today = today)
        // Leave a few things outstanding so the screen has something to say.
        val all = repo.load()
        fun undo(name: String, vararg m: com.professionalgoat.checkins.Milestone) =
            all.first { it.name == name }.let { h -> m.forEach { repo.setDone(h.id, it, null) } }
        undo("Priya Shah", com.professionalgoat.checkins.Milestone.D90, com.professionalgoat.checkins.Milestone.EVAL90)
        undo("Aisha Rahman", com.professionalgoat.checkins.Milestone.D60)
    }

    @Test
    fun checkIns() {
        seedHires()
        compose.setContent { GoatTheme { CheckInsScreen(onBack = {}) } }
        shot("checkins")
    }

    @Test
    fun checkInsEmpty() {
        compose.setContent { GoatTheme { CheckInsScreen(onBack = {}) } }
        shot("checkins-empty")
    }

    private val zone = java.time.ZoneId.systemDefault()
    private fun at(h: Int, m: Int = 0) = LocalDate.now().atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun home() {
        seedHires()
        val today = LocalDate.now()
        val state = HomeState(
            now = today.atTime(9, 35),
            hasCalendar = true,
            events = listOf(
                com.professionalgoat.data.CalendarEvent("HR standup", at(9), at(9, 30), false, 0),
                com.professionalgoat.data.CalendarEvent("New hire orientation: benefits walkthrough", at(10), at(11, 30), false, 0),
                com.professionalgoat.data.CalendarEvent("Interview: RN, Med-Surg", at(13), at(14), false, 0),
                com.professionalgoat.data.CalendarEvent("1:1 with Renee", at(15, 30), at(16), false, 0),
            ),
            tasks = listOf(
                com.professionalgoat.data.Task("1", "Send Dana the offer letter", today.minusDays(1).toEpochDay(), null, false, 0, null),
                com.professionalgoat.data.Task("2", "Call Kim back about the 60-day form", today.toEpochDay(), null, false, 0, null),
                com.professionalgoat.data.Task("3", "Order badges for Monday's cohort", today.plusDays(3).toEpochDay(), null, false, 0, null),
            ),
            people = emptyList(),
            hires = HireRepository(ApplicationProvider.getApplicationContext()).load(),
            briefs = emptyList(),
            deskState = DeskState.Reachable,
            digest = "3 of 4 events left · free after 4:00 PM · 1 overdue follow-up",
            version = "0.6.0",
        )
        compose.setContent { GoatTheme { HomeContent(state, HomeActions()) } }
        shot("home")
        compose.onNode(hasScrollAction()).performScrollToIndex(6)
        shot("home-bottom")
    }

    @Test
    fun homeFirstRun() {
        val state = HomeState(
            now = LocalDate.now().atTime(14, 5), hasCalendar = false, events = emptyList(), tasks = emptyList(),
            people = emptyList(), hires = emptyList(), briefs = emptyList(), deskState = DeskState.Unlinked,
            digest = "Nothing on the calendar today.", version = "0.6.0",
        )
        compose.setContent { GoatTheme { HomeContent(state, HomeActions()) } }
        shot("home-first-run")
    }

    private fun pairDropForShow(pending: String) {
        val settings = com.professionalgoat.data.Settings(ApplicationProvider.getApplicationContext())
        // No network in the test: the screen must sit happily while the site cannot be reached.
        settings.setDrop("https://llluminarium.com", "k7m2p9x4q8w3n6v5b2c7z4r9t3y8", "k7m2p9", "n3-KZ7bBJnOKg3jfHPdnNg", "nh6B854sDDUJqXCPDgqz9En3ZM8frpgH2kyazT9e1iU", "take", "velvet orbit canyon lantern maple thunder")
        settings.dropPending = pending
    }

    @Test
    fun checkInsReceived() {
        seedHires()
        pairDropForShow("Name\tDepartment\tManager\tStart Date\nRosa Alvarez\tICU\tSam Lee\t12/7/2026\nWei Chen\tPharmacy\tLuis Ortega\t12/7/2026\nNoah Patel\tEmergency\tKim Park\t12/14/2026")
        compose.setContent { GoatTheme { CheckInsScreen(onBack = {}) } }
        shot("checkins-received")
        tap("3 new hires received from your computer")
        screenShot("checkins-received-review")
    }

    @Test
    fun dropSetupAndLink() {
        compose.setContent { GoatTheme { CheckInsScreen(onBack = {}) } }
        tap("Set up paste from computer")
        screenShot("drop-setup")
    }

    @Test
    fun dropLink() {
        pairDropForShow("")
        compose.setContent { GoatTheme { CheckInsScreen(onBack = {}) } }
        tap("Paste from my computer")
        screenShot("drop-link")
    }

    @Test
    fun importColumns() {
        // Rows as copied from the payroll sheet, without their header.
        pairDropForShow("Okafor\tDana\tICU\t11/3/2026\t\t\nShah\tPriya\tICU\t3/14/2019\t10/5/2026\t6/30/2022\nBell\tMarcus\tPharmacy\t9/8/2026\t\t11/20/2026")
        compose.setContent { GoatTheme { CheckInsScreen(onBack = {}) } }
        tap("3 new hires received from your computer")
        screenShot("import-columns")
    }
}
