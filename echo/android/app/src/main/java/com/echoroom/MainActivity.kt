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
        incoming.value = intent?.dataString
        setContent { EchoTheme { App(incoming) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        incoming.value = intent.dataString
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

    fun pair(text: String) {
        val p = Room.parsePairing(text)
        if (p == null) {
            state = state.copy(problem = "That is not a pairing line. It starts with echoroom://pair")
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
                state.copy(busy = false, problem = e.message ?: "Could not reach the site.")
            }
        }
    }

    LaunchedEffect(incoming.value) {
        incoming.value?.let { pair(it); incoming.value = null }
    }

    // While the app is on screen, ask the site how the room is every ten seconds.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(pairing) {
        if (pairing == null) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                run(Control.STATUS, false)
                delay(10_000)
            }
        }
    }

    RoomScreen(state, Actions(
        pair = ::pair,
        unpair = {
            store.savePairing(null)
            pairing = null
            state = ScreenState(details = store.details(), hours = store.hours())
        },
        edit = { edited = true; state = state.copy(details = it) },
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
