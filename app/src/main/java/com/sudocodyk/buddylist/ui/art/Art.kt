package com.sudocodyk.buddylist.ui.art

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * All artwork here is original, drawn in code: a round yellow "buddy" bust, speech bubbles,
 * a door, notes and so on. Nothing is traced from AOL's running-man logo or AIM's icons.
 */
private val Outline = Color(0xFF0B2A66)
val BuddyYellow = Color(0xFFFFD21F)
private val BuddyShade = Color(0xFFE0A800)

/** Draws the buddy bust inside a box [x, y, s] (s = box size). */
fun DrawScope.buddyBust(x: Float, y: Float, s: Float, fill: Color = BuddyYellow, shade: Color = BuddyShade, outline: Color = Outline) {
    val ow = s * 0.07f
    // body
    val body = Path().apply {
        moveTo(x + s * 0.12f, y + s * 0.98f)
        cubicTo(x + s * 0.12f, y + s * 0.66f, x + s * 0.3f, y + s * 0.55f, x + s * 0.5f, y + s * 0.55f)
        cubicTo(x + s * 0.7f, y + s * 0.55f, x + s * 0.88f, y + s * 0.66f, x + s * 0.88f, y + s * 0.98f)
        close()
    }
    drawPath(body, Brush.verticalGradient(listOf(fill, shade), startY = y + s * 0.55f, endY = y + s))
    drawPath(body, outline, style = Stroke(ow))
    // head
    val hc = Offset(x + s * 0.5f, y + s * 0.3f)
    val hr = s * 0.22f
    drawCircle(Brush.radialGradient(listOf(Color.White, fill, shade), center = hc + Offset(-hr * 0.35f, -hr * 0.4f), radius = hr * 1.6f), hr, hc)
    drawCircle(outline, hr, hc, style = Stroke(ow))
}

@Composable
fun BuddyIcon(modifier: Modifier = Modifier, size: Dp = 16.dp, dim: Boolean = false) {
    Canvas(modifier.size(size)) {
        if (dim) buddyBust(0f, 0f, this.size.minDimension, Color(0xFFE8E2C8), Color(0xFFB8B096), Color(0xFF7A7A7A))
        else buddyBust(0f, 0f, this.size.minDimension)
    }
}

@Composable
fun AwayBuddyIcon(modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        buddyBust(0f, s * 0.08f, s * 0.92f, Color(0xFFF2E6B0), Color(0xFFC9B46A), Color(0xFF6B6B6B))
        // little paper note pinned to the corner = "away"
        drawRect(Color.White, Offset(s * 0.52f, 0f), Size(s * 0.48f, s * 0.42f))
        drawRect(Color(0xFF555555), Offset(s * 0.52f, 0f), Size(s * 0.48f, s * 0.42f), style = Stroke(s * 0.06f))
        for (i in 1..2) drawLine(Color(0xFF3060C0), Offset(s * 0.6f, s * 0.13f * i), Offset(s * 0.92f, s * 0.13f * i), strokeWidth = s * 0.05f)
    }
}

@Composable
fun GroupChatIcon(modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        buddyBust(s * 0.32f, 0f, s * 0.68f, Color(0xFF8FD3FF), Color(0xFF3C8DD8))
        buddyBust(0f, s * 0.3f, s * 0.7f)
    }
}

/** IM toolbar icon: a speech bubble with text lines. */
@Composable
fun ImIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(26.dp)) {
        val s = size.minDimension
        bubble(Rect(s * 0.04f, s * 0.08f, s * 0.96f, s * 0.7f), tailLeft = true, fill = Color.White)
        for (i in 0..2) drawLine(Color(0xFF2F6FD6), Offset(s * 0.18f, s * (0.24f + i * 0.13f)), Offset(s * (if (i == 2) 0.55f else 0.82f), s * (0.24f + i * 0.13f)), strokeWidth = s * 0.07f, cap = StrokeCap.Round)
    }
}

fun DrawScope.bubble(r: Rect, tailLeft: Boolean, fill: Color, outline: Color = Outline) {
    val s = r.width
    val path = Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(r, CornerRadius(s * 0.18f)))
    }
    val tail = Path().apply {
        val tx = if (tailLeft) r.left + s * 0.22f else r.right - s * 0.22f
        moveTo(tx - s * 0.08f, r.bottom - 1f)
        lineTo(if (tailLeft) tx - s * 0.16f else tx + s * 0.16f, r.bottom + s * 0.26f)
        lineTo(tx + s * 0.12f, r.bottom - 1f)
        close()
    }
    drawPath(tail, fill); drawPath(tail, outline, style = Stroke(s * 0.06f))
    drawPath(path, fill); drawPath(path, outline, style = Stroke(s * 0.06f))
    // cover the tail seam
    val tx = if (tailLeft) r.left + s * 0.22f else r.right - s * 0.22f
    drawLine(fill, Offset(tx - s * 0.05f, r.bottom - s * 0.02f), Offset(tx + s * 0.09f, r.bottom - s * 0.02f), strokeWidth = s * 0.06f)
}

/** Chat toolbar icon: two overlapping bubbles. */
@Composable
fun ChatIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(26.dp)) {
        val s = size.minDimension
        bubble(Rect(s * 0.34f, s * 0.04f, s * 0.98f, s * 0.48f), tailLeft = false, fill = Color(0xFFBFE3FF))
        bubble(Rect(s * 0.02f, s * 0.3f, s * 0.7f, s * 0.76f), tailLeft = true, fill = Color(0xFFFFF3A6))
        for (i in 0..2) drawCircle(Outline, s * 0.04f, Offset(s * (0.2f + i * 0.15f), s * 0.53f))
    }
}

/** Info toolbar icon: an index card with a buddy. */
@Composable
fun InfoIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(26.dp)) {
        val s = size.minDimension
        drawRoundRect(Color.White, Offset(s * 0.04f, s * 0.14f), Size(s * 0.92f, s * 0.72f), CornerRadius(s * 0.06f))
        drawRoundRect(Outline, Offset(s * 0.04f, s * 0.14f), Size(s * 0.92f, s * 0.72f), CornerRadius(s * 0.06f), style = Stroke(s * 0.06f))
        buddyBust(s * 0.1f, s * 0.24f, s * 0.38f)
        for (i in 0..2) drawLine(Color(0xFF7A7A7A), Offset(s * 0.54f, s * (0.34f + i * 0.14f)), Offset(s * 0.86f, s * (0.34f + i * 0.14f)), strokeWidth = s * 0.06f)
    }
}

/** Away toolbar icon: a crescent moon on a note. */
@Composable
fun AwayIcon(modifier: Modifier = Modifier, active: Boolean = false) {
    Canvas(modifier.size(26.dp)) {
        val s = size.minDimension
        drawRect(if (active) Color(0xFFFFF59A) else Color(0xFFFFFBD6), Offset(s * 0.08f, s * 0.06f), Size(s * 0.84f, s * 0.86f))
        drawRect(Outline, Offset(s * 0.08f, s * 0.06f), Size(s * 0.84f, s * 0.86f), style = Stroke(s * 0.06f))
        val c = Offset(s * 0.5f, s * 0.47f)
        drawCircle(Color(0xFF2C3E91), s * 0.26f, c)
        drawCircle(if (active) Color(0xFFFFF59A) else Color(0xFFFFFBD6), s * 0.22f, c + Offset(s * 0.12f, -s * 0.07f))
        drawCircle(Color(0xFF2C3E91), s * 0.035f, Offset(s * 0.74f, s * 0.22f))
    }
}

/** Setup toolbar icon: a wrench crossing a screwdriver. */
@Composable
fun SetupIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(26.dp)) {
        val s = size.minDimension
        rotate(45f) {
            drawRoundRect(Color(0xFFC62828), Offset(s * 0.42f, s * 0.5f), Size(s * 0.16f, s * 0.44f), CornerRadius(s * 0.05f))
            drawRoundRect(Outline, Offset(s * 0.42f, s * 0.5f), Size(s * 0.16f, s * 0.44f), CornerRadius(s * 0.05f), style = Stroke(s * 0.05f))
            drawRect(Color(0xFFB0B0B0), Offset(s * 0.47f, s * 0.08f), Size(s * 0.06f, s * 0.44f))
        }
        rotate(-45f) {
            drawRoundRect(Color(0xFF9EA7B3), Offset(s * 0.43f, s * 0.28f), Size(s * 0.14f, s * 0.66f), CornerRadius(s * 0.04f))
            drawCircle(Color(0xFF9EA7B3), s * 0.17f, Offset(s * 0.5f, s * 0.22f))
            drawCircle(Color.Transparent, s * 0.07f, Offset(s * 0.5f, s * 0.15f))
            drawRect(Color(0xFFF4F4F4), Offset(s * 0.45f, s * 0.04f), Size(s * 0.1f, s * 0.16f))
            drawCircle(Outline, s * 0.17f, Offset(s * 0.5f, s * 0.22f), style = Stroke(s * 0.05f))
        }
    }
}

/** A wooden door, open (buddy signed on) or shut (signed off). */
@Composable
fun DoorIcon(open: Boolean, modifier: Modifier = Modifier, size: Dp = 28.dp) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        // frame
        drawRect(Color(0xFF5B3A1A), Offset(s * 0.18f, s * 0.04f), Size(s * 0.64f, s * 0.92f))
        if (open) {
            drawRect(Color(0xFFFFF2B0), Offset(s * 0.24f, s * 0.1f), Size(s * 0.52f, s * 0.86f))
            buddyBust(s * 0.3f, s * 0.38f, s * 0.42f)
            val leaf = Path().apply {
                moveTo(s * 0.24f, s * 0.1f); lineTo(s * 0.05f, s * 0.02f); lineTo(s * 0.05f, s * 0.98f); lineTo(s * 0.24f, s * 0.96f); close()
            }
            drawPath(leaf, Color(0xFFB8732E)); drawPath(leaf, Color(0xFF5B3A1A), style = Stroke(s * 0.04f))
        } else {
            drawRect(Color(0xFFB8732E), Offset(s * 0.24f, s * 0.1f), Size(s * 0.52f, s * 0.86f))
            drawRect(Color(0xFF8E5522), Offset(s * 0.3f, s * 0.16f), Size(s * 0.4f, s * 0.3f), style = Stroke(s * 0.04f))
            drawRect(Color(0xFF8E5522), Offset(s * 0.3f, s * 0.54f), Size(s * 0.4f, s * 0.34f), style = Stroke(s * 0.04f))
            drawCircle(Color(0xFFFFD21F), s * 0.05f, Offset(s * 0.66f, s * 0.52f))
        }
    }
}

/** Paperclip-ish "insert picture" icon. */
@Composable
fun PictureIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(20.dp)) {
        val s = size.minDimension
        drawRect(Color.White, Offset(s * 0.05f, s * 0.15f), Size(s * 0.9f, s * 0.7f))
        drawRect(Brush.verticalGradient(listOf(Color(0xFF7EC8FF), Color(0xFFE0F3FF))), Offset(s * 0.12f, s * 0.22f), Size(s * 0.76f, s * 0.56f))
        val hill = Path().apply { moveTo(s * 0.12f, s * 0.78f); lineTo(s * 0.4f, s * 0.45f); lineTo(s * 0.6f, s * 0.65f); lineTo(s * 0.72f, s * 0.52f); lineTo(s * 0.88f, s * 0.78f); close() }
        drawPath(hill, Color(0xFF3E9B3E))
        drawCircle(Color(0xFFFFD21F), s * 0.08f, Offset(s * 0.72f, s * 0.34f))
        drawRect(Outline, Offset(s * 0.05f, s * 0.15f), Size(s * 0.9f, s * 0.7f), style = Stroke(s * 0.07f))
    }
}

/** Pencil shown next to "is typing...". */
@Composable
fun PencilIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(14.dp)) {
        val s = size.minDimension
        rotate(-40f) {
            drawRect(Color(0xFFFFC107), Offset(s * 0.38f, s * 0.15f), Size(s * 0.24f, s * 0.55f))
            drawRect(Color(0xFFE57373), Offset(s * 0.38f, s * 0.05f), Size(s * 0.24f, s * 0.1f))
            val tip = Path().apply { moveTo(s * 0.38f, s * 0.7f); lineTo(s * 0.62f, s * 0.7f); lineTo(s * 0.5f, s * 0.95f); close() }
            drawPath(tip, Color(0xFFF5DEB3))
            drawRect(Outline, Offset(s * 0.38f, s * 0.05f), Size(s * 0.24f, s * 0.65f), style = Stroke(s * 0.06f))
        }
    }
}

/** App-window icon for title bars: tiny buddy with a bubble (matches the launcher icon). */
@Composable
fun AppMark(modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        bubble(Rect(s * 0.42f, s * 0.04f, s * 0.98f, s * 0.42f), tailLeft = true, fill = Color.White)
        buddyBust(0f, s * 0.22f, s * 0.78f)
    }
}

/**
 * Sign-on banner: a sunny sky with radiating rays, the buddy waving hello from a speech bubble,
 * and the "Buddy List" wordmark is drawn by the caller on top.
 */
@Composable
fun SignOnArt(modifier: Modifier, top: Color, bottom: Color) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(top, bottom)))
        val sun = Offset(w * 0.22f, h * 0.52f)
        for (i in 0 until 16) {
            val a0 = Math.toRadians(i * 22.5).toFloat()
            val a1 = Math.toRadians(i * 22.5 + 11).toFloat()
            val r = w * 1.2f
            val ray = Path().apply {
                moveTo(sun.x, sun.y)
                lineTo(sun.x + cos(a0) * r, sun.y + sin(a0) * r)
                lineTo(sun.x + cos(a1) * r, sun.y + sin(a1) * r)
                close()
            }
            drawPath(ray, Color.White.copy(alpha = 0.12f))
        }
        // soft hills
        val hill = Path().apply {
            moveTo(0f, h * 0.86f)
            cubicTo(w * 0.3f, h * 0.7f, w * 0.6f, h * 0.98f, w, h * 0.8f)
            lineTo(w, h); lineTo(0f, h); close()
        }
        drawPath(hill, Brush.verticalGradient(listOf(Color(0xFF7CCB5A), Color(0xFF3C8F2C)), startY = h * 0.7f, endY = h))
        val s = h * 0.62f
        drawCircle(Color.White.copy(alpha = 0.35f), s * 0.62f, sun)
        buddyBust(sun.x - s * 0.5f, sun.y - s * 0.46f, s)
        // little speech bubble with "hi!" dots
        val bw = s * 0.62f
        bubble(Rect(sun.x + s * 0.32f, sun.y - s * 0.72f, sun.x + s * 0.32f + bw, sun.y - s * 0.72f + bw * 0.6f), tailLeft = true, fill = Color.White)
        for (i in 0..2) drawCircle(Color(0xFF2F6FD6), bw * 0.07f, Offset(sun.x + s * 0.32f + bw * (0.28f + i * 0.22f), sun.y - s * 0.72f + bw * 0.3f))
    }
}
