package com.sudocodyk.buddylist.ui.chrome

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.sudocodyk.buddylist.ui.theme.ChromeStyle
import com.sudocodyk.buddylist.ui.theme.LocalWin
import com.sudocodyk.buddylist.ui.theme.WinPalette
import com.sudocodyk.buddylist.ui.theme.WinText
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

enum class BevelKind { RAISED, SUNKEN, THIN_SUNKEN, THIN_RAISED, ETCHED }

private fun DrawScope.px1(): Float = max(1f, (1.dp.toPx()).roundToInt().toFloat())

private fun DrawScope.edge(tl: Color, br: Color, inset: Float, px: Float) {
    val w = size.width
    val h = size.height
    drawRect(tl, Offset(inset, inset), Size(w - 2 * inset, px))
    drawRect(tl, Offset(inset, inset), Size(px, h - 2 * inset))
    drawRect(br, Offset(inset, h - inset - px), Size(w - 2 * inset, px))
    drawRect(br, Offset(w - inset - px, inset), Size(px, h - 2 * inset))
}

/** Windows 2000 style 3D edges (or the flatter Luna / Sidekick equivalents). */
fun Modifier.bevel(kind: BevelKind, p: WinPalette): Modifier = drawBehind {
    val px = px1()
    when (p.style) {
        ChromeStyle.CLASSIC -> when (kind) {
            BevelKind.RAISED -> { edge(p.highlight, p.darkShadow, 0f, px); edge(p.light, p.shadow, px, px) }
            BevelKind.SUNKEN -> { edge(p.shadow, p.highlight, 0f, px); edge(p.darkShadow, p.light, px, px) }
            BevelKind.THIN_SUNKEN -> edge(p.shadow, p.highlight, 0f, px)
            BevelKind.THIN_RAISED -> edge(p.highlight, p.shadow, 0f, px)
            BevelKind.ETCHED -> { edge(p.shadow, p.highlight, 0f, px); edge(p.highlight, p.shadow, px, px) }
        }
        ChromeStyle.LUNA -> when (kind) {
            BevelKind.SUNKEN -> edge(Color(0xFF7F9DB9), Color(0xFF7F9DB9), 0f, px)
            BevelKind.THIN_SUNKEN -> edge(p.shadow, p.highlight, 0f, px)
            BevelKind.ETCHED -> edge(Color(0xFFD0D0BF), Color(0xFFD0D0BF), 0f, px)
            else -> edge(p.highlight, p.shadow, 0f, px)
        }
        ChromeStyle.SIDEKICK -> when (kind) {
            BevelKind.SUNKEN -> { edge(p.darkShadow, p.darkShadow, 0f, px); edge(p.shadow.copy(alpha = 0.5f), Color.Transparent, px, px) }
            BevelKind.THIN_SUNKEN -> edge(p.shadow, p.shadow, 0f, px)
            BevelKind.ETCHED -> edge(p.shadow, p.shadow, 0f, px)
            else -> { edge(p.highlight, p.darkShadow, 0f, px) }
        }
    }
}

@Composable
fun WinLabel(text: String, modifier: Modifier = Modifier, style: TextStyle = WinText.ui, color: Color = Color.Unspecified, maxLines: Int = Int.MAX_VALUE) {
    BasicText(text, modifier, style = if (color != Color.Unspecified) style.copy(color = color) else style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/** Text with the first letter underlined, like a Windows accelerator ("&File"). */
@Composable
fun AccelLabel(text: String, modifier: Modifier = Modifier, style: TextStyle = WinText.ui, color: Color = Color.Black) {
    val a = buildAnnotatedString {
        if (text.isNotEmpty()) {
            withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append(text.first()) }
            append(text.drop(1))
        }
    }
    BasicText(a, modifier, style = style.copy(color = color), maxLines = 1)
}

// ---- caption buttons & title bar ---------------------------------------------------------------

enum class Caption { MINIMIZE, MAXIMIZE, CLOSE, HELP }

@Composable
private fun CaptionButton(kind: Caption, onClick: () -> Unit) {
    val p = LocalWin.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val base = Modifier.clickable(src, indication = null, onClick = onClick)
    when (p.style) {
        ChromeStyle.CLASSIC -> Box(
            base.padding(start = 2.dp).size(width = 22.dp, height = 20.dp).background(p.face)
                .bevel(if (pressed) BevelKind.SUNKEN else BevelKind.RAISED, p),
            contentAlignment = Alignment.Center,
        ) { CaptionGlyph(kind, Color.Black, Modifier.size(10.dp).offset(if (pressed) 1.dp else 0.dp, if (pressed) 1.dp else 0.dp)) }
        ChromeStyle.LUNA -> {
            val bg = if (kind == Caption.CLOSE) listOf(Color(0xFFE88A6E), Color(0xFFC6401D)) else listOf(Color(0xFF6E9DF7), Color(0xFF1F5CD8))
            Box(
                base.padding(start = 3.dp).size(23.dp).clip(RoundedCornerShape(4.dp))
                    .background(Brush.verticalGradient(if (pressed) bg.reversed() else bg))
                    .border(1.dp, Color.White, RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center,
            ) { CaptionGlyph(kind, Color.White, Modifier.size(10.dp)) }
        }
        ChromeStyle.SIDEKICK -> Box(
            base.padding(start = 4.dp).size(22.dp).clip(RoundedCornerShape(4.dp))
                .background(if (pressed) p.accent else Color.Transparent)
                .border(1.5.dp, Color.White, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center,
        ) { CaptionGlyph(kind, Color.White, Modifier.size(9.dp)) }
    }
}

@Composable
fun CaptionGlyph(kind: Caption, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val t = max(2f, s / 5f)
        when (kind) {
            Caption.MINIMIZE -> drawRect(color, Offset(s * 0.1f, s - t), Size(s * 0.6f, t))
            Caption.MAXIMIZE -> {
                drawRect(color, Offset(0f, 0f), Size(s, t * 1.2f))
                drawRect(color, Offset(0f, 0f), Size(s, s), style = Stroke(t / 2))
            }
            Caption.CLOSE -> {
                drawLine(color, Offset(0f, 0f), Offset(s, s), strokeWidth = t)
                drawLine(color, Offset(s, 0f), Offset(0f, s), strokeWidth = t)
            }
            Caption.HELP -> drawCircle(color, s / 2, style = Stroke(t / 2))
        }
    }
}

@Composable
fun TitleBar(
    title: String,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    active: Boolean = true,
    onMinimize: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
) {
    val p = LocalWin.current
    val bg: Modifier = when (p.style) {
        ChromeStyle.CLASSIC -> Modifier.background(
            Brush.horizontalGradient(if (active) listOf(p.titleStart, p.titleEnd) else listOf(Color(0xFF808080), Color(0xFFC0C0C0)))
        )
        ChromeStyle.LUNA -> Modifier.background(
            Brush.verticalGradient(
                listOf(Color(0xFF3D95FF), Color(0xFF0A5FE8), Color(0xFF0058EE), Color(0xFF0C61E6), Color(0xFF0043C8)),
            )
        )
        ChromeStyle.SIDEKICK -> Modifier.background(p.titleStart).drawBehind {
            val px2 = max(2f, (2.dp.toPx()).roundToInt().toFloat())
            drawRect(Color.White, Offset(0f, size.height - px2), Size(size.width, px2))
        }
    }
    val h = when (p.style) { ChromeStyle.CLASSIC -> 28.dp; ChromeStyle.LUNA -> 32.dp; ChromeStyle.SIDEKICK -> 32.dp }
    Row(
        modifier.fillMaxWidth().height(h).then(bg).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) { icon() }
            Spacer(Modifier.width(5.dp))
        }
        BasicText(
            title,
            Modifier.weight(1f),
            style = WinText.title.copy(
                color = p.titleText,
                fontSize = if (p.style == ChromeStyle.LUNA) 14.sp else 13.sp,
                shadow = if (p.style == ChromeStyle.LUNA) androidx.compose.ui.graphics.Shadow(Color(0xFF0A1E70), Offset(1.5f, 1.5f), 1f) else null,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (onMinimize != null) CaptionButton(Caption.MINIMIZE, onMinimize)
        if (onClose != null) CaptionButton(Caption.CLOSE, onClose)
    }
}

/** A top-level window: frame + title bar + face-coloured client area. */
@Composable
fun WinWindow(
    title: String,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    onMinimize: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    fitContent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalWin.current
    val fill = !fitContent
    when (p.style) {
        ChromeStyle.CLASSIC -> Column(modifier.background(p.face).bevel(BevelKind.RAISED, p).padding(3.dp)) {
            TitleBar(title, icon = icon, onMinimize = onMinimize, onClose = onClose)
            Column(Modifier.fillMaxWidth().weight(1f, fill = fill).padding(top = 2.dp), content = content)
        }
        ChromeStyle.LUNA -> {
            val shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)
            Column(modifier.clip(shape).background(Color(0xFF0831D9)).padding(start = 3.dp, end = 3.dp, bottom = 3.dp)) {
                TitleBar(title, icon = icon, onMinimize = onMinimize, onClose = onClose)
                Column(Modifier.fillMaxWidth().weight(1f, fill = fill).background(p.face).padding(top = 2.dp), content = content)
            }
        }
        ChromeStyle.SIDEKICK -> {
            val shape = RoundedCornerShape(8.dp)
            Column(
                modifier.clip(shape).background(p.face).border(2.dp, p.frame, shape),
            ) {
                TitleBar(title, icon = icon, onMinimize = onMinimize, onClose = onClose)
                Column(Modifier.fillMaxWidth().weight(1f, fill = fill).padding(start = 2.dp, end = 2.dp, bottom = 2.dp, top = 2.dp), content = content)
            }
        }
    }
}

// ---- buttons ----------------------------------------------------------------------------------

@Composable
fun WinButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isDefault: Boolean = false,
    minWidth: Dp = 76.dp,
    leading: (@Composable () -> Unit)? = null,
) {
    val p = LocalWin.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val focused by src.collectIsFocusedAsState()
    val shape = when (p.style) { ChromeStyle.CLASSIC -> RoundedCornerShape(0.dp); ChromeStyle.LUNA -> RoundedCornerShape(3.dp); ChromeStyle.SIDEKICK -> RoundedCornerShape(6.dp) }
    val bgMod = when (p.style) {
        ChromeStyle.CLASSIC -> Modifier.background(p.face).then(
            if (isDefault) Modifier.border(1.dp, Color.Black) else Modifier
        ).padding(if (isDefault) 1.dp else 0.dp).bevel(if (pressed) BevelKind.SUNKEN else BevelKind.RAISED, p)
        ChromeStyle.LUNA -> Modifier.clip(shape)
            .background(Brush.verticalGradient(if (pressed) listOf(Color(0xFFE5E4DD), Color(0xFFF7F7F4)) else listOf(Color.White, Color(0xFFECEBE6), Color(0xFFD6D0C5))))
            .border(1.dp, if (isDefault || focused) Color(0xFF3C7FB1) else Color(0xFF003C74), shape)
        ChromeStyle.SIDEKICK -> Modifier.clip(shape)
            .background(if (pressed) p.accent else Color.White)
            .border(if (isDefault) 2.dp else 1.5.dp, p.frame, shape)
    }
    val textColor = when {
        !enabled -> p.disabledText
        p.style == ChromeStyle.SIDEKICK && pressed -> Color.White
        p.style == ChromeStyle.SIDEKICK -> p.accent
        else -> Color.Black
    }
    Box(
        modifier
            .widthIn(min = minWidth)
            .heightIn(min = 34.dp)
            .then(bgMod)
            .clickable(src, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.offset(if (pressed && p.style == ChromeStyle.CLASSIC) 1.dp else 0.dp, if (pressed && p.style == ChromeStyle.CLASSIC) 1.dp else 0.dp)
                .then(if (focused && p.style == ChromeStyle.CLASSIC) Modifier.dottedFocus() else Modifier),
        ) {
            if (leading != null) { leading(); Spacer(Modifier.width(5.dp)) }
            BasicText(text, style = WinText.ui.copy(color = textColor, fontWeight = if (p.style == ChromeStyle.SIDEKICK) FontWeight.Bold else FontWeight.Normal), maxLines = 1)
        }
    }
}

fun Modifier.dottedFocus(): Modifier = drawBehind {
    drawRect(
        Color.Black, topLeft = Offset(-3f, -2f), size = Size(size.width + 6f, size.height + 4f),
        style = Stroke(1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 2f))),
    )
}

/** Flat toolbar button that pops out when pressed (icon above a small label). */
@Composable
fun ToolbarButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    icon: @Composable () -> Unit,
) {
    val p = LocalWin.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val focused by src.collectIsFocusedAsState()
    val edge = when {
        pressed || active -> Modifier.bevel(BevelKind.THIN_SUNKEN, p)
        focused -> Modifier.bevel(BevelKind.THIN_RAISED, p)
        else -> Modifier
    }
    Column(
        modifier
            .then(edge)
            .clickable(src, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { icon() }
        BasicText(label, style = WinText.small.copy(color = if (enabled) Color.Black else p.disabledText), maxLines = 1)
    }
}

/** Small square formatting-toolbar button. */
@Composable
fun MiniToolButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    toggled: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val p = LocalWin.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Box(
        modifier
            .size(width = 30.dp, height = 34.dp)
            .padding(1.dp)
            .then(
                when {
                    pressed || toggled -> Modifier.background(if (toggled) p.light else p.face).bevel(BevelKind.THIN_SUNKEN, p)
                    else -> Modifier
                }
            )
            .clickable(src, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

// ---- inputs -----------------------------------------------------------------------------------

@Composable
fun WinCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = LocalWin.current
    Row(
        modifier.heightIn(min = 34.dp).clickable(enabled = enabled, indication = null, interactionSource = remember { MutableInteractionSource() }) { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(16.dp).background(if (enabled) Color.White else p.face).then(
                if (p.style == ChromeStyle.CLASSIC) Modifier.bevel(BevelKind.SUNKEN, p) else Modifier.border(1.dp, if (p.style == ChromeStyle.LUNA) Color(0xFF1C5180) else p.frame, RoundedCornerShape(2.dp))
            ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Canvas(Modifier.size(10.dp)) {
                val path = Path().apply {
                    moveTo(size.width * 0.05f, size.height * 0.5f)
                    lineTo(size.width * 0.38f, size.height * 0.82f)
                    lineTo(size.width * 0.95f, size.height * 0.15f)
                }
                drawPath(path, if (p.style == ChromeStyle.LUNA) Color(0xFF21A121) else Color.Black, style = Stroke(size.width * 0.2f))
            }
        }
        Spacer(Modifier.width(6.dp))
        BasicText(label, style = WinText.ui.copy(color = if (enabled) Color.Black else p.disabledText))
    }
}

@Composable
fun WinRadio(selected: Boolean, onClick: () -> Unit, label: String, modifier: Modifier = Modifier) {
    val p = LocalWin.current
    Row(
        modifier.heightIn(min = 34.dp).clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(16.dp)) {
            val r = size.minDimension / 2
            drawCircle(Color.White, r)
            if (p.style == ChromeStyle.CLASSIC) {
                drawArc(p.shadow, 135f, 180f, false, style = Stroke(2f))
                drawArc(p.highlight, -45f, 180f, false, style = Stroke(2f))
                drawArc(p.darkShadow, 135f, 180f, false, topLeft = Offset(2f, 2f), size = Size(size.width - 4f, size.height - 4f), style = Stroke(1.5f))
            } else {
                drawCircle(if (p.style == ChromeStyle.LUNA) Color(0xFF1C5180) else p.frame, r - 1f, style = Stroke(2f))
            }
            if (selected) drawCircle(if (p.style == ChromeStyle.LUNA) Color(0xFF21A121) else Color.Black, r * 0.36f)
        }
        Spacer(Modifier.width(6.dp))
        BasicText(label, style = WinText.ui)
    }
}

@Composable
fun WinTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    password: Boolean = false,
    placeholder: String? = null,
    textStyle: TextStyle = WinText.ui.copy(fontSize = 15.sp),
    background: Color = Color.White,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    enabled: Boolean = true,
) {
    val p = LocalWin.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.background(if (enabled) background else p.face).bevel(BevelKind.SUNKEN, p).padding(horizontal = 6.dp, vertical = 7.dp),
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        enabled = enabled,
        textStyle = textStyle,
        cursorBrush = SolidColor(Color.Black),
        visualTransformation = if (password) PasswordVisualTransformation('*') else VisualTransformation.None,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        decorationBox = { inner ->
            Box {
                if (value.isEmpty() && placeholder != null) BasicText(placeholder, style = textStyle.copy(color = p.disabledText), maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            }
        },
    )
}

/** Etched group box with a caption that interrupts the top edge. */
@Composable
fun WinGroupBox(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalWin.current
    Box(modifier.padding(top = 8.dp)) {
        Column(Modifier.fillMaxWidth().bevel(BevelKind.ETCHED, p).padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 8.dp), content = content)
        BasicText(
            title,
            Modifier.offset(x = 8.dp, y = (-8).dp).background(p.face).padding(horizontal = 3.dp),
            style = WinText.ui.copy(color = if (p.style == ChromeStyle.LUNA) Color(0xFF0046D5) else if (p.style == ChromeStyle.SIDEKICK) p.darkShadow else Color.Black,
                fontWeight = if (p.style == ChromeStyle.SIDEKICK) FontWeight.Bold else FontWeight.Normal),
        )
    }
}

/** Status bar along the bottom of a window: sunken panes. */
@Composable
fun WinStatusBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val p = LocalWin.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 22.dp).padding(2.dp).bevel(BevelKind.THIN_SUNKEN, p).padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

// ---- menus --------------------------------------------------------------------------------------

data class WinMenuItem(val label: String, val enabled: Boolean = true, val checked: Boolean = false, val separatorBefore: Boolean = false, val onClick: () -> Unit)
data class WinMenu(val label: String, val items: List<WinMenuItem>)

@Composable
fun WinMenuBar(menus: List<WinMenu>, modifier: Modifier = Modifier) {
    val p = LocalWin.current
    var open by remember { mutableStateOf<Int?>(null) }
    Row(modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        menus.forEachIndexed { i, m ->
            Box {
                val sel = open == i
                AccelLabel(
                    m.label,
                    Modifier
                        .then(if (sel) Modifier.background(p.selection) else Modifier)
                        .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { open = if (sel) null else i }
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    color = if (sel) p.selectionText else Color.Black,
                )
                if (sel) WinPopupMenu(m.items, onDismiss = { open = null })
            }
        }
    }
}

@Composable
fun WinPopupMenu(items: List<WinMenuItem>, onDismiss: () -> Unit, offset: androidx.compose.ui.unit.IntOffset = androidx.compose.ui.unit.IntOffset(0, 70)) {
    val p = LocalWin.current
    Popup(onDismissRequest = onDismiss, offset = offset, properties = PopupProperties(focusable = true)) {
        Column(
            Modifier.widthIn(min = 200.dp, max = 300.dp)
                .then(if (p.style == ChromeStyle.CLASSIC) Modifier else Modifier.shadow(4.dp))
                .background(if (p.style == ChromeStyle.LUNA) Color.White else p.face)
                .then(if (p.style == ChromeStyle.CLASSIC) Modifier.bevel(BevelKind.RAISED, p) else Modifier.border(1.dp, p.shadow))
                .padding(3.dp)
        ) {
            items.forEach { item ->
                if (item.separatorBefore) Box(Modifier.fillMaxWidth().padding(vertical = 3.dp, horizontal = 2.dp).height(2.dp).bevel(BevelKind.THIN_SUNKEN, p))
                val src = remember { MutableInteractionSource() }
                val pressed by src.collectIsPressedAsState()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 38.dp)
                        .background(if (pressed && item.enabled) p.selection else Color.Transparent)
                        .clickable(src, indication = null, enabled = item.enabled) { onDismiss(); item.onClick() }
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(18.dp)) { if (item.checked) BasicText("✓", style = WinText.uiBold.copy(color = if (pressed) p.selectionText else Color.Black)) }
                    BasicText(item.label, style = WinText.ui.copy(color = when { !item.enabled -> p.disabledText; pressed -> p.selectionText; else -> Color.Black }))
                }
            }
        }
    }
}

// ---- tabs ---------------------------------------------------------------------------------------

data class WinTab(val key: String, val label: String, val attention: Boolean = false)

@Composable
fun WinTabs(tabs: List<WinTab>, selected: String?, onSelect: (String) -> Unit, modifier: Modifier = Modifier, onClose: ((String) -> Unit)? = null) {
    val p = LocalWin.current
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.Bottom) {
        tabs.forEach { t ->
            val sel = t.key == selected
            Row(
                Modifier
                    .weight(1f, fill = false)
                    .padding(end = 1.dp)
                    .then(if (sel) Modifier.offset(y = 1.dp) else Modifier.padding(top = 3.dp))
                    .background(if (sel) p.face else p.face.copy(alpha = 0.9f))
                    .then(
                        when (p.style) {
                            ChromeStyle.CLASSIC -> Modifier.drawBehind {
                                val px = px1()
                                drawRect(p.highlight, Offset(0f, 0f), Size(size.width - px, px))
                                drawRect(p.highlight, Offset(0f, 0f), Size(px, size.height))
                                drawRect(p.darkShadow, Offset(size.width - px, px), Size(px, size.height))
                                drawRect(p.shadow, Offset(size.width - 2 * px, px), Size(px, size.height))
                            }
                            ChromeStyle.LUNA -> Modifier.drawBehind {
                                drawRect(Color(0xFF919B9C), style = Stroke(1f))
                                if (sel) drawRect(Color(0xFFFFC83C), Offset(0f, 0f), Size(size.width, 3.dp.toPx()))
                            }
                            ChromeStyle.SIDEKICK -> Modifier.clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                .background(if (sel) p.face else p.shadow.copy(alpha = 0.35f))
                        }
                    )
                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onSelect(t.key) }
                    .padding(start = 8.dp, end = if (onClose != null) 2.dp else 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    t.label,
                    Modifier.weight(1f, fill = false),
                    style = WinText.ui.copy(
                        color = if (t.attention && !sel) Color(0xFFCC0000) else Color.Black,
                        fontWeight = if (sel || t.attention) FontWeight.Bold else FontWeight.Normal,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onClose != null) {
                    Box(
                        Modifier.size(24.dp).clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { onClose(t.key) },
                        contentAlignment = Alignment.Center,
                    ) { CaptionGlyph(Caption.CLOSE, Color(0xFF404040), Modifier.size(7.dp)) }
                }
            }
        }
    }
}

// ---- scrollbar ----------------------------------------------------------------------------------

@Composable
fun WinScrollbar(state: LazyListState, modifier: Modifier = Modifier, reverse: Boolean = false) {
    val p = LocalWin.current
    val scope = rememberCoroutineScope()
    val info = state.layoutInfo
    val total = info.totalItemsCount
    val visible = info.visibleItemsInfo.size.coerceAtLeast(1)
    val canScroll = total > visible || state.canScrollForward || state.canScrollBackward
    var trackPx by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val arrow = 18.dp
    Column(modifier.width(18.dp).fillMaxHeight().then(if (p.style == ChromeStyle.CLASSIC) Modifier.drawBehind {
        val sq = 2.dp.toPx()
        drawRect(Color(0xFFD4D0C8))
        var yy = 0f; var row = 0
        while (yy < size.height) { var xx = if (row % 2 == 0) 0f else sq; while (xx < size.width) { drawRect(Color.White, Offset(xx, yy), Size(sq, sq)); xx += 2 * sq }; yy += sq; row++ }
    } else Modifier.background(p.light))) {
        ScrollArrow(up = true, enabled = canScroll) { scope.launch { val d = if (reverse) 1 else -1; state.animateScrollToItem((state.firstVisibleItemIndex + d).coerceIn(0, (total - 1).coerceAtLeast(0))) } }
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .onSizeChanged { trackPx = it.height }
                .pointerInput(total, visible) {
                    detectTapGestures { pos ->
                        if (trackPx > 0 && total > 0) {
                            val f = if (reverse) 1f - pos.y / trackPx else pos.y / trackPx
                            val target = (f * (total - visible + 1)).toInt().coerceIn(0, (total - 1).coerceAtLeast(0))
                            scope.launch { state.scrollToItem(target) }
                        }
                    }
                }
        ) {
            if (canScroll && total > 0 && trackPx > 0) {
                val frac = (visible.toFloat() / total).coerceIn(0.08f, 1f)
                val thumbPx = (trackPx * frac).coerceAtLeast(with(density) { 20.dp.toPx() })
                val maxFirst = (total - visible).coerceAtLeast(1)
                val raw = (state.firstVisibleItemIndex.toFloat() / maxFirst).coerceIn(0f, 1f)
                val pos = if (reverse) 1f - raw else raw
                val top = (trackPx - thumbPx) * pos
                Box(
                    Modifier.fillMaxWidth()
                        .offset(y = with(density) { top.toDp() })
                        .height(with(density) { thumbPx.toDp() })
                        .then(
                            when (p.style) {
                                ChromeStyle.CLASSIC -> Modifier.background(p.face).bevel(BevelKind.RAISED, p)
                                ChromeStyle.LUNA -> Modifier.clip(RoundedCornerShape(3.dp)).background(Brush.horizontalGradient(listOf(Color(0xFFC9D8FC), Color(0xFFB4C8F6)))).border(1.dp, Color.White, RoundedCornerShape(3.dp))
                                ChromeStyle.SIDEKICK -> Modifier.padding(horizontal = 2.dp).clip(RoundedCornerShape(3.dp)).background(p.frame)
                            }
                        )
                )
            }
        }
        ScrollArrow(up = false, enabled = canScroll) { scope.launch { val d = if (reverse) -1 else 1; state.animateScrollToItem((state.firstVisibleItemIndex + d).coerceIn(0, (total - 1).coerceAtLeast(0))) } }
    }
}

@Composable
private fun ScrollArrow(up: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val p = LocalWin.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Box(
        Modifier.size(18.dp)
            .then(
                when (p.style) {
                    ChromeStyle.CLASSIC -> Modifier.background(p.face).bevel(if (pressed) BevelKind.THIN_SUNKEN else BevelKind.RAISED, p)
                    ChromeStyle.LUNA -> Modifier.clip(RoundedCornerShape(3.dp)).background(Color(0xFFC1D3FB)).border(1.dp, Color.White, RoundedCornerShape(3.dp))
                    ChromeStyle.SIDEKICK -> Modifier.background(p.light)
                }
            )
            .clickable(src, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(8.dp, 5.dp)) {
            val path = Path().apply {
                if (up) { moveTo(size.width / 2, 0f); lineTo(size.width, size.height); lineTo(0f, size.height) }
                else { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2, size.height) }
                close()
            }
            drawPath(path, if (enabled) (if (p.style == ChromeStyle.LUNA) Color(0xFF4D6185) else if (p.style == ChromeStyle.SIDEKICK) p.frame else Color.Black) else p.disabledText)
        }
    }
}

/** Expand/collapse triangle used by buddy groups. */
@Composable
fun Disclosure(expanded: Boolean, color: Color = Color.Black, modifier: Modifier = Modifier) {
    Canvas(modifier.size(10.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            if (expanded) { moveTo(0f, h * 0.2f); lineTo(w, h * 0.2f); lineTo(w / 2, h * 0.85f) }
            else { moveTo(w * 0.2f, 0f); lineTo(w * 0.85f, h / 2); lineTo(w * 0.2f, h) }
            close()
        }
        drawPath(path, color)
    }
}

// ---- dialogs -------------------------------------------------------------------------------------

enum class DialogIcon { ERROR, INFO, QUESTION, NONE }

@Composable
fun DialogGlyph(kind: DialogIcon, modifier: Modifier = Modifier.size(34.dp)) {
    if (kind == DialogIcon.NONE) return
    Canvas(modifier) {
        val r = size.minDimension / 2
        val c = Offset(size.width / 2, size.height / 2)
        val fill = if (kind == DialogIcon.ERROR) Color(0xFFE01010) else Color(0xFF1C5BD6)
        drawCircle(Color(0x55000000), r * 0.95f, c + Offset(2f, 2f))
        drawCircle(fill, r * 0.95f, c)
        drawCircle(Color.White.copy(alpha = 0.35f), r * 0.55f, c + Offset(-r * 0.25f, -r * 0.3f))
        drawCircle(Color.White, r * 0.95f, c, style = Stroke(r * 0.08f))
        when (kind) {
            DialogIcon.ERROR -> {
                val d = r * 0.42f
                drawLine(Color.White, c + Offset(-d, -d), c + Offset(d, d), strokeWidth = r * 0.22f)
                drawLine(Color.White, c + Offset(d, -d), c + Offset(-d, d), strokeWidth = r * 0.22f)
            }
            DialogIcon.INFO -> {
                drawCircle(Color.White, r * 0.13f, c + Offset(0f, -r * 0.45f))
                drawRoundRect(Color.White, c + Offset(-r * 0.11f, -r * 0.2f), Size(r * 0.22f, r * 0.75f), CornerRadius(r * 0.05f))
            }
            DialogIcon.QUESTION -> {
                val path = Path().apply {
                    moveTo(c.x - r * 0.32f, c.y - r * 0.25f)
                    cubicTo(c.x - r * 0.32f, c.y - r * 0.7f, c.x + r * 0.38f, c.y - r * 0.7f, c.x + r * 0.32f, c.y - r * 0.28f)
                    cubicTo(c.x + r * 0.28f, c.y, c.x, c.y - r * 0.05f, c.x, c.y + r * 0.2f)
                }
                drawPath(path, Color.White, style = Stroke(r * 0.18f))
                drawCircle(Color.White, r * 0.11f, c + Offset(0f, r * 0.48f))
            }
            DialogIcon.NONE -> {}
        }
    }
}

/** Modal overlay window centred over the app (drawn in-tree so it also renders in screenshots). */
@Composable
fun WinModal(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 360.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(Color(0x40000000))
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { /* swallow */ },
        contentAlignment = Alignment.Center,
    ) {
        WinWindow(
            title = title,
            modifier = modifier.padding(12.dp).widthIn(max = maxWidth).fillMaxWidth().shadow(8.dp),
            onClose = onDismiss,
        ) {
            Column(Modifier.fillMaxWidth().padding(10.dp), content = content)
        }
    }
}

@Composable
fun WinMessageBox(
    title: String,
    message: String,
    icon: DialogIcon,
    buttons: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit,
) {
    WinModal(title, onDismiss) {
        Row(verticalAlignment = Alignment.Top) {
            DialogGlyph(icon)
            Spacer(Modifier.width(12.dp))
            BasicText(message, Modifier.weight(1f).padding(top = 4.dp), style = WinText.ui.copy(fontSize = 14.sp, lineHeight = 19.sp))
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            val list = buttons.ifEmpty { listOf("OK" to onDismiss) }
            list.forEachIndexed { i, (label, action) ->
                if (i > 0) Spacer(Modifier.width(8.dp))
                WinButton(label, action, isDefault = i == 0)
            }
        }
    }
}

@Composable
fun SunkenWell(modifier: Modifier = Modifier, background: Color = Color.White, content: @Composable BoxScope.() -> Unit) {
    val p = LocalWin.current
    Box(modifier.background(background).bevel(BevelKind.SUNKEN, p).padding(2.dp), content = content)
}

val NoPadding = PaddingValues(0.dp)

@Suppress("unused")
private fun Modifier.minTouch(): Modifier = defaultMinSize(minHeight = 40.dp).focusable()
