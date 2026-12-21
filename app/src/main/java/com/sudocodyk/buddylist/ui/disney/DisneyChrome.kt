package com.sudocodyk.buddylist.ui.disney

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import kotlin.math.roundToInt
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.R
import com.sudocodyk.buddylist.domain.Channel
import kotlin.math.abs

/**
 * The one Disney-signed element in Buddy List v2:
 * Top banner with the full-body painted Sorcerer Mickey (feet and all) and "Sidekick × Disney Edition" line.
 */
@Composable
fun DisneySorcererBanner(
    bermActive: Boolean,
    bermLabel: String?,
    onBermClick: () -> Unit,
) {
    // v2.0.2: full-bleed night sky. The 3:1 painting keeps its exact size and framing, and the banner grows
    // upward by the status-bar / camera-cutout inset; that strip continues the painting's top edge upward
    // (softly stretched sky), so there is no flat slab or hard cutoff under the status bar.
    val density = LocalDensity.current
    val topInsetPx = WindowInsets.safeDrawing.getTop(density)
    val sky = androidx.compose.ui.graphics.ImageBitmap.imageResource(R.drawable.disney_sorcerer_mickey)
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    val w = constraints.maxWidth
                    val h = (w / 3f).roundToInt() + topInsetPx
                    val p = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                    layout(w, h) { p.place(0, 0) }
                }
                .background(Dz.NavyDeep)
                .drawBehind {
                    if (topInsetPx > 0) {
                        drawImage(
                            image = sky,
                            srcOffset = androidx.compose.ui.unit.IntOffset(0, 0),
                            srcSize = androidx.compose.ui.unit.IntSize(sky.width, 3),
                            dstOffset = androidx.compose.ui.unit.IntOffset(0, 0),
                            dstSize = androidx.compose.ui.unit.IntSize(size.width.roundToInt(), topInsetPx + 1),
                            filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
                        )
                    }
                },
        ) {
            Image(
                painter = painterResource(R.drawable.disney_sorcerer_mickey),
                contentDescription = "Sorcerer Mickey",
                contentScale = ContentScale.Crop,
                alignment = Alignment.CenterEnd,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().aspectRatio(3f),
            )
            // Soft readability gradient only behind the left text column, never touching Mickey on the right
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to Color(0x990A1430),
                            0.46f to Color(0x440A1430),
                            0.62f to Color.Transparent,
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 16.dp, end = 175.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                BasicText(
                    text = "Buddy List",
                    style = Dz.title.copy(fontSize = 23.sp, color = Color.White),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    text = "Sidekick × Disney Edition",
                    style = Dz.small.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Dz.GoldSoft,
                        letterSpacing = 0.4.sp,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (bermActive) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xCC152852))
                            .border(1.dp, Dz.Gold, RoundedCornerShape(50))
                            .clickable(onClick = onBermClick)
                            .padding(horizontal = 9.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(Dz.Gold))
                        Spacer(Modifier.width(5.dp))
                        BasicText(
                            text = bermLabel?.takeIf { it.isNotBlank() } ?: "Behind the Berm",
                            style = Dz.tiny.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        // Subtle gold hairline separating the Disney banner from the AIM menu bar
        Box(Modifier.fillMaxWidth().height(1.5.dp).background(Dz.Gold))
    }
}

/**
 * Classic AIM blue menu bar: My AIM / People / Help.
 * Quietly present AIM accent — no beige chrome.
 */
@Composable
fun AimMenuBar(
    onMyAim: () -> Unit,
    onPeople: () -> Unit,
    onHelp: () -> Unit,
    rightText: String? = null,
    online: Boolean = false,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(listOf(Dz.AimBlue, Dz.AimBlueDeep))
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AimMenuItem("My AIM", onMyAim)
        Spacer(Modifier.width(6.dp))
        AimMenuItem("People", onPeople)
        Spacer(Modifier.width(6.dp))
        AimMenuItem("Help", onHelp)
        Spacer(Modifier.weight(1f))
        if (!rightText.isNullOrBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 4.dp)) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (online) Dz.OnlineGreen else Color(0x99FFFFFF))
                )
                Spacer(Modifier.width(5.dp))
                BasicText(
                    rightText,
                    style = Dz.tiny.copy(color = Color(0xE6FFFFFF), fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun AimMenuItem(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        BasicText(
            text = label,
            style = Dz.small.copy(color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
            maxLines = 1,
            softWrap = false,
        )
    }
}

private val AVATAR_COLORS = listOf(
    Color(0xFF007AFF),
    Color(0xFF5856D6),
    Color(0xFF2E9B4E),
    Color(0xFFFF9500),
    Color(0xFFAF52DE),
    Color(0xFF00A3A3),
    Color(0xFFE05A47),
    Color(0xFF3F51B5),
)

/** Round iMessage-style avatar with optional green online presence dot. */
@Composable
fun BuddyAvatar(
    name: String,
    online: Boolean,
    size: Dp = 40.dp,
    showDot: Boolean = true,
) {
    val initials = name.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { "?" }
    val bg = AVATAR_COLORS[abs(name.lowercase().hashCode()) % AVATAR_COLORS.size]

    Box(Modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = initials,
                style = Dz.bodyBold.copy(
                    color = Color.White,
                    fontSize = (size.value * 0.38f).sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 1,
                softWrap = false,
            )
        }
        if (showDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 1.dp, y = 1.dp)
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .padding(1.8.dp)
                    .clip(CircleShape)
                    .background(if (online) Dz.OnlineGreen else Dz.OfflineDot),
            )
        }
    }
}

/** Clean v2 top navigation bar for secondary screens (Settings, Berm Away, Add Buddy). */
@Composable
fun DzTitleBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    /** v2.0.2: full-screen pages draw the bar's blue up behind the status bar / cutout. Sheets leave this off. */
    extendBehindStatusBar: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(
                if (extendBehindStatusBar) Modifier
                    .background(Brush.verticalGradient(listOf(Dz.AimBlue, Dz.AimBlueDeep)))
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                else Modifier,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Dz.AimBlue, Dz.AimBlueDeep)))
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onBack)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    BasicText("← Back", style = Dz.small.copy(color = Color.White, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(6.dp))
            }
            Column(Modifier.weight(1f)) {
                BasicText(
                    title,
                    style = Dz.heading.copy(color = Color.White, fontSize = 16.5.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    BasicText(
                        subtitle,
                        style = Dz.tiny.copy(color = Color(0xD9FFFFFF)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Dz.Hairline))
    }
}

@Composable
fun ChannelPill(channel: Channel, selected: Boolean = true, onClick: (() -> Unit)? = null) {
    val color = Dz.channelColor(channel)
    val bg = if (selected) color.copy(alpha = 0.13f) else Color.Transparent
    val border = if (selected) color.copy(alpha = 0.45f) else Dz.Hairline
    val label = if (channel == Channel.IMESSAGE) "iMessage" else "SMS"
    val mod = Modifier
        .clip(RoundedCornerShape(50))
        .background(bg)
        .border(1.dp, border, RoundedCornerShape(50))
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 8.dp, vertical = 2.dp)
    Box(mod) {
        BasicText(
            label,
            style = Dz.tiny.copy(color = if (selected) color else Dz.Muted, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun DzButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(8.dp)
    val bg = when {
        !enabled -> Dz.SurfaceAlt
        primary -> Dz.IMessageBlue
        else -> Dz.Surface
    }
    val border = when {
        !enabled -> Dz.Hairline
        primary -> Dz.IMessageBlue
        else -> Dz.PaperEdge
    }
    val fg = when {
        !enabled -> Dz.Muted
        primary -> Color.White
        else -> Dz.Ink
    }
    Box(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .let { if (enabled) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = Dz.small.copy(color = fg, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun DzCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dz.Surface)
            .border(1.dp, Dz.Hairline, shape)
            .padding(12.dp),
        content = content,
    )
}

@Composable
fun DzField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Dz.SurfaceAlt)
            .border(1.dp, Dz.PaperEdge, shape)
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        if (value.isEmpty()) {
            BasicText(placeholder, style = Dz.body.copy(color = Dz.Muted))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = Dz.body,
            cursorBrush = SolidColor(Dz.IMessageBlue),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun DzCheck(label: String, checked: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(5.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .clip(shape)
                .background(if (checked) Dz.IMessageBlue else Dz.Surface)
                .border(1.5.dp, if (checked) Dz.IMessageBlue else Dz.PaperEdge, shape),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Canvas(Modifier.size(12.dp)) {
                val p = Path().apply {
                    moveTo(size.width * 0.08f, size.height * 0.55f)
                    lineTo(size.width * 0.4f, size.height * 0.85f)
                    lineTo(size.width * 0.95f, size.height * 0.15f)
                }
                drawPath(p, Color.White, style = Stroke(width = 2.dp.toPx()))
            }
        }
        Spacer(Modifier.width(10.dp))
        BasicText(label, Modifier.weight(1f), style = Dz.body)
    }
}

@Composable
fun BoxScope.CenteredNote(text: String) {
    BasicText(
        text,
        Modifier.align(Alignment.Center).padding(24.dp),
        style = Dz.small.copy(textAlign = TextAlign.Center, fontWeight = FontWeight.Medium),
    )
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
