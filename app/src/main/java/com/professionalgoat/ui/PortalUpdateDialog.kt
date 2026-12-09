package com.professionalgoat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.professionalgoat.checkins.DropClient
import com.professionalgoat.checkins.DropException
import com.professionalgoat.checkins.PortalUpdate
import com.professionalgoat.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The say this phone has over the site's plugin. The site holds a new release
 * and cannot install it until it is approved here, by the fingerprint of the
 * exact file. [onDone] is told whether a decision was made (true) or it was
 * left for later (false).
 */
@Composable
fun PortalUpdateDialog(settings: Settings, update: PortalUpdate, onDone: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var approved by remember { mutableStateOf(false) }

    fun decide(approve: Boolean) {
        busy = true; error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { DropClient(settings.dropSite).decide(settings.dropChannel, settings.dropTake, update, approve) }
                if (approve) approved = true else onDone(true)
            } catch (e: DropException) {
                error = e.message
            } catch (_: Exception) {
                error = "Something went wrong. Nothing was approved."
            }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = { onDone(approved) },
        title = { Text(if (approved) "Approved" else "Portal update ${update.version}") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (approved) {
                    Text(
                        "Version ${update.version} can now be installed. In WordPress, open Plugins and press Update on Goat Drop. " +
                            "The approval lasts one day and covers only this file.",
                        fontSize = 14.sp,
                    )
                } else {
                    Text(
                        "Your site is holding a new version of the Goat Drop plugin. It cannot be installed until you approve it here.",
                        fontSize = 14.sp,
                    )
                    if (update.published.isNotBlank()) {
                        Text("Released ${update.published.take(10)}", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                    }
                    Text("Fingerprint of the file", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                    Text(
                        text = update.fingerprint,
                        fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .fillMaxWidth()
                            .inkCard(12)
                            .padding(12.dp),
                    )
                    Text(
                        "Approve only an update you are expecting, and only if this matches the fingerprint you were given for it. " +
                            "If you were not expecting one, dismiss it.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary,
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            if (approved) TextButton(onClick = { onDone(true) }) { Text("Done") }
            else TextButton(enabled = !busy, onClick = { decide(true) }) { Text(if (busy) "Working…" else "Approve") }
        },
        dismissButton = {
            if (!approved) {
                TextButton(enabled = !busy, onClick = { decide(false) }) { Text("Dismiss update") }
                TextButton(enabled = !busy, onClick = { onDone(false) }) { Text("Later") }
            }
        },
    )
}
