package com.professionalgoat.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.professionalgoat.R

/**
 * SHACHIKU's palette, taken from the logo: ink for the ground, the gold of
 * its stars, the red of its eyes, and the white of the paper it is drawn on.
 */
object Ink {
    /** Ink Black: the ground everything sits on. */
    val Black = Color(0xFF14152A)
    /** A card on that ground. */
    val Card = Color(0xFF1F2139)
    /** A card within a card, a field, a chip at rest. */
    val Raised = Color(0xFF2A2C48)
    /** The brushed outline of a card: darker than the ground, like wet ink. */
    val Edge = Color(0xFF07080F)
    /** Cosmic Gold. */
    val Gold = Color(0xFFD9B25F)
    /** Demon Eye Red, for the mark itself. */
    val Red = Color(0xFFD40000)
    /** The same red made readable as text and outlines on ink. */
    val Ember = Color(0xFFFF7A6B)
    /** Ghost White. */
    val Ghost = Color(0xFFF5EEDD)
    /** Quiet text. */
    val Mist = Color(0xFFA7A4BA)
    /** Received: the one calm colour. */
    val Jade = Color(0xFF7FD6A8)
    /** Paper, behind the logo. */
    val Paper = Color(0xFFFEF1E0)
}

/** The hand-lettered face for titles and the big numbers. Body text stays plain, for reading. */
val Hand = FontFamily(Font(R.font.patrick_hand))

private val ShachikuColors = darkColorScheme(
    primary = Ink.Gold,
    onPrimary = Color(0xFF1A1200),
    background = Ink.Black,
    onBackground = Ink.Ghost,
    surface = Ink.Card,
    onSurface = Ink.Ghost,
    surfaceVariant = Ink.Card,
    onSurfaceVariant = Color(0xFFCFCBDD),
    surfaceContainer = Ink.Card,
    surfaceContainerHigh = Ink.Card,       // dialogs
    surfaceContainerHighest = Ink.Raised,
    surfaceContainerLow = Ink.Card,
    secondary = Ink.Mist,
    onSecondary = Ink.Black,
    tertiary = Ink.Jade,
    onTertiary = Color(0xFF05240F),
    error = Ink.Ember,
    onError = Color(0xFF2A0500),
    outline = Color(0xFF6E6A85),
    outlineVariant = Color(0xFF3A3C5A),
)

private val base = Typography()
private val ShachikuType = Typography(
    // Dialog titles and screen headings are lettered by hand.
    headlineSmall = base.headlineSmall.copy(fontFamily = Hand, fontSize = 28.sp),
    headlineMedium = base.headlineMedium.copy(fontFamily = Hand),
    titleLarge = base.titleLarge.copy(fontFamily = Hand, fontSize = 26.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 15.sp),
)

// Material's own pieces (dialogs, fields, menus) only take plain corners, so they get tight, chunky ones;
// cards and buttons use RoughShape directly.
private val ShachikuShapes = Shapes(
    extraSmall = RoundedCornerShape(5.dp),
    small = RoundedCornerShape(7.dp),
    medium = RoundedCornerShape(9.dp),
    large = RoundedCornerShape(11.dp),
    extraLarge = RoundedCornerShape(14.dp),   // dialogs
)

@Composable
fun GoatTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ShachikuColors, typography = ShachikuType, shapes = ShachikuShapes, content = content)
}
