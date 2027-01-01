package com.williamsfyi.porch.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The colour that goes with a status. */
fun statusColor(status: String): Color = when (status) {
    "delivered" -> PorchColors.delivered
    "exception" -> PorchColors.problem
    "out_for_delivery" -> PorchColors.today
    "ordered" -> PorchColors.waiting
    else -> PorchColors.transit
}

/**
 * Porch's parcel: a little cardboard box with a face that shows how its trip is going, on a circle in the
 * status colour (happy on its way, grinning out for delivery, a heart when delivered, worried with a "!" when
 * something went wrong, calm while waiting for the carrier).
 */
@Composable
fun BoxFace(status: String, size: Dp = 48.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(statusColor(status)), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size * 0.66f)) { drawBox(status) }
    }
}

/** The box alone (no circle), for big pictures. */
@Composable
fun BigBox(status: String, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { drawBox(status) }
}

private fun DrawScope.drawBox(status: String) {
    val w = size.width
    val line = w * 0.06f
    val ink = PorchColors.ink
    val stroke = Stroke(width = line, cap = StrokeCap.Round)
    // Body and lid.
    val body = Offset(w * 0.1f, w * 0.34f)
    val bodySize = Size(w * 0.8f, w * 0.56f)
    drawRoundRect(PorchColors.cardboard, body, bodySize, CornerRadius(w * 0.06f))
    drawRoundRect(ink, body, bodySize, CornerRadius(w * 0.06f), style = stroke)
    val lid = Path().apply {
        moveTo(w * 0.06f, w * 0.36f); lineTo(w * 0.18f, w * 0.16f); lineTo(w * 0.82f, w * 0.16f); lineTo(w * 0.94f, w * 0.36f); close()
    }
    drawPath(lid, Color(0xFFF2C08E)); drawPath(lid, ink, style = stroke)
    // Tape.
    drawRect(Color(0xFFF7DDB8), Offset(w * 0.43f, w * 0.16f), Size(w * 0.14f, w * 0.2f))
    // Face.
    val eyeY = w * 0.55f
    val mouthY = w * 0.7f
    val eye = w * 0.045f
    when (status) {
        "exception" -> {
            // Worried: slanted brows, round eyes, wobbly mouth.
            drawLine(ink, Offset(w * 0.28f, eyeY - w * 0.1f), Offset(w * 0.4f, eyeY - w * 0.06f), line * 0.8f, StrokeCap.Round)
            drawLine(ink, Offset(w * 0.72f, eyeY - w * 0.1f), Offset(w * 0.6f, eyeY - w * 0.06f), line * 0.8f, StrokeCap.Round)
            drawCircle(ink, eye, Offset(w * 0.36f, eyeY)); drawCircle(ink, eye, Offset(w * 0.64f, eyeY))
            val m = Path().apply { moveTo(w * 0.38f, mouthY + w * 0.04f); quadraticTo(w * 0.5f, mouthY - w * 0.05f, w * 0.62f, mouthY + w * 0.04f) }
            drawPath(m, ink, style = stroke)
        }
        "ordered" -> {
            // Calm and waiting: closed eyes, small straight mouth.
            drawLine(ink, Offset(w * 0.31f, eyeY), Offset(w * 0.41f, eyeY), line * 0.8f, StrokeCap.Round)
            drawLine(ink, Offset(w * 0.59f, eyeY), Offset(w * 0.69f, eyeY), line * 0.8f, StrokeCap.Round)
            drawLine(ink, Offset(w * 0.44f, mouthY), Offset(w * 0.56f, mouthY), line * 0.8f, StrokeCap.Round)
        }
        else -> {
            // Happy: smiling eyes (^ ^) when delivered or arriving, dots on the way; a smile; rosy cheeks.
            if (status == "delivered" || status == "out_for_delivery") {
                listOf(0.36f, 0.64f).forEach { x ->
                    val p = Path().apply { moveTo(w * (x - 0.06f), eyeY + w * 0.02f); quadraticTo(w * x, eyeY - w * 0.06f, w * (x + 0.06f), eyeY + w * 0.02f) }
                    drawPath(p, ink, style = Stroke(line * 0.8f, cap = StrokeCap.Round))
                }
            } else {
                drawCircle(ink, eye, Offset(w * 0.36f, eyeY)); drawCircle(ink, eye, Offset(w * 0.64f, eyeY))
            }
            val wide = if (status == "out_for_delivery") 0.1f else 0.08f
            val m = Path().apply { moveTo(w * (0.5f - wide), mouthY - w * 0.02f); quadraticTo(w * 0.5f, mouthY + w * 0.08f, w * (0.5f + wide), mouthY - w * 0.02f) }
            drawPath(m, ink, style = stroke)
            drawCircle(Color(0x66E86A5A), w * 0.05f, Offset(w * 0.24f, mouthY - w * 0.02f))
            drawCircle(Color(0x66E86A5A), w * 0.05f, Offset(w * 0.76f, mouthY - w * 0.02f))
        }
    }
    // A little sign beside it: a heart when delivered, a "!" when something's wrong.
    when (status) {
        "delivered" -> heart(Offset(w * 0.86f, w * 0.1f), w * 0.11f, Color(0xFFE8425A))
        "exception" -> {
            drawLine(Color.White, Offset(w * 0.88f, w * 0.02f), Offset(w * 0.88f, w * 0.14f), line * 1.2f, StrokeCap.Round)
            drawCircle(Color.White, line * 0.7f, Offset(w * 0.88f, w * 0.22f))
        }
    }
}

private fun DrawScope.heart(c: Offset, r: Float, color: Color) {
    val p = Path().apply {
        moveTo(c.x, c.y + r * 0.9f)
        cubicTo(c.x - r * 1.6f, c.y - r * 0.2f, c.x - r * 0.6f, c.y - r * 1.3f, c.x, c.y - r * 0.35f)
        cubicTo(c.x + r * 0.6f, c.y - r * 1.3f, c.x + r * 1.6f, c.y - r * 0.2f, c.x, c.y + r * 0.9f)
        close()
    }
    drawPath(p, color)
}
