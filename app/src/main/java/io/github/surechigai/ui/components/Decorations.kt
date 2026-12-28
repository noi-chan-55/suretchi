package io.github.surechigai.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.surechigai.ui.theme.Palette

/** Cream background with a staggered polka-dot pattern. */
fun Modifier.polkaDots(dotColor: Color, spacing: Dp = 22.dp, radius: Dp = 2.4.dp): Modifier = drawBehind {
    val step = spacing.toPx()
    val r = radius.toPx()
    var row = 0
    var y = step / 2
    while (y < size.height + step) {
        var x = if (row % 2 == 0) step / 2 else step
        while (x < size.width + step) {
            drawCircle(dotColor, r, Offset(x, y))
            x += step
        }
        y += step * 0.87f
        row++
    }
}

/** Dashed "stitch" line drawn just inside the bounds, like the badges in the reference design. */
fun Modifier.stitched(
    color: Color,
    cornerRadius: Dp = 14.dp,
    inset: Dp = 5.dp,
    strokeWidth: Dp = 1.3.dp,
    dash: Dp = 5.dp,
    gap: Dp = 4.dp,
): Modifier = drawWithContent {
    drawContent()
    val i = inset.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(i, i),
        size = Size(size.width - 2 * i, size.height - 2 * i),
        cornerRadius = CornerRadius(cornerRadius.toPx()),
        style = Stroke(
            width = strokeWidth.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash.toPx(), gap.toPx())),
        ),
    )
}

/** Fluffy cloud edge between the mint header and the dotted content. */
@Composable
fun CloudEdge(top: Color, bottom: Color, modifier: Modifier = Modifier, height: Dp = 22.dp) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        drawRect(top)
        val h = size.height
        val radii = floatArrayOf(0.95f, 0.7f, 1.1f, 0.8f, 1.0f, 0.65f)
        var x = -h * 0.3f
        var i = 0
        while (x < size.width + h) {
            val r = h * radii[i % radii.size]
            drawCircle(bottom, r, Offset(x, h + r * 0.25f))
            x += r * 1.45f
            i++
        }
        drawRect(bottom, topLeft = Offset(0f, h - 1f), size = Size(size.width, 1f))
    }
}

/** A softly pulsing dot used for the "broadcasting" indicator. */
@Composable
fun PulsingDot(color: Color, modifier: Modifier = Modifier, active: Boolean = true) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse-progress",
    )
    Box(modifier.size(14.dp)) {
        Canvas(Modifier.size(14.dp)) {
            val c = Offset(size.width / 2, size.height / 2)
            val base = size.minDimension / 4
            if (active) {
                drawCircle(color.copy(alpha = (1f - progress) * 0.6f), base + base * 1.6f * progress, c)
            }
            drawCircle(if (active) color else color.copy(alpha = 0.5f), base, c)
        }
    }
}

/**
 * Clothesline illustration (shirts, pennant, heart, birds and music notes) for the setup header.
 * Pure vector drawing so it scales and needs no image assets.
 *
 * When [compact] is true, the rope sits near the top of a shorter canvas so it can be stacked
 * cleanly below the setup logo without overlapping it or changing the header height.
 */
@Composable
fun Clothesline(modifier: Modifier = Modifier, showBirds: Boolean = true, compact: Boolean = false) {
    val line = Color.White
    val canvasHeight = if (compact) 62.dp else 130.dp
    Canvas(modifier.fillMaxWidth().height(canvasHeight)) {
        val w = size.width
        val h = size.height
        val unit = 1.dp.toPx()
        val y0 = if (compact) 7.dp.toPx() else h * 0.28f
        val yc = if (compact) 25.dp.toPx() else h * 0.52f
        val path = Path().apply {
            moveTo(0f, y0)
            quadraticTo(w / 2, yc, w, y0)
        }
        drawPath(path, line.copy(alpha = 0.9f), style = Stroke(2.dp.toPx()))

        val items = listOf(0.1f, 0.3f, 0.5f, 0.7f, 0.88f)
        items.forEachIndexed { index, t ->
            val x = w * t
            val y = lineYOnPath(t, y0, yc)
            translate(x, y) {
                when (index) {
                    0 -> shirt(unit, Color.White, Palette.Coral)
                    1 -> pennant(unit, Palette.Coral)
                    2 -> dress(unit, Color.White, Palette.Mint)
                    3 -> heart(unit, Palette.Coral)
                    else -> shirt(unit, Palette.CoralSoft, Palette.MintDeep)
                }
                pin(unit)
            }
        }
        if (showBirds) {
            bird(w * 0.21f, lineYOnPath(0.21f, y0, yc), unit, Color(0xFF5FB3A6), facingRight = true)
            bird(w * 0.6f, lineYOnPath(0.6f, y0, yc), unit, Color(0xFF6CBFB2), facingRight = false)
        }
        if (!compact) {
            note(w * 0.08f, h * 0.12f, unit, line)
            note(w * 0.78f, h * 0.08f, unit, line)
            note(w * 0.42f, h * 0.06f, unit * 0.8f, line)
        }
    }
}

/** y of the quadratic curve drawn by [Clothesline] at parameter t. */
private fun lineYOnPath(t: Float, y0: Float, yc: Float): Float =
    (1 - t) * (1 - t) * y0 + 2 * (1 - t) * t * yc + t * t * y0

private fun DrawScope.pin(u: Float) {
    drawRoundRect(Palette.CoralDeep, Offset(-2.5f * u, -5f * u), Size(5f * u, 10f * u), CornerRadius(1.5f * u))
}

private fun DrawScope.shirt(u: Float, body: Color, accent: Color) {
    val p = Path().apply {
        moveTo(-12f * u, 0f)
        lineTo(-22f * u, 8f * u)
        lineTo(-17f * u, 15f * u)
        lineTo(-12f * u, 12f * u)
        lineTo(-12f * u, 34f * u)
        lineTo(12f * u, 34f * u)
        lineTo(12f * u, 12f * u)
        lineTo(17f * u, 15f * u)
        lineTo(22f * u, 8f * u)
        lineTo(12f * u, 0f)
        quadraticTo(0f, 6f * u, -12f * u, 0f)
        close()
    }
    drawPath(p, body)
    drawPath(p, accent.copy(alpha = 0.35f), style = Stroke(1.2f * u))
    // a little star-ish dot pattern
    drawCircle(accent, 3f * u, Offset(0f, 20f * u))
    drawCircle(accent.copy(alpha = 0.6f), 1.6f * u, Offset(-6f * u, 27f * u))
    drawCircle(accent.copy(alpha = 0.6f), 1.6f * u, Offset(6f * u, 27f * u))
}

private fun DrawScope.pennant(u: Float, color: Color) {
    val p = Path().apply {
        moveTo(-10f * u, 0f)
        lineTo(10f * u, 0f)
        lineTo(0f, 26f * u)
        close()
    }
    drawPath(p, color)
    drawCircle(Color.White.copy(alpha = 0.8f), 2.5f * u, Offset(0f, 9f * u))
}

private fun DrawScope.dress(u: Float, body: Color, accent: Color) {
    val p = Path().apply {
        moveTo(-6f * u, 0f)
        lineTo(6f * u, 0f)
        lineTo(8f * u, 12f * u)
        lineTo(16f * u, 32f * u)
        quadraticTo(0f, 36f * u, -16f * u, 32f * u)
        lineTo(-8f * u, 12f * u)
        close()
    }
    drawPath(p, body)
    drawPath(p, accent, style = Stroke(1.4f * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f * u, 2.5f * u))))
    drawLine(accent, Offset(-8f * u, 12f * u), Offset(8f * u, 12f * u), 2f * u)
}

private fun DrawScope.heart(u: Float, color: Color) {
    val p = Path().apply {
        moveTo(0f, 26f * u)
        cubicTo(-18f * u, 14f * u, -14f * u, 0f, -6f * u, 2f * u)
        cubicTo(-2f * u, 3f * u, 0f, 6f * u, 0f, 8f * u)
        cubicTo(0f, 6f * u, 2f * u, 3f * u, 6f * u, 2f * u)
        cubicTo(14f * u, 0f, 18f * u, 14f * u, 0f, 26f * u)
        close()
    }
    drawPath(p, color)
}

private fun DrawScope.bird(x: Float, y: Float, u: Float, color: Color, facingRight: Boolean) {
    val dir = if (facingRight) 1f else -1f
    translate(x, y) {
        rotate(if (facingRight) -10f else 10f, pivot = Offset(0f, -9f * u)) {
            // body
            drawOval(color, Offset(-11f * u, -16f * u), Size(22f * u, 15f * u))
            // tail
            val tail = Path().apply {
                moveTo(-dir * 9f * u, -9f * u)
                lineTo(-dir * 19f * u, -4f * u)
                lineTo(-dir * 16f * u, -11f * u)
                close()
            }
            drawPath(tail, color)
            // head
            drawCircle(color, 6.5f * u, Offset(dir * 8f * u, -19f * u))
            // beak
            val beak = Path().apply {
                moveTo(dir * 13.5f * u, -20f * u)
                lineTo(dir * 18f * u, -18.5f * u)
                lineTo(dir * 13.5f * u, -17f * u)
                close()
            }
            drawPath(beak, Palette.Coral)
            drawCircle(Color.White, 1.3f * u, Offset(dir * 10f * u, -20.5f * u))
        }
    }
}

private fun DrawScope.note(x: Float, y: Float, u: Float, color: Color) {
    translate(x, y) {
        drawOval(color, Offset(-5f * u, 9f * u), Size(8f * u, 6f * u))
        drawLine(color, Offset(2.6f * u, 12f * u), Offset(2.6f * u, -4f * u), 1.6f * u)
        drawLine(color, Offset(2.6f * u, -4f * u), Offset(8f * u, 0f), 1.6f * u)
    }
}
