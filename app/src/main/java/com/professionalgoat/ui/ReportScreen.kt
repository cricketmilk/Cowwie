package com.professionalgoat.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.professionalgoat.checkins.EmailDraft
import com.professionalgoat.checkins.ReportPdf
import java.io.File

/**
 * A tracker or report as it will be received, with the three ways out: the
 * drafted email (to your own work inbox, to forward from there), the share
 * sheet, and the printer.
 * What is attached is a PDF; if the PDF cannot be made the page itself goes.
 */
@Composable
fun ReportScreen(
    title: String,
    html: String,
    htmlFile: File,
    email: EmailDraft?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var pdf by remember { mutableStateOf<File?>(null) }
    var preview by remember { mutableStateOf<WebView?>(null) }

    /** Hands [then] the PDF, made once; the HTML page when it cannot be made. */
    fun withAttachment(then: (File, String) -> Unit) {
        pdf?.takeIf { it.exists() }?.let { then(it, "application/pdf"); return }
        if (busy) return
        busy = true
        val out = File(htmlFile.parentFile, htmlFile.nameWithoutExtension + ".pdf")
        ReportPdf.render(context, html, out) { made ->
            busy = false
            if (made != null && made.length() > 0) { pdf = made; then(made, "application/pdf") }
            else then(htmlFile, "text/html")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = 24.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("‹ Back", fontSize = 16.sp) }
            Spacer(Modifier.width(4.dp))
            Text(
                text = title,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        if (email != null) {
            Text(
                text = "Goes to ${email.to.ifBlank { "your work email (set it under Your details)" }}, ready to forward · ${email.subject}",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(12.dp)),
            factory = { ctx ->
                WebView(ctx).apply {
                    // Our own static page: no scripts, no network, no files.
                    settings.javaScriptEnabled = false
                    settings.blockNetworkLoads = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                    preview = this
                }
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (email != null) {
                Button(
                    enabled = !busy,
                    onClick = { withAttachment { file, mime -> sendEmail(context, email, listOf(file), mime) } },
                    modifier = Modifier.weight(1.4f),
                ) { Text(if (busy) "Preparing…" else "✉ Email to work", maxLines = 1) }
            }
            val share: () -> Unit = { withAttachment { file, mime -> shareFile(context, title, file, mime) } }
            run {
                OutlinedButton(enabled = !busy, onClick = share, modifier = Modifier.weight(1f)) { Text("Share", maxLines = 1) }
            }
            OutlinedButton(
                onClick = {
                    val web = preview
                    val activity = context as? Activity
                    if (web != null && activity != null) {
                        try {
                            (activity.getSystemService(Context.PRINT_SERVICE) as PrintManager)
                                .print(title, web.createPrintDocumentAdapter(title), PrintAttributes.Builder().build())
                        } catch (_: Exception) {
                            Toast.makeText(context, "Printing isn't available on this phone", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text("Print", maxLines = 1) }
        }
    }
}

private fun uriFor(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

/** The share intent for [files], with read access to each granted to whoever receives it. */
private fun sendIntent(context: Context, email: EmailDraft?, title: String, files: List<File>, mime: String): Pair<Intent, ArrayList<Uri>> {
    val uris = ArrayList(files.map { uriFor(context, it) })
    val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = mime
        if (email != null) {
            if (email.to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(email.to))
            putExtra(Intent.EXTRA_SUBJECT, email.subject)
            putExtra(Intent.EXTRA_TEXT, email.body)
        } else {
            putExtra(Intent.EXTRA_SUBJECT, title)
        }
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0]) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        // Every attachment rides in the clip so the receiving app is granted each one.
        clipData = ClipData.newRawUri(files[0].name, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return send to uris
}

/**
 * Opens a mail app with everything filled in: addressed to your work inbox,
 * with one attachment or several. Nothing is sent until you press send there.
 *
 * The message goes to each mail app's own "send a file" screen, addressed by
 * package. (Narrowing a share to mail apps with a `mailto:` selector, the
 * usual trick, delivers it to the app's "write to this address" screen
 * instead, and some mail apps drop the attachment there.) Read access to the
 * files is also granted to each mail app outright, not only through the
 * intent, since not every app takes it from there.
 */
fun sendEmail(context: Context, email: EmailDraft, files: List<File>, mime: String) {
    try {
        val (send, uris) = sendIntent(context, email, email.subject, files, mime)
        val pm = context.packageManager
        val mailApps = pm.queryIntentActivities(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), 0)
            .map { it.activityInfo.packageName }.distinct()
        val targeted = mailApps.mapNotNull { pkg ->
            // A mail app that does not list this file type still takes "any file".
            listOf(mime, "*/*").firstNotNullOfOrNull { type ->
                Intent(send).setType(type).setPackage(pkg).takeIf { it.resolveActivity(pm) != null }
            }
        }
        for (pkg in mailApps) for (uri in uris) {
            try { context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        }
        val launch = when {
            targeted.size == 1 -> targeted[0]
            targeted.size > 1 -> Intent.createChooser(targeted[0], "Send with")
                .putExtra(Intent.EXTRA_INITIAL_INTENTS, targeted.drop(1).toTypedArray())
            // No mail app answered: the ordinary share sheet, which lists everything that takes a file.
            else -> Intent.createChooser(send, "Send with")
        }
        launch.clipData = send.clipData
        launch.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(launch)
    } catch (_: Exception) {
        Toast.makeText(context, "Couldn't open a mail app", Toast.LENGTH_SHORT).show()
    }
}

/** The ordinary share sheet for [files]: any app that takes a file, mail included, or Save to Drive / Files. */
fun shareFiles(context: Context, title: String, files: List<File>, mime: String, email: EmailDraft? = null) {
    try {
        val (send, _) = sendIntent(context, email, title, files, mime)
        context.startActivity(
            Intent.createChooser(send, "Share $title").apply { clipData = send.clipData; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) },
        )
    } catch (_: Exception) {
        Toast.makeText(context, "Couldn't share this file", Toast.LENGTH_SHORT).show()
    }
}

private fun shareFile(context: Context, title: String, file: File, mime: String) = shareFiles(context, title, listOf(file), mime)
