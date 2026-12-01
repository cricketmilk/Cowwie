package com.professionalgoat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.professionalgoat.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A rectangle drawn by hand: corners a little soft, edges that wander by a
 * hair. Everything boxed in the app (cards, buttons, dialogs, chips) uses
 * it, which is most of what makes the screens look inked rather than
 * stamped. The wander depends only on the size, so a shape never shimmers
 * from one frame to the next.
 */
class RoughShape(private val cornerDp: Int, private val wobbleDp: Float = 1.1f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val c = (cornerDp * density.density).coerceAtMost(minOf(size.width, size.height) / 2)
        val w = wobbleDp * density.density
        val step = 18 * density.density
        var seed = (size.width * 31 + size.height * 17).toInt()
        fun jitter(): Float { seed = seed * 1103515245 + 12345; return (((seed ushr 16) and 0x7fff) / 16383.5f - 1f) * w }
        val path = Path()
        // Each side in short runs, each run nudged off the line; corners cut with a quadratic.
        fun side(x0: Float, y0: Float, x1: Float, y1: Float, nx: Float, ny: Float) {
            val len = kotlin.math.hypot(x1 - x0, y1 - y0)
            val n = (len / step).toInt().coerceAtLeast(1)
            for (i in 1..n) {
                val t = i / n.toFloat()
                val j = if (i == n) 0f else jitter()
                path.lineTo(x0 + (x1 - x0) * t + nx * j, y0 + (y1 - y0) * t + ny * j)
            }
        }
        path.moveTo(c, 0f)
        side(c, 0f, size.width - c, 0f, 0f, 1f)
        path.quadraticTo(size.width, 0f, size.width, c)
        side(size.width, c, size.width, size.height - c, -1f, 0f)
        path.quadraticTo(size.width, size.height, size.width - c, size.height)
        side(size.width - c, size.height, c, size.height, 0f, -1f)
        path.quadraticTo(0f, size.height, 0f, size.height - c)
        side(0f, size.height - c, 0f, c, 1f, 0f)
        path.quadraticTo(0f, 0f, c, 0f)
        path.close()
        return Outline.Generic(path)
    }
}

/** A four-point sparkle, as in the logo's sky. */
fun DrawScope.sparkle(center: Offset, radius: Float, color: Color) {
    val path = Path()
    for (i in 0 until 8) {
        val angle = PI * i / 4 - PI / 2
        val r = if (i % 2 == 0) radius else radius * 0.28f
        val x = center.x + (r * cos(angle)).toFloat()
        val y = center.y + (r * sin(angle)).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, color)
}

/**
 * An inked card: the card colour inside a brushed dark outline, with a small
 * constellation in the top corner when [stars] is set. One look for every
 * card in the app.
 */
fun Modifier.inkCard(corner: Int = 12, color: Color = Ink.Card, stars: Boolean = false): Modifier {
    val shape = RoughShape(corner)
    return this
        .clip(shape)
        .background(color)
        .border(2.dp, Ink.Edge, shape)
        .then(
            if (!stars) Modifier else Modifier.drawBehind {
                val d = density
                sparkle(Offset(size.width - 16 * d, 15 * d), 5.5f * d, Ink.Gold.copy(alpha = 0.85f))
                sparkle(Offset(size.width - 31 * d, 10 * d), 2.6f * d, Ink.Gold.copy(alpha = 0.6f))
                sparkle(Offset(size.width - 9 * d, 29 * d), 2.2f * d, Ink.Gold.copy(alpha = 0.5f))
                drawCircle(Ink.Gold.copy(alpha = 0.45f), 1.1f * d, Offset(size.width - 42 * d, 17 * d))
            },
        )
}

/**
 * The main button: a chunky slab of gold. Named as Material's is, so a screen
 * in this package that says `Button` gets this one.
 */
@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    androidx.compose.material3.Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoughShape(7, wobbleDp = 1.6f),
        colors = ButtonDefaults.buttonColors(
            containerColor = Ink.Gold, contentColor = Color(0xFF1A1200),
            disabledContainerColor = Ink.Gold.copy(alpha = 0.28f), disabledContentColor = Color(0xFF1A1200).copy(alpha = 0.6f),
        ),
        border = BorderStroke(2.dp, Ink.Edge),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 13.dp),
        content = content,
    )
}

/** The second button: ink, edged in gold. */
@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = RoughShape(7, wobbleDp = 1.6f),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Ink.Edge.copy(alpha = 0.55f), contentColor = Ink.Gold),
        border = BorderStroke(1.5.dp, if (enabled) Ink.Gold else Ink.Gold.copy(alpha = 0.3f)),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 13.dp),
        content = content,
    )
}

/** The mark, on its round of paper. */
@Composable
fun ShachikuLogo(size: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.shachiku_logo),
        contentDescription = "Shachiku",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Ink.Paper)
            .border(2.dp, Ink.Edge, CircleShape),
    )
}
