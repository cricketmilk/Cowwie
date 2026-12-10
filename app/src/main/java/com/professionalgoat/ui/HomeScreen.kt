package com.professionalgoat.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.professionalgoat.CasesActivity
import com.professionalgoat.CheckInsActivity
import com.professionalgoat.cases.Case
import com.professionalgoat.cases.Cases
import com.professionalgoat.PeopleActivity
import com.professionalgoat.ReportActivity
import com.professionalgoat.TalkActivity
import com.professionalgoat.TasksActivity
import com.professionalgoat.checkins.CheckInReport
import com.professionalgoat.checkins.CheckIns
import com.professionalgoat.checkins.DUE_SOON_DAYS
import com.professionalgoat.checkins.DropInbox
import com.professionalgoat.checkins.HireImport
import com.professionalgoat.checkins.Hire
import com.professionalgoat.checkins.Item
import com.professionalgoat.checkins.PortalLink
import com.professionalgoat.checkins.PortalUpdate
import com.professionalgoat.checkins.PortalWatch
import com.professionalgoat.checkins.Sender
import com.professionalgoat.checkins.Tally
import com.professionalgoat.data.CalendarEvent
import com.professionalgoat.data.CalendarRepository
import com.professionalgoat.data.CaseRepository
import com.professionalgoat.data.HireRepository
import com.professionalgoat.data.Person
import com.professionalgoat.data.PersonRepository
import com.professionalgoat.data.Settings
import com.professionalgoat.data.Task
import com.professionalgoat.data.TaskRepository
import com.professionalgoat.desk.Brief
import com.professionalgoat.desk.DeskClient
import com.professionalgoat.summary.ClaudeSummarizer
import com.professionalgoat.summary.LocalSummarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val homeDate = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
private val homeTime = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val homeDay = DateTimeFormatter.ofPattern("MMM d", Locale.US)

/** Everything the home screen shows, gathered in one place so it can be drawn from made-up data in tests. */
data class HomeState(
    val now: LocalDateTime,
    val hasCalendar: Boolean,
    val events: List<CalendarEvent>,
    /** Open follow-ups. */
    val tasks: List<Task>,
    val people: List<Person>,
    val hires: List<Hire>,
    val briefs: List<Brief>,
    val deskState: DeskState,
    val digest: String,
    val version: String,
    /** New hires sent from the paste page and not yet reviewed. */
    val received: Int = 0,
    /** Injury cases and leaves, under placeholders. */
    val cases: List<Case> = emptyList(),
    /** Notes about cases sent from the paste page and not yet filed. */
    val caseNotes: Int = 0,
    /** An update to the site's plugin, held there until approved here. */
    val portalUpdate: PortalUpdate? = null,
    /** The portal is paired; whether the computer's page is up right now; what has arrived unread. */
    val portalPaired: Boolean = false,
    val portalHere: Boolean = false,
    val portalUnread: Int = 0,
    val zone: ZoneId = ZoneId.systemDefault(),
)

class HomeActions(
    val openCheckIns: () -> Unit = {},
    val addHires: () -> Unit = {},
    val openTasks: () -> Unit = {},
    val openCases: () -> Unit = {},
    val openPeople: () -> Unit = {},
    val voiceNote: () -> Unit = {},
    val leadershipReport: () -> Unit = {},
    val clockFace: () -> Unit = {},
    val settings: () -> Unit = {},
    val grantCalendar: () -> Unit = {},
    val completeTask: (Task) -> Unit = {},
    val receive: (Item) -> Unit = {},
    val dismissBrief: (Brief) -> Unit = {},
    val reviewPortalUpdate: () -> Unit = {},
    val openTalk: () -> Unit = {},
)

/**
 * Home: what needs you today, and one tap to each tool. The day's numbers
 * across the top, then the next meeting, the check-ins closest to (or past)
 * their due date, today's follow-ups and whatever the desk sent, each
 * actionable where it sits. The always-on clock face is one of the tiles.
 */
@Composable
fun HomeScreen(
    hasCalendar: Boolean,
    onGrantCalendar: () -> Unit,
    onClockFace: () -> Unit,
    deskKey: Int = 0,
    onDeskChanged: () -> Unit = {},
    /** Bumped when the "waiting for your approval" notification is tapped. */
    reviewUpdate: Int = 0,
) {
    val context = LocalContext.current
    val calendar = remember { CalendarRepository(context) }
    val tasksRepo = remember { TaskRepository(context) }
    val hiresRepo = remember { HireRepository(context) }
    val peopleRepo = remember { PersonRepository(context) }
    val settings = remember { Settings(context) }
    val desk = remember { DeskClient(settings) }
    val scope = rememberCoroutineScope()

    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) { now = LocalDateTime.now(); delay(15_000) }
    }

    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumeTick++
        onPauseOrDispose { }
    }

    var events by remember { mutableStateOf(listOf<CalendarEvent>()) }
    LaunchedEffect(hasCalendar, resumeTick) {
        while (true) {
            events = if (hasCalendar) withContext(Dispatchers.IO) { calendar.todaysEvents() } else emptyList()
            delay(60_000)
        }
    }

    var tasks by remember { mutableStateOf(listOf<Task>()) }
    var people by remember { mutableStateOf(listOf<Person>()) }
    var hires by remember { mutableStateOf(listOf<Hire>()) }
    LaunchedEffect(resumeTick, now.toLocalDate()) {
        tasks = withContext(Dispatchers.IO) { tasksRepo.open() }
        people = withContext(Dispatchers.IO) { peopleRepo.load() }
        hires = withContext(Dispatchers.IO) { hiresRepo.load() }
    }

    val today = now.toLocalDate()
    val overdueTasks = tasks.count { it.isOverdue(today) }
    val localDigest = remember(events, now.minute, tasks) {
        LocalSummarizer.summarize(events, System.currentTimeMillis(), tasks.size, overdueTasks)
    }
    var aiDigest by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(events) {
        val key = settings.apiKey
        aiDigest = if (key.isBlank()) null else ClaudeSummarizer.summarize(key, settings.model, events)
    }

    var deskState by remember { mutableStateOf(DeskState.Unlinked) }
    var briefs by remember { mutableStateOf(listOf<Brief>()) }
    LaunchedEffect(deskKey) {
        if (!settings.deskLinked) { deskState = DeskState.Unlinked; briefs = emptyList(); return@LaunchedEffect }
        while (true) {
            try {
                val fresh = withContext(Dispatchers.IO) { desk.briefs(settings.lastBriefAt) }
                deskState = DeskState.Reachable
                if (fresh.isNotEmpty()) {
                    val known = briefs.map { it.id }.toSet()
                    briefs = (fresh.filterNot { it.id in known } + briefs).take(12)
                }
            } catch (_: Exception) {
                deskState = DeskState.Silent
            }
            delay(30_000)
        }
    }

    // A list sent from the paste page: collected whenever Home is up, shown until reviewed.
    var received by remember { mutableIntStateOf(0) }
    var cases by remember { mutableStateOf(listOf<Case>()) }
    var caseNotes by remember { mutableIntStateOf(0) }
    var portalUpdate by remember { mutableStateOf(PortalUpdate.parse(settings.dropUpdate)) }
    var showPortalUpdate by remember { mutableStateOf(false) }
    LaunchedEffect(resumeTick) {
        cases = withContext(Dispatchers.IO) { try { CaseRepository(context).load() } catch (_: Exception) { emptyList() } }
        while (true) {
            received = withContext(Dispatchers.IO) {
                DropInbox.collect(settings)
                PortalWatch.announceUpdate(context, settings)
                caseNotes = settings.casePending.lines().count { it.isNotBlank() }
                portalUpdate = PortalUpdate.parse(settings.dropUpdate)
                settings.dropPending.takeIf { it.isNotBlank() }?.let { HireImport.parse(it, today, settings.hireHeader).hires.size } ?: 0
            }
            if (!settings.dropPaired) break
            delay(20_000)
        }
    }

    // An update that is waiting opens its own dialog, once for each version each time the app starts,
    // and whenever its notification is tapped.
    LaunchedEffect(portalUpdate?.version, reviewUpdate) {
        val u = portalUpdate ?: return@LaunchedEffect
        if (reviewUpdate > 0 || PortalLink.dialogShownFor != u.version) {
            PortalLink.dialogShownFor = u.version
            showPortalUpdate = true
        }
    }

    var showSettings by remember { mutableStateOf(false) }
    val voiceNote = rememberVoiceNote(settings, desk, tasksRepo) { tasks = tasksRepo.open() }
    val version = remember {
        try { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() } catch (_: Exception) { "" }
    }

    HomeContent(
        state = HomeState(now, hasCalendar, events, tasks, people, hires, briefs, deskState, aiDigest ?: localDigest, version, received, cases, caseNotes, portalUpdate, settings.dropPaired, PortalLink.here, PortalLink.unread),
        actions = HomeActions(
            openCheckIns = { context.startActivity(Intent(context, CheckInsActivity::class.java)) },
            addHires = { context.startActivity(Intent(context, CheckInsActivity::class.java).putExtra(CheckInsActivity.EXTRA_ADD, true)) },
            openTasks = { context.startActivity(Intent(context, TasksActivity::class.java)) },
            openCases = { context.startActivity(Intent(context, CasesActivity::class.java)) },
            openPeople = { context.startActivity(Intent(context, PeopleActivity::class.java)) },
            voiceNote = voiceNote,
            leadershipReport = {
                if (hires.isEmpty()) {
                    context.startActivity(Intent(context, CheckInsActivity::class.java))
                } else {
                    val sender = Sender(settings.senderName, settings.senderOrg)
                    ReportActivity.open(
                        context,
                        title = "Leadership report",
                        fileBase = "New Hire Check-in Report - $today",
                        html = CheckInReport.leadershipHtml(hires, today, sender),
                        email = CheckInReport.leadershipEmail(hires, today, sender, settings.workEmail),
                    )
                }
            },
            clockFace = onClockFace,
            settings = { showSettings = true },
            reviewPortalUpdate = { showPortalUpdate = true },
            openTalk = { context.startActivity(Intent(context, TalkActivity::class.java)) },
            grantCalendar = onGrantCalendar,
            completeTask = { t -> tasksRepo.setDone(t.id, true); tasks = tasksRepo.open() },
            receive = { item -> hiresRepo.setDone(item.hire.id, item.milestone, today); hires = hiresRepo.load() },
            dismissBrief = { b ->
                briefs = briefs.filterNot { it.id == b.id }
                if (b.whenMillis > settings.lastBriefAt) settings.lastBriefAt = b.whenMillis
                scope.launch(Dispatchers.IO) { try { desk.ackBriefs(listOf(b.id)) } catch (_: Exception) {} }
            },
        ),
    )

    portalUpdate?.takeIf { showPortalUpdate }?.let { update ->
        PortalUpdateDialog(settings = settings, update = update, onDone = { decided ->
            showPortalUpdate = false
            if (decided) { settings.dropUpdate = ""; portalUpdate = null; PortalWatch.clearUpdate(context) }
        })
    }
    if (showSettings) {
        SettingsDialog(settings = settings, onDismiss = { showSettings = false }, onDeskChanged = onDeskChanged)
    }
}

@Composable
fun HomeContent(state: HomeState, actions: HomeActions) {
    val today = state.now.toLocalDate()
    val nowMillis = state.now.atZone(state.zone).toInstant().toEpochMilli()
    val tally = Tally.of(state.hires, today)
    val dueTasks = state.tasks.filter { it.isOverdue(today) || it.isDueOn(today) }
    val overdueTasks = state.tasks.count { it.isOverdue(today) }
    val timed = state.events.filter { !it.allDay }
    val left = timed.filter { it.endMillis > nowMillis }
    val error = MaterialTheme.colorScheme.error
    val gold = MaterialTheme.colorScheme.primary
    val calm = MaterialTheme.colorScheme.onBackground

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                ShachikuLogo(66.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = when (state.now.hour) { in 0..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" },
                        fontSize = 25.sp,
                        fontFamily = Hand,
                        maxLines = 1,
                        color = calm,
                    )
                    Text(
                        text = "${state.now.format(homeDate)} · ${state.now.format(homeTime)}",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                DeskChip(state.deskState)
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "Settings",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .clip(CircleShape)
                        .clickable(onClick = actions.settings)
                        .padding(8.dp)
                        .size(22.dp),
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                HomeStat(
                    value = tally.overdue.toString(),
                    label = if (tally.overdue == 1) "check-in past due" else "check-ins past due",
                    color = if (tally.overdue > 0) error else calm,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = actions.openCheckIns,
                )
                HomeStat(
                    value = dueTasks.size.toString(),
                    label = if (dueTasks.size == 1) "follow-up due" else "follow-ups due",
                    color = if (overdueTasks > 0) error else if (dueTasks.isNotEmpty()) gold else calm,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = actions.openTasks,
                )
                HomeStat(
                    value = if (state.hasCalendar) left.size.toString() else "–",
                    label = if (left.size == 1) "meeting left" else "meetings left",
                    color = calm,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = {},
                )
            }
        }

        // ------------------------------------------------------------ today
        item {
            HomeCard {
                CardTitle("Today", null) {}
                when {
                    !state.hasCalendar -> {
                        Text(
                            "Allow calendar access and your work meetings show here, from whichever accounts are already on this phone.",
                            fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = actions.grantCalendar) { Text("Allow calendar access") }
                    }
                    state.events.isEmpty() -> Text("Nothing on the calendar today.", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> {
                        val next = left.minByOrNull { it.startMillis }
                        if (next != null) {
                            val running = next.startMillis <= nowMillis
                            Text(
                                text = if (running) "NOW" else "NEXT · ${until(next.startMillis - nowMillis)}",
                                fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold,
                                color = if (running) MaterialTheme.colorScheme.tertiary else gold,
                            )
                            Text(next.title, fontSize = 24.sp, lineHeight = 28.sp, fontFamily = Hand, color = calm, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${clock(next.startMillis, state.zone)} – ${clock(next.endMillis, state.zone)}",
                                fontSize = 14.sp, color = MaterialTheme.colorScheme.secondary,
                            )
                        } else {
                            Text("Meetings are done for today.", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val rest = state.events.filter { it !== next }
                        if (rest.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            rest.take(6).forEach { e ->
                                val past = !e.allDay && e.endMillis <= nowMillis
                                Row(modifier = Modifier.padding(vertical = 3.dp).alpha(if (past) 0.4f else 1f), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (e.allDay) "All day" else clock(e.startMillis, state.zone),
                                        fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.width(74.dp),
                                    )
                                    Text(e.title, fontSize = 15.sp, color = calm, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (rest.size > 6) Text("+${rest.size - 6} more", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }

        // An update to the site's plugin waits there until it is approved here.
        state.portalUpdate?.let { update ->
            item {
                Text(
                    text = "Portal update ${update.version} is waiting for your approval · Review",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF05240F),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.tertiary)
                        .clickable(onClick = actions.reviewPortalUpdate)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }

        // The link to the computer: the eye is open while its page is up. Tap for the chat.
        if (state.portalPaired) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().inkCard().clickable(onClick = actions.openTalk).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PortalEye(open = state.portalHere, size = 34.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Portal", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink.Ghost)
                        Text(
                            if (state.portalHere) "Computer connected · tap to chat" else "Computer not connected · tap to chat",
                            fontSize = 12.sp, color = if (state.portalHere) Ink.Jade else MaterialTheme.colorScheme.secondary,
                        )
                    }
                    if (state.portalUnread > 0) {
                        Text(
                            "${state.portalUnread} new", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF05240F),
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.tertiary).padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }

        // -------------------------------------------------------- check-ins
        item {
            HomeCard {
                CardTitle("New hire check-ins", if (state.hires.isEmpty()) null else "See all", actions.openCheckIns)
                if (state.received > 0) {
                    Text(
                        text = (if (state.received == 1) "1 new hire" else "${state.received} new hires") + " received from your computer · Review",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF05240F),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.tertiary)
                            .clickable(onClick = actions.openCheckIns)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
                if (state.hires.isEmpty()) {
                    Text(
                        "Paste your new-hire list and every 30, 60 and 90-day check-in, 90-day evaluation, 6-month and 1-year check-in is tracked, with manager emails and a leadership report ready to send.",
                        fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = actions.addHires) { Text("Add new hires") }
                } else {
                    val urgent = CheckIns.overdue(state.hires, today) + CheckIns.comingDue(state.hires, today, DUE_SOON_DAYS)
                    if (urgent.isEmpty()) {
                        Text("Everything due so far is in.", fontSize = 15.sp, color = MaterialTheme.colorScheme.tertiary)
                        CheckIns.comingDue(state.hires, today, 366).firstOrNull()?.let {
                            Text(
                                "Next: ${it.hire.name}'s ${it.milestone.label}, ${it.due.format(homeDay)}",
                                fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    } else {
                        urgent.take(4).forEach { item ->
                            val late = item.daysOverdue(today)
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                DoneCircle(done = false, accent = if (late > 0) error else gold) { actions.receive(item) }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(item.hire.name, fontSize = 16.sp, color = calm, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOf(item.milestone.label, item.hire.manager).filter { it.isNotBlank() }.joinToString(" · "),
                                        fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = when {
                                        late > 0 -> if (late == 1L) "1 day late" else "$late days late"
                                        late == 0L -> "due today"
                                        else -> "due ${item.due.format(homeDay)}"
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (late > 0) error else gold,
                                )
                            }
                        }
                        Text(
                            text = (if (urgent.size > 4) "+${urgent.size - 4} more · " else "") + "Tap a circle when the form comes in",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }

        // -------------------------------------------------------------- cases
        // Only once there is something to show: doctor visits and returns coming up, and notes waiting to be filed.
        val caseAttention = Cases.attention(state.cases, today)
        if (caseAttention.isNotEmpty() || state.caseNotes > 0) item {
            HomeCard {
                val open = state.cases.count { it.isOpen }
                CardTitle("Cases · $open open", "See all", actions.openCases)
                if (state.caseNotes > 0) {
                    Text(
                        text = (if (state.caseNotes == 1) "1 note" else "${state.caseNotes} notes") + " received from your computer · File",
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ink.Jade,
                        modifier = Modifier.fillMaxWidth().clickable(onClick = actions.openCases).padding(vertical = 6.dp),
                    )
                }
                caseAttention.take(3).forEach { a ->
                    Row(modifier = Modifier.fillMaxWidth().clickable(onClick = actions.openCases).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.case.person, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink.Ghost, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(a.what, fontSize = 13.sp, color = if (a.overdue(today)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary)
                        }
                        a.on?.let { Text(it.format(homeDay), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (a.overdue(today)) MaterialTheme.colorScheme.error else Ink.Gold) }
                    }
                }
                if (caseAttention.size > 3) Text("and ${caseAttention.size - 3} more", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
            }
        }

        // -------------------------------------------------------- follow-ups
        item {
            HomeCard {
                CardTitle("Follow-ups", if (state.tasks.isEmpty()) "Add" else "See all", actions.openTasks)
                if (dueTasks.isEmpty()) {
                    Text(
                        text = if (state.tasks.isEmpty()) "Nothing to chase. Add one by typing or by voice."
                        else "Nothing due today · ${state.tasks.size} open",
                        fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    dueTasks.take(4).forEach { t ->
                        TaskRow(
                            task = t, people = state.people, today = today,
                            accent = if (t.isOverdue(today)) error else gold,
                            onToggle = { actions.completeTask(t) }, onEdit = actions.openTasks, onDelete = {},
                        )
                    }
                    if (dueTasks.size > 4) Text("+${dueTasks.size - 4} more", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                }
            }
        }

        if (state.briefs.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("FROM IFREGLEN", fontSize = 11.sp, letterSpacing = 1.2.sp, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.padding(start = 4.dp))
                    state.briefs.take(3).forEach { b -> BriefCard(b, onDismiss = { actions.dismissBrief(b) }) }
                }
            }
        }

        // ------------------------------------------------------------ tools
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                    HomeTile(Icons.Filled.CheckCircle, "Check-ins", Modifier.weight(1f).fillMaxHeight(), actions.openCheckIns)
                    HomeTile(Icons.Filled.Warning, "Cases", Modifier.weight(1f).fillMaxHeight(), actions.openCases)
                    HomeTile(Icons.AutoMirrored.Filled.List, "Follow-ups", Modifier.weight(1f).fillMaxHeight(), actions.openTasks)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                    HomeTile(Icons.Filled.Person, "People", Modifier.weight(1f).fillMaxHeight(), actions.openPeople)
                    HomeTile(Icons.Filled.Add, "Add hires", Modifier.weight(1f).fillMaxHeight(), actions.addHires)
                    HomeTile(Icons.Filled.Email, "Leadership report", Modifier.weight(1f).fillMaxHeight(), actions.leadershipReport)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                    HomeTile(Icons.Filled.Create, "Voice note", Modifier.weight(1f).fillMaxHeight(), actions.voiceNote)
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoughShape(12))
                    .border(1.5.dp, Ink.Gold.copy(alpha = 0.55f), RoughShape(12))
                    .clickable(onClick = actions.clockFace)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.DateRange, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Desk clock", fontSize = 15.sp, color = calm)
                    Text("Always-on face for when the phone is on its stand", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                }
                Text("›", fontSize = 20.sp, color = MaterialTheme.colorScheme.secondary)
            }
        }

        item {
            Text(
                text = state.digest + if (state.version.isNotBlank()) "\nSHACHIKU ${state.version}" else "",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.secondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
            )
        }
    }
}

private fun clock(millis: Long, zone: ZoneId): String = Instant.ofEpochMilli(millis).atZone(zone).format(homeTime)

/** "in 25 min", "in 2 h 10 min". */
internal fun until(millis: Long): String {
    val minutes = ((millis + 59_999) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 1 -> "starting now"
        minutes < 60 -> "in $minutes min"
        minutes % 60 == 0L -> "in ${minutes / 60} h"
        else -> "in ${minutes / 60} h ${minutes % 60} min"
    }
}

@Composable
private fun HomeCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .inkCard(14, stars = true)
            .padding(16.dp),
    ) { content() }
}

@Composable
private fun CardTitle(title: String, action: String?, onAction: () -> Unit) {
    // The end is left clear for the card's little constellation.
    Row(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp, end = 30.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title.uppercase(),
            fontSize = 12.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold,
            color = Ink.Gold,
            modifier = Modifier.weight(1f),
        )
        if (action != null) {
            Text(
                text = "$action ›",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun HomeStat(value: String, label: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .inkCard(14)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(value, fontSize = 38.sp, lineHeight = 40.sp, fontFamily = Hand, color = color)
        Text(label, fontSize = 12.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.secondary, maxLines = 2)
    }
}

@Composable
private fun HomeTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .inkCard(14)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(8.dp))
        Text(label, fontSize = 13.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** Green: the desk answers. Gold: linked, not answering. Nothing when unlinked. */
@Composable
private fun DeskChip(state: DeskState) {
    if (state == DeskState.Unlinked) return
    val color = if (state == DeskState.Reachable) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(if (state == DeskState.Reachable) "Desk" else "Desk away", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
