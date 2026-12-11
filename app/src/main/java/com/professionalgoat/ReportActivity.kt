package com.professionalgoat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.professionalgoat.checkins.EmailDraft
import com.professionalgoat.checkins.ReportPdf
import com.professionalgoat.ui.GoatTheme
import com.professionalgoat.ui.ReportScreen
import java.io.File

/** A tracker or report, shown before it is emailed, shared or printed. */
class ReportActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        ReportPdf.prepare()
        super.onCreate(savedInstanceState)
        val file = intent.getStringExtra(EXTRA_FILE)?.let { File(it) }
        val html = try { file?.readText() } catch (_: Exception) { null }
        if (file == null || html == null) { finish(); return }
        val email = intent.getStringExtra(EXTRA_SUBJECT)?.let {
            EmailDraft(intent.getStringExtra(EXTRA_TO).orEmpty(), it, intent.getStringExtra(EXTRA_BODY).orEmpty())
        }
        setContent {
            GoatTheme {
                ReportScreen(
                    title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
                    html = html,
                    htmlFile = file,
                    email = email,
                    onBack = { finish() },
                )
            }
        }
    }

    companion object {
        /** A file in the reports cache, named so it reads well as an attachment. */
        fun reportFile(context: Context, fileBase: String, extension: String): File {
            val dir = File(context.cacheDir, "reports").apply { mkdirs() }
            // Yesterday's reports are stale personnel data: do not keep them.
            dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 86_400_000L) it.delete() }
            val safe = fileBase.replace(Regex("[^A-Za-z0-9 ._-]"), "").replace(Regex("\\s+"), " ").trim().ifBlank { "Report" }
            return File(dir, "$safe.$extension")
        }

        private const val EXTRA_FILE = "file"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TO = "to"
        private const val EXTRA_SUBJECT = "subject"
        private const val EXTRA_BODY = "body"

        /**
         * Writes the page into the cache (the only place the share sheet can
         * read it from) and opens it. [fileBase] becomes the attachment's name.
         */
        fun open(context: Context, title: String, fileBase: String, html: String, email: EmailDraft? = null) {
            val file = reportFile(context, fileBase, "html")
            file.writeText(html)
            context.startActivity(
                Intent(context, ReportActivity::class.java)
                    .putExtra(EXTRA_FILE, file.absolutePath)
                    .putExtra(EXTRA_TITLE, title)
                    .apply {
                        if (email != null) {
                            putExtra(EXTRA_TO, email.to); putExtra(EXTRA_SUBJECT, email.subject); putExtra(EXTRA_BODY, email.body)
                        }
                    },
            )
        }
    }
}
