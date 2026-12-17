package com.sudocodyk.buddylist.ui.disney

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.R
import com.sudocodyk.buddylist.domain.Channel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Navy window title bar with the gold pinstripe, like the launcher's Disney Edition screens. */
@Composable
fun DzTitleBar(title: String, onBack: (() -> Unit)? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth().background(Dz.Navy)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(16.dp)) {
                        val p = Path().apply { moveTo(size.width * 0.68f, size.height * 0.1f); lineTo(size.width * 0.28f, size.height * 0.5f); lineTo(size.width * 0.68f, size.height * 0.9f) }
                        drawPath(p, Dz.Gold, style = Stroke(width = 2.6.dp.toPx()))
                    }
                }
            } else {
                Spacer(Modifier.width(8.dp))
            }
            BasicText(title, Modifier.weight(1f).padding(horizontal = 4.dp), style = Dz.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            trailing()
        }
        GoldRule(2.dp)
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(Dz.NavyDeep))
    }
}

@Composable
fun GoldRule(thickness: Dp = 1.5.dp, modifier: Modifier = Modifier) {
    Spacer(modifier.fillMaxWidth().height(thickness).background(Dz.Gold))
}

@Composable
fun DzButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, compact: Boolean = false) {
    val shape = RoundedCornerShape(7.dp)
    val bg = when { !enabled -> Dz.GoldSoft; primary -> Dz.Navy; else -> Dz.Paper }
    val fg = when { !enabled -> Dz.Muted; primary -> Dz.Cream; else -> Dz.Navy }
    Box(
        modifier
            .heightIn(min = if (compact) 30.dp else 38.dp)
            .clip(shape)
            .background(bg)
            .border(1.5.dp, Dz.Gold, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (compact) 9.dp else if (LocalDensity.current.fontScale > 1.2f) 6.dp else 12.dp, vertical = if (compact) 3.dp else 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Dz.bodyBold.copy(color = fg, fontSize = if (compact) 13.sp else 14.5.sp, textAlign = TextAlign.Center), maxLines = 1, softWrap = false)
    }
}

@Composable
fun DzPill(text: String, color: Color, modifier: Modifier = Modifier, outlined: Boolean = false) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier.clip(shape).background(if (outlined) Color.Transparent else color).border(1.dp, color, shape).padding(horizontal = 7.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Dz.bodyBold.copy(fontSize = 10.5.sp, color = if (outlined) color else Color.White), maxLines = 1, softWrap = false)
    }
}

@Composable
fun ChannelPill(channel: Channel, modifier: Modifier = Modifier, outlined: Boolean = false) =
    DzPill(channel.label, Dz.channelColor(channel), modifier, outlined)

@Composable
fun DzCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(Dz.Paper).border(1.dp, Dz.PaperEdge, shape).padding(horizontal = 12.dp, vertical = 9.dp), content = content)
}

/** Small disclosure triangle (drawn, so it never depends on a font having the glyph). */
@Composable
fun Disclosure(open: Boolean, color: Color = Dz.Navy, size: Dp = 10.dp) {
    Canvas(Modifier.size(size)) {
        val p = Path()
        if (open) { p.moveTo(0f, this.size.height * 0.2f); p.lineTo(this.size.width, this.size.height * 0.2f); p.lineTo(this.size.width / 2, this.size.height * 0.85f) }
        else { p.moveTo(this.size.width * 0.2f, 0f); p.lineTo(this.size.width * 0.85f, this.size.height / 2); p.lineTo(this.size.width * 0.2f, this.size.height) }
        p.close()
        drawPath(p, color)
    }
}

@Composable
fun StarIcon(filled: Boolean, size: Dp = 14.dp, color: Color = Dz.Gold) {
    Canvas(Modifier.size(size)) {
        val cx = this.size.width / 2; val cy = this.size.height / 2
        val r1 = this.size.minDimension / 2; val r2 = r1 * 0.45f
        val p = Path()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) r1 else r2
            val a = -PI / 2 + i * PI / 5
            val x = cx + (r * cos(a)).toFloat(); val y = cy + (r * sin(a)).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        p.close()
        if (filled) drawPath(p, color) else drawPath(p, color, style = Stroke(width = 1.4.dp.toPx()))
    }
}

/** Round enamel-pin style badge with initials. */
@Composable
fun BuddyBadge(name: String, size: Dp = 34.dp, pinned: Boolean = false, group: Boolean = false) {
    val initials = name.split(' ', ',', '&').filter { it.isNotBlank() && it.first().isLetterOrDigit() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "#" }
    Box(Modifier.size(size)) {
        Box(
            Modifier.size(size).clip(CircleShape).background(if (group) Dz.Burgundy else Dz.Navy).border(2.dp, Dz.Gold, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            // Fixed to the badge size (not the user's font scale) so two-letter monograms like "DP" keep
            // clear gold-ring padding at 1.5x; two letters are set a little smaller than one.
            val density = LocalDensity.current
            val px = size.value * (if (initials.length >= 2) 0.30f else 0.38f)
            BasicText(
                initials,
                style = Dz.title.copy(fontSize = with(density) { (px * density.density).toSp() }, color = Dz.Cream, letterSpacing = if (initials.length >= 2) (-0.3).sp else 0.sp),
                maxLines = 1, softWrap = false,
            )
        }
        if (pinned) {
            Box(Modifier.align(Alignment.BottomEnd).size(15.dp).clip(CircleShape).background(Dz.Paper).border(1.dp, Dz.Gold, CircleShape), contentAlignment = Alignment.Center) {
                StarIcon(true, 10.dp)
            }
        }
    }
}

/**
 * Goofy (the launcher's verified, fully opaque on-model art), standing on the floor line with a soft
 * warm contact shadow so he sits in the scene instead of looking pasted on.
 */
@Composable
fun StandingGoofy(height: Dp, modifier: Modifier = Modifier) {
    val w = height * (192f / 450f)
    Box(modifier.width(w + 10.dp).height(height + 4.dp), contentAlignment = Alignment.BottomCenter) {
        Canvas(Modifier.width(w + 8.dp).height(9.dp).align(Alignment.BottomCenter)) {
            drawOval(
                Brush.radialGradient(listOf(Color(0x55402A10), Color(0x00402A10)), center = Offset(size.width / 2, size.height / 2), radius = size.width / 2),
                topLeft = Offset.Zero, size = androidx.compose.ui.geometry.Size(size.width, size.height),
            )
        }
        Image(
            ImageBitmap.imageResource(R.drawable.disney_goofy), contentDescription = "Goofy",
            modifier = Modifier.padding(bottom = 3.dp).width(w).height(height),
            contentScale = ContentScale.Fit, filterQuality = FilterQuality.High,
        )
    }
}

/** Gold key-cap hints for the Titan's physical QWERTY keyboard. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeyHints(hints: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    FlowRow(
        modifier.fillMaxWidth().background(Dz.NavyDeep).padding(horizontal = 8.dp, vertical = if (LocalDensity.current.fontScale > 1.2f) 2.dp else 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        hints.forEach { (key, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clip(RoundedCornerShape(3.dp)).background(Dz.Gold).padding(horizontal = 4.dp, vertical = 0.dp)) {
                    BasicText(key, style = Dz.bodyBold.copy(fontSize = 10.sp, color = Dz.NavyDeep), maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(4.dp))
                BasicText(label, style = Dz.body.copy(fontSize = 11.sp, color = Dz.Cream), maxLines = 1, softWrap = false)
            }
        }
    }
}

/** A cream sheet over the dimmed screen, used for Add Buddy, Park Status and messages. */
@Composable
fun DzSheet(title: String, onClose: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Dz.Scrim).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(10.dp)
        Column(
            modifier
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .heightIn(max = maxHeight - 20.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(shape)
                .background(Dz.Cream)
                .border(2.dp, Dz.Gold, shape)
                .clickable(enabled = true, onClick = {}),
        ) {
            Row(Modifier.fillMaxWidth().background(Dz.Navy).heightIn(min = 40.dp).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(title, Modifier.weight(1f), style = Dz.title.copy(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(12.dp)) {
                        val s = 2.2.dp.toPx()
                        drawLine(Dz.Gold, Offset.Zero, Offset(size.width, size.height), s)
                        drawLine(Dz.Gold, Offset(size.width, 0f), Offset(0f, size.height), s)
                    }
                }
            }
            GoldRule(2.dp)
            content()
        }
    }
}

@Composable
fun DzCheck(checked: Boolean, label: String, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clickable(onClick = onToggle).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        val shape = RoundedCornerShape(4.dp)
        Box(Modifier.size(20.dp).clip(shape).background(if (checked) Dz.Navy else Dz.Paper).border(1.5.dp, Dz.Gold, shape), contentAlignment = Alignment.Center) {
            if (checked) Canvas(Modifier.size(12.dp)) {
                val p = Path().apply { moveTo(size.width * 0.08f, size.height * 0.55f); lineTo(size.width * 0.4f, size.height * 0.85f); lineTo(size.width * 0.95f, size.height * 0.15f) }
                drawPath(p, Dz.Cream, style = Stroke(width = 2.dp.toPx()))
            }
        }
        Spacer(Modifier.width(10.dp))
        BasicText(label, Modifier.weight(1f), style = Dz.body)
    }
}

@Composable
fun BoxScope.CenteredNote(text: String) {
    BasicText(text, Modifier.align(Alignment.Center).padding(24.dp), style = Dz.small.copy(textAlign = TextAlign.Center, fontWeight = FontWeight.Medium))
}

/**
 * Hides a list item that would otherwise be sliced by the bottom edge of a scroll area,
 * so rows never show as cut-off slivers. The list still scrolls normally.
 */
fun Modifier.snapBottomEdge(state: LazyListState): Modifier = this
    .layout { measurable, constraints ->
        val p = measurable.measure(constraints)
        val info = state.layoutInfo
        val end = info.viewportEndOffset
        val partial = info.visibleItemsInfo.any { it.offset < end && it.offset + it.size > end }
        val full = info.visibleItemsInfo.filter { it.offset >= info.viewportStartOffset && it.offset + it.size <= end }
        val cut = if (partial && full.isNotEmpty()) full.maxOf { it.offset + it.size } else p.height
        layout(p.width, p.height) {
            p.placeWithLayer(0, 0) {
                clip = cut < p.height
                shape = object : Shape {
                    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density) =
                        Outline.Rectangle(Rect(0f, 0f, size.width, cut.toFloat()))
                }
            }
        }
    }
