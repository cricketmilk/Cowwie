package com.echoroom.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.echoroom.Details
import com.echoroom.Room
import com.echoroom.RoomStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Everything the screen shows. The activity owns it; the screenshot test makes its own. */
data class ScreenState(
    val site: String? = null,          // null: not paired yet
    val status: RoomStatus? = null,    // null: nothing heard from the site yet
    val details: Details = Details(),
    val hours: Double = 3.0,
    val busy: Boolean = false,
    val problem: String = "",
    val zone: ZoneId = ZoneId.systemDefault(),
)

class Actions(
    val pair: (String) -> Unit = {},
    val unpair: () -> Unit = {},
    val edit: (Details) -> Unit = {},
    val hours: (Double) -> Unit = {},
    val launch: () -> Unit = {},
    val save: () -> Unit = {},
    val vanish: () -> Unit = {},
    val wipe: () -> Unit = {},
    val hotspot: (String) -> Unit = {},
    val shareCard: (String) -> Unit = {},
    val openRoom: (String) -> Unit = {},
)

private val Square = RoundedCornerShape(2.dp)

@Composable
fun RoomScreen(s: ScreenState, a: Actions) {
    Column(
        Modifier.fillMaxSize().background(Ink.Ground).systemBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (s.site == null) Unpaired(s, a) else Paired(s, s.site, a)
    }
}

@Composable
private fun Unpaired(s: ScreenState, a: Actions) {
    var pasted by remember { mutableStateOf("") }
    Text("ECHO ROOM", color = Ink.Bright, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontFamily = FontFamily.Monospace)
    Text(
        "This phone is not paired with a site yet.\n\n" +
            "On your site: Settings > Echo Room. Open that screen on this phone and tap \"pair this phone\", " +
            "or point the camera at the code there, or copy the line that starts echoroom:// and paste it here.",
        color = Ink.Dim, fontSize = 14.sp, fontFamily = FontFamily.Monospace,
    )
    Field("Pairing line", pasted, { pasted = it })
    Solid("PAIR", enabled = pasted.isNotBlank()) { a.pair(pasted) }
    Problem(s.problem)
}

@Composable
private fun Paired(s: ScreenState, site: String, a: Actions) {
    val st = s.status
    val live = st?.live == true
    val d = s.details
    // The lures point at the room as it is now, not at what is half-typed below.
    val liveAddress = Room.address(site, if (live) st!!.details.slug else d.slug)
    var confirmVanish by remember { mutableStateOf(false) }
    var confirmUnpair by remember { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("ECHO ROOM", color = Ink.Bright, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontFamily = FontFamily.Monospace)
        Text(
            when { st == null -> "…"; live -> "● LIVE"; else -> "○ NOT THERE" },
            color = if (live) Ink.Bright else Ink.Dim, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace, fontSize = 13.sp,
        )
    }
    Text(liveAddress, color = Ink.Bright, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    Text(
        when {
            st == null -> "Asking the site…"
            !live -> "The address shows your site's ordinary \"not found\" page. Nothing exists until you launch."
            else -> listOf(
                "%02d here".format(st.here),
                if (st.said == 1) "1 message" else "${st.said} messages",
                if (st.until > 0) "gone by itself at " + clock(st.until, s.zone) else "stays until you say",
            ).joinToString("  ·  ") + if (!st.details.open) "\nClosed to new messages." else ""
        },
        color = Ink.Dim, fontSize = 13.sp, fontFamily = FontFamily.Monospace,
    )
    Problem(s.problem)

    Section("DETAILS")
    Field("Address  (${site.substringAfter("://")}…)", d.slug, { a.edit(d.copy(slug = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '-' }.take(32))) })
    Field("Name at the top of the page", d.tag, { a.edit(d.copy(tag = it.uppercase().take(24))) }, caps = true)
    Field("Opening line (optional)", d.note, { a.edit(d.copy(note = it.take(120))) })
    Field("Messages last, in minutes", if (d.ttlMinutes == 0) "" else d.ttlMinutes.toString(),
        { a.edit(d.copy(ttlMinutes = (it.filter(Char::isDigit).take(4).toIntOrNull() ?: 0).coerceAtMost(1440))) }, number = true)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Accept new messages", color = Ink.Text, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
        Switch(
            d.open, { a.edit(d.copy(open = it)) },
            colors = SwitchDefaults.colors(checkedThumbColor = Ink.Ground, checkedTrackColor = Ink.Bright, uncheckedThumbColor = Ink.Dim, uncheckedTrackColor = Ink.Ground, uncheckedBorderColor = Ink.Line),
        )
    }
    Text("Vanish by itself after", color = Ink.Dim, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, h) in listOf("1 H" to 1.0, "3 H" to 3.0, "8 H" to 8.0, "NEVER" to 0.0)) {
            Choice(label, s.hours == h, Modifier.weight(1f)) { a.hours(h) }
        }
    }

    Spacer(Modifier.height(2.dp))
    if (!live) {
        Solid("LAUNCH", enabled = !s.busy && st != null && d.slug.isNotBlank()) { a.launch() }
    } else {
        Solid("SAVE CHANGES", enabled = !s.busy && d.slug.isNotBlank()) { a.save() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Hollow("WIPE MESSAGES", Modifier.weight(1f), enabled = !s.busy) { a.wipe() }
            Hollow("VANISH", Modifier.weight(1f), enabled = !s.busy) { confirmVanish = true }
        }
    }

    Section("HOTSPOT")
    val bytes = Room.ssidBytes(liveAddress)
    Text(
        if (bytes <= 32) "Name the hotspot  $liveAddress  ($bytes of 32 characters). Keep the password on: the name is the sign, nobody joins."
        else "$liveAddress is $bytes characters and a Wi-Fi name holds 32. Shorten the address.",
        color = if (bytes <= 32) Ink.Dim else Ink.Warn, fontSize = 13.sp, fontFamily = FontFamily.Monospace,
    )
    Hollow("COPY NAME + OPEN HOTSPOT SETTINGS", Modifier.fillMaxWidth(), enabled = bytes <= 32) { a.hotspot(liveAddress) }
    Text("Android does not let an app rename the hotspot. The name is copied; tap the hotspot's name there and paste.", color = Ink.Faint, fontSize = 12.sp, fontFamily = FontFamily.Monospace)

    Section("LURES")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Hollow("SHARE CARD", Modifier.weight(1f)) { a.shareCard(liveAddress) }
        Hollow("OPEN ROOM", Modifier.weight(1f), enabled = live) { a.openRoom("https://$liveAddress") }
    }

    Text("To take the room down without opening this app: edit the phone's quick-settings panel and add the \"Vanish room\" tile. It lights while the room is live; one tap removes it.", color = Ink.Faint, fontSize = 12.sp, fontFamily = FontFamily.Monospace)

    Spacer(Modifier.height(6.dp))
    TextButton({ confirmUnpair = true }) { Text("Unpair this phone", color = Ink.Faint, fontSize = 12.sp, fontFamily = FontFamily.Monospace) }

    if (confirmVanish) Confirm(
        "Vanish?", "The page, every message and every name go now. Phones that have it open go blank. The address becomes your site's \"not found\" page.",
        "VANISH", { confirmVanish = false }) { confirmVanish = false; a.vanish() }
    if (confirmUnpair) Confirm(
        "Unpair?", "This phone forgets the site. The room itself is left as it is" + (if (live) ": it is LIVE now, and this phone will no longer be able to take it down." else "."),
        "UNPAIR", { confirmUnpair = false }) { confirmUnpair = false; a.unpair() }
}

private fun clock(unixSeconds: Long, zone: ZoneId): String =
    DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochSecond(unixSeconds).atZone(zone))

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Ink.Dim, fontSize = 12.sp, letterSpacing = 2.sp, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.width(10.dp))
        HorizontalDivider(color = Ink.Line)
    }
}

@Composable
private fun Problem(text: String) {
    if (text.isNotBlank()) Text(text, color = Ink.Warn, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, number: Boolean = false, caps: Boolean = false) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), singleLine = true, shape = Square,
        label = { Text(label, fontFamily = FontFamily.Monospace, fontSize = 12.sp) },
        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 16.sp, color = Ink.Bright),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (number) KeyboardType.Number else KeyboardType.Ascii,
            capitalization = if (caps) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
            autoCorrectEnabled = false,
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Ink.Text, unfocusedBorderColor = Ink.Line, cursorColor = Ink.Bright,
            focusedLabelColor = Ink.Text, unfocusedLabelColor = Ink.Dim,
        ),
    )
}

@Composable
private fun Solid(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick, Modifier.fillMaxWidth().height(52.dp), enabled = enabled, shape = Square,
        colors = ButtonDefaults.buttonColors(containerColor = Ink.Bright, contentColor = Ink.Ground, disabledContainerColor = Ink.Line, disabledContentColor = Ink.Faint),
    ) { Text(label, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontFamily = FontFamily.Monospace) }
}

@Composable
private fun Hollow(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick, modifier.height(48.dp), enabled = enabled, shape = Square,
        border = BorderStroke(1.dp, if (enabled) Ink.Text else Ink.Line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink.Bright, disabledContentColor = Ink.Faint),
    ) { Text(label, fontSize = 12.sp, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace, maxLines = 1) }
}

@Composable
private fun Choice(label: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(
        onClick, modifier.height(40.dp), shape = Square,
        border = BorderStroke(1.dp, if (chosen) Ink.Bright else Ink.Line),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = if (chosen) Ink.Bright else Ink.Ground, contentColor = if (chosen) Ink.Ground else Ink.Dim),
    ) { Text(label, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal) }
}

@Composable
private fun Confirm(title: String, text: String, yes: String, onNo: () -> Unit, onYes: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo, shape = Square, containerColor = Ink.Ground, titleContentColor = Ink.Bright, textContentColor = Ink.Dim,
        title = { Text(title, fontFamily = FontFamily.Monospace) },
        text = { Text(text, fontFamily = FontFamily.Monospace, fontSize = 14.sp) },
        confirmButton = { TextButton(onYes) { Text(yes, color = Ink.Bright, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace) } },
        dismissButton = { TextButton(onNo) { Text("KEEP IT", color = Ink.Dim, fontFamily = FontFamily.Monospace) } },
    )
}
