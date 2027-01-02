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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.echoroom.R
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Squigglevision, as in the artwork: every line is drawn a few slightly different ways and the
 * drawings are shown in turn, unhurriedly, so the screen looks hand-drawn and alive.
 * The pictures bring their own four frames; the shapes drawn here have eight, so their sway
 * takes twice as long to repeat.
 */
val LocalFrame = compositionLocalOf { 0 }

const val PACE_MS = 620L
private const val DRAWINGS = 8

/** Counts the drawings round and round. Held at [hold] when that is given (pictures of the screen). */
@Composable
fun rememberFrame(hold: Int?): Int {
    var frame by remember { mutableIntStateOf(0) }
    if (hold != null) return hold
    LaunchedEffect(Unit) {
        while (true) {
            delay(PACE_MS)
            frame = (frame + 1) % DRAWINGS
        }
    }
    return frame
}

/** A steady number between 0 and 1 for a drawing of a shape: the same every time it is asked for. */
private fun chance(frame: Int, shape: Int, which: Int): Float {
    var x = frame * 374761393 + shape * 668265263 + which * 1274126177
    x = (x xor (x ushr 15)) * -2048144789
    x = (x xor (x ushr 13)) * -1028477387
    return ((x xor (x ushr 16)) and 0xffff) / 65536f
}

/**
 * A rounded box drawn by an unsteady hand: its outline sways in two slow waves, one long and one
 * shorter, laid differently in each drawing. No corners are added and nothing jitters; the line
 * just never lands in quite the same place twice.
 */
private fun wobbly(size: Size, radius: Float, frame: Int, amp: Float, inset: Float, dp: Float): Path {
    val r = radius.coerceAtMost(minOf(size.width, size.height) / 2f - inset).coerceAtLeast(0f)
    val box = Path().apply {
        addRoundRect(RoundRect(inset, inset, size.width - inset, size.height - inset, CornerRadius(r, r)))
    }
    val measure = PathMeasure().apply { setPath(box, true) }
    val length = measure.length
    // Whole numbers of waves, so the line meets itself where it started.
    val long = (length / (150f * dp)).roundToInt().coerceAtLeast(1)
    val short = (length / (58f * dp)).roundToInt().coerceAtLeast(2)
    val turn = 2f * PI.toFloat()
    // One sway for the whole screen in each drawing, so a line inside another leans the same way and they never cross.
    val phase = FloatArray(4) { turn * chance(frame, 0, it) }
    val steps = (length / (5f * dp)).toInt().coerceIn(16, 700)
    val pts = List(steps) { i ->
        val t = turn * i / steps
        val p = measure.getPosition(length * i / steps)
        Offset(
            p.x + amp * (0.65f * sin(long * t + phase[0]) + 0.35f * sin(short * t + phase[1])),
            p.y + amp * (0.65f * sin(long * t + phase[2]) + 0.35f * sin(short * t + phase[3])),
        )
    }
    return Path().apply {
        moveTo(pts[0].x, pts[0].y)
        for (i in 1 until steps) lineTo(pts[i].x, pts[i].y)
        close()
    }
}

/** Draws a hand-drawn rounded box behind the content: filled, outlined, or both. */
@Composable
fun Modifier.squiggle(fill: Color? = null, stroke: Color? = null, radius: Dp = 18.dp, width: Dp = 2.5.dp): Modifier {
    val frame = LocalFrame.current
    return drawBehind {
        val w = width.toPx()
        val path = wobbly(size, radius.toPx(), frame, amp = 2.2.dp.toPx(), inset = 4.5.dp.toPx(), dp = 1.dp.toPx())
        if (fill != null) drawPath(path, fill)
        if (stroke != null) drawPath(path, stroke, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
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
