package com.echoroom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.echoroom.Details
import com.echoroom.HostStatus
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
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
    val host: HostStatus? = null,      // not null: this phone is, or is about to be, the room itself
    val pairLink: String = "",         // what the other phone scans to become this room's remote
    val sign: String = "",            // the text for the Bluetooth name; empty means the room's name
    val crash: String = "",           // why the app closed last time, if it closed unexpectedly
    val hold: Int? = null,             // hold the wobble on this drawing (for pictures of the screen)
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
    val hostMode: (Boolean) -> Unit = {},
    val hostStart: () -> Unit = {},
    val hostStop: () -> Unit = {},
    val hostWipe: () -> Unit = {},
    val hotspotSettings: () -> Unit = {},
    val bluetoothSign: () -> Unit = {},
    val editSign: (String) -> Unit = {},
    val copyCrash: () -> Unit = {},
    val dismissCrash: () -> Unit = {},
)

private val Green = Color(0xFF58C16A)

/**
 * The look of the room's own page: a cream frame round the screen, the title strip with the
 * cat looking over the edge, and everything else inside the panel the cat is leaning on.
 */
@Composable
fun RoomScreen(s: ScreenState, a: Actions) {
    CompositionLocalProvider(LocalFrame provides rememberFrame(s.hold)) {
        Column(
            Modifier.fillMaxSize().background(Ink.Ground).systemBarsPadding().imePadding().padding(5.dp)
                .squiggle(stroke = Ink.Text, radius = 28.dp, width = 3.dp).padding(horizontal = 9.dp, vertical = 10.dp),
        ) {
            if (s.crash.isNotEmpty()) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Section("the app closed unexpectedly")
                    Say("This report describes what went wrong. It contains no messages and no personal details. Copy it and send it to whoever maintains the app.", Ink.Dim, 17)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Ghost("COPY REPORT", Modifier.weight(1f)) { a.copyCrash() }
                        Ghost("DISMISS", Modifier.weight(1f)) { a.dismissCrash() }
                    }
                    Text(s.crash, color = Ink.Faint, fontSize = 11.sp, lineHeight = 14.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
            } else if (s.host != null) {
                Art(HeaderArt, 552f / 123f, "Speqi Freqi")
                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp)
                        .squiggle(stroke = Ink.Text, radius = 20.dp, width = 2.5.dp)
                        .padding(3.dp).verticalScroll(rememberScrollState()).padding(horizontal = 13.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(11.dp),
                ) { Host(s, s.host, a) }
            } else if (s.site == null) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) { Unpaired(s, a) }
            } else {
                Art(HeaderArt, 552f / 123f, "Speqi Freqi")
                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp)
                        .squiggle(stroke = Ink.Text, radius = 20.dp, width = 2.5.dp)
                        .padding(3.dp).verticalScroll(rememberScrollState()).padding(horizontal = 13.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(11.dp),
                ) { Paired(s, s.site, a) }
            }
        }
    }
}

@Composable
private fun Unpaired(s: ScreenState, a: Actions) {
    var pasted by remember { mutableStateOf("") }
    Art(HeroArt, 764f / 408f, "Speqi Freqi. Curio comms for the curious. Get close. Say hi.")
    Say(
        "Pair this phone with a room to control it.\n\n" +
            "Website: open Settings > Speqi Freqi on the site and tap Pair this phone, or scan the code shown there.\n" +
            "Another phone: scan the pairing code on its host screen.\n\n" +
            "A pairing link can also be pasted below.",
        Ink.Dim, 18,
    )
    Field("Pairing link", pasted, { pasted = it })
    Pill("PAIR", enabled = pasted.isNotBlank()) { a.pair(pasted) }
    Problem(s.problem)
    Section("or host one")
    Say("Host a room on this phone. Its hotspot becomes the way in, and a second phone with this app can act as the remote.", Ink.Dim, 18)
    Ghost("HOST A ROOM ON THIS PHONE", Modifier.fillMaxWidth()) { a.hostMode(true) }
}

/** This phone hosts the room: its hotspot is the way in, the room lives in its memory, and nothing leaves it. */
@Composable
private fun Host(s: ScreenState, h: HostStatus, a: Actions) {
    val d = s.details
    var confirmStop by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Say("\u2726  " + d.tag, Ink.Text, 23, Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).squiggle(fill = if (h.running) Green else Ink.Faint, radius = 6.dp, width = 0.dp))
            Say(if (h.running) "  hosting" else "  not started", Ink.Text, 19)
        }
    }
    if (h.running) Say("${h.here} here  \u2726  " + (if (h.said == 1) "1 message" else "${h.said} messages"), Ink.Bright, 24)
    Say(
        when {
            !h.running -> "Start the room, then turn on the hotspot with Security set to None. The hotspot's name is what people nearby will see."
            h.hotspot == null -> "The room is running, but the hotspot is off, so nobody can reach it yet. Turn on the hotspot with Security set to None."
            h.rooted == true -> "The hotspot is the way in. Anyone who joins is taken straight to the room and cannot reach anything else, including the internet."
            else -> "The hotspot is on. Without root access the room cannot open automatically: guests join the hotspot, then scan the guest code below. If this phone is online, guests share its connection."
        },
        if (h.running && h.hotspot == null) Ink.Warn else Ink.Dim, 17,
    )
    if (h.detail.isNotEmpty()) Say(h.detail, Ink.Faint, 15)
    Problem(h.problem)
    Problem(s.problem)
    if (!h.running) Pill("START THE ROOM") { a.hostStart() }
    Ghost("OPEN HOTSPOT SETTINGS", Modifier.fillMaxWidth()) { a.hotspotSettings() }
    if (h.running) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Ghost("WIPE MESSAGES", Modifier.weight(1f)) { a.hostWipe() }
            Ghost("END THE ROOM", Modifier.weight(1f)) { confirmStop = true }
        }
    }

    Section("room settings")
    Field("Room name", d.tag, { a.edit(d.copy(tag = it.uppercase().take(24))) }, caps = true)
    Field("Welcome line (optional)", d.note, { a.edit(d.copy(note = it.take(120))) })
    Field("Message lifetime (minutes)", if (d.ttlMinutes == 0) "" else d.ttlMinutes.toString(),
        { a.edit(d.copy(ttlMinutes = (it.filter(Char::isDigit).take(4).toIntOrNull() ?: 0).coerceAtMost(1440))) }, number = true)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Say("Accept new messages", Ink.Text, 19)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice("YES", d.open, Modifier) { a.edit(d.copy(open = true)) }
            Choice("NO", !d.open, Modifier) { a.edit(d.copy(open = false)) }
        }
    }
    Say("Changes apply immediately.", Ink.Faint, 15)

    if (h.running) {
        Section("bluetooth sign")
        Say("A second sign. This text appears as a device name in nearby Bluetooth lists for up to an hour. It can be anything: a hint, a greeting, a dare.", Ink.Dim, 17)
        Field("Sign text (leave empty to use the room name)", s.sign, { a.editSign(it.take(40)) })
        Ghost("SHOW ON BLUETOOTH", Modifier.fillMaxWidth()) { a.bluetoothSign() }
        Say("The phone's own Bluetooth name returns when the room ends. Some phones shorten long names in their lists, so the first 20 characters matter most.", Ink.Faint, 15)
    }

    if (h.running && h.hotspot != null) {
        Section("guest code")
        CodeCard("SCAN TO ENTER", "http://${h.hotspot}:8040/", "${h.hotspot}:8040")
        Say(if (h.rooted == true) "For any guest whose phone does not open the room automatically after joining the hotspot."
            else "Guests join the hotspot, then scan this to open the room.", Ink.Faint, 15)
    }

    if (h.running) {
        Section("remote control")
        if (s.pairLink.isEmpty()) {
            Say("A second phone running this app can control the room. Connect both phones to the same network and a pairing code appears here.", Ink.Dim, 17)
        } else {
            CodeCard("PAIR A REMOTE", s.pairLink, "Scan from the Speqi Freqi app")
            Say("Both phones must be on the same network. Keep this code private: it grants control of the room.", Ink.Faint, 15)
        }
    }

    Spacer(Modifier.height(4.dp))
    if (!h.running) Say("Use this phone as a remote instead", Ink.Faint, 16, Modifier.clickable(role = Role.Button) { a.hostMode(false) }.padding(vertical = 8.dp))
    if (confirmStop) Confirm(
        "End the room?", "All messages and names are erased now, and open pages go blank. The hotspot stays on until it is turned off.",
        "END ROOM", { confirmStop = false }) { confirmStop = false; a.hostStop() }
}

/**
 * A code to scan, on the same cream plate as the name in the title art: a heading between two
 * red stars, the code, and a line beneath. Every code in the app is shown this way.
 */
@Composable
private fun CodeCard(title: String, text: String, caption: String) {
    val m = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0)) }
    Column(
        Modifier.fillMaxWidth().squiggle(stroke = Ink.Text, radius = 22.dp).padding(5.dp).squiggle(fill = Ink.Text, radius = 18.dp, width = 0.dp).padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Say("\u2726  ", Ink.Red, 18)
            Say(title, Color.Black, 21)
            Say("  \u2726", Ink.Red, 18)
        }
        Canvas(Modifier.size(196.dp)) {
            val cell = size.width / m.width
            for (y in 0 until m.height) for (x in 0 until m.width) {
                if (m[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
            }
        }
        Say(caption, Color(0xFF3A332B), 16, align = TextAlign.Center)
    }
}

@Composable
private fun Paired(s: ScreenState, site: String, a: Actions) {
    val st = s.status
    val live = st?.live == true
    val d = s.details
    // The lures point at the room as it is now, not at what is half-typed below.
    val liveAddress = Room.address(site, if (live) st!!.details.slug else d.slug)
    val pocket = st?.pocket == true
    var confirmVanish by remember { mutableStateOf(false) }
    var confirmUnpair by remember { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Say("\u2726  " + (if (live) st!!.details.tag else d.tag), Ink.Text, 23, Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).squiggle(fill = if (live) Green else Ink.Faint, radius = 6.dp, width = 0.dp))
            Say(when { st == null -> "  ..."; live -> "  live"; else -> "  not there" }, Ink.Text, 19)
        }
    }
    Say(if (pocket) "hosted on another phone" else liveAddress, Ink.Bright, 27)
    Say(
        when {
            st == null -> "Contacting the room..."
            !live && pocket -> "The host phone is not serving the room. Nothing is visible until launch."
            !live -> "The address shows the site's normal \"not found\" page. Nothing is visible until launch."
            else -> listOf(
                "${st.here} here",
                if (st.said == 1) "1 message" else "${st.said} messages",
                if (st.until > 0) "ends at " + clock(st.until, s.zone) else "no end time",
            ).joinToString("  \u2726  ") + if (!st.details.open) "\nClosed to new messages." else ""
        },
        Ink.Dim, 17,
    )
    Problem(s.problem)

    Section("room settings")
    if (!pocket) Field("Address  (${site.substringAfter("://")}...)", d.slug, { a.edit(d.copy(slug = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '-' }.take(32))) })
    Field("Room name", d.tag, { a.edit(d.copy(tag = it.uppercase().take(24))) }, caps = true)
    Field("Welcome line (optional)", d.note, { a.edit(d.copy(note = it.take(120))) })
    Field("Message lifetime (minutes)", if (d.ttlMinutes == 0) "" else d.ttlMinutes.toString(),
        { a.edit(d.copy(ttlMinutes = (it.filter(Char::isDigit).take(4).toIntOrNull() ?: 0).coerceAtMost(1440))) }, number = true)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Say("Accept new messages", Ink.Text, 19)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice("YES", d.open, Modifier) { a.edit(d.copy(open = true)) }
            Choice("NO", !d.open, Modifier) { a.edit(d.copy(open = false)) }
        }
    }
    Say("End automatically after", Ink.Dim, 16)
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        for ((label, h) in listOf("1 H" to 1.0, "3 H" to 3.0, "8 H" to 8.0, "NEVER" to 0.0)) {
            Choice(label, s.hours == h, Modifier.weight(1f)) { a.hours(h) }
        }
    }

    Spacer(Modifier.height(2.dp))
    if (!live) {
        Pill("LAUNCH", enabled = !s.busy && st != null && d.slug.isNotBlank()) { a.launch() }
    } else {
        Pill("SAVE CHANGES", enabled = !s.busy && d.slug.isNotBlank()) { a.save() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Ghost("WIPE MESSAGES", Modifier.weight(1f), enabled = !s.busy) { a.wipe() }
            Ghost("VANISH", Modifier.weight(1f), enabled = !s.busy) { confirmVanish = true }
        }
    }

    if (pocket) {
        Say("Guests enter through the host phone's hotspot. Its name is set on that phone.", Ink.Faint, 15)
        Spacer(Modifier.height(4.dp))
        Say("Unpair this phone", Ink.Faint, 16, Modifier.clickable(role = Role.Button) { confirmUnpair = true }.padding(vertical = 8.dp))
        if (confirmVanish) Confirm("Vanish?", "The room, all messages and all names are removed now. Open pages go blank.", "VANISH", { confirmVanish = false }) { confirmVanish = false; a.vanish() }
        if (confirmUnpair) Confirm("Unpair?", "This phone will no longer control the room. The room itself is not changed.", "UNPAIR", { confirmUnpair = false }) { confirmUnpair = false; a.unpair() }
        return
    }
    Section("hotspot")
    val bytes = Room.ssidBytes(liveAddress)
    Say(
        if (bytes <= 32) "Name the hotspot  $liveAddress  ($bytes of 32 characters) so people nearby can see the address. Keep the hotspot's password on: nobody needs to join it."
        else "$liveAddress is $bytes characters and a Wi-Fi name holds 32. Use a shorter address.",
        if (bytes <= 32) Ink.Dim else Ink.Warn, 17,
    )
    Ghost("COPY NAME + OPEN HOTSPOT SETTINGS", Modifier.fillMaxWidth(), enabled = bytes <= 32) { a.hotspot(liveAddress) }
    Say("Apps cannot rename the hotspot. The name is copied to the clipboard: paste it into the hotspot's name field.", Ink.Faint, 15)

    Section("share")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Ghost("SHARE CARD", Modifier.weight(1f)) { a.shareCard(liveAddress) }
        Ghost("OPEN ROOM", Modifier.weight(1f), enabled = live) { a.openRoom("https://$liveAddress") }
    }
    Say("Add the \"Vanish room\" tile to the quick-settings panel to take the room down with one tap, without opening the app.", Ink.Faint, 15)

    Spacer(Modifier.height(4.dp))
    Say("Unpair this phone", Ink.Faint, 16, Modifier.clickable(role = Role.Button) { confirmUnpair = true }.padding(vertical = 8.dp))

    if (confirmVanish) Confirm(
        "Vanish?", "The room, all messages and all names are removed now. Open pages go blank and the address returns to the site's \"not found\" page.",
        "VANISH", { confirmVanish = false }) { confirmVanish = false; a.vanish() }
    if (confirmUnpair) Confirm(
        "Unpair?", "This phone will no longer control the room. The room itself is not changed" + (if (live) ": it is live now, and this phone will not be able to take it down." else "."),
        "UNPAIR", { confirmUnpair = false }) { confirmUnpair = false; a.unpair() }
}

private fun clock(unixSeconds: Long, zone: ZoneId): String =
    DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochSecond(unixSeconds).atZone(zone))

/** Words, in the hand lettering. */
@Composable
private fun Say(text: String, color: Color, size: Int, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) {
    Text(text, modifier, color = color, fontSize = size.sp, lineHeight = (size * 1.25f).sp, fontFamily = Hand, textAlign = align)
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Say("\u2726  ", Ink.Red, 20)
        Say(title, Ink.Text, 22)
    }
}

@Composable
private fun Problem(text: String) {
    if (text.isNotBlank()) Say(text, Ink.Warn, 17)
}

/** A label, and under it the cream pill from the chat page's message box, with dark writing. */
@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, number: Boolean = false, caps: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Say(label, Ink.Dim, 16, Modifier.padding(start = 6.dp))
        BasicTextField(
            value, onChange, Modifier.fillMaxWidth().squiggle(fill = Ink.Text, radius = 18.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            singleLine = true, cursorBrush = SolidColor(Ink.Red),
            textStyle = TextStyle(fontFamily = Hand, fontSize = 21.sp, color = Color.Black),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (number) KeyboardType.Number else KeyboardType.Ascii,
                capitalization = if (caps) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
                autoCorrectEnabled = false,
            ),
        )
    }
}

@Composable
private fun Tap(modifier: Modifier, enabled: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier.alpha(if (enabled) 1f else 0.4f)
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The red button: the page's COME IN. */
@Composable
private fun Pill(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Tap(Modifier.fillMaxWidth().heightIn(min = 54.dp).squiggle(stroke = Ink.Red, radius = 28.dp).padding(4.dp).squiggle(fill = Ink.Red, radius = 24.dp, width = 0.dp), enabled, onClick) {
        Say(label, Color.Black, 23, Modifier.padding(vertical = 9.dp))
    }
}

/** An outlined button, for everything that is not the main thing. */
@Composable
private fun Ghost(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Tap(modifier.heightIn(min = 48.dp).squiggle(stroke = Ink.Text, radius = 24.dp), enabled, onClick) {
        Say(label, Ink.Text, 17, Modifier.padding(horizontal = 10.dp, vertical = 10.dp), TextAlign.Center)
    }
}

@Composable
private fun Choice(label: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Tap(modifier.heightIn(min = 42.dp).squiggle(fill = if (chosen) Ink.Red else null, stroke = if (chosen) null else Ink.Text, radius = 21.dp), true, onClick) {
        Say(label, if (chosen) Color.Black else Ink.Text, 17, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

@Composable
private fun Confirm(title: String, text: String, yes: String, onNo: () -> Unit, onYes: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo, containerColor = Ink.Ground, titleContentColor = Ink.Bright, textContentColor = Ink.Dim,
        title = { Say(title, Ink.Bright, 26) },
        text = { Say(text, Ink.Dim, 18) },
        confirmButton = { Say(yes, Ink.Red, 21, Modifier.clickable(role = Role.Button, onClick = onYes).padding(12.dp)) },
        dismissButton = { Say("KEEP IT", Ink.Text, 21, Modifier.clickable(role = Role.Button, onClick = onNo).padding(12.dp)) },
    )
}
