package com.professionalgoat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.os.Build
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.professionalgoat.checkins.DropInbox
import com.professionalgoat.checkins.PortalLink
import com.professionalgoat.checkins.PortalWatch
import com.professionalgoat.checkins.TalkLink
import com.professionalgoat.checkins.TalkStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.professionalgoat.data.Settings
import com.professionalgoat.desk.DeskLink
import com.professionalgoat.desk.DeskNotificationListener
import com.professionalgoat.ui.DashboardScreen
import com.professionalgoat.ui.GoatTheme
import com.professionalgoat.ui.HomeScreen

class MainActivity : ComponentActivity() {

    /** Bumped when the pairing changes so the dashboard restarts its desk loop. */
    private var deskKey by mutableIntStateOf(0)

    /** Bumped when the portal update notification is tapped, so Home opens the approval. */
    private var reviewUpdate by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Home draws under the bars and pads itself; the clock face hides them.
        WindowCompat.setDecorFitsSystemWindows(window, false)

        handlePairing(intent)
        handlePortal(intent)

        setContent {
            GoatTheme {
                // Android 13 and later ask before an app may notify. Asked once, when the portal is paired.
                val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
                LaunchedEffect(Unit) {
                    val settings = Settings(this@MainActivity)
                    if (settings.dropPaired && !settings.askedNotify && !PortalWatch.canNotify(this@MainActivity) && Build.VERSION.SDK_INT >= 33) {
                        settings.askedNotify = true
                        notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                PortalPulse()

                var hasPermission by remember { mutableStateOf(hasCalendarPermission()) }
                val launcher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted -> hasPermission = granted }

                // The always-on clock face is a mode of the same activity: Back leaves it.
                var clockFace by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(clockFace) { setAlwaysOn(clockFace) }

                if (clockFace) {
                    BackHandler { clockFace = false }
                    // A notification about a waiting update leads to Home, where it is approved.
                    LaunchedEffect(reviewUpdate) { if (reviewUpdate > 0) clockFace = false }
                    DashboardScreen(interactive = true, deskKey = deskKey, onDeskChanged = { deskKey++ })
                } else {
                    HomeScreen(
                        hasCalendar = hasPermission,
                        onGrantCalendar = { launcher.launch(Manifest.permission.READ_CALENDAR) },
                        onClockFace = { clockFace = true },
                        deskKey = deskKey,
                        onDeskChanged = { deskKey++ },
                        reviewUpdate = reviewUpdate,
                    )
                }
            }
        }
    }

    /** The clock face keeps the screen awake and hides the system bars; Home behaves like any app. */
    private fun setAlwaysOn(on: Boolean) {
        val bars = WindowInsetsControllerCompat(window, window.decorView)
        if (on) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            bars.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handlePairing(intent)
        handlePortal(intent)
    }

    override fun onResume() {
        super.onResume()
        // After a force-stop Android does not rebind the listener on its own.
        DeskNotificationListener.rebind(this)
        // While the app is closed, the site is looked in on about every fifteen minutes.
        if (Settings(this).dropPaired) PortalWatch.schedule(this) else PortalWatch.cancel(this)
    }

    private fun handlePortal(intent: Intent?) {
        if (intent?.getBooleanExtra(PortalWatch.EXTRA_REVIEW_UPDATE, false) == true) {
            intent.removeExtra(PortalWatch.EXTRA_REVIEW_UPDATE)
            reviewUpdate++
        }
    }

    /**
     * While this activity is in front, on Home or on the clock face, the phone tells the site it
     * is here every five seconds and takes whatever the computer sent. That is what holds the
     * computer's eye open, and what the eye here goes by.
     */
    @Composable
    private fun PortalPulse() {
        val context = LocalContext.current
        var tick by remember { mutableIntStateOf(0) }
        LifecycleResumeEffect(Unit) {
            tick++
            onPauseOrDispose { tick++ }
        }
        LaunchedEffect(tick) {
            if (tick % 2 == 0) return@LaunchedEffect // paused
            val settings = Settings(context)
            val store = TalkStore(context, settings)
            var round = 0
            while (settings.dropPaired) {
                val heard = withContext(Dispatchers.IO) {
                    // On the clock face nothing else collects, so an update waiting is asked after here too.
                    if (round % 6 == 0) { DropInbox.collect(settings); PortalWatch.announceUpdate(context, settings) }
                    TalkLink.sync(settings, store)
                }
                PortalLink.heard(settings, heard)
                round++
                delay(5_000)
            }
            PortalLink.here = false
        }
    }

    /** `goat://pair?token=...&host=...` from the desk's /pair page or its QR. */
    private fun handlePairing(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "goat") return
        val pairing = DeskLink.parse(data.toString())
        if (pairing == null) {
            Toast.makeText(this, "That pairing link carries no key.", Toast.LENGTH_LONG).show()
            return
        }
        Settings(this).pair(pairing.api, pairing.alts, pairing.token)
        DeskNotificationListener.kick()
        deskKey++
        Toast.makeText(this, "Paired with Ifreglen at ${pairing.api.removePrefix("http://")}", Toast.LENGTH_LONG).show()
        // Consume it: a rotation must not re-pair.
        intent.data = null
    }

    private fun hasCalendarPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
}
