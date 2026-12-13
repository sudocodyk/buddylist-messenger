package com.sudocodyk.buddylist.ui.art

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sudocodyk.buddylist.domain.Smiley

private val Ink = Color(0xFF3A2400)

/** Original 2000s-style smileys, drawn in code. */
@Composable
fun SmileyIcon(smiley: Smiley, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier.size(size)) { drawSmiley(smiley) }
}

fun DrawScope.drawSmiley(sm: Smiley) {
    val s = size.minDimension
    val c = Offset(s / 2, s / 2)
    val r = s * 0.46f
    val lw = s * 0.075f
    val face = when (sm) {
        Smiley.ANGRY -> listOf(Color(0xFFFFB199), Color(0xFFE5482A))
        Smiley.EMBARRASSED -> listOf(Color(0xFFFFF4B0), Color(0xFFF6B800))
        else -> listOf(Color(0xFFFFF7B5), Color(0xFFFFC800))
    }
    drawCircle(Brush.radialGradient(face, center = c + Offset(-r * 0.3f, -r * 0.35f), radius = r * 1.5f), r, c)
    drawCircle(Ink, r, c, style = Stroke(lw))

    fun eye(dx: Float, closed: Boolean = false, big: Boolean = false) {
        val e = c + Offset(dx * r, -r * 0.22f)
        if (closed) drawArc(Ink, 200f, 140f, false, topLeft = e - Offset(r * 0.18f, r * 0.05f), size = Size(r * 0.36f, r * 0.3f), style = Stroke(lw, cap = StrokeCap.Round))
        else drawOval(Ink, e - Offset(r * (if (big) 0.12f else 0.09f), r * (if (big) 0.2f else 0.16f)), Size(r * (if (big) 0.24f else 0.18f), r * (if (big) 0.4f else 0.32f)))
    }
    fun mouthArc(start: Float, sweep: Float, w: Float = 0.62f, dy: Float = 0f, hgt: Float = 0.6f) {
        drawArc(Ink, start, sweep, false, topLeft = c + Offset(-r * w, -r * 0.2f + dy * r), size = Size(r * w * 2, r * hgt), style = Stroke(lw, cap = StrokeCap.Round))
    }
    when (sm) {
        Smiley.SMILE -> { eye(-0.36f); eye(0.36f); mouthArc(20f, 140f) }
        Smiley.WINK -> { eye(-0.36f, closed = true); eye(0.36f); mouthArc(20f, 140f) }
        Smiley.FROWN -> { eye(-0.36f); eye(0.36f); mouthArc(200f, 140f, dy = 0.55f) }
        Smiley.TONGUE -> {
            eye(-0.36f); eye(0.36f)
            drawLine(Ink, c + Offset(-r * 0.45f, r * 0.32f), c + Offset(r * 0.45f, r * 0.32f), strokeWidth = lw, cap = StrokeCap.Round)
            drawArc(Color(0xFFE5484D), 0f, 180f, true, topLeft = c + Offset(-r * 0.05f, r * 0.12f), size = Size(r * 0.42f, r * 0.5f))
            drawArc(Ink, 0f, 180f, false, topLeft = c + Offset(-r * 0.05f, r * 0.12f), size = Size(r * 0.42f, r * 0.5f), style = Stroke(lw * 0.7f))
        }
        Smiley.GRIN -> {
            eye(-0.36f); eye(0.36f)
            drawArc(Color.White, 0f, 180f, true, topLeft = c + Offset(-r * 0.6f, -r * 0.15f), size = Size(r * 1.2f, r * 0.95f))
            drawArc(Ink, 0f, 180f, true, topLeft = c + Offset(-r * 0.6f, -r * 0.15f), size = Size(r * 1.2f, r * 0.95f), style = Stroke(lw))
        }
        Smiley.SURPRISED -> {
            eye(-0.36f, big = true); eye(0.36f, big = true)
            drawOval(Ink, c + Offset(-r * 0.18f, r * 0.2f), Size(r * 0.36f, r * 0.44f))
        }
        Smiley.COOL -> {
            val g = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(c.x - r * 0.78f, c.y - r * 0.42f, c.x - r * 0.06f, c.y + r * 0.02f), r * 0.15f, r * 0.15f))
                addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(c.x + r * 0.06f, c.y - r * 0.42f, c.x + r * 0.78f, c.y + r * 0.02f), r * 0.15f, r * 0.15f))
            }
            drawPath(g, Color(0xFF111111))
            drawLine(Color(0xFF111111), c + Offset(-r * 0.95f, -r * 0.3f), c + Offset(r * 0.95f, -r * 0.3f), strokeWidth = lw)
            drawLine(Color.White.copy(alpha = 0.6f), c + Offset(-r * 0.6f, -r * 0.32f), c + Offset(-r * 0.4f, -r * 0.12f), strokeWidth = lw * 0.6f)
            mouthArc(25f, 130f)
        }
        Smiley.CRY -> {
            eye(-0.36f, closed = true); eye(0.36f, closed = true); mouthArc(200f, 140f, dy = 0.6f)
            val t = Path().apply {
                val o = c + Offset(-r * 0.45f, -r * 0.02f)
                moveTo(o.x, o.y); cubicTo(o.x - r * 0.18f, o.y + r * 0.3f, o.x + r * 0.18f, o.y + r * 0.3f, o.x, o.y)
            }
            drawPath(t, Color(0xFF3AA0FF)); drawCircle(Color(0xFF3AA0FF), r * 0.12f, c + Offset(-r * 0.45f, r * 0.2f))
        }
        Smiley.ANGRY -> {
            drawLine(Ink, c + Offset(-r * 0.62f, -r * 0.5f), c + Offset(-r * 0.15f, -r * 0.3f), strokeWidth = lw, cap = StrokeCap.Round)
            drawLine(Ink, c + Offset(r * 0.62f, -r * 0.5f), c + Offset(r * 0.15f, -r * 0.3f), strokeWidth = lw, cap = StrokeCap.Round)
            eye(-0.36f); eye(0.36f)
            drawOval(Ink, c + Offset(-r * 0.32f, r * 0.18f), Size(r * 0.64f, r * 0.46f))
        }
        Smiley.KISS -> {
            eye(-0.36f, closed = true); eye(0.36f, closed = true)
            drawCircle(Color(0xFFE5484D), r * 0.16f, c + Offset(-r * 0.08f, r * 0.42f))
            drawCircle(Color(0xFFE5484D), r * 0.16f, c + Offset(r * 0.08f, r * 0.42f))
            drawCircle(Color(0xFFFF8FA3).copy(alpha = 0.6f), r * 0.14f, c + Offset(-r * 0.62f, r * 0.15f))
            drawCircle(Color(0xFFFF8FA3).copy(alpha = 0.6f), r * 0.14f, c + Offset(r * 0.62f, r * 0.15f))
        }
        Smiley.UNDECIDED -> {
            eye(-0.36f); eye(0.36f)
            drawLine(Ink, c + Offset(-r * 0.42f, r * 0.48f), c + Offset(r * 0.42f, r * 0.3f), strokeWidth = lw, cap = StrokeCap.Round)
        }
        Smiley.EMBARRASSED -> {
            eye(-0.36f); eye(0.36f)
            drawCircle(Color(0xFFFF6F6F).copy(alpha = 0.75f), r * 0.17f, c + Offset(-r * 0.6f, r * 0.15f))
            drawCircle(Color(0xFFFF6F6F).copy(alpha = 0.75f), r * 0.17f, c + Offset(r * 0.6f, r * 0.15f))
            val m = Path().apply {
                moveTo(c.x - r * 0.38f, c.y + r * 0.42f)
                for (i in 1..6) lineTo(c.x - r * 0.38f + i * r * 0.127f, c.y + r * (if (i % 2 == 0) 0.42f else 0.32f))
            }
            drawPath(m, Ink, style = Stroke(lw * 0.8f, cap = StrokeCap.Round))
        }
        Smiley.INNOCENT -> {
            drawOval(Color(0xFFFFE066), c + Offset(-r * 0.6f, -r * 1.12f), Size(r * 1.2f, r * 0.34f), style = Stroke(lw * 1.4f))
            eye(-0.36f); eye(0.36f); mouthArc(20f, 140f, w = 0.5f)
        }
        Smiley.SEALED -> {
            eye(-0.36f); eye(0.36f)
            drawLine(Ink, c + Offset(-r * 0.45f, r * 0.38f), c + Offset(r * 0.45f, r * 0.38f), strokeWidth = lw, cap = StrokeCap.Round)
            for (i in -1..1) {
                val x = c.x + i * r * 0.26f
                drawLine(Ink, Offset(x - r * 0.08f, c.y + r * 0.26f), Offset(x + r * 0.08f, c.y + r * 0.5f), strokeWidth = lw * 0.7f)
                drawLine(Ink, Offset(x + r * 0.08f, c.y + r * 0.26f), Offset(x - r * 0.08f, c.y + r * 0.5f), strokeWidth = lw * 0.7f)
            }
        }
        Smiley.FOOT -> {
            eye(-0.36f, big = true); eye(0.36f, big = true)
            drawOval(Ink, c + Offset(-r * 0.36f, r * 0.15f), Size(r * 0.72f, r * 0.5f))
            drawOval(Color(0xFF6D4C41), c + Offset(-r * 0.05f, r * 0.2f), Size(r * 0.95f, r * 0.42f))
        }
        Smiley.MONEY -> {
            eye(-0.36f); eye(0.36f)
            drawRect(Color(0xFF4CAF50), c + Offset(-r * 0.5f, r * 0.18f), Size(r * 1.0f, r * 0.42f))
            drawRect(Ink, c + Offset(-r * 0.5f, r * 0.18f), Size(r * 1.0f, r * 0.42f), style = Stroke(lw * 0.6f))
            drawCircle(Color(0xFFC8E6C9), r * 0.12f, c + Offset(0f, r * 0.39f))
        }
    }
}
