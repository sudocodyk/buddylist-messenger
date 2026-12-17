package com.sudocodyk.buddylist.ui.disney

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.sudocodyk.buddylist.data.Attachment
import com.sudocodyk.buddylist.data.Message
import com.sudocodyk.buddylist.domain.BuddyLogic
import com.sudocodyk.buddylist.domain.Channel
import com.sudocodyk.buddylist.domain.SmsText
import com.sudocodyk.buddylist.domain.Transcript
import com.sudocodyk.buddylist.domain.TranscriptLine

data class ChatUi(
    val key: String,
    val title: String,
    val address: String?,
    val isPinned: Boolean,
    val isGroup: Boolean,
    val channels: List<Channel>,
    val channel: Channel?,
    val lines: List<TranscriptLine>,
    val channelByGuid: Map<String, Channel>,
    val myName: String,
    val draft: String,
    /** Cody's park status, shown to him only (never sent). */
    val statusNote: String?,
    val typing: Boolean = false,
    val showTimestamps: Boolean = true,
    val loading: Boolean = false,
    val hasMore: Boolean = false,
    val unavailableReason: String? = null,
) {
    /** Only the newest delivered outgoing SMS shows "Delivered", like a phone's Messages app. */
    val lastDeliveredSmsKey: String? by lazy(LazyThreadSafetyMode.NONE) { lines.lastOrNull { it is TranscriptLine.Im && it.fromMe && it.message.dateDelivered != null && channelByGuid[it.message.guid] == Channel.SMS }?.key }
}

class ChatActions(
    val onBack: () -> Unit = {},
    val onSend: (String) -> Unit = {},
    val onDraft: (String) -> Unit = {},
    val onChannel: (Channel) -> Unit = {},
    val onTogglePin: () -> Unit = {},
    val onRetry: (Message) -> Unit = {},
    val onLoadOlder: () -> Unit = {},
    val onAttachment: (Attachment) -> Unit = {},
    val onPickImage: (() -> Unit)? = null,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatWindow(ui: ChatUi, actions: ChatActions, imageLoader: ImageLoader? = null, imageUrl: (Attachment) -> String? = { null }) {
    var field by remember(ui.key) { mutableStateOf(TextFieldValue(ui.draft, TextRange(ui.draft.length))) }
    val listState = rememberLazyListState()
    // Follow new messages at the bottom, but stay put when earlier messages are loaded above.
    LaunchedEffect(ui.key, ui.lines.lastOrNull()?.key) { if (ui.lines.isNotEmpty()) listState.scrollToItem(ui.lines.size + if (ui.hasMore) 1 else 0) }

    fun send() {
        val t = field.text
        if (t.isBlank() || ui.channel == null) return
        actions.onSend(t)
        field = TextFieldValue("")
        actions.onDraft("")
    }
    fun toggleChannel() {
        if (ui.channels.size < 2 || ui.channel == null) return
        val i = ui.channels.indexOf(ui.channel)
        actions.onChannel(ui.channels[(i + 1) % ui.channels.size])
    }

    Column(Modifier.fillMaxSize().background(Dz.Cream)) {
        DzTitleBar(ui.title, onBack = actions.onBack) {
            if (!ui.isGroup) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).clickable(onClick = actions.onTogglePin).border(1.dp, Dz.Gold, RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StarIcon(ui.isPinned, 13.dp)
                    Spacer(Modifier.width(5.dp))
                    BasicText(if (ui.isPinned) "Pinned" else "Pin", style = Dz.bodyBold.copy(fontSize = 13.sp, color = Dz.Cream), maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(4.dp))
            }
        }
        // Buddy info strip
        Box(Modifier.fillMaxWidth().background(Dz.Paper)) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).padding(bottom = 7.dp)) {
                    BasicText("Instant Message", style = Dz.heading.copy(fontSize = 13.sp, color = Dz.Gold), maxLines = 1)
                    ui.address?.let { BasicText(BuddyLogic.prettyAddress(it), style = Dz.small, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    if (ui.channels.isNotEmpty()) {
                        Spacer(Modifier.size(3.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            ui.channels.forEach { ChannelPill(it, outlined = it != ui.channel) }
                        }
                    }
                }
                StandingGoofy(52.dp)
            }
            GoldRule(1.5.dp, Modifier.align(Alignment.BottomCenter))
        }
        ui.statusNote?.let {
            BasicText(
                "Your status: $it · only you can see this",
                Modifier.fillMaxWidth().background(Dz.GoldSoft).padding(horizontal = 12.dp, vertical = 3.dp),
                style = Dz.tiny.copy(color = Dz.Navy), maxLines = 2,
            )
        }
        // Transcript
        val shape = RoundedCornerShape(6.dp)
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).clip(shape).background(Dz.Paper).border(1.dp, Dz.PaperEdge, shape)) {
            if (ui.lines.isEmpty()) {
                CenteredNote(if (ui.loading) "Loading conversation..." else "No messages yet. Say hi to ${ui.title}!")
            }
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.dp).snapBottomEdge(listState), state = listState) {
                if (ui.hasMore) item(key = "older") {
                    BasicText(
                        if (ui.loading) "Loading earlier messages..." else "Load earlier messages",
                        Modifier.fillMaxWidth().clickable(enabled = !ui.loading, onClick = actions.onLoadOlder).padding(8.dp),
                        style = Dz.small.copy(color = Dz.Navy, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                    )
                }
                items(ui.lines, key = { it.key }) { line -> TranscriptRow(line, ui, actions, imageLoader, imageUrl) }
                item(key = "end") { Spacer(Modifier.size(6.dp)) }
            }
        }
        if (ui.typing) BasicText("${ui.title} is typing...", Modifier.padding(horizontal = 14.dp), style = Dz.tiny.copy(fontStyle = FontStyle.Italic))
        // Compose bar
        GoldRule(1.5.dp)
        if (ui.channel == null) {
            BasicText(
                ui.unavailableReason ?: "Sign on to iMessage or set Buddy List as your SMS app in Setup to send.",
                Modifier.fillMaxWidth().padding(12.dp), style = Dz.small.copy(color = Dz.Burgundy),
            )
        } else {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.clip(RoundedCornerShape(50)).clickable(enabled = ui.channels.size > 1) { toggleChannel() }) {
                    ChannelPill(ui.channel)
                }
                Spacer(Modifier.width(6.dp))
                val fshape = RoundedCornerShape(7.dp)
                BasicTextField(
                    value = field,
                    onValueChange = { field = it; actions.onDraft(it.text) },
                    modifier = Modifier.weight(1f).heightIn(min = 40.dp).clip(fshape).background(Color_White).border(1.5.dp, Dz.Gold, fshape)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when {
                                (e.key == Key.Enter || e.key == Key.NumPadEnter) && !e.isShiftPressed -> { send(); true }
                                e.key == Key.Escape -> { actions.onBack(); true }
                                e.key == Key.Tab -> { toggleChannel(); true }
                                else -> false
                            }
                        },
                    textStyle = Dz.body.copy(fontSize = 15.sp),
                    cursorBrush = SolidColor(Dz.Navy),
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    decorationBox = { inner ->
                        Box {
                            if (field.text.isEmpty()) BasicText("Message ${ui.title}", style = Dz.body.copy(color = Dz.Muted, fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            inner()
                        }
                    },
                )
                Spacer(Modifier.width(6.dp))
                DzButton("Send", { send() }, primary = true, enabled = field.text.isNotBlank())
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                val note = if (ui.channel == Channel.SMS) SmsText.counter(field.text) else "via BlueBubbles"
                BasicText(note, Modifier.weight(1f), style = Dz.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                actions.onPickImage?.takeIf { ui.channel == Channel.IMESSAGE }?.let { pick ->
                    BasicText("+ Picture", Modifier.clickable(onClick = pick).padding(start = 8.dp), style = Dz.small.copy(color = Dz.Navy, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
                }
            }
        }
        KeyHints(buildList {
            add("ENTER" to "Send")
            add("ESC" to "Back")
            if (ui.channels.size > 1) add("TAB" to "iMessage/SMS")
        })
    }
}

private val Color_White = androidx.compose.ui.graphics.Color.White

@Composable
private fun TranscriptRow(line: TranscriptLine, ui: ChatUi, actions: ChatActions, imageLoader: ImageLoader?, imageUrl: (Attachment) -> String?) {
    when (line) {
        is TranscriptLine.DateSeparator -> Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f).heightIn(min = 1.dp).background(Dz.Gold))
            BasicText(line.label, Modifier.padding(horizontal = 8.dp), style = Dz.tiny.copy(color = Dz.Gold, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f).heightIn(min = 1.dp).background(Dz.Gold))
        }
        is TranscriptLine.Notice -> BasicText(
            line.text, Modifier.fillMaxWidth().padding(vertical = 3.dp),
            style = Dz.small.copy(fontStyle = FontStyle.Italic, textAlign = TextAlign.Center),
        )
        is TranscriptLine.Im -> {
            val ch = ui.channelByGuid[line.message.guid] ?: Channel.IMESSAGE
            val nameColor = if (line.fromMe) Dz.Navy else Dz.Burgundy
            val text = buildAnnotatedString {
                withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.SemiBold)) { append(line.sender) }
                if (ui.showTimestamps && line.message.dateCreated > 0) {
                    withStyle(SpanStyle(color = Dz.Muted, fontSize = 12.sp)) { append(" (" + Transcript.shortTime(line.message.dateCreated) + " · ") }
                    withStyle(SpanStyle(color = Dz.channelColor(ch), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)) { append(ch.label) }
                    withStyle(SpanStyle(color = Dz.Muted, fontSize = 12.sp)) { append(")") }
                }
                withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.SemiBold)) { append(": ") }
                append(line.text)
                if (line.edited) withStyle(SpanStyle(color = Dz.Muted, fontSize = 12.sp, fontStyle = FontStyle.Italic)) { append(" (edited)") }
            }
            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                BasicText(text, style = Dz.body.copy(fontSize = 15.sp, lineHeight = 20.sp))
                line.attachments.forEach { a ->
                    val url = if (a.isImage) imageUrl(a) else null
                    if (url != null && imageLoader != null) {
                        AsyncImage(
                            model = url, imageLoader = imageLoader, contentDescription = a.displayName,
                            modifier = Modifier.padding(top = 4.dp).sizeIn(maxWidth = 220.dp, maxHeight = 220.dp).clip(RoundedCornerShape(6.dp)).clickable { actions.onAttachment(a) },
                        )
                    } else {
                        BasicText(
                            "[" + (if (a.isImage) "Picture" else a.displayName) + "]",
                            Modifier.clickable { actions.onAttachment(a) }.padding(top = 2.dp),
                            style = Dz.small.copy(color = Dz.Navy, fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
                when (line.message.localState) {
                    Message.LocalState.SENDING -> BasicText("Sending...", style = Dz.tiny)
                    Message.LocalState.CONFIRMED -> if (line.fromMe && ch == Channel.SMS && line.message.dateDelivered != null && line.key == ui.lastDeliveredSmsKey) {
                        BasicText("Delivered", style = Dz.tiny)
                    }
                    Message.LocalState.FAILED -> BasicText(
                        "Not sent. Tap to try again.", Modifier.clickable { actions.onRetry(line.message) },
                        style = Dz.small.copy(color = Dz.Burgundy, fontWeight = FontWeight.SemiBold),
                    )
                    else -> {}
                }
            }
        }
    }
}
