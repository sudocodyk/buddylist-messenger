package com.sudocodyk.buddylist.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.sudocodyk.buddylist.data.Attachment
import com.sudocodyk.buddylist.data.Message
import com.sudocodyk.buddylist.domain.Emoticons
import com.sudocodyk.buddylist.domain.FontFace
import com.sudocodyk.buddylist.domain.Smiley
import com.sudocodyk.buddylist.domain.TextPiece
import com.sudocodyk.buddylist.domain.TextStyleSpec
import com.sudocodyk.buddylist.domain.Transcript
import com.sudocodyk.buddylist.domain.TranscriptLine
import com.sudocodyk.buddylist.ui.art.AppMark
import com.sudocodyk.buddylist.ui.art.InfoIcon
import com.sudocodyk.buddylist.ui.art.PencilIcon
import com.sudocodyk.buddylist.ui.art.PictureIcon
import com.sudocodyk.buddylist.ui.art.SmileyIcon
import com.sudocodyk.buddylist.ui.chrome.BevelKind
import com.sudocodyk.buddylist.ui.chrome.MiniToolButton
import com.sudocodyk.buddylist.ui.chrome.SunkenWell
import com.sudocodyk.buddylist.ui.chrome.WinButton
import com.sudocodyk.buddylist.ui.chrome.WinCheckbox
import com.sudocodyk.buddylist.ui.chrome.WinMenuItem
import com.sudocodyk.buddylist.ui.chrome.WinPopupMenu
import com.sudocodyk.buddylist.ui.chrome.WinScrollbar
import com.sudocodyk.buddylist.ui.chrome.WinStatusBar
import com.sudocodyk.buddylist.ui.chrome.WinTab
import com.sudocodyk.buddylist.ui.chrome.WinTabs
import com.sudocodyk.buddylist.ui.chrome.WinWindow
import com.sudocodyk.buddylist.ui.chrome.bevel
import com.sudocodyk.buddylist.ui.theme.AimFonts
import com.sudocodyk.buddylist.ui.theme.LocalWin
import com.sudocodyk.buddylist.ui.theme.WinText
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

data class ImWindowModel(
    val chatGuid: String,
    val buddyName: String,
    val isGroup: Boolean,
    val lines: List<TranscriptLine>,
    val typing: Boolean,
    val lastReceived: Long?,
    val hasMore: Boolean,
    val loading: Boolean,
    val tabs: List<WinTab>,
    val awayNotice: String?,
)

data class ImActions(
    val onSend: (String) -> Unit = {},
    val onDraft: (String) -> Unit = {},
    val onClose: () -> Unit = {},
    val onMinimize: () -> Unit = {},
    val onSelectTab: (String) -> Unit = {},
    val onCloseTab: (String) -> Unit = {},
    val onCycle: (Int) -> Unit = {},
    val onLoadOlder: () -> Unit = {},
    val onInfo: () -> Unit = {},
    val onAttachment: (Attachment) -> Unit = {},
    val onRetry: (Message) -> Unit = {},
    val onPickImage: () -> Unit = {},
    val onTextStyle: ((TextStyleSpec) -> TextStyleSpec) -> Unit = {},
    val onToggleTimestamps: () -> Unit = {},
)

private val GROUP_COLORS = listOf(Color(0xFF0000FF), Color(0xFF8000A0), Color(0xFF007070), Color(0xFF006400), Color(0xFF8B4513), Color(0xFFB8006B))

/** The 16-colour VGA palette plus a few AIM-era favourites. */
val CLASSIC_COLORS = listOf(
    0xFF000000, 0xFF808080, 0xFF800000, 0xFF808000, 0xFF008000, 0xFF008080, 0xFF000080, 0xFF800080,
    0xFFFFFFFF, 0xFFC0C0C0, 0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF,
    0xFFFF8000, 0xFFFFC0CB, 0xFF9966FF, 0xFF66CCFF, 0xFFCCFFCC, 0xFFFFFFCC, 0xFF663300, 0xFF336699,
)

fun TextStyleSpec.toTextStyle(): TextStyle = TextStyle(
    fontFamily = AimFonts.of(face),
    fontSize = sizeSp.sp,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
    textDecoration = if (underline) TextDecoration.Underline else null,
    color = Color(color),
)

private val URL_RE = Regex("""(https?://[^\s<>"]+|www\.[^\s<>"]+)""", RegexOption.IGNORE_CASE)

/** Appends message text with smileys as inline drawings and URLs as links. */
fun AnnotatedString.Builder.appendRich(text: String, style: SpanStyle, linkColor: Color, faces: MutableSet<Smiley>) {
    for (piece in Emoticons.parse(text)) {
        when (piece) {
            is TextPiece.Face -> { faces += piece.smiley; appendInlineContent("smiley:" + piece.smiley.name, piece.code) }
            is TextPiece.Plain -> {
                var last = 0
                for (m in URL_RE.findAll(piece.text)) {
                    if (m.range.first > last) withStyle(style) { append(piece.text.substring(last, m.range.first)) }
                    val url = m.value.trimEnd('.', ',', ')', '!', '?')
                    val href = if (url.startsWith("www.", true)) "http://$url" else url
                    withLink(LinkAnnotation.Url(href, TextLinkStyles(style.merge(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))))) { append(url) }
                    if (url.length < m.value.length) withStyle(style) { append(m.value.substring(url.length)) }
                    last = m.range.last + 1
                }
                if (last < piece.text.length) withStyle(style) { append(piece.text.substring(last)) }
            }
        }
    }
}

fun smileyInlineContent(faces: Set<Smiley>, sizeEm: Float = 1.25f): Map<String, InlineTextContent> =
    faces.associate { s ->
        ("smiley:" + s.name) to InlineTextContent(Placeholder(sizeEm.em, sizeEm.em, PlaceholderVerticalAlign.TextCenter)) {
            SmileyIcon(s, Modifier.fillMaxSize())
        }
    }

@Composable
fun ImWindow(
    model: ImWindowModel,
    myName: String,
    draft: String,
    textStyle: TextStyleSpec,
    showTimestamps: Boolean,
    actions: ImActions,
    modifier: Modifier = Modifier,
    imageLoader: ImageLoader? = null,
    imageUrl: (Attachment) -> String? = { null },
) {
    val p = LocalWin.current
    var tfv by remember(model.chatGuid) { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
    val inputFocus = remember { FocusRequester() }
    var popup by remember { mutableStateOf<String?>(null) }

    fun send() {
        val t = tfv.text
        if (t.isNotBlank()) {
            actions.onSend(t)
            tfv = TextFieldValue("")
        }
    }

    fun insert(s: String) {
        val sel = tfv.selection
        val before = tfv.text.substring(0, sel.min)
        val pad = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
        val ins = "$pad$s "
        val text = before + ins + tfv.text.substring(sel.max)
        tfv = TextFieldValue(text, TextRange(sel.min + ins.length))
        actions.onDraft(text)
    }

    LaunchedEffect(model.chatGuid) { runCatching { inputFocus.requestFocus() } }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val compact = maxHeight < 560.dp
        WinWindow(
            title = "${model.buddyName} - Instant Message",
            icon = { AppMark() },
            modifier = Modifier.fillMaxSize(),
            onMinimize = actions.onMinimize,
            onClose = actions.onClose,
        ) {
            if (model.tabs.size > 1) {
                WinTabs(model.tabs, model.chatGuid, actions.onSelectTab, onClose = actions.onCloseTab)
            }
            if (model.awayNotice != null) {
                BasicText(
                    "You are away: ${model.awayNotice}  (only you see this)",
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp).background(Color(0xFFFFFFE1)).bevel(BevelKind.THIN_SUNKEN, p).padding(horizontal = 6.dp, vertical = 3.dp),
                    style = WinText.small.copy(fontStyle = FontStyle.Italic, color = Color(0xFF6B5300)),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            // ---- transcript ----
            val listState = rememberLazyListState()
            val reversed = remember(model.lines) { model.lines.asReversed() }
            LaunchedEffect(model.chatGuid, model.lines.lastOrNull()?.key) {
                if (listState.firstVisibleItemIndex <= 2) listState.animateScrollToItem(0)
            }
            SunkenWell(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 4.dp, vertical = 2.dp)) {
                Row(Modifier.fillMaxSize()) {
                    LazyColumn(
                        Modifier.weight(1f).fillMaxHeight().padding(horizontal = 4.dp),
                        state = listState,
                        reverseLayout = true,
                    ) {
                        items(reversed, key = { it.key }) { line ->
                            TranscriptRow(line, myName, model.isGroup, textStyle, showTimestamps, actions, imageLoader, imageUrl)
                        }
                        item(key = "__top") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                when {
                                    model.loading -> BasicText("Loading...", style = WinText.small.copy(color = Color.Gray))
                                    model.hasMore -> BasicText(
                                        "Show earlier messages",
                                        Modifier.clickable(onClick = actions.onLoadOlder).padding(6.dp),
                                        style = WinText.ui.copy(color = p.link, textDecoration = TextDecoration.Underline),
                                    )
                                    model.lines.isEmpty() -> BasicText("Say hi to ${model.buddyName}!", style = WinText.small.copy(color = Color.Gray, fontStyle = FontStyle.Italic))
                                    else -> {}
                                }
                            }
                        }
                    }
                    WinScrollbar(listState, reverse = true)
                }
            }
            // ---- status line ----
            Row(Modifier.fillMaxWidth().height(20.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (model.typing) {
                    PencilIcon()
                    Spacer(Modifier.width(4.dp))
                    BasicText("${model.buddyName} is typing...", style = WinText.small.copy(fontStyle = FontStyle.Italic), maxLines = 1)
                } else if (model.lastReceived != null) {
                    BasicText("Last message received at ${Transcript.shortTime(model.lastReceived)}", style = WinText.small.copy(color = Color(0xFF6E6E6E)), maxLines = 1)
                }
            }
            // ---- formatting toolbar ----
            Box {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 3.dp).bevel(BevelKind.THIN_RAISED, p).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MiniToolButton({ popup = "fg" }) { ColorGlyph("A", Color(textStyle.color), underline = true) }
                    MiniToolButton({ popup = "bg" }) { ColorGlyph("A", Color.Black, background = Color(textStyle.background)) }
                    Sep()
                    MiniToolButton({ actions.onTextStyle { it.copy(sizeStep = (it.sizeStep - 1).coerceAtLeast(0)) } }) { SizeGlyph(false) }
                    MiniToolButton({ actions.onTextStyle { it.copy(sizeStep = (it.sizeStep + 1).coerceAtMost(4)) } }) { SizeGlyph(true) }
                    Sep()
                    MiniToolButton({ actions.onTextStyle { it.copy(bold = !it.bold) } }, toggled = textStyle.bold) { BasicText("B", style = WinText.uiBold.copy(fontSize = 15.sp)) }
                    MiniToolButton({ actions.onTextStyle { it.copy(italic = !it.italic) } }, toggled = textStyle.italic) { BasicText("I", style = TextStyle(fontFamily = AimFonts.Serif, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Bold, fontSize = 16.sp)) }
                    MiniToolButton({ actions.onTextStyle { it.copy(underline = !it.underline) } }, toggled = textStyle.underline) { BasicText("U", style = WinText.uiBold.copy(fontSize = 15.sp, textDecoration = TextDecoration.Underline)) }
                    Sep()
                    MiniToolButton({ popup = "face" }) { BasicText("Aa", style = TextStyle(fontFamily = AimFonts.of(textStyle.face), fontSize = 15.sp)) }
                    MiniToolButton({ popup = "smiley" }) { SmileyIcon(Smiley.SMILE, size = 22.dp) }
                    MiniToolButton(actions.onPickImage) { PictureIcon() }
                    if (compact) {
                        Sep()
                        MiniToolButton(actions.onInfo) { InfoIcon(Modifier.size(22.dp)) }
                        MiniToolButton(actions.onToggleTimestamps, toggled = showTimestamps) { ClockGlyph() }
                    }
                }
                when (popup) {
                    "fg", "bg" -> ColorPopup(onPick = { c ->
                        val fg = popup == "fg"
                        actions.onTextStyle { if (fg) it.copy(color = c) else it.copy(background = c) }
                        popup = null
                    }, onDismiss = { popup = null })
                    "smiley" -> SmileyPopup(onPick = { insert(it.code); popup = null }, onDismiss = { popup = null })
                    "face" -> WinPopupMenu(
                        FontFace.entries.map { f -> WinMenuItem(f.label, checked = f == textStyle.face) { actions.onTextStyle { it.copy(face = f) } } },
                        onDismiss = { popup = null },
                        offset = androidx.compose.ui.unit.IntOffset(200, -360),
                    )
                }
            }
            // ---- input + send ----
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.Bottom) {
                BasicTextField(
                    value = tfv,
                    onValueChange = { tfv = it; actions.onDraft(it.text) },
                    modifier = Modifier.weight(1f)
                        .heightIn(min = if (compact) 44.dp else 58.dp, max = 120.dp)
                        .background(Color(textStyle.background))
                        .bevel(BevelKind.SUNKEN, p)
                        .padding(6.dp)
                        .focusRequester(inputFocus)
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                (e.key == Key.Enter || e.key == Key.NumPadEnter) && !e.isShiftPressed -> { send(); true }
                                e.key == Key.Escape -> { actions.onClose(); true }
                                e.key == Key.Tab && e.isCtrlPressed -> { actions.onCycle(if (e.isShiftPressed) -1 else 1); true }
                                e.key == Key.PageUp -> { actions.onCycle(-1); e.isCtrlPressed }
                                else -> false
                            }
                        },
                    textStyle = textStyle.toTextStyle(),
                    cursorBrush = SolidColor(Color(textStyle.color)),
                    minLines = if (compact) 1 else 2,
                    maxLines = 5,
                )
                if (compact) {
                    Spacer(Modifier.width(4.dp))
                    WinButton("Send", { send() }, isDefault = true, minWidth = 64.dp, enabled = tfv.text.isNotBlank())
                }
            }
            if (!compact) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    WinButton("Get Info", actions.onInfo, minWidth = 80.dp, leading = { InfoIcon(Modifier.size(18.dp)) })
                    Spacer(Modifier.width(6.dp))
                    WinCheckbox(showTimestamps, { actions.onToggleTimestamps() }, "Timestamps")
                    Spacer(Modifier.weight(1f))
                    WinButton("Send", { send() }, isDefault = true, minWidth = 84.dp, enabled = tfv.text.isNotBlank())
                }
            }
            WinStatusBar {
                BasicText(
                    if (model.isGroup) "Chat room · iMessage" else "Enter sends · Shift+Enter new line · Esc closes",
                    style = WinText.small.copy(color = Color(0xFF555555)), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Sep() {
    val p = LocalWin.current
    Box(Modifier.padding(horizontal = 1.dp).width(2.dp).height(24.dp).bevel(BevelKind.THIN_SUNKEN, p))
}

@Composable
private fun ColorGlyph(letter: String, color: Color, underline: Boolean = false, background: Color? = null) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(20.dp, 17.dp).then(if (background != null) Modifier.background(background).border(1.dp, Color.Gray) else Modifier),
            contentAlignment = Alignment.Center,
        ) { BasicText(letter, style = WinText.uiBold.copy(fontSize = 14.sp, color = if (underline) Color.Black else color)) }
        if (underline) Box(Modifier.size(18.dp, 4.dp).background(color).border(0.5.dp, Color.DarkGray))
    }
}

@Composable
private fun SizeGlyph(up: Boolean) {
    Row(verticalAlignment = Alignment.Bottom) {
        BasicText("A", style = WinText.uiBold.copy(fontSize = if (up) 16.sp else 11.sp))
        Canvas(Modifier.size(7.dp, 9.dp)) {
            val path = androidx.compose.ui.graphics.Path().apply {
                if (up) { moveTo(size.width / 2, 0f); lineTo(size.width, size.height * 0.6f); lineTo(0f, size.height * 0.6f) }
                else { moveTo(0f, size.height * 0.4f); lineTo(size.width, size.height * 0.4f); lineTo(size.width / 2, size.height) }
                close()
            }
            drawPath(path, Color.Black)
        }
    }
}

@Composable
private fun ClockGlyph() {
    Canvas(Modifier.size(18.dp)) {
        val r = size.minDimension / 2
        drawCircle(Color.White, r)
        drawCircle(Color(0xFF0B2A66), r, style = androidx.compose.ui.graphics.drawscope.Stroke(r * 0.15f))
        drawLine(Color.Black, center, center.copy(y = center.y - r * 0.6f), strokeWidth = r * 0.14f)
        drawLine(Color.Black, center, center.copy(x = center.x + r * 0.45f), strokeWidth = r * 0.14f)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorPopup(onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val p = LocalWin.current
    Popup(onDismissRequest = onDismiss, offset = androidx.compose.ui.unit.IntOffset(0, -300), properties = PopupProperties(focusable = true)) {
        FlowRow(
            Modifier.width(232.dp).background(p.face).bevel(BevelKind.RAISED, p).padding(6.dp),
            maxItemsInEachRow = 8,
        ) {
            CLASSIC_COLORS.forEach { c ->
                Box(Modifier.size(27.dp).padding(2.dp).bevel(BevelKind.SUNKEN, p).padding(2.dp).background(Color(c)).clickable { onPick(c) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmileyPopup(onPick: (Smiley) -> Unit, onDismiss: () -> Unit) {
    val p = LocalWin.current
    Popup(onDismissRequest = onDismiss, offset = androidx.compose.ui.unit.IntOffset(120, -420), properties = PopupProperties(focusable = true)) {
        FlowRow(Modifier.width(196.dp).background(Color.White).bevel(BevelKind.RAISED, p).padding(6.dp), maxItemsInEachRow = 4) {
            Smiley.entries.forEach { s ->
                Box(Modifier.size(44.dp).clickable { onPick(s) }, contentAlignment = Alignment.Center) { SmileyIcon(s, size = 30.dp) }
            }
        }
    }
}

@Composable
private fun TranscriptRow(
    line: TranscriptLine,
    myName: String,
    isGroup: Boolean,
    myStyle: TextStyleSpec,
    showTimestamps: Boolean,
    actions: ImActions,
    imageLoader: ImageLoader?,
    imageUrl: (Attachment) -> String?,
) {
    val p = LocalWin.current
    when (line) {
        is TranscriptLine.DateSeparator -> BasicText(
            "— ${line.label} —",
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            style = WinText.small.copy(color = Color(0xFF808080), textAlign = TextAlign.Center),
        )
        is TranscriptLine.Notice -> BasicText(
            buildAnnotatedString {
                if (showTimestamps && line.time > 0) append("(${Transcript.timeLabel(line.time)}) ")
                append("*"); append(line.text); append("*")
            },
            Modifier.fillMaxWidth().padding(vertical = 2.dp),
            style = TextStyle(fontFamily = AimFonts.Sans, fontSize = 13.sp, fontStyle = FontStyle.Italic, color = Color(0xFF808080)),
        )
        is TranscriptLine.Im -> {
            val m = line.message
            val nameColor = when {
                line.fromMe -> p.myName
                isGroup -> GROUP_COLORS[line.senderIndex.coerceAtLeast(0) % GROUP_COLORS.size]
                else -> p.buddyName
            }
            val base = if (line.fromMe) myStyle.toTextStyle() else TextStyle(fontFamily = AimFonts.Sans, fontSize = 15.sp, color = Color.Black)
            val bodyStyle = SpanStyle(
                fontFamily = base.fontFamily, fontSize = base.fontSize, fontWeight = base.fontWeight, fontStyle = base.fontStyle,
                textDecoration = base.textDecoration, color = base.color,
                background = if (line.fromMe && myStyle.background != 0xFFFFFFFF) Color(myStyle.background) else Color.Unspecified,
            )
            val faces = mutableSetOf<Smiley>()
            val text = buildAnnotatedString {
                withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.Bold, fontFamily = AimFonts.Sans, fontSize = 15.sp)) {
                    append(line.sender)
                    if (showTimestamps && m.dateCreated > 0) withStyle(SpanStyle(fontWeight = FontWeight.Normal, fontSize = 12.sp)) { append(" (${Transcript.timeLabel(m.dateCreated)})") }
                    append(": ")
                }
                appendRich(line.text, bodyStyle, p.link, faces)
                if (line.edited) withStyle(SpanStyle(color = Color(0xFF8A8A8A), fontSize = 11.sp, fontStyle = FontStyle.Italic)) { append("  (edited)") }
                when (m.localState) {
                    Message.LocalState.SENDING -> withStyle(SpanStyle(color = Color(0xFF8A8A8A), fontSize = 11.sp, fontStyle = FontStyle.Italic)) { append("  sending...") }
                    Message.LocalState.FAILED -> withStyle(SpanStyle(color = Color(0xFFCC0000), fontSize = 12.sp, fontWeight = FontWeight.Bold)) { append("  — not sent (tap to retry)") }
                    else -> {}
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(vertical = 2.dp)
                    .then(if (m.localState == Message.LocalState.FAILED) Modifier.clickable { actions.onRetry(m) } else Modifier)
            ) {
                BasicText(text, style = TextStyle(lineHeight = 20.sp), inlineContent = smileyInlineContent(faces))
                if (line.attachments.isNotEmpty()) {
                    Column(Modifier.padding(start = 16.dp, top = 2.dp)) {
                        line.attachments.forEach { a -> AttachmentView(a, m.localState != Message.LocalState.CONFIRMED, imageLoader, imageUrl, actions.onAttachment) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachmentView(a: Attachment, pending: Boolean, imageLoader: ImageLoader?, imageUrl: (Attachment) -> String?, onClick: (Attachment) -> Unit) {
    val p = LocalWin.current
    val url = if (pending) null else imageUrl(a)
    if (a.isImage && url != null && imageLoader != null) {
        val ratio = if (a.width > 0 && a.height > 0) a.width.toFloat() / a.height else 1.33f
        AsyncImage(
            model = url,
            imageLoader = imageLoader,
            contentDescription = a.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier.padding(vertical = 3.dp)
                .sizeIn(maxWidth = 220.dp, maxHeight = 180.dp)
                .widthIn(min = 60.dp)
                .height(if (ratio >= 1f) (220f / ratio).coerceIn(60f, 180f).dp else 180.dp)
                .bevel(BevelKind.THIN_SUNKEN, p)
                .padding(1.dp)
                .clickable { onClick(a) },
        )
    } else {
        val label = if (a.isImage) "[Picture: ${a.displayName}]" else "[File: ${a.displayName}]"
        Row(
            Modifier.padding(vertical = 2.dp).then(if (!pending) Modifier.clickable { onClick(a) } else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (a.isImage) { PictureIcon(); Spacer(Modifier.width(4.dp)) }
            BasicText(
                label + if (pending) " (sending...)" else "",
                style = WinText.ui.copy(color = if (pending) Color.Gray else p.link, textDecoration = if (pending) null else TextDecoration.Underline),
            )
        }
    }
}

@Suppress("unused")
private val keepArrangement = Arrangement.Start
