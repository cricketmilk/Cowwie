package com.echoroom

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.echoroom.ui.Actions
import com.echoroom.ui.EchoTheme
import com.echoroom.ui.RoomScreen
import com.echoroom.ui.ScreenState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    /** A pairing link that opened the app, until it has been taken. */
    private val incoming = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // If the app ever closes unexpectedly, keep the reason, so the next launch can show it.
        val report = java.io.File(filesDir, "crash.txt")
        val before = Thread.getDefaultUncaughtExceptionHandler()
        if (before !is CrashKeeper) Thread.setDefaultUncaughtExceptionHandler(CrashKeeper(report, runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "", before))
        incoming.value = intent?.dataString
        setContent { EchoTheme { App(incoming) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        incoming.value = intent.dataString
    }
}

/** Writes what went wrong to a private file, then lets the app close as it otherwise would. */
class CrashKeeper(private val file: java.io.File, private val version: String, private val next: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(t: Thread, e: Throwable) {
        runCatching {
            file.writeText("Speqi Freqi $version, Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}\nthread ${t.name}\n" +
                android.util.Log.getStackTraceString(e).take(6000))
        }
        next?.uncaughtException(t, e)
    }
}

@Composable
private fun App(incoming: MutableState<String?>) {
    val context = LocalContext.current
    val store = remember { Store(context) }
    val scope = rememberCoroutineScope()
    var pairing by remember { mutableStateOf(store.pairing()) }
    var state by remember { mutableStateOf(ScreenState(site = pairing?.site, details = store.details(), hours = store.hours())) }
    // True while the fields hold something the site has not been sent, so a refresh does not overwrite typing.
    var edited by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf(store.host()) }
    var hostStatus by remember { mutableStateOf(Pocket.status) }
    // While this phone is the room, look at how it is doing every two seconds.
    LaunchedEffect(host) {
        while (host) {
            hostStatus = Pocket.status
            delay(2000)
        }
    }
    val hostAddress = hostStatus.wifi ?: hostStatus.hotspot
    val crashFile = remember { java.io.File(context.filesDir, "crash.txt") }
    var crash by remember { mutableStateOf(runCatching { crashFile.readText() }.getOrDefault("")) }
    var notice by remember { mutableStateOf("") }
    var signText by remember { mutableStateOf(store.signText()) }
    val askBluetooth = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { got ->
        notice = if (got.values.all { it }) Sign.show(context, store, signText.trim().ifEmpty { state.details.tag }) else "Bluetooth permission is needed to change the name."
    }

    fun pair(text: String) {
        val p = Room.parsePairing(text)
        if (p == null) {
            state = state.copy(problem = "That is not a pairing link. Pairing links start with echoroom://pair")
            return
        }
        store.savePairing(p)
        pairing = p
        edited = false
        state = ScreenState(site = p.site, details = store.details(), hours = store.hours())
    }

    fun run(action: String, sendDetails: Boolean) {
        val p = pairing ?: return
        if (state.busy) return
        state = state.copy(busy = true, problem = "")
        scope.launch {
            state = try {
                val s = withContext(Dispatchers.IO) {
                    Control.call(p, action, if (sendDetails) state.details else null, if (action == Control.LAUNCH) state.hours else null)
                }
                if (sendDetails && s.problem.isEmpty()) {
                    edited = false
                    store.saveDetails(s.details)
                }
                state.copy(busy = false, status = s, problem = s.problem, details = if (edited) state.details else s.details)
            } catch (e: Exception) {
                state.copy(busy = false, problem = e.message ?: "Could not reach the room.")
            }
        }
    }

    LaunchedEffect(incoming.value) {
        incoming.value?.let { pair(it); incoming.value = null }
    }

    // While the app is on screen, ask the site how the room is every ten seconds.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(pairing, host) {
        if (pairing == null || host) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                run(Control.STATUS, false)
                delay(10_000)
            }
        }
    }

    val shown = if (!host) state else state.copy(problem = notice, sign = signText, host = hostStatus, pairLink = hostAddress?.let { Pocket.pairLink(store, it) } ?: "")
    val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "" }
    RoomScreen(shown.copy(crash = crash, version = version), Actions(
        copyCrash = {
            context.getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText("Speqi Freqi report", crash))
        },
        dismissCrash = { crashFile.delete(); crash = "" },
        hostMode = { store.saveHost(it); host = it },
        hostStart = {
            if (android.os.Build.VERSION.SDK_INT >= 33) (context as? android.app.Activity)?.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
            // The room starts here, in the app itself. The service only keeps it going off-screen.
            Pocket.start(context)
            PocketService.start(context)
            scope.launch { repeat(6) { delay(400); hostStatus = Pocket.status } }
        },
        hostStop = { PocketService.stop(context); Sign.restore(context, store); notice = ""; hostStatus = HostStatus() },
        editSign = { signText = it; store.saveSignText(it) },
        bluetoothSign = { if (Sign.allowed(context)) notice = Sign.show(context, store, signText.trim().ifEmpty { state.details.tag }) else askBluetooth.launch(Sign.permissions) },
        hostWipe = { Pocket.room?.wipe() },
        hotspotSettings = { Hotspot.open(context) },
        pair = ::pair,
        unpair = {
            store.savePairing(null)
            pairing = null
            state = ScreenState(details = store.details(), hours = store.hours())
        },
        edit = {
            edited = true
            state = state.copy(details = it)
            // On the phone that is the room there is nobody to send it to: it takes hold here and now.
            if (host) { store.saveDetails(it); Pocket.room?.apply(it) }
        },
        hours = { store.saveHours(it); state = state.copy(hours = it) },
        launch = { run(Control.LAUNCH, true) },
        save = { run(Control.SAVE, true) },
        vanish = { run(Control.VANISH, false) },
        wipe = { run(Control.WIPE, false) },
        hotspot = { Hotspot.copyAndOpen(context, it) },
        shareCard = { address -> Card.share(context, address, state.status?.takeIf { it.live }?.details?.tag ?: state.details.tag) },
        openRoom = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
    ))
}
