package com.echoroom

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings

/**
 * Android does not let an ordinary app rename the hotspot, so this does the next best thing:
 * puts the name on the clipboard and opens the hotspot screen, leaving one paste to do.
 */
object Hotspot {
    fun copyAndOpen(context: Context, name: String) {
        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clip.setPrimaryClip(ClipData.newPlainText("Hotspot name", name))
        open(context)
    }

    fun open(context: Context) {
        // The hotspot screen has no public name; these are where it lives on Pixel and most
        // others, then Samsung's, then the nearest screens every phone has.
        val tries = listOf(
            Intent(Intent.ACTION_MAIN).setClassName("com.android.settings", "com.android.settings.TetherSettings"),
            Intent(Intent.ACTION_MAIN).setClassName("com.android.settings", "com.android.settings.Settings\$TetherSettingsActivity"),
            Intent(Intent.ACTION_MAIN).setClassName("com.android.settings", "com.samsung.android.settings.wifi.mobileap.WifiApSettings"),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (i in tries) {
            try {
                context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: Exception) {
                // not on this phone, or not open to other apps: try the next
            }
        }
    }
}
