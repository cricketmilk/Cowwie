package com.professionalgoat.ui

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.professionalgoat.checkins.Drop
import com.professionalgoat.checkins.DropClient
import com.professionalgoat.checkins.DropException
import com.professionalgoat.checkins.PortalLink
import com.professionalgoat.checkins.PortalUpdate
import com.professionalgoat.checkins.PortalWatch
import com.professionalgoat.checkins.TalkLine
import com.professionalgoat.checkins.TalkLink
import com.professionalgoat.checkins.TalkStore
import com.professionalgoat.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The eye: open while the other side is here, shut while it is not. */
@Composable
fun PortalEye(open: Boolean, size: Dp, modifier: Modifier = Modifier, line: Color = Ink.Ghost) {
    val lid by animateFloatAsState(if (open) 1f else 0.04f, spring(dampingRatio = 0.55f), label = "eye")
    val iris = Ink.Jade
    Canvas(modifier.size(size).semantics { contentDescription = if (open) "Computer connected" else "Computer not connected" }) {
        val w = this.size.width; val h = this.size.height
        val cy = h / 2f; val reach = h * 0.34f * lid
        val stroke = w * 0.07f
        val almond = Path().apply {
            moveTo(w * 0.06f, cy)
            quadraticTo(w * 0.5f, cy - reach * 2.1f, w * 0.94f, cy)
            quadraticTo(w * 0.5f, cy + reach * 2.1f, w * 0.06f, cy)
            close()
        }
        drawPath(almond, line, style = Stroke(stroke, cap = StrokeCap.Round))
        if (lid > 0.5f) {
            drawCircle(iris, radius = h * 0.17f * lid, center = Offset(w / 2f, cy))
        } else {
            // Shut: lashes under the line.
            for (x in listOf(0.24f, 0.41f, 0.59f, 0.76f)) {
                drawLine(line, Offset(w * x, cy + h * 0.06f), Offset(w * (x + (x - 0.5f) * 0.12f), cy + h * 0.22f), stroke * 0.8f, StrokeCap.Round)
            }
        }
    }
}

/** What asking the site to look for an update came to: a sentence to show, and the update if one is waiting. */
class PortalCheck(val message: String, val waiting: PortalUpdate?)

/** Asks the site to look for a release now. Blocking. Never throws. */
fun checkPortalUpdate(settings: Settings): PortalCheck = try {
    val s = DropClient(settings.dropSite).updateStatus(settings.dropChannel, settings.dropTake, look = true)
    settings.dropUpdate = s.waiting?.store().orEmpty()
    when {
        s.waiting != null -> PortalCheck("Version ${s.waiting.version} is waiting for your approval.", s.waiting)
        s.approved != null -> PortalCheck("Version ${s.approved} is approved. Press Update on Goat Drop in WordPress to install it. The site is on ${s.current}.", null)
        else -> PortalCheck("The site is on version ${s.current}." + (if (s.looked.isNotBlank()) "\n\n" + s.looked else ""), null)
    }
} catch (e: DropException) {
    PortalCheck(e.message ?: "The site could not be asked.", null)
} catch (_: Exception) {
    PortalCheck("The site could not be asked.", null)
}

class TalkState(
    val paired: Boolean = true,
    val lines: List<TalkLine> = emptyList(),
    val here: Boolean = false,
    val old: Boolean = false,
    val reached: Boolean = true,
    val draft: String = "",
    val busy: String = "",
    val error: String = "",
)

class TalkActions(
    val back: () -> Unit = {},
    val draftChanged: (String) -> Unit = {},
    val send: () -> Unit = {},
    val attach: () -> Unit = {},
    val saveFile: (TalkLine) -> Unit = {},
    val openFile: (TalkLine) -> Unit = {},
    val copy: (TalkLine) -> Unit = {},
    val checkUpdate: () -> Unit = {},
    val clear: () -> Unit = {},
)

@Composable
fun TalkScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val store = remember { TalkStore(context, settings) }
    val scope = rememberCoroutineScope()

    var lines by remember { mutableStateOf(store.lines()) }
    var here by remember { mutableStateOf(PortalLink.here) }
    var old by remember { mutableStateOf(PortalLink.old) }
    var reached by remember { mutableStateOf(true) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var check by remember { mutableStateOf<PortalCheck?>(null) }
    var review by remember { mutableStateOf<PortalUpdate?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf<TalkLine?>(null) }

    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumeTick++
        PortalWatch.clearArrived(context)
        onPauseOrDispose { }
    }
    // Every three seconds while this screen is up: say "here", take what is waiting.
    LaunchedEffect(resumeTick) {
        while (settings.dropPaired) {
            val round = withContext(Dispatchers.IO) { TalkLink.sync(settings, store) }
            settings.talkUnread = 0
            PortalLink.heard(settings, round)
            here = PortalLink.here; old = round.old; reached = round.reached
            if (round.arrived > 0) lines = withContext(Dispatchers.IO) { store.lines() }
            delay(3_000)
        }
    }

    fun run(label: String, work: suspend () -> Unit) {
        if (busy.isNotEmpty()) return
        busy = label; error = ""
        scope.launch {
            try { work() } catch (e: DropException) { error = e.message.orEmpty() } catch (_: Exception) { error = "It did not go through. Check the connection and try again." }
            lines = withContext(Dispatchers.IO) { store.lines() }
            busy = ""
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        run("Sending…") {
            for (uri in uris) {
                val (name, type, bytes) = withContext(Dispatchers.IO) { readPicked(context, uri) }
                withContext(Dispatchers.IO) {
                    TalkLink.sendFile(settings, store, name, type, bytes) { done, of -> busy = "Sending $name… ${done * 100 / of}%" }
                }
                lines = withContext(Dispatchers.IO) { store.lines() }
            }
        }
    }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val line = saving; saving = null
        if (uri == null || line == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val bytes = store.file(line.id) ?: return@withContext false
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null
                } catch (_: Exception) { false }
            }
            error = if (ok) "" else "That file could not be saved."
        }
    }

    TalkContent(
        state = TalkState(settings.dropPaired, lines, here, old, reached, draft, busy, error),
        actions = TalkActions(
            back = onBack,
            draftChanged = { draft = it },
            send = {
                val text = draft.trim()
                if (text.isNotEmpty()) run("Sending…") {
                    draft = ""
                    try { withContext(Dispatchers.IO) { TalkLink.sendText(settings, store, text) } } catch (e: Exception) { draft = text; throw e }
                }
            },
            attach = { pick.launch(arrayOf("*/*")) },
            saveFile = { line -> saving = line; saveAs.launch(line.file) },
            openFile = { line ->
                scope.launch {
                    val file = withContext(Dispatchers.IO) {
                        try {
                            val bytes = store.file(line.id) ?: return@withContext null
                            val dir = File(context.cacheDir, "reports").apply { mkdirs() }
                            // Opened copies live in the cache only as long as they are being looked at.
                            dir.listFiles { f -> f.name.startsWith("chat-") }?.forEach { it.delete() }
                            File(dir, "chat-" + line.file).apply { writeBytes(bytes) }
                        } catch (_: Exception) { null }
                    }
                    if (file == null) { error = "That file is no longer on this phone."; return@launch }
                    try {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        val type = line.type.ifBlank { context.contentResolver.getType(uri) ?: "*/*" }
                        context.startActivity(
                            Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), line.file),
                        )
                    } catch (_: Exception) { error = "No app on this phone opens that kind of file. Use Save to… instead." }
                }
            },
            copy = { line ->
                val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                clip?.setPrimaryClip(android.content.ClipData.newPlainText("", line.text))
            },
            checkUpdate = {
                run("Asking the site…") {
                    val result = withContext(Dispatchers.IO) { checkPortalUpdate(settings) }
                    if (result.waiting != null) review = result.waiting else check = result
                }
            },
            clear = { confirmClear = true },
        ),
    )

    check?.let { c ->
        AlertDialog(
            onDismissRequest = { check = null },
            title = { Text("Portal update") },
            text = { Text(c.message, fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = { check = null }) { Text("OK") } },
        )
    }
    review?.let { update ->
        PortalUpdateDialog(settings = settings, update = update, onDone = { decided ->
            review = null
            if (decided) { settings.dropUpdate = ""; PortalWatch.clearUpdate(context) }
        })
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the conversation?") },
            text = { Text("Every message and file kept here is deleted from this phone. The computer keeps no copy.", fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch { withContext(Dispatchers.IO) { store.clear() }; lines = emptyList() }
                }) { Text("Clear", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } },
        )
    }
}

private fun readPicked(context: android.content.Context, uri: Uri): Triple<String, String, ByteArray> {
    var name = "file"
    var size = -1L
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            c.getString(0)?.let { name = it }
            if (!c.isNull(1)) size = c.getLong(1)
        }
    }
    if (size > Drop.MAX_FILE) throw DropException("$name is over 10 MB, which is the most that can be sent.")
    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(65536)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > Drop.MAX_FILE) throw DropException("$name is over 10 MB, which is the most that can be sent.")
        }
        out.toByteArray()
    } ?: throw DropException("$name could not be read.")
    return Triple(name, context.contentResolver.getType(uri).orEmpty(), bytes)
}

private val CLOCK = DateTimeFormatter.ofPattern("MMM d, h:mm a")

fun talkSize(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> "${(n + 512) / 1024} KB"
    else -> "%.1f MB".format(n / 1048576.0)
}

@Composable
fun TalkContent(state: TalkState, actions: TalkActions) {
    val secondary = MaterialTheme.colorScheme.secondary
    var menu by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(state.lines.size) { if (state.lines.isNotEmpty()) list.scrollToItem(state.lines.size - 1) }

    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 20.dp, vertical = 24.dp).imePadding(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = actions.back) { Text("‹ Back", fontSize = 16.sp) }
            Spacer(Modifier.width(8.dp))
            Text("Portal", fontSize = 34.sp, fontFamily = Hand, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            Box {
                TextButton(onClick = { menu = true }) { Text("⋯", fontSize = 22.sp) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Check for a portal update") }, onClick = { menu = false; actions.checkUpdate() })
                    DropdownMenuItem(text = { Text("Clear conversation") }, onClick = { menu = false; actions.clear() })
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().inkCard().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PortalEye(open = state.here, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        !state.paired -> "Not set up"
                        state.old -> "The portal needs updating"
                        !state.reached -> "Can't reach the site"
                        state.here -> "Computer connected"
                        else -> "Computer not connected"
                    },
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (state.here) Ink.Jade else Ink.Ghost,
                )
                Text(
                    when {
                        !state.paired -> "Pair with the site first: Check-ins → Add → Set up paste from computer."
                        state.old -> "Install the newest Goat Drop on the site, then the chat and the eye work."
                        !state.reached -> "Trying again every few seconds."
                        state.here -> "What you send arrives in a few seconds."
                        else -> "It opens when the portal is unlocked on the computer. What you send waits for it, up to a day."
                    },
                    fontSize = 12.sp, color = secondary,
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.lines.isEmpty()) {
                item {
                    Text(
                        "Text and files up to 10 MB, both ways. Everything is encrypted before it leaves; the site only holds it, unreadable, until the other side has it. This phone keeps the conversation; the computer forgets it when the page is closed.",
                        fontSize = 13.sp, color = secondary, modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
            items(state.lines, key = { it.id }) { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.mine) Arrangement.End else Arrangement.Start) {
                    Column(
                        modifier = Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (line.mine) Color(0xFF26233A) else Ink.Card).padding(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        if (line.isFile) {
                            Text(line.file, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink.Ghost, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(talkSize(line.size), fontSize = 12.sp, color = secondary)
                            Row {
                                TextButton(onClick = { actions.openFile(line) }) { Text("Open") }
                                TextButton(onClick = { actions.saveFile(line) }) { Text("Save to…") }
                            }
                        } else {
                            SelectionContainer { Text(line.text, fontSize = 15.sp, color = Ink.Ghost) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                (if (line.mine) "" else "From computer · ") + CLOCK.format(Instant.ofEpochMilli(line.at).atZone(ZoneId.systemDefault())) +
                                    when (line.state) { "sending" -> " · sending"; "failed" -> " · not sent"; else -> "" },
                                fontSize = 11.sp, color = if (line.state == "failed") MaterialTheme.colorScheme.error else secondary,
                            )
                            if (!line.isFile) {
                                Spacer(Modifier.width(6.dp))
                                Text("Copy", fontSize = 11.sp, color = Ink.Gold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { actions.copy(line) }.padding(4.dp))
                            }
                        }
                    }
                }
            }
        }

        if (state.error.isNotEmpty()) Text(state.error, fontSize = 13.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 4.dp))
        if (state.busy.isNotEmpty()) Text(state.busy, fontSize = 12.sp, color = secondary, modifier = Modifier.padding(vertical = 4.dp))
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            OutlinedButton(onClick = actions.attach, enabled = state.paired && !state.old && state.busy.isEmpty()) { Text("File") }
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = state.draft, onValueChange = actions.draftChanged, modifier = Modifier.weight(1f),
                placeholder = { Text("Message", color = secondary.copy(alpha = 0.6f)) }, maxLines = 5,
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = actions.send, enabled = state.paired && !state.old && state.busy.isEmpty() && state.draft.isNotBlank()) { Text("Send") }
        }
    }
}
