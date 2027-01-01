package com.echoroom.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.echoroom.Details
import com.echoroom.RoomStatus
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneId

/** Renders the real screen to app/build/outputs/roborazzi so it can be looked at without a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1500dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String, s: ScreenState) {
        rule.setContent { EchoTheme { RoomScreen(s, Actions()) } }
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private val details = Details("04", "SPEQI FREQI", "the last train has gone", 45, true)

    @Test fun unpaired() = shot("unpaired", ScreenState(hold = 0))

    @Test fun notThere() = shot("not-there", ScreenState(
        site = "https://example.com/", details = details, hold = 0,
        status = RoomStatus(false, details, 0, 0, 0, "https://example.com/04", ""),
    ))

    private fun liveAt(drawing: Int) = ScreenState(
        site = "https://example.com/", details = details, zone = ZoneId.of("UTC"), hold = drawing,
        status = RoomStatus(true, details, 1_800_000_000, 3, 12, "https://example.com/04", ""),
    )

    @Test fun live() = shot("live", liveAt(0))

    @Test fun host() = shot("host", ScreenState(
        details = details, hold = 0, pairLink = "echoroom://pair?u=http%3A%2F%2F192.168.43.12%3A8040%2F&k=" + "0123456789abcdef".repeat(3),
        host = com.echoroom.HostStatus(running = true, hotspot = "192.168.167.1", wifi = "192.168.43.12", rooted = true, here = 4, said = 9),
    ))

    @Test fun hostNotStarted() = shot("host-not-started", ScreenState(details = details, hold = 0, host = com.echoroom.HostStatus()))

    @Test fun hostNoNetwork() = shot("host-no-network", ScreenState(details = details, hold = 0, host = com.echoroom.HostStatus(running = true)))

    @Test fun crashReport() = shot("crash", ScreenState(hold = 0, crash = "Speqi Freqi 0.8.1, Android 14, LE2125\nthread main\njava.lang.IllegalStateException: example\n\tat com.echoroom.Example.run(Example.kt:12)"))

    @Test fun hostWithoutRoot() = shot("host-no-root", ScreenState(
        details = details, hold = 0,
        host = com.echoroom.HostStatus(running = true, hotspot = "192.168.167.1", rooted = false, here = 1, said = 0),
    ))

    /** The eight drawings of the wobble, one picture each, to be flicked through. */
    @Test fun wobble() {
        var drawing by mutableIntStateOf(0)
        rule.setContent { EchoTheme { RoomScreen(liveAt(drawing), Actions()) } }
        for (i in 0 until 8) {
            drawing = i
            rule.waitForIdle()
            rule.onRoot().captureRoboImage("build/outputs/roborazzi/wobble-$i.png")
        }
    }
}
