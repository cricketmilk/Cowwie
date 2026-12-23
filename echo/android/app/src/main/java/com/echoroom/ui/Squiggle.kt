package com.echoroom.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.echoroom.R
import kotlinx.coroutines.delay

/**
 * Squigglevision, as in the artwork: every line is drawn four slightly different ways and the
 * four are shown in turn, about five times a second, so the whole screen looks hand-drawn and alive.
 * The pictures bring their own four frames; the shapes drawn here are shaken to match.
 */
val LocalFrame = compositionLocalOf { 0 }

/** Counts 0, 1, 2, 3 in step with the artwork's frames. Held at 0 when [still] (the screenshot test). */
@Composable
fun rememberFrame(still: Boolean): Int {
    var frame by remember { mutableIntStateOf(0) }
    if (!still) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(180)
                frame = (frame + 1) % 4
            }
        }
    }
    return frame
}

/** The same small push for the same point in the same frame, every time: no flicker beyond the four frames. */
private fun nudge(i: Int, frame: Int, salt: Int): Float {
    var x = i * 374761393 + frame * 668265263 + salt * 2246822519.toInt()
    x = (x xor (x ushr 13)) * 1274126177
    return ((x xor (x ushr 16)) and 0xffff) / 32768f - 1f
}

/** A rounded box whose outline has been walked and shaken a little, then joined up smoothly again. */
private fun wobbly(size: Size, radius: Float, frame: Int, amp: Float, inset: Float): Path {
    val r = radius.coerceAtMost(minOf(size.width, size.height) / 2f - inset).coerceAtLeast(0f)
    val box = Path().apply {
        addRoundRect(RoundRect(inset, inset, size.width - inset, size.height - inset, CornerRadius(r, r)))
    }
    val measure = PathMeasure().apply { setPath(box, true) }
    val length = measure.length
    val steps = (length / (amp * 9f)).toInt().coerceIn(12, 400)
    val pts = List(steps) { i ->
        val p = measure.getPosition(length * i / steps)
        Offset(p.x + nudge(i, frame, 1) * amp, p.y + nudge(i, frame, 2) * amp)
    }
    return Path().apply {
        val start = (pts[0] + pts[steps - 1]) / 2f
        moveTo(start.x, start.y)
        for (i in 0 until steps) {
            val next = pts[(i + 1) % steps]
            val mid = (pts[i] + next) / 2f
            quadraticTo(pts[i].x, pts[i].y, mid.x, mid.y)
        }
        close()
    }
}

/** Draws a hand-drawn rounded box behind the content: filled, outlined, or both. */
@Composable
fun Modifier.squiggle(fill: Color? = null, stroke: Color? = null, radius: Dp = 18.dp, width: Dp = 2.dp): Modifier {
    val frame = LocalFrame.current
    return drawBehind {
        val w = width.toPx()
        val path = wobbly(size, radius.toPx(), frame, amp = 1.1.dp.toPx(), inset = w)
        if (fill != null) drawPath(path, fill)
        if (stroke != null) drawPath(path, stroke, style = Stroke(w))
    }
}

/** One of the artwork's animated pictures, showing the frame the rest of the screen is on. */
@Composable
fun Art(frames: List<Int>, ratio: Float, description: String, modifier: Modifier = Modifier) {
    Image(
        painterResource(frames[LocalFrame.current % frames.size]), description,
        modifier.fillMaxWidth().aspectRatio(ratio), contentScale = ContentScale.FillBounds,
    )
}

val HeaderArt = listOf(R.drawable.header_0, R.drawable.header_1, R.drawable.header_2, R.drawable.header_3)
val HeroArt = listOf(R.drawable.hero_0, R.drawable.hero_1, R.drawable.hero_2, R.drawable.hero_3)
