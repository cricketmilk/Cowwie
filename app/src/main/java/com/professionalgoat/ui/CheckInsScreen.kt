package com.professionalgoat.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.professionalgoat.ReportActivity
import com.professionalgoat.checkins.CheckInReport
import com.professionalgoat.checkins.CheckIns
import com.professionalgoat.checkins.Drop
import com.professionalgoat.checkins.DropException
import com.professionalgoat.checkins.DropInbox
import com.professionalgoat.checkins.Hire
import com.professionalgoat.checkins.HireImport
import com.professionalgoat.checkins.ListSource
import com.professionalgoat.checkins.Milestone
import com.professionalgoat.checkins.ParsedHire
import com.professionalgoat.checkins.ReportPdf
import com.professionalgoat.checkins.Sender
import com.professionalgoat.checkins.Status
import com.professionalgoat.checkins.Tally
import com.professionalgoat.data.HireRepository
import com.professionalgoat.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDate = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val longDate = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.US)
private val typedDate = DateTimeFormatter.ofPattern("M/d/yyyy", Locale.US)

private enum class Show { ALL, OVERDUE, SOON }

/** What the file picker offers: spreadsheets and anything text. */
private val listMimeTypes = arrayOf(
    "text/*",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-excel",
    "application/csv",
)

/**
 * New hires, grouped by department or by manager, each with the six things
 * owed for them. Tap a box when its form comes in. A manager's heading drafts
 * their tracker and its email to your own work inbox, to forward from there
 * (mail cannot go to managers from this phone); the bar at the bottom makes
 * the report leadership asks for.
 */
@Composable
fun CheckInsScreen(
    onBack: () -> Unit,
    incoming: Pair<Int, String>? = null,
    incomingError: String? = null,
    onIncomingShown: () -> Unit = {},
) {
    val context = LocalContext.current
    val repo = remember { HireRepository(context) }
    val settings = remember { Settings(context) }
    var hires by remember { mutableStateOf(repo.load()) }
    val today = LocalDate.now()

    var byManager by remember { mutableStateOf(false) }
    var show by remember { mutableStateOf(Show.ALL) }
    var addMenu by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Hire?>(null) }
    var askEmailFor by remember { mutableStateOf<String?>(null) }
    var showDetails by remember { mutableStateOf(false) }
    var sendingAll by remember { mutableStateOf(false) }
    // The paste page: what it sent that has not been looked at yet, and its setup sheet.
    var received by remember { mutableStateOf(settings.dropPending) }
    var reviewingReceived by remember { mutableStateOf(false) }
    var showDrop by remember { mutableStateOf(false) }

    fun refresh() { hires = repo.load() }
    fun toast(s: String) = Toast.makeText(context, s, Toast.LENGTH_LONG).show()
    fun sender() = Sender(settings.senderName, settings.senderOrg)

    LaunchedEffect(incoming?.first) { incoming?.let { importText = it.second } }
    LaunchedEffect(incomingError) { incomingError?.let { toast(it); onIncomingShown() } }

    // While this screen is up, look for a list sent from the other computer:
    // press Send there, and it is here within a few seconds.
    LaunchedEffect(showDrop) {
        while (true) {
            if (settings.dropPaired) {
                withContext(Dispatchers.IO) { DropInbox.collect(settings) }
                received = settings.dropPending
            }
            delay(8_000)
        }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                importText = ListSource.read(context, uri)
            } catch (e: Exception) {
                toast(e.message?.takeIf { it.length < 160 } ?: "Couldn't read that file")
            }
        }
    }

    fun openTracker(manager: String) {
        val team = repo.load().filter { it.managerOrNone == manager }
        if (team.isEmpty()) return
        ReportActivity.open(
            context,
            title = "Tracker · $manager",
            fileBase = "New Hire Check-in Tracker - $manager - $today",
            html = CheckInReport.managerHtml(manager, team, today, sender()),
            email = CheckInReport.viaWorkInbox(CheckInReport.managerEmail(manager, team, today, sender()), manager, settings.workEmail),
        )
    }

    /** True when there is a work inbox to draft to; otherwise asks for it. */
    fun haveWorkEmail(): Boolean {
        if (settings.workEmail.isNotBlank()) return true
        toast("Add your work email first: these are drafted to it, for you to forward.")
        showDetails = true
        return false
    }

    /**
     * Every manager's tracker as a PDF and every email, in one message to the
     * work inbox. The PDFs are made one after another, then the mail app opens.
     */
    fun sendAll() {
        if (sendingAll || !haveWorkEmail()) return
        val teams = CheckIns.group(repo.load(), byManager = true).filter { it.second.first().manager.isNotBlank() }
        if (teams.isEmpty()) { toast("No hire has a manager listed yet."); return }
        sendingAll = true
        val files = mutableListOf<java.io.File>()
        fun step(i: Int) {
            if (i == teams.size) {
                sendingAll = false
                val draft = CheckInReport.batchEmail(teams, files.map { it.name }, today, sender(), settings.workEmail)
                sendEmail(context, draft, files, if (files.all { it.extension == "pdf" }) "application/pdf" else "*/*")
                return
            }
            val (manager, team) = teams[i]
            val html = CheckInReport.managerHtml(manager, team, today, sender())
            val base = "New Hire Check-in Tracker - $manager - $today"
            ReportPdf.render(context, html, ReportActivity.reportFile(context, base, "pdf")) { pdf ->
                // No PDF: the page itself, so this manager is not left out.
                files += pdf?.takeIf { it.length() > 0 } ?: ReportActivity.reportFile(context, base, "html").also { it.writeText(html) }
                step(i + 1)
            }
        }
        step(0)
    }

    val tally = Tally.of(hires, today)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp)
            .padding(top = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Back", fontSize = 16.sp) }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "Check-ins",
                fontSize = 28.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Box {
                Button(onClick = { addMenu = true }) { Text("＋ Add") }
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (settings.dropPaired) "Paste from my computer" else "Set up paste from computer") },
                        onClick = { addMenu = false; showDrop = true },
                    )
                    DropdownMenuItem(text = { Text("Paste a list") }, onClick = { addMenu = false; importText = "" })
                    DropdownMenuItem(text = { Text("Open a spreadsheet or CSV") }, onClick = { addMenu = false; pickFile.launch(listMimeTypes) })
                    DropdownMenuItem(text = { Text("Add one person") }, onClick = {
                        addMenu = false
                        editing = Hire("", "", "", "", "", today.toEpochDay())
                    })
                }
            }
        }

        if (received.isNotBlank()) {
            val found = remember(received) { HireImport.parse(received, today).hires.size }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.tertiary)
                    .clickable { reviewingReceived = true; importText = received }
                    .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (found == 1) "1 new hire received from your computer" else "$found new hires received from your computer",
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF05240F),
                    )
                    Text("Tap to review and add", fontSize = 12.sp, color = Color(0xFF05240F).copy(alpha = 0.75f))
                }
                TextButton(onClick = { settings.dropPending = ""; received = "" }) { Text("Dismiss", color = Color(0xFF05240F)) }
            }
        }

        if (hires.isEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text(
                text = "Add your new hires and every 30, 60 and 90-day check-in, 90-day evaluation, 6-month and 1-year " +
                    "check-in is laid out with its due date.",
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "The fastest way: copy the rows out of your new-hire spreadsheet and paste them, or share the " +
                    "spreadsheet to Professional Goat from mail or Files. Name, department, manager and start date " +
                    "are found whatever order the columns are in.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.secondary,
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = { importText = "" }, modifier = Modifier.fillMaxWidth()) { Text("Paste a list") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { pickFile.launch(listMimeTypes) }, modifier = Modifier.fillMaxWidth()) { Text("Open a spreadsheet or CSV") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { showDrop = true }, modifier = Modifier.fillMaxWidth()) {
                Text(if (settings.dropPaired) "Paste from my computer" else "Set up paste from computer")
            }
            Spacer(Modifier.weight(1f))
        } else {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatBox(tally.overdue.toString(), "past due", MaterialTheme.colorScheme.error, show == Show.OVERDUE, Modifier.weight(1f)) {
                    show = if (show == Show.OVERDUE) Show.ALL else Show.OVERDUE
                }
                StatBox(tally.dueSoon.toString(), "due in 14 days", MaterialTheme.colorScheme.primary, show == Show.SOON, Modifier.weight(1f)) {
                    show = if (show == Show.SOON) Show.ALL else Show.SOON
                }
                StatBox(hires.size.toString(), if (hires.size == 1) "new hire" else "new hires", MaterialTheme.colorScheme.onSurfaceVariant, show == Show.ALL, Modifier.weight(1f)) {
                    show = Show.ALL
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Group by", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                Choice("Department", !byManager) { byManager = false }
                Choice("Manager", byManager) { byManager = true }
            }
            Spacer(Modifier.height(4.dp))

            val shown = when (show) {
                Show.ALL -> hires
                Show.OVERDUE -> hires.filter { it.with(Status.OVERDUE, today).isNotEmpty() }
                Show.SOON -> hires.filter { it.with(Status.DUE_SOON, today).isNotEmpty() }
            }
            val groups = CheckIns.group(shown, byManager)

            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (groups.isEmpty()) {
                    item {
                        Text(
                            text = if (show == Show.OVERDUE) "Nothing is past due." else "Nothing is due in the next 14 days.",
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(top = 16.dp),
                        )
                    }
                }
                if (byManager && groups.isNotEmpty()) {
                    item(key = "send-all") {
                        OutlinedButton(
                            enabled = !sendingAll,
                            onClick = { sendAll() },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        ) { Text(if (sendingAll) "Preparing trackers…" else "✉ Send every manager's tracker to my work email") }
                    }
                }
                groups.forEach { (heading, list) ->
                    item(key = "g-$byManager-$heading") {
                        // A manager's tracker is about their whole team, not only the rows the filter left.
                        val whole = if (byManager) hires.filter { it.managerOrNone == heading } else list
                        GroupHeader(
                            heading = heading,
                            tally = Tally.of(whole, today),
                            onSend = if (byManager) {
                                {
                                    val needsEmail = whole.none { it.managerEmail.isNotBlank() } && whole.first().manager.isNotBlank()
                                    if (!haveWorkEmail()) Unit
                                    else if (needsEmail) askEmailFor = heading else openTracker(heading)
                                }
                            } else null,
                        )
                    }
                    items(list, key = { "h-${it.id}" }) { h ->
                        HireCard(
                            hire = h,
                            today = today,
                            byManager = byManager,
                            onToggle = { m ->
                                repo.setDone(h.id, m, if (h.done.containsKey(m.key)) null else today)
                                refresh()
                            },
                            onEdit = { editing = h },
                        )
                    }
                }
                item { Spacer(Modifier.height(4.dp)) }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { showDetails = true }) { Text("Your details") }
                Button(
                    onClick = {
                        ReportActivity.open(
                            context,
                            title = "Leadership report",
                            fileBase = "New Hire Check-in Report - $today",
                            html = CheckInReport.leadershipHtml(hires, today, sender()),
                            email = CheckInReport.leadershipEmail(hires, today, sender(), settings.workEmail),
                        )
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Leadership report") }
            }
        }
    }

    importText?.let { initial ->
        ImportDialog(
            initial = initial,
            today = today,
            onOpenFile = { pickFile.launch(listMimeTypes) },
            onDismiss = { importText = null; reviewingReceived = false },
            onAdd = { parsed, markPast ->
                val added = repo.addAll(parsed, markPast, today)
                refresh()
                importText = null
                if (reviewingReceived) { settings.dropPending = ""; received = ""; reviewingReceived = false }
                val already = parsed.size - added
                toast("Added $added" + if (already > 0) " · $already already tracked" else "")
            },
        )
    }

    if (showDrop) {
        DropDialog(settings = settings, onDismiss = { showDrop = false })
    }

    editing?.let { hire ->
        HireDialog(
            hire = hire,
            today = today,
            onDismiss = { editing = null },
            onSave = { saved ->
                if (hire.id.isBlank()) {
                    repo.addAll(listOf(ParsedHire(saved.name, saved.department, saved.manager, saved.managerEmail, saved.start)), false, today)
                } else repo.update(saved)
                refresh()
                editing = null
            },
            onDelete = { repo.delete(hire.id); refresh(); editing = null },
        )
    }

    askEmailFor?.let { manager ->
        var address by remember(manager) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { askEmailFor = null },
            title = { Text("$manager's email") },
            text = {
                Column {
                    Text("Saved once. It heads the draft that lands in your work inbox, so you know where to forward it.", fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        singleLine = true,
                        label = { Text("Email") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (address.isNotBlank()) { repo.setManagerEmail(manager, address); refresh() }
                    askEmailFor = null
                    openTracker(manager)
                }) { Text(if (address.isBlank()) "Skip" else "Save and continue") }
            },
            dismissButton = { TextButton(onClick = { askEmailFor = null }) { Text("Cancel") } },
        )
    }

    if (showDetails) {
        var name by remember { mutableStateOf(settings.senderName) }
        var org by remember { mutableStateOf(settings.senderOrg) }
        var work by remember { mutableStateOf(settings.workEmail) }
        val finished = hires.count { it.isComplete }
        AlertDialog(
            onDismissRequest = { showDetails = false },
            title = { Text("Your details") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Trackers and reports are drafted to your work email, written so you only have to forward them. " +
                            "Your name and organization sign the emails and head the reports.",
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = work, onValueChange = { work = it }, singleLine = true,
                        label = { Text("Your work email") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = name, onValueChange = { name = it }, singleLine = true,
                        label = { Text("Your name") }, placeholder = { Text("Alex Rivera, HR Generalist") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = org, onValueChange = { org = it }, singleLine = true,
                        label = { Text("Organization") }, placeholder = { Text("Mercy General Hospital") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (finished > 0) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = {
                            val n = repo.removeCompleted()
                            refresh()
                            showDetails = false
                            toast("Removed $n finished ${if (n == 1) "hire" else "hires"}")
                        }) { Text("Clear $finished with everything turned in") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { settings.senderName = name; settings.senderOrg = org; settings.workEmail = work; showDetails = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showDetails = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun StatBox(value: String, label: String, color: Color, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, if (selected) color else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(value, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = color)
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
    Text(
        text = label,
        fontSize = 13.sp,
        color = if (selected) MaterialTheme.colorScheme.onPrimary else color,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) color else Color.Transparent)
            .border(1.dp, color, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun GroupHeader(heading: String, tally: Tally, onSend: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = heading,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val parts = listOfNotNull(
                "${tally.hires} ${if (tally.hires == 1) "hire" else "hires"}",
                "${tally.overdue} past due".takeIf { tally.overdue > 0 },
                "${tally.dueSoon} due soon".takeIf { tally.dueSoon > 0 },
                "all current".takeIf { tally.overdue == 0 && tally.dueSoon == 0 },
            )
            Text(
                text = parts.joinToString(" · "),
                fontSize = 12.sp,
                color = if (tally.overdue > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
            )
        }
        if (onSend != null) OutlinedButton(onClick = onSend) { Text("✉ Send tracker") }
    }
}

@Composable
private fun HireCard(hire: Hire, today: LocalDate, byManager: Boolean, onToggle: (Milestone) -> Unit, onEdit: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onEdit),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(hire.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val other = if (byManager) hire.department else hire.manager
                Text(
                    text = listOfNotNull(other.takeIf { it.isNotBlank() }, "started ${hire.start.format(shortDate)}").joinToString(" · "),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text("Edit", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(start = 8.dp))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Milestone.entries.forEach { m ->
                MilestoneBox(hire, m, today, Modifier.weight(1f)) { onToggle(m) }
            }
        }
    }
}

/** One check-in: its name over its date. Filled green once it is in; tap to flip. */
@Composable
private fun MilestoneBox(hire: Hire, m: Milestone, today: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    val status = hire.status(m, today)
    val color = when (status) {
        Status.DONE -> MaterialTheme.colorScheme.tertiary
        Status.OVERDUE -> MaterialTheme.colorScheme.error
        Status.DUE_SOON -> MaterialTheme.colorScheme.primary
        Status.UPCOMING -> MaterialTheme.colorScheme.secondary
    }
    val done = status == Status.DONE
    val text = if (done) Color(0xFF05240F) else color
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (done) color else Color.Transparent)
            .border(1.dp, if (status == Status.UPCOMING) color.copy(alpha = 0.45f) else color, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (done) "✓ ${m.short}" else m.short, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = text, maxLines = 1)
        Text(
            text = (hire.doneOn(m) ?: hire.due(m)).format(shortDate),
            fontSize = 10.sp,
            color = text.copy(alpha = if (done) 0.8f else 0.9f),
            maxLines = 1,
        )
    }
}

/**
 * Paste, look, add. The list is read as it is typed, so what will be added,
 * and under which department, is on screen before anything is saved.
 */
@Composable
private fun ImportDialog(
    initial: String,
    today: LocalDate,
    onOpenFile: () -> Unit,
    onDismiss: () -> Unit,
    onAdd: (List<ParsedHire>, Boolean) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    var markPast by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val result = remember(text) { HireImport.parse(text, today) }
    val anyPast = result.hires.any { Milestone.D30.dueOn(it.start).isBefore(today) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .imePadding()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(18.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text("Add new hires", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(
                "Paste rows copied from Excel or an email, or type one per line: name, department, manager, start date.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.secondary,
            )
            Row {
                TextButton(onClick = { clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let { text = it } }) { Text("Paste from clipboard") }
                TextButton(onClick = onOpenFile) { Text("Open file") }
                if (text.isNotEmpty()) TextButton(onClick = { text = "" }) { Text("Clear") }
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Dana Okafor, ICU, Sam Lee, 11/3/2026") },
                textStyle = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp, max = 180.dp),
            )

            if (result.hires.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                val depts = result.hires.map { it.department }.filter { it.isNotBlank() }.distinct().size
                val managers = result.hires.map { it.manager }.filter { it.isNotBlank() }.distinct().size
                Text(
                    text = "${result.hires.size} found · $depts ${if (depts == 1) "department" else "departments"} · " +
                        "$managers ${if (managers == 1) "manager" else "managers"}",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                result.hires.groupBy { it.department.ifBlank { "No department" } }.toSortedMap(String.CASE_INSENSITIVE_ORDER).forEach { (dept, list) ->
                    Text(
                        text = "${dept.uppercase()} (${list.size})",
                        fontSize = 11.sp,
                        letterSpacing = 1.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    list.forEach { p ->
                        Text(
                            text = listOfNotNull(p.name, p.manager.takeIf { it.isNotBlank() }, "starts ${p.start.format(typedDate)}").joinToString(" · "),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (result.skipped.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Couldn't use ${result.skipped.size} ${if (result.skipped.size == 1) "line" else "lines"}:",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                )
                result.skipped.take(5).forEach {
                    Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (result.skipped.size > 5) Text("and ${result.skipped.size - 5} more", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            }
            if (anyPast) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { markPast = !markPast }) {
                    Checkbox(checked = markPast, onCheckedChange = { markPast = it })
                    Text(
                        "Some started a while ago. Mark check-ins already past their due date as turned in.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(
                    enabled = result.hires.isNotEmpty(),
                    onClick = { onAdd(result.hires, markPast) },
                    modifier = Modifier.weight(1.4f),
                ) { Text(if (result.hires.isEmpty()) "Add" else "Add ${result.hires.size}") }
            }
        }
    }
}

@Composable
private fun HireDialog(hire: Hire, today: LocalDate, onDismiss: () -> Unit, onSave: (Hire) -> Unit, onDelete: () -> Unit) {
    val isNew = hire.id.isBlank()
    var name by remember { mutableStateOf(hire.name) }
    var department by remember { mutableStateOf(hire.department) }
    var manager by remember { mutableStateOf(hire.manager) }
    var email by remember { mutableStateOf(hire.managerEmail) }
    var startText by remember { mutableStateOf(hire.start.format(typedDate)) }
    var confirmDelete by remember { mutableStateOf(false) }
    val start = HireImport.parseDate(startText, today)
    val words = KeyboardOptions(capitalization = KeyboardCapitalization.Words)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "New hire" else "Edit hire") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, keyboardOptions = words, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(department, { department = it }, singleLine = true, label = { Text("Department / unit") }, keyboardOptions = words, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(manager, { manager = it }, singleLine = true, label = { Text("Manager") }, keyboardOptions = words, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    email, { email = it }, singleLine = true, label = { Text("Manager's email") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    startText, { startText = it }, singleLine = true, label = { Text("Start date") },
                    isError = start == null,
                    supportingText = { Text(start?.format(longDate) ?: "Try 11/3/2026 or Nov 3") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!isNew) {
                    TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) {
                        Text(if (confirmDelete) "Tap again to remove ${hire.name}" else "Remove from check-ins", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && start != null,
                onClick = {
                    onSave(hire.copy(
                        name = name.trim(), department = department.trim(), manager = manager.trim(),
                        managerEmail = email.trim(), startEpochDay = start!!.toEpochDay(),
                    ))
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * The paste page on your own site: pair once, then bookmark the link on the
 * other computer. Before pairing this asks for the site and the plugin's setup
 * code; after, it shows the link and how to use it.
 */
@Composable
private fun DropDialog(settings: Settings, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var paired by remember { mutableStateOf(settings.dropPaired) }
    var site by remember { mutableStateOf(settings.dropSite.removePrefix("https://")) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    // Read again after every pairing: resetting the link changes it.
    var link by remember { mutableStateOf(if (settings.dropPaired) DropInbox.link(settings) else "") }
    var address by remember { mutableStateOf(if (settings.dropPaired) Drop.doorAddress(settings.dropSite, settings.dropDoor) else "") }
    var passphrase by remember { mutableStateOf(settings.dropPassphrase) }
    var showLink by remember { mutableStateOf(false) }

    fun run(codeOrNull: String?) {
        busy = true; error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { DropInbox.pair(settings, site.ifBlank { settings.dropSite }, codeOrNull, DropInbox.words(context)) }
                link = DropInbox.link(settings)
                address = Drop.doorAddress(settings.dropSite, settings.dropDoor)
                passphrase = settings.dropPassphrase
                paired = true
                code = ""
            } catch (e: DropException) {
                error = e.message
            } catch (_: Exception) {
                error = "Something went wrong. Nothing was changed."
            }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (paired) "Paste from your computer" else "Set up paste from computer") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!paired) {
                    Text(
                        "A hidden page on your own website: paste the rows from Excel there, and they arrive here ready to add. " +
                            "They are encrypted in that browser with a key only this phone has, so the site never sees them.",
                        fontSize = 14.sp,
                    )
                    Text(
                        "Install the Goat Drop plugin on the site, open Settings → Goat Drop there, and enter its setup code.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary,
                    )
                    OutlinedTextField(
                        value = site, onValueChange = { site = it; error = null }, singleLine = true,
                        label = { Text("Your site") }, placeholder = { Text("llluminarium.com") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = code, onValueChange = { code = it; error = null }, singleLine = true,
                        label = { Text("Setup code") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    val typed = passphrase.isNotBlank() && address.isNotBlank()
                    // Paired before passphrases existed: only the link is there to show.
                    val linkShown = showLink || !typed
                    if (typed) {
                        Text("On the computer with the spreadsheet, go to", fontSize = 14.sp)
                        Text(
                            text = address,
                            fontSize = 18.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text("and type this passphrase:", fontSize = 14.sp)
                        Text(
                            text = passphrase,
                            fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(14.dp),
                        )
                        Text(
                            "Then copy the rows in Excel, paste, and Send. They show up here within seconds. " +
                                "Tick \"Remember on this computer\" there to skip the typing next time.",
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary,
                        )
                        TextButton(onClick = { showLink = !showLink }) { Text(if (showLink) "Hide the link" else "Use a link instead") }
                    } else {
                        Text("Open this link on the computer with the spreadsheet and bookmark it. Tap New passphrase below to get words you can type instead.", fontSize = 14.sp)
                    }
                    if (linkShown) Text(
                        text = link,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(10.dp),
                    )
                    if (linkShown) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            try {
                                context.startActivity(Intent.createChooser(
                                    Intent(Intent.ACTION_SEND).setType("text/plain")
                                        .putExtra(Intent.EXTRA_SUBJECT, "Drop link (bookmark this)")
                                        .putExtra(Intent.EXTRA_TEXT, link),
                                    "Send the link to that computer",
                                ))
                            } catch (_: Exception) { }
                        }) { Text("Send link") }
                        OutlinedButton(onClick = {
                            clipboard.setText(AnnotatedString(link))
                            Toast.makeText(context, "Link copied", Toast.LENGTH_SHORT).show()
                        }) { Text("Copy") }
                    }
                    Text(
                        "Treat the passphrase and the link like a key. Anyone who has either can send a list to this phone (you would still review it first); nobody can read anything with them.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary,
                    )
                    Row {
                        TextButton(enabled = !busy, onClick = { run(null) }) { Text(if (busy) "Working…" else "New passphrase") }
                        TextButton(onClick = {
                            if (confirmDisconnect) { settings.clearDrop(); paired = false; link = ""; passphrase = ""; address = ""; confirmDisconnect = false }
                            else confirmDisconnect = true
                        }) { Text(if (confirmDisconnect) "Tap again to disconnect" else "Disconnect", color = MaterialTheme.colorScheme.error) }
                    }
                }
                error?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (paired) TextButton(onClick = onDismiss) { Text("Done") }
            else TextButton(enabled = !busy && site.isNotBlank() && code.isNotBlank(), onClick = { run(code) }) {
                Text(if (busy) "Connecting…" else "Connect")
            }
        },
        dismissButton = { if (!paired) TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
