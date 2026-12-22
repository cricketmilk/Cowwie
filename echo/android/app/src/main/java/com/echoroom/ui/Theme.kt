package com.echoroom.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily

/** The room's own look, taken from its artwork: black, cream and one red. */
object Ink {
    val Ground = Color(0xFF000000)
    val Text = Color(0xFFEAD9B8)
    val Dim = Color(0xFF9C8F78)
    val Faint = Color(0xFF7A705F)
    val Line = Color(0xFF2B2620)
    val Bright = Color(0xFFF5E9CF)
    val Red = Color(0xFFE5283A)
    val Warn = Color(0xFFE8C66A)
}

@Composable
fun EchoTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Ink.Bright, onPrimary = Ink.Ground,
        secondary = Ink.Text, onSecondary = Ink.Ground,
        background = Ink.Ground, onBackground = Ink.Text,
        surface = Ink.Ground, onSurface = Ink.Text,
        surfaceVariant = Ink.Line, onSurfaceVariant = Ink.Dim,
        outline = Ink.Line, error = Ink.Warn,
    )
    val base = Typography()
    fun TextStyle.mono() = copy(fontFamily = FontFamily.Monospace)
    val type = Typography(
        titleLarge = base.titleLarge.mono(), titleMedium = base.titleMedium.mono(),
        bodyLarge = base.bodyLarge.mono(), bodyMedium = base.bodyMedium.mono(), bodySmall = base.bodySmall.mono(),
        labelLarge = base.labelLarge.mono(), labelMedium = base.labelMedium.mono(), labelSmall = base.labelSmall.mono(),
    )
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}
