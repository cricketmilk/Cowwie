package com.professionalgoat

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import com.professionalgoat.checkins.ListSource
import com.professionalgoat.checkins.ReportPdf
import com.professionalgoat.ui.CheckInsScreen
import com.professionalgoat.ui.GoatTheme

/**
 * New hires and their 30/60/90-day, 6-month and 1-year check-ins. Also a share
 * target: a spreadsheet or copied rows sent here open as a list ready to add.
 */
class CheckInsActivity : ComponentActivity() {

    /** A shared list waiting to be looked at, and a counter so the same text shared twice still opens. */
    private var incoming by mutableStateOf<Pair<Int, String>?>(null)
    private var incomingError by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        ReportPdf.prepare()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            takeShared(intent)
            if (incoming == null && intent.getBooleanExtra(EXTRA_ADD, false)) incoming = 1 to ""
        }
        setContent {
            GoatTheme {
                CheckInsScreen(
                    onBack = { finish() },
                    incoming = incoming,
                    incomingError = incomingError,
                    onIncomingShown = { incomingError = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShared(intent)
    }

    companion object {
        /** Opens with the "add new hires" sheet already up. */
        const val EXTRA_ADD = "add"
    }

    private fun takeShared(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND && intent?.action != Intent.ACTION_VIEW) return
        try {
            // Shared to the app, or opened with it from mail or Files.
            val uri = if (intent.action == Intent.ACTION_VIEW) intent.data
            else IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            val text = if (uri != null) ListSource.read(this, uri) else intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            if (text.isNotBlank()) incoming = ((incoming?.first ?: 0) + 1) to text
        } catch (e: Exception) {
            incomingError = e.message?.takeIf { it.length < 160 } ?: "Couldn't read that file"
        }
    }
}
