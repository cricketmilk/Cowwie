package com.professionalgoat

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.professionalgoat.ui.GoatTheme
import com.professionalgoat.ui.TalkScreen

/**
 * The chat between this phone and the computer's portal page: text and files,
 * both ways. Kept out of screenshots and the recent-apps preview.
 */
class TalkActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContent { GoatTheme { TalkScreen(onBack = { finish() }) } }
    }
}
