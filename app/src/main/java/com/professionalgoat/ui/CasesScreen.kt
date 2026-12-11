package com.professionalgoat.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.professionalgoat.ReportActivity
import com.professionalgoat.cases.Attention
import com.professionalgoat.cases.Case
import com.professionalgoat.cases.Cases
import com.professionalgoat.cases.CasesWorkbook
import com.professionalgoat.cases.Duty
import com.professionalgoat.cases.Kind
import com.professionalgoat.cases.QuickLine
import com.professionalgoat.checkins.DropInbox
import com.professionalgoat.checkins.EmailDraft
import com.professionalgoat.checkins.HireImport
import com.professionalgoat.checkins.Sender
import com.professionalgoat.data.CaseRepository
import com.professionalgoat.data.HireRepository
import com.professionalgoat.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val caseDay = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val caseDate = DateTimeFormatter.ofPattern("M/d/yyyy", Locale.US)

/** A case being looked at before it is saved: new from a line, changed by a line, or opened to edit. */
data class CaseDraft(
    val case: Case,
    val isNew: Boolean,
    /** The line it came from, when it came from one. */
    val line: String? = null,
    /** True when the line did not show whether this is an injury or a leave. */
    val askKind: Boolean = false,
    /** Which waiting note from the other computer this is, so it can be taken off the pile once saved. */
    val pendingIndex: Int? = null,
)

/** Everything the screen shows, so it can be drawn from made-up cases in tests. */
data class CasesState(
    val today: LocalDate,
    val cases: List<Case>,
    val line: String = "",
    /** Notes sent from the paste page and not yet filed. */
    val pending: List<String> = emptyList(),
    val showClosed: Boolean = false,
)

class CasesActions(
    val back: () -> Unit = {},
    val lineChanged: (String) -> Unit = {},
    val submit: () -> Unit = {},
    val open: (Case) -> Unit = {},
    val filePending: (Int) -> Unit = {},
    val dropPending: (Int) -> Unit = {},
    val export: () -> Unit = {},
    val toggleClosed: () -> Unit = {},
)

/**
 * Loss prevention and leaves of absence, tracked a line at a time. Type what
 * happened, starting with the person's placeholder; the app files it, and a
 * later line about the same person brings their case up to date.
 *
 * Nobody is named here. People are placeholders the user makes up, and the key
 * to them is kept wherever the user keeps it, never in the app.
 */
@Composable
fun CasesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = remember { CaseRepository(context) }
    val settings = remember { Settings(context) }
    val hires = remember { try { HireRepository(context).load() } catch (_: Exception) { emptyList() } }
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()

    var cases by remember { mutableStateOf(repo.load()) }
    var line by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf(settings.casePending.lines().filter { it.isNotBlank() }) }
    var showClosed by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<CaseDraft?>(null) }
    var workbook by remember { mutableStateOf<Pair<File, EmailDraft>?>(null) }

    fun units() = (hires.map { it.department } + cases.map { it.unit }).filter { it.isNotBlank() }.distinctBy { it.lowercase() }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun setPending(list: List<String>) { pending = list; settings.casePending = list.joinToString("\n") }

    fun read(text: String, pendingIndex: Int? = null) {
        val r = QuickLine.read(text, today, cases, units())
        if (r == null) { toast("Start the line with the person's placeholder."); return }
        val target = QuickLine.target(r, cases)
        draft = CaseDraft(QuickLine.apply(r, target, today), isNew = target == null, line = r.line, askKind = target == null && r.kind == null, pendingIndex = pendingIndex)
    }

    // Anything typed on the other computer since the last look.
    LifecycleResumeEffect(Unit) {
        scope.launch {
            withContext(Dispatchers.IO) { DropInbox.collect(settings) }
            pending = settings.casePending.lines().filter { it.isNotBlank() }
        }
        onPauseOrDispose { }
    }

    CasesContent(
        CasesState(today, cases, line, pending, showClosed),
        CasesActions(
            back = onBack,
            lineChanged = { line = it },
            submit = { if (line.isNotBlank()) read(line) },
            open = { draft = CaseDraft(it, isNew = false) },
            filePending = { i -> pending.getOrNull(i)?.let { read(it, i) } },
            dropPending = { i -> setPending(pending.filterIndexed { j, _ -> j != i }) },
            toggleClosed = { showClosed = !showClosed },
            export = {
                try {
                    val sender = Sender(settings.senderName, settings.senderOrg)
                    val file = ReportActivity.reportFile(context, "Loss Prevention and LOA - $today", "xlsx")
                    file.writeBytes(CasesWorkbook.build(cases, today, sender))
                    val open = cases.filter { it.isOpen }
                    workbook = file to EmailDraft(
                        settings.workEmail, "Loss prevention and LOA trackers: $today",
                        "Attached: ${file.name}, with a Loss Prevention tab (${open.count { it.kind == Kind.INJURY }} open) and an LOA tab (${open.count { it.kind == Kind.LEAVE }} open).\n\n" +
                            "People are listed under placeholders. Use the site's \"fill in names\" page on the work computer to put the names in.",
                    )
                } catch (_: Exception) { toast("Couldn't build the workbook.") }
            },
        ),
    )

    draft?.let { d ->
        val names = remember { hires.map { it.name } }
        CaseDialog(
            draft = d, today = today, realNames = names,
            suggest = { try { DropInbox.words(context).shuffled().take(2).joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } } catch (_: Exception) { "" } },
            taken = { p -> cases.any { it.isOpen && Cases.samePerson(it.person, p) } },
            onSave = { saved ->
                repo.save(saved); cases = repo.load()
                if (d.line != null && d.pendingIndex == null) line = ""
                d.pendingIndex?.let { i -> setPending(pending.filterIndexed { j, _ -> j != i }) }
                draft = null
            },
            onDelete = if (d.isNew) null else ({ repo.delete(d.case.id); cases = repo.load(); draft = null }),
            onDismiss = { draft = null },
        )
    }

    workbook?.let { (file, email) ->
        val xlsx = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        AlertDialog(
            onDismissRequest = { workbook = null },
            title = { Text("Workbook ready") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(file.name, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                    Text("People are under their placeholders. Check the attachment is there before you send.", fontSize = 14.sp)
                    Button(onClick = { sendEmail(context, email, listOf(file), xlsx); workbook = null }, modifier = Modifier.fillMaxWidth()) { Text("Email to work") }
                    OutlinedButton(onClick = { shareFiles(context, "case trackers", listOf(file), xlsx, email); workbook = null }, modifier = Modifier.fillMaxWidth()) { Text("Share the file…") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { workbook = null }) { Text("Close") } },
        )
    }
}

@Composable
fun CasesContent(state: CasesState, actions: CasesActions) {
    val today = state.today
    val open = state.cases.filter { it.isOpen }
    val closed = state.cases.filterNot { it.isOpen }.sortedByDescending { it.closedEpochDay }
    val attention = Cases.attention(state.cases, today)
    val errorColor = MaterialTheme.colorScheme.error
    val secondary = MaterialTheme.colorScheme.secondary

    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = actions.back) { Text("‹ Back", fontSize = 16.sp) }
            Spacer(Modifier.width(8.dp))
            Text("Cases", fontSize = 34.sp, fontFamily = Hand, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            if (state.cases.isNotEmpty()) OutlinedButton(onClick = actions.export) { Text("Excel") }
        }
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = state.line, onValueChange = actions.lineChanged, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("maple lantern ICU back strain 12/3, light duty, next dr 12/17", color = secondary.copy(alpha = 0.6f), fontSize = 14.sp) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { actions.submit() }),
            maxLines = 4,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Placeholder first, then what happened. Never a real name.", fontSize = 12.sp, color = secondary, modifier = Modifier.weight(1f))
            Button(onClick = actions.submit, enabled = state.line.isNotBlank()) { Text("File it") }
        }
        Spacer(Modifier.height(12.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.pending.isNotEmpty()) {
                item { SectionLabel("From your computer · ${state.pending.size}", Ink.Jade) }
                items(state.pending.size) { i ->
                    Row(modifier = Modifier.fillMaxWidth().inkCard().clickable { actions.filePending(i) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(state.pending[i], fontSize = 14.sp, color = Ink.Ghost, modifier = Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { actions.dropPending(i) }) { Text("✕", color = Ink.Mist) }
                    }
                }
            }
            if (attention.isNotEmpty()) {
                item { SectionLabel("Needs you · ${attention.size}", errorColor) }
                items(attention, key = { "a" + it.case.id }) { a -> AttentionRow(a, today, errorColor) { actions.open(a.case) } }
            }
            for (kind in Kind.entries) {
                val mine = open.filter { it.kind == kind }.sortedBy { it.startEpochDay }
                item { SectionLabel("${kind.label} · ${mine.size} open", Ink.Gold) }
                if (mine.isEmpty()) item {
                    Text(
                        if (kind == Kind.INJURY) "No open injury cases." else "Nobody on leave.",
                        fontSize = 14.sp, color = secondary, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                    )
                }
                items(mine, key = { it.id }) { c -> CaseRow(c, today) { actions.open(c) } }
            }
            if (closed.isNotEmpty()) {
                item { TextButton(onClick = actions.toggleClosed) { Text(if (state.showClosed) "Hide closed (${closed.size})" else "Show closed (${closed.size})") } }
                if (state.showClosed) items(closed, key = { it.id }) { c -> CaseRow(c, today) { actions.open(c) } }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, color: Color) {
    Text(text.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color, letterSpacing = 1.2.sp, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
}

@Composable
private fun AttentionRow(a: Attention, today: LocalDate, errorColor: Color, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().inkCard().clickable(onClick = onClick).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(a.case.person, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Ink.Ghost)
            Text(a.what, fontSize = 13.sp, color = if (a.overdue(today)) errorColor else MaterialTheme.colorScheme.secondary)
        }
        a.on?.let { Text(it.format(caseDay), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (a.overdue(today)) errorColor else Ink.Gold) }
    }
}

@Composable
private fun CaseRow(c: Case, today: LocalDate, onClick: () -> Unit) {
    val secondary = MaterialTheme.colorScheme.secondary
    Row(modifier = Modifier.fillMaxWidth().inkCard().clickable(onClick = onClick).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(c.person, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Ink.Ghost)
            Text(listOf(c.unit, c.what).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { c.kind.label }, fontSize = 13.sp, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val detail = when {
                !c.isOpen -> "${if (c.kind == Kind.INJURY) "Cleared" else "Returned"} ${c.closed!!.format(caseDay)}"
                c.kind == Kind.INJURY -> listOfNotNull(
                    "Since ${c.start.format(caseDay)}", c.restrictions.takeIf { it.isNotBlank() }, c.nextVisit?.let { "next visit ${it.format(caseDay)}" },
                ).joinToString(" · ")
                else -> listOfNotNull("From ${c.start.format(caseDay)}", c.expectedReturn?.let { "back ${it.format(caseDay)}" }, "intermittent".takeIf { c.intermittent == true }).joinToString(" · ")
            }
            Text(detail, fontSize = 12.sp, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        val tone = when { !c.isOpen -> Ink.Jade; c.duty == Duty.OFF -> MaterialTheme.colorScheme.error; else -> Ink.Gold }
        Text(
            c.status(today), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = tone,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(tone.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * A case laid out to check and correct: what a line was understood to say
 * before it is saved, or an existing case opened to edit. Dates are typed the
 * way they are anywhere else in the app ("12/17", "Dec 17"); an empty
 * cleared / returned date means the case is still open.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaseDialog(
    draft: CaseDraft,
    today: LocalDate,
    realNames: Collection<String>,
    suggest: () -> String,
    /** True when [person] already has an open case, so a new one would be a second. */
    taken: (String) -> Boolean,
    onSave: (Case) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val c = draft.case
    fun show(day: Long?) = day?.let { LocalDate.ofEpochDay(it).format(caseDate) }.orEmpty()

    var person by remember { mutableStateOf(c.person) }
    var kind by remember { mutableStateOf(if (draft.askKind) null else c.kind) }
    var unit by remember { mutableStateOf(c.unit) }
    var what by remember { mutableStateOf(c.what) }
    var start by remember { mutableStateOf(show(c.startEpochDay)) }
    var closed by remember { mutableStateOf(show(c.closedEpochDay)) }
    var treatment by remember { mutableStateOf(c.treatment) }
    var lostTime by remember { mutableStateOf(c.lostTime) }
    var lostDays by remember { mutableStateOf(c.lostDays?.toString().orEmpty()) }
    var duty by remember { mutableStateOf(c.duty) }
    var restrictions by remember { mutableStateOf(c.restrictions) }
    var assignment by remember { mutableStateOf(c.assignment) }
    var nextVisit by remember { mutableStateOf(show(c.nextVisitEpochDay)) }
    var expected by remember { mutableStateOf(show(c.expectedReturnEpochDay)) }
    var intermittent by remember { mutableStateOf(c.intermittent) }
    var note by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    fun day(text: String): Long? = HireImport.parseDate(text, today)?.toEpochDay()
    fun bad(text: String) = text.isNotBlank() && day(text) == null
    val datesOk = !bad(start) && !bad(closed) && !bad(nextVisit) && !bad(expected) && start.isNotBlank()
    val realName = Cases.looksLikeRealName(person, realNames)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (draft.isNew) "New case" else if (draft.line != null) "Update ${c.person}" else c.person) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                draft.line?.let { Text("“$it”", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(person, { person = it }, label = { Text("Placeholder") }, singleLine = true, modifier = Modifier.weight(1f), isError = realName)
                    if (draft.isNew) TextButton(onClick = { suggest().takeIf { it.isNotBlank() }?.let { person = it } }) { Text("Suggest") }
                }
                if (realName) Text("That matches a name on your hire list. Use a made-up placeholder so this never says who it is about.", fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
                if (draft.isNew && !realName && taken(person) && draft.line == null) Text("This person already has an open case.", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)

                if (draft.isNew) {
                    if (draft.askKind && kind == null) Text("Is this an injury or a leave?", fontSize = 13.sp, color = Ink.Gold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Kind.entries.forEach { k -> FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.label) }) }
                    }
                }
                val k = kind
                if (k != null) {
                    OutlinedTextField(unit, { unit = it }, label = { Text(if (k == Kind.INJURY) "Unit" else "Department") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(what, { what = it }, label = { Text(if (k == Kind.INJURY) "What happened" else "Leave type") }, modifier = Modifier.fillMaxWidth())
                    DateField(start, { start = it }, if (k == Kind.INJURY) "Date of incident" else "Start", bad(start) || start.isBlank())
                    if (k == Kind.INJURY) {
                        YesNo("Medical treatment sought", treatment) { treatment = it }
                        YesNo("Lost time", lostTime) { lostTime = it }
                        if (lostTime == true) OutlinedTextField(lostDays, { v -> lostDays = v.filter { it.isDigit() }.take(3) }, label = { Text("Days lost") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text("Work release", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Duty.entries.forEach { d -> FilterChip(selected = duty == d, onClick = { duty = if (duty == d) null else d }, label = { Text(d.label) }) }
                        }
                        OutlinedTextField(restrictions, { restrictions = it }, label = { Text("Restrictions") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(assignment, { assignment = it }, label = { Text("Temporary assignment") }, modifier = Modifier.fillMaxWidth())
                        DateField(nextVisit, { nextVisit = it }, "Next doctor visit", bad(nextVisit))
                        DateField(closed, { closed = it }, "Date cleared (empty while open)", bad(closed))
                    } else {
                        DateField(expected, { expected = it }, "Expected return", bad(expected))
                        DateField(closed, { closed = it }, "Actual return (empty while out)", bad(closed))
                        Text("Continuous or intermittent", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = intermittent == false, onClick = { intermittent = if (intermittent == false) null else false }, label = { Text("Continuous") })
                            FilterChip(selected = intermittent == true, onClick = { intermittent = if (intermittent == true) null else true }, label = { Text("Intermittent") })
                        }
                    }
                    if (draft.line == null) OutlinedTextField(note, { note = it }, label = { Text("Add a note") }, modifier = Modifier.fillMaxWidth())
                    if (c.timeline.isNotEmpty()) {
                        Text("Timeline", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink.Gold)
                        c.timeline.asReversed().forEach { e ->
                            Text("${LocalDate.ofEpochDay(e.epochDay).format(caseDay)}  ${e.text}", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                    if (onDelete != null) {
                        if (!confirmDelete) TextButton(onClick = { confirmDelete = true }) { Text("Delete this case", color = MaterialTheme.colorScheme.error) }
                        else Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Delete for good?", fontSize = 13.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                            TextButton(onClick = { confirmDelete = false }) { Text("Keep") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = kind != null && person.isNotBlank() && datesOk && !realName,
                onClick = {
                    val k = kind ?: return@TextButton
                    val injury = k == Kind.INJURY
                    val added = note.trim().takeIf { it.isNotEmpty() }?.let { com.professionalgoat.cases.Entry(today.toEpochDay(), it) }
                    onSave(
                        c.copy(
                            kind = k, person = Cases.tidy(person), unit = unit.trim(), what = what.trim(),
                            startEpochDay = day(start) ?: c.startEpochDay,
                            closedEpochDay = day(closed),
                            timeline = c.timeline + listOfNotNull(added),
                            updatedEpochDay = today.toEpochDay(),
                            treatment = treatment.takeIf { injury },
                            lostTime = lostTime.takeIf { injury },
                            lostDays = lostDays.toIntOrNull().takeIf { injury && lostTime == true },
                            duty = duty.takeIf { injury },
                            restrictions = if (injury) restrictions.trim() else "",
                            assignment = if (injury) assignment.trim() else "",
                            nextVisitEpochDay = if (injury && closed.isBlank()) day(nextVisit) else null,
                            expectedReturnEpochDay = if (injury) null else day(expected),
                            intermittent = intermittent.takeIf { !injury },
                        ),
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DateField(value: String, onChange: (String) -> Unit, label: String, error: Boolean) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true, isError = error, modifier = Modifier.fillMaxWidth())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun YesNo(label: String, value: Boolean?, onChange: (Boolean?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        FilterChip(selected = value == true, onClick = { onChange(if (value == true) null else true) }, label = { Text("Yes") })
        Spacer(Modifier.width(8.dp))
        FilterChip(selected = value == false, onClick = { onChange(if (value == false) null else false) }, label = { Text("No") })
    }
}
