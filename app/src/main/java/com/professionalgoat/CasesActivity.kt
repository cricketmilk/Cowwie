package com.professionalgoat

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.professionalgoat.ui.CasesScreen
import com.professionalgoat.ui.GoatTheme

/**
 * Loss prevention and leaves of absence, tracked a line at a time under
 * placeholders. Kept out of screenshots and the recent-apps preview.
 */
class CasesActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContent { GoatTheme { CasesScreen(onBack = { finish() }) } }
    }
}
