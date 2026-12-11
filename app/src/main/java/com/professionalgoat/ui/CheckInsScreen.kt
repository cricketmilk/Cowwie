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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import com.professionalgoat.checkins.TrackerWorkbook
import com.professionalgoat.data.Backup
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
    // A department whose recipient is being set, and whether its tracker opens once that is saved.
    var askContactFor by remember { mutableStateOf<String?>(null) }
    var sendAfterContact by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var sendingAll by remember { mutableStateOf(false) }
    // The bulk workbook, built and waiting to be sent one way or the other.
    var workbookReady by remember { mutableStateOf<Pair<java.io.File, com.professionalgoat.checkins.EmailDraft>?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    // Backup encryption: whether a passphrase is set, the sheet that sets one, and a sealed backup waiting for its passphrase.
    var backupProtected by remember { mutableStateOf(Backup.protected(context)) }
    var askPassphrase by remember { mutableStateOf(false) }
    var sealedRestore by remember { mutableStateOf<String?>(null) }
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

    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                if (Backup.isSealed(text)) {
                    // Sealed: it is opened once its passphrase has been typed.
                    sealedRestore = text
                } else {
                    val r = Backup.restore(context, text)
                    refresh()
                    showDetails = false
                    toast("Restored ${r.hires} ${if (r.hires == 1) "hire" else "hires"} and ${r.followUps} ${if (r.followUps == 1) "follow-up" else "follow-ups"}.")
                }
            } catch (e: Exception) {
                toast(e.message?.takeIf { it.length < 120 } ?: "Couldn't read that backup.")
            }
        }
    }
    /** Hands the backup file to the share sheet: email it to yourself, or save it to Drive. */
    fun shareBackup() {
        // Only ever a sealed copy leaves the app.
        val sealed = Backup.sealedBundle(context)
        if (sealed == null) { askPassphrase = true; return }
        try {
            val file = ReportActivity.reportFile(context, "shachiku-backup-$today", "json")
            file.writeText(sealed)
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            context.startActivity(Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, uri)
                    .putExtra(Intent.EXTRA_SUBJECT, "Shachiku backup $today").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                "Save the backup somewhere safe",
            ))
        } catch (_: Exception) {
            toast("Couldn't make the backup file.")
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

    /**
     * The list under one heading and who it goes to. By department (the usual
     * way: the department decides who gets the list) the recipient is that
     * department's saved contact; by manager it is the manager on the hires.
     */
    fun teamFor(heading: String, all: List<Hire> = repo.load()): CheckInReport.Team =
        if (byManager) {
            val list = all.filter { it.managerOrNone == heading }
            CheckInReport.Team(heading, list.firstOrNull()?.manager.orEmpty(), list.firstOrNull { it.managerEmail.isNotBlank() }?.managerEmail.orEmpty(), list)
        } else {
            val c = repo.contact(heading)
            CheckInReport.Team(heading, c?.name.orEmpty(), c?.email.orEmpty(), all.filter { it.departmentOrNone == heading })
        }

    fun openTracker(heading: String) {
        val team = teamFor(heading)
        if (team.hires.isEmpty()) return
        ReportActivity.open(
            context,
            title = "Tracker · $heading",
            fileBase = "New Hire Check-in Tracker - $heading - $today",
            html = CheckInReport.teamHtml(team, today, sender()),
            email = CheckInReport.teamEmail(team, today, sender(), settings.workEmail),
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
     * One tap: every department's tracker as a tab in a single Excel workbook,
     * drafted to the work inbox with each department's message underneath.
     */
    fun sendAll() {
        if (sendingAll || !haveWorkEmail()) return
        val all = repo.load()
        val teams = CheckIns.group(all, byManager)
            .filter { (_, list) -> if (byManager) list.first().manager.isNotBlank() else true }
            .map { teamFor(it.first, all) }
        if (teams.isEmpty()) { toast("No hire has a manager listed yet."); return }
        // Built from the roster as it stands now: whatever has been marked received since the last send shows as received.
        try {
            val built = TrackerWorkbook.build(teams, today, sender())
            val file = ReportActivity.reportFile(context, "New Hire Check-in Trackers - $today", "xlsx")
            file.writeBytes(built.bytes)
            val draft = CheckInReport.batchEmail(teams, file.name, built.tabs, today, sender(), settings.workEmail)
            workbookReady = file to draft
        } catch (_: Exception) {
            toast("Couldn't build the workbook.")
        }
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
                fontSize = 34.sp,
                fontFamily = Hand,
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

        if (hires.isNotEmpty() && !backupProtected) {
            Text(
                text = "Backup is off until you set a passphrase · Set it",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).clickable { askPassphrase = true }.padding(vertical = 4.dp),
            )
        }

        if (received.isNotBlank()) {
            val found = remember(received) { HireImport.parse(received, today, settings.hireHeader).hires.size }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoughShape(12))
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
                    "spreadsheet to Shachiku from mail or Files. Name, department, manager and start date " +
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
            Spacer(Modifier.height(18.dp))
            Text(
                "Had a list here before? It is backed up on this phone in Documents › Shachiku.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary,
            )
            TextButton(onClick = { pickBackup.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) { Text("Restore from a backup") }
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
                StatBox(tally.active.toString(), if (tally.active == 1) "new hire" else "new hires", MaterialTheme.colorScheme.onSurfaceVariant, show == Show.ALL, Modifier.weight(1f)) {
                    show = Show.ALL
                }
            }
            Spacer(Modifier.height(10.dp))
            // A sheet with no manager column has only one way to group: by department.
            val anyManager = hires.any { it.manager.isNotBlank() }
            if (!anyManager && byManager) byManager = false
            if (anyManager) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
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
                if (groups.isNotEmpty() && show == Show.ALL) {
                    item(key = "send-all") {
                        OutlinedButton(
                            enabled = !sendingAll,
                            onClick = { sendAll() },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        ) { Text(if (byManager) "Send all trackers as one workbook" else "Send all departments as one workbook", maxLines = 1) }
                    }
                }
                groups.forEach { (heading, list) ->
                    item(key = "g-$byManager-$heading") {
                        // A tracker is about the whole list, not only the rows the filter left.
                        val team = teamFor(heading, hires)
                        GroupHeader(
                            heading = heading,
                            tally = Tally.of(team.hires, today),
                            // By department, who gets the list is shown and can be changed in place.
                            goesTo = if (byManager) null else listOf(team.contact, team.email).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "set who gets this list" },
                            onGoesTo = { askContactFor = heading },
                            onSend = {
                                if (!haveWorkEmail()) Unit
                                else if (byManager) {
                                    if (team.email.isBlank() && team.contact.isNotBlank()) askEmailFor = heading else openTracker(heading)
                                } else if (repo.contact(heading) == null) {
                                    sendAfterContact = true; askContactFor = heading
                                } else openTracker(heading)
                            },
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
                BrushButton(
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
                ) { Text("Leadership report", maxLines = 1) }
            }
        }
    }

    importText?.let { initial ->
        ImportDialog(
            initial = initial,
            today = today,
            onOpenFile = { pickFile.launch(listMimeTypes) },
            onDismiss = { importText = null; reviewingReceived = false },
            remembered = settings.hireHeader,
            savedColumns = settings.hireColumns,
            onColumns = { settings.hireColumns = it },
            onHeader = { settings.hireHeader = it },
            onAdd = { parsed, markPast ->
                val added = repo.addAll(parsed, markPast, today)
                refresh()
                importText = null
                if (reviewingReceived) { settings.dropPending = ""; received = ""; reviewingReceived = false }
                val already = parsed.size - added
                val fixed = repo.repaired
                toast(listOfNotNull(
                    "Added $added",
                    "$fixed corrected".takeIf { fixed > 0 },
                    "${already - fixed} already tracked".takeIf { already - fixed > 0 },
                ).joinToString(" · "))
            },
        )
    }

    if (showDrop) {
        DropDialog(settings = settings, onDismiss = { showDrop = false })
    }

    if (askPassphrase) {
        val scope = rememberCoroutineScope()
        var first by remember { mutableStateOf("") }
        var second by remember { mutableStateOf("") }
        var working by remember { mutableStateOf(false) }
        val ok = first.length >= 8 && first == second
        AlertDialog(
            onDismissRequest = { if (!working) askPassphrase = false },
            title = { Text("Backup passphrase") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("The backup kept outside the app is encrypted with this. You will need it to restore, on this phone or a new one.", fontSize = 14.sp)
                    Text("It cannot be recovered or reset. If it is forgotten, the backup cannot be opened.", fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
                    OutlinedTextField(
                        value = first, onValueChange = { first = it }, singleLine = true, label = { Text("Passphrase (8 or more characters)") },
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = second, onValueChange = { second = it }, singleLine = true, label = { Text("Again") },
                        isError = second.isNotEmpty() && second != first,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = ok && !working, onClick = {
                    working = true
                    scope.launch {
                        withContext(Dispatchers.IO) { Backup.setPassphrase(context, first) }
                        backupProtected = Backup.protected(context)
                        working = false; askPassphrase = false
                        toast(if (backupProtected) "Backup is on, and encrypted." else "Couldn't set the passphrase.")
                    }
                }) { Text(if (working) "Setting…" else "Set") }
            },
            dismissButton = { TextButton(enabled = !working, onClick = { askPassphrase = false }) { Text("Cancel") } },
        )
    }

    sealedRestore?.let { text ->
        val scope = rememberCoroutineScope()
        var pass by remember { mutableStateOf("") }
        var wrong by remember { mutableStateOf<String?>(null) }
        var working by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!working) sealedRestore = null },
            title = { Text("Open the backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This backup is encrypted. Enter the passphrase it was made with. What is on the phone now is replaced.", fontSize = 14.sp)
                    OutlinedTextField(
                        value = pass, onValueChange = { pass = it; wrong = null }, singleLine = true, label = { Text("Passphrase") },
                        isError = wrong != null, supportingText = { wrong?.let { Text(it) } },
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = pass.isNotEmpty() && !working, onClick = {
                    working = true
                    scope.launch {
                        try {
                            val r = withContext(Dispatchers.IO) { Backup.restore(context, text, pass) }
                            refresh(); sealedRestore = null; showDetails = false
                            toast("Restored ${r.hires} ${if (r.hires == 1) "hire" else "hires"} and ${r.followUps} ${if (r.followUps == 1) "follow-up" else "follow-ups"}.")
                        } catch (e: Exception) {
                            wrong = e.message?.takeIf { it.length < 120 } ?: "Couldn't open that backup."
                        }
                        working = false
                    }
                }) { Text(if (working) "Opening…" else "Restore") }
            },
            dismissButton = { TextButton(enabled = !working, onClick = { sealedRestore = null }) { Text("Cancel") } },
        )
    }

    workbookReady?.let { (file, draft) ->
        val xlsx = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        AlertDialog(
            onDismissRequest = { workbookReady = null },
            title = { Text("Workbook ready") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(file.name, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                    Text("Email it to your work address with each department's message written out. Check the attachment is there before you send.", fontSize = 14.sp)
                    Button(onClick = { sendEmail(context, draft, listOf(file), xlsx); workbookReady = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("Email to work")
                    }
                    Text("If your mail app drops the attachment, share the file instead and pick your mail app, or save it to Drive or Files.", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                    OutlinedButton(onClick = { shareFiles(context, "check-in trackers", listOf(file), xlsx, draft); workbookReady = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("Share the file…")
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { workbookReady = null }) { Text("Close") } },
        )
    }

    editing?.let { hire ->
        HireDialog(
            hire = hire,
            today = today,
            onDismiss = { editing = null },
            onSave = { saved ->
                if (hire.id.isBlank()) {
                    repo.addAll(listOf(ParsedHire(saved.name, saved.department, saved.manager, saved.managerEmail, saved.start, saved.rehire, null, saved.terminatedOn)), false, today)
                } else repo.update(saved)
                refresh()
                editing = null
            },
            onDelete = { repo.delete(hire.id); refresh(); editing = null },
        )
    }

    askContactFor?.let { department ->
        val existing = remember(department) { repo.contact(department) }
        var who by remember(department) { mutableStateOf(existing?.name.orEmpty()) }
        var address by remember(department) { mutableStateOf(existing?.email.orEmpty()) }
        fun close(open: Boolean) {
            val go = open && sendAfterContact
            askContactFor = null; sendAfterContact = false
            hires = repo.load() // redraws the heading with the new recipient
            if (go) openTracker(department)
        }
        AlertDialog(
            onDismissRequest = { close(false) },
            title = { Text("Who gets $department's list?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Saved once for this department. Their name opens the email; their address heads the draft so you know where to forward it.", fontSize = 14.sp)
                    OutlinedTextField(
                        value = who, onValueChange = { who = it }, singleLine = true, label = { Text("Manager's name") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = address, onValueChange = { address = it }, singleLine = true, label = { Text("Their email") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    // Saved even when blank, so "skip" is remembered and the question is not asked on every send.
                    repo.setContact(department, who, address)
                    close(true)
                }) { Text(if (who.isBlank() && address.isBlank()) "Skip" else if (sendAfterContact) "Save and continue" else "Save") }
            },
            dismissButton = { TextButton(onClick = { close(false) }) { Text("Cancel") } },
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
                    Spacer(Modifier.height(10.dp))
                    Text("Backup", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                    Text(
                        text = if (backupProtected) {
                            "Encrypted with your passphrase and saved after every change to Documents › Shachiku on this phone, where uninstalling the app does not erase it."
                        } else {
                            "Off. Set a passphrase and an encrypted backup is kept in Documents › Shachiku on this phone, where uninstalling the app does not erase it."
                        },
                        fontSize = 13.sp,
                        color = if (backupProtected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { askPassphrase = true }) { Text(if (backupProtected) "Change the passphrase" else "Set a backup passphrase") }
                    Row {
                        TextButton(onClick = { shareBackup() }) { Text("Send a copy") }
                        TextButton(onClick = { pickBackup.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) { Text("Restore") }
                    }
                    if (hires.isNotEmpty()) {
                        TextButton(onClick = {
                            if (confirmClear) {
                                hires.forEach { repo.delete(it.id) }
                                refresh(); confirmClear = false; showDetails = false
                                toast("List cleared. Today's earlier version is kept in the app's snapshots.")
                            } else confirmClear = true
                        }) {
                            Text(if (confirmClear) "Tap again to remove all ${hires.size} from the list" else "Clear the whole list", color = MaterialTheme.colorScheme.error)
                        }
                    }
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
            .inkCard(12)
            .border(1.5.dp, if (selected) color else Color.Transparent, RoughShape(12))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(value, fontSize = 34.sp, lineHeight = 36.sp, fontFamily = Hand, color = color)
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
private fun GroupHeader(heading: String, tally: Tally, goesTo: String?, onGoesTo: () -> Unit, onSend: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = heading,
                fontSize = 24.sp,
                fontFamily = Hand,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val parts = listOfNotNull(
                "${tally.active} ${if (tally.active == 1) "hire" else "hires"}",
                "${tally.overdue} past due".takeIf { tally.overdue > 0 },
                "${tally.dueSoon} due soon".takeIf { tally.dueSoon > 0 },
                "all current".takeIf { tally.overdue == 0 && tally.dueSoon == 0 && tally.active > 0 },
                "${tally.terminated} terminated".takeIf { tally.terminated > 0 },
            )
            Text(
                text = parts.joinToString(" · "),
                fontSize = 12.sp,
                color = if (tally.overdue > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
            )
            if (goesTo != null) {
                Text(
                    text = "→ $goesTo",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onGoesTo).padding(vertical = 2.dp),
                )
            }
        }
        if (onSend != null) OutlinedButton(onClick = onSend) { Text("Send tracker", maxLines = 1) }
    }
}

@Composable
private fun HireCard(hire: Hire, today: LocalDate, byManager: Boolean, onToggle: (Milestone) -> Unit, onEdit: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .inkCard(14, stars = true)
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onEdit).padding(end = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        hire.name, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = if (hire.isTerminated) 0.55f else 1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    if (hire.rehire) NameTag("REHIRE", Color(0xFF8AB4F8))
                    if (hire.isTerminated) NameTag("TERMINATED", MaterialTheme.colorScheme.error)
                }
                val other = if (byManager) hire.department else hire.manager
                Text(
                    text = listOfNotNull(
                        other.takeIf { it.isNotBlank() },
                        (if (hire.rehire) "rehired " else "started ") + hire.start.format(shortDate),
                        hire.terminatedOn?.let { "left ${it.format(shortDate)}" },
                    ).joinToString(" · "),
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

/** A mark after a name: came back, or has left. */
@Composable
private fun NameTag(text: String, color: Color) {
    Text(
        text = text,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        color = color,
        maxLines = 1,
        modifier = Modifier.border(1.dp, color, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

/** One check-in: its name over its date. Filled green once it is in; tap to flip. Blank once the person has left. */
@Composable
private fun MilestoneBox(hire: Hire, m: Milestone, today: LocalDate, modifier: Modifier, onClick: () -> Unit) {
    val status = hire.status(m, today)
    val done = status == Status.DONE
    val closed = status == Status.CLOSED
    // Fill, edge and lettering for each state: jade once it is in, ember when late, gold when near.
    val (fill, edge, text) = when (status) {
        Status.DONE -> Triple(Ink.Jade, Color(0xFF3F8F68), Color(0xFF05240F))
        Status.OVERDUE -> Triple(Color(0xFF6A2A23), Ink.Ember, Color(0xFFFFB9AE))
        Status.DUE_SOON -> Triple(Color(0xFF4F3D1C), Ink.Gold, Color(0xFFF2D089))
        Status.UPCOMING -> Triple(Ink.Raised, Color(0xFF55577A), Ink.Mist)
        Status.CLOSED -> Triple(Color.Transparent, Color(0xFF3A3C5A), Ink.Mist.copy(alpha = 0.45f))
    }
    val shape = RoughShape(8)
    Column(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .border(1.5.dp, edge, shape)
            // Nothing is owed for someone who has left, so there is nothing to tick.
            .clickable(enabled = !closed, onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(if (done) "✓ ${m.short}" else m.short, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = text, maxLines = 1)
        Text(
            text = if (closed) "–" else (hire.doneOn(m) ?: hire.due(m)).format(shortDate),
            fontSize = 10.sp,
            color = text.copy(alpha = 0.85f),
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
    remembered: List<String>?,
    savedColumns: List<String>?,
    onColumns: (List<String>?) -> Unit,
    onHeader: (List<String>) -> Unit,
    onAdd: (List<ParsedHire>, Boolean) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    var markPast by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    // Columns set by hand in this sheet; null until one is changed.
    var picked by remember { mutableStateOf<List<String>?>(null) }
    // Set once "Detect again" is pressed, to stop obeying what was saved from an earlier list.
    var ignoreSaved by remember { mutableStateOf(false) }
    val auto = remember(text) { HireImport.parse(text, today, remembered) }
    // Columns saved from an earlier list are obeyed when this one has the same number of them.
    val saved = savedColumns?.takeIf { !ignoreSaved && it.size == auto.columns.size && auto.columns.isNotEmpty() }
    val forced = picked?.takeIf { it.size == auto.columns.size } ?: saved
    val result = remember(text, forced) { if (forced == null) auto else HireImport.parse(text, today, remembered, forced) }
    var menuFor by remember { mutableStateOf(-1) }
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
                            text = listOfNotNull(
                                p.name,
                                p.manager.takeIf { it.isNotBlank() },
                                (if (p.rehire) "rehire, starts " else "starts ") + p.start.format(typedDate),
                                p.terminated?.let { "terminated ${it.format(typedDate)}" },
                            ).joinToString(" · "),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (result.columns.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("HOW EACH COLUMN IS READ", fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text(
                    "The first row is shown as an example. If a column is wrong, tap what it is read as and pick the right one. It is remembered for next time.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary,
                )
                result.columns.forEachIndexed { i, role ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = result.sample.getOrElse(i) { "" }.ifBlank { "(blank)" },
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (role == HireImport.IGNORE) 0.45f else 1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Box {
                            Text(
                                text = "$role ▾",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (role == HireImport.IGNORE) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable { menuFor = i }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                            DropdownMenu(expanded = menuFor == i, onDismissRequest = { menuFor = -1 }) {
                                HireImport.ROLES.forEach { option ->
                                    DropdownMenuItem(text = { Text(option) }, onClick = {
                                        // One column per role: the column that held this role before gives it up.
                                        picked = result.columns.mapIndexed { k, r -> if (k == i) option else if (r == option && option != HireImport.IGNORE) HireImport.IGNORE else r }
                                        menuFor = -1
                                    })
                                }
                            }
                        }
                    }
                }
                if (forced != null) {
                    TextButton(onClick = { picked = null; ignoreSaved = true }) { Text("Detect the columns again") }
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
                    onClick = {
                        // What was set by hand is kept for next time; so is a header row, when the list had one.
                        if (picked != null) onColumns(picked) else if (ignoreSaved) onColumns(null)
                        result.header?.let(onHeader)
                        onAdd(result.hires, markPast)
                    },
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
    var rehire by remember { mutableStateOf(hire.rehire) }
    var leftText by remember { mutableStateOf(hire.terminatedOn?.format(typedDate).orEmpty()) }
    val left = leftText.takeIf { it.isNotBlank() }?.let { HireImport.parseDate(it, today) }
    val leftOk = leftText.isBlank() || left != null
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
                    startText, { startText = it }, singleLine = true, label = { Text(if (rehire) "Rehire date" else "Start date") },
                    isError = start == null,
                    supportingText = { Text(start?.format(longDate) ?: "Try 11/3/2026 or Nov 3") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { rehire = !rehire }) {
                    Checkbox(checked = rehire, onCheckedChange = { rehire = it })
                    Text("Rehire (check-ins count from this date)", fontSize = 14.sp)
                }
                OutlinedTextField(
                    leftText, { leftText = it }, singleLine = true, label = { Text("Termination date") },
                    isError = !leftOk,
                    supportingText = {
                        Text(when {
                            leftText.isBlank() -> "Blank while they are employed"
                            left == null -> "Try 11/3/2026 or Nov 3"
                            else -> "Terminated ${left.format(longDate)}. Nothing further is tracked."
                        })
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (leftText.isBlank()) {
                    TextButton(onClick = { leftText = today.format(typedDate) }) { Text("Mark terminated today", color = MaterialTheme.colorScheme.error) }
                } else {
                    TextButton(onClick = { leftText = "" }) { Text("Not terminated") }
                }
                if (!isNew) {
                    TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) {
                        Text(if (confirmDelete) "Tap again to remove ${hire.name}" else "Remove from check-ins", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && start != null && leftOk,
                onClick = {
                    onSave(hire.copy(
                        name = name.trim(), department = department.trim(), manager = manager.trim(),
                        managerEmail = email.trim(), startEpochDay = start!!.toEpochDay(),
                        rehire = rehire, terminatedEpochDay = left?.toEpochDay(),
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
    var checking by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf<String?>(null) }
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
                                .inkCard(12)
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
                            .inkCard(10)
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
                        "Treat the passphrase and the link like a key. Anyone who has either can send to this phone and read the portal chat.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary,
                    )
                    OutlinedButton(enabled = !busy && !checking, modifier = Modifier.fillMaxWidth(), onClick = {
                        checking = true; checked = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { checkPortalUpdate(settings) }
                            checked = result.message + (if (result.waiting != null) " Open Home to review it." else "")
                            checking = false
                        }
                    }) { Text(if (checking) "Asking the site…" else "Check for a portal update") }
                    checked?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary) }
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
