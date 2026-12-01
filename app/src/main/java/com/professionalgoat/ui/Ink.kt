package com.professionalgoat.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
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
 * Draws [image] to fill the box, stretching only its middle: the left and
 * right [cap] pixels keep their shape, scaled with the height. This is how
 * the hand-drawn buttons stay hand-drawn at any width.
 */
fun Modifier.threeSlice(image: ImageBitmap, cap: Int, alpha: Float = 1f): Modifier = drawBehind {
    val scale = size.height / image.height
    // A button narrower than its two ends squeezes them rather than overlapping them.
    val capW = minOf(cap * scale, size.width / 2f)
    fun piece(sx: Int, sw: Int, dx: Float, dw: Float) {
        if (sw <= 0 || dw <= 0f) return
        drawImage(
            image, srcOffset = IntOffset(sx, 0), srcSize = IntSize(sw, image.height),
            dstOffset = IntOffset(dx.roundToInt(), 0), dstSize = IntSize(dw.roundToInt().coerceAtLeast(1), size.height.roundToInt()),
            alpha = alpha, filterQuality = FilterQuality.High,
        )
    }
    piece(0, cap, 0f, capW)
    piece(cap, image.width - 2 * cap, capW - 0.5f, size.width - 2 * capW + 1f)
    piece(image.width - cap, cap, size.width - capW, capW)
}

/**
 * Draws [image] to fill the box as a frame: the four [corner]-pixel corners
 * keep their shape (one image pixel to [pxPerDp] screen dp), the edges stretch
 * along their length, and the middle stretches both ways.
 */
fun Modifier.nineSlice(image: ImageBitmap, corner: Int, dpPerPx: Float, alpha: Float = 1f): Modifier = drawBehind {
    val c = minOf(corner * dpPerPx * density, size.width / 2f, size.height / 2f)
    val xs = intArrayOf(0, corner, image.width - corner, image.width)
    val ys = intArrayOf(0, corner, image.height - corner, image.height)
    val dx = floatArrayOf(0f, c, size.width - c, size.width)
    val dy = floatArrayOf(0f, c, size.height - c, size.height)
    for (r in 0..2) for (q in 0..2) {
        val dw = dx[q + 1] - dx[q]; val dh = dy[r + 1] - dy[r]
        if (dw <= 0f || dh <= 0f) continue
        drawImage(
            image, srcOffset = IntOffset(xs[q], ys[r]), srcSize = IntSize(xs[q + 1] - xs[q], ys[r + 1] - ys[r]),
            // A hair of overlap, so no seam shows between the pieces.
            dstOffset = IntOffset(dx[q].roundToInt(), dy[r].roundToInt()),
            dstSize = IntSize((dw + 1f).roundToInt(), (dh + 1f).roundToInt()),
            alpha = alpha, filterQuality = FilterQuality.High,
        )
    }
}

/**
 * A card: the inked navy panel with its double hand-drawn edge and the stars
 * in its corners, from the artwork. One look for every card in the app.
 * [stars] is kept for callers; the panel's own stars are part of the drawing.
 */
@Composable
fun Modifier.inkCard(corner: Int = 12, color: Color = Ink.Card, stars: Boolean = false): Modifier {
    val panel = ImageBitmap.imageResource(R.drawable.ui_card)
    // Small boxes get a finer frame, so the border does not swallow what is in them.
    val scale = if (corner >= 14) 0.25f else 0.19f
    // The frame is part of the picture, so what goes inside is held a little clear of it.
    return this.nineSlice(panel, corner = 120, dpPerPx = scale).clip(RoundedCornerShape(10.dp)).padding(if (corner >= 14) 5.dp else 4.dp)
}

/** What a button's label is set in, and how the row inside it is laid out. */
@Composable
private fun ButtonFace(
    art: ImageBitmap, cap: Int, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, ink: Color,
    padding: PaddingValues, content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 54.dp)
            .threeSlice(art, cap, alpha = if (enabled) 1f else 0.35f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(padding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (enabled) ink else ink.copy(alpha = 0.5f),
            LocalTextStyle provides MaterialTheme.typography.labelLarge,
        ) { content() }
    }
}

/**
 * The main button: the gold bar from the artwork. Named as Material's is, so a
 * screen in this package that says `Button` gets this one.
 */
@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = ButtonFace(
    ImageBitmap.imageResource(R.drawable.ui_slab), cap = 120, onClick, modifier, enabled, Color(0xFF1A1200),
    PaddingValues(horizontal = 26.dp, vertical = 15.dp), content,
)

/** The second button: the gold ring, with the ink showing through. */
@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = ButtonFace(
    ImageBitmap.imageResource(R.drawable.ui_oval), cap = 150, onClick, modifier, enabled, Ink.Gold,
    PaddingValues(horizontal = 30.dp, vertical = 15.dp), content,
)

/** The one big action on a screen: a stroke of gold paint. */
@Composable
fun BrushButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = ButtonFace(
    ImageBitmap.imageResource(R.drawable.ui_brush), cap = 190, onClick, modifier, enabled, Color(0xFF1A1200),
    PaddingValues(horizontal = 34.dp, vertical = 15.dp), content,
)

/** The mark. Its background is transparent, so it sits straight on the ink. */
@Composable
fun ShachikuLogo(size: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.shachiku_logo),
        contentDescription = "Shachiku",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}
