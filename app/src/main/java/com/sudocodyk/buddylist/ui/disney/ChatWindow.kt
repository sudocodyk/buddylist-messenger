package com.sudocodyk.buddylist.ui.disney

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import com.sudocodyk.buddylist.data.Attachment
import com.sudocodyk.buddylist.data.Message
import com.sudocodyk.buddylist.domain.SendDiagnostics
import com.sudocodyk.buddylist.domain.Channel
import com.sudocodyk.buddylist.domain.MediaPolicy
import com.sudocodyk.buddylist.domain.SmsText
import com.sudocodyk.buddylist.domain.TapbackBadge
import com.sudocodyk.buddylist.domain.Transcript
import com.sudocodyk.buddylist.domain.TranscriptLine
import java.io.File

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
    /** Cody's Berm away status, shown to him only (never sent). */
    val statusNote: String?,
    val typing: Boolean = false,
    val showTimestamps: Boolean = true,
    val loading: Boolean = false,
    val hasMore: Boolean = false,
    val unavailableReason: String? = null,
    val online: Boolean = true,
) {
    val lastOutgoingKey: String? by lazy(LazyThreadSafetyMode.NONE) {
        lines.lastOrNull { it is TranscriptLine.Im && it.fromMe }?.key
    }
    val lastDeliveredSmsKey: String? by lazy(LazyThreadSafetyMode.NONE) {
        lines.lastOrNull {
            it is TranscriptLine.Im && it.fromMe && it.message.dateDelivered != null && channelByGuid[it.message.guid] == Channel.SMS
        }?.key
    }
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
    val onEnsureVideoPoster: (Attachment) -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatWindow(
    ui: ChatUi,
    actions: ChatActions,
    imageLoader: ImageLoader? = null,
    imageUrl: (Attachment) -> String? = { null },
    videoPosterUrl: (Attachment) -> String? = { null },
    videoPosterDeferred: (Attachment) -> Boolean = { false },
    isUnmetered: Boolean = false,
) {
    var field by remember(ui.key) { mutableStateOf(TextFieldValue(ui.draft, TextRange(ui.draft.length))) }
    val listState = rememberLazyListState()
    val visibleLines = remember(ui.lines) {
        // Floating tapbacks render directly on their target bubbles; hide redundant tapback notice lines.
        ui.lines.filterNot { it is TranscriptLine.Notice && it.isTapbackNotice }
    }
    val lastKey = visibleLines.lastOrNull()?.key
    LaunchedEffect(ui.key, lastKey, ui.typing) {
        val total = visibleLines.size + (if (ui.typing) 1 else 0) + (if (ui.hasMore) 1 else 0)
        if (total > 0) listState.scrollToItem(total - 1)
    }

    fun submit() {
        val t = field.text.trimEnd()
        if (t.isBlank() || ui.channel == null) return
        actions.onSend(t)
        field = TextFieldValue("")
        actions.onDraft("")
    }

    fun switchChannel() {
        if (ui.channels.size < 2 || ui.channel == null) return
        val next = ui.channels[(ui.channels.indexOf(ui.channel) + 1) % ui.channels.size]
        actions.onChannel(next)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Dz.Surface)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.Escape -> { actions.onBack(); true }
                    Key.Tab -> { switchChannel(); true }
                    else -> false
                }
            },
    ) {
        // 1. Clean iMessage-style chat header with AIM-blue accent strip
        // v2.0.2: the header's background continues up behind the status bar / camera cutout.
        Column(
            Modifier
                .fillMaxWidth()
                .background(Dz.SurfaceAlt)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
        ) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(Dz.AimBlue))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Dz.SurfaceAlt)
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = actions.onBack)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    BasicText("←", style = Dz.heading.copy(color = Dz.IMessageBlue, fontSize = 18.sp))
                }
                Spacer(Modifier.width(4.dp))
                BuddyAvatar(name = ui.title, online = ui.online, size = 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    BasicText(
                        text = ui.title,
                        style = Dz.bodyBold.copy(fontSize = 16.sp, color = Dz.Ink),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val activeCh = ui.channel ?: ui.channels.firstOrNull()
                        if (activeCh != null) {
                            BasicText(
                                text = if (activeCh == Channel.IMESSAGE) "iMessage" else "SMS",
                                style = Dz.tiny.copy(color = Dz.channelColor(activeCh), fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (ui.channels.size > 1) {
                                BasicText(
                                    text = " · Tab to switch",
                                    style = Dz.tiny.copy(color = Dz.Muted),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        } else if (!ui.address.isNullOrBlank()) {
                            BasicText(ui.address, style = Dz.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (ui.channels.size > 1 && ui.channel != null) {
                    ChannelPill(ui.channel, selected = true, onClick = ::switchChannel)
                    Spacer(Modifier.width(6.dp))
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = actions.onTogglePin)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    BasicText(
                        text = if (ui.isPinned) "★" else "☆",
                        style = Dz.heading.copy(color = if (ui.isPinned) Dz.Gold else Dz.Muted, fontSize = 18.sp),
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Dz.Hairline))
        }

        // Local-only Berm status reminder (never sent to buddies)
        if (!ui.statusNote.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Dz.AimBlueLight)
                    .padding(horizontal = 14.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = "Berm ON: " + ui.statusNote + " · Local only (never sent)",
                    style = Dz.tiny.copy(color = Dz.AimBlueDeep, fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 2. iMessage Bubbles Transcript
        Box(Modifier.weight(1f).fillMaxWidth().background(Dz.Surface)) {
            if (visibleLines.isEmpty() && !ui.typing) {
                CenteredNote(ui.unavailableReason ?: "Start your conversation with " + ui.title + ".")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (ui.hasMore) {
                        item(key = "load-older") {
                            Box(Modifier.fillMaxWidth().padding(bottom = 4.dp), contentAlignment = Alignment.Center) {
                                DzButton(if (ui.loading) "Loading..." else "Load Earlier Messages", actions.onLoadOlder, enabled = !ui.loading)
                            }
                        }
                    }
                    items(visibleLines, key = { it.key }) { line ->
                        when (line) {
                            is TranscriptLine.DateSeparator -> {
                                Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                    BasicText(
                                        text = line.label,
                                        style = Dz.tiny.copy(color = Dz.Muted, fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            is TranscriptLine.Notice -> {
                                Box(Modifier.fillMaxWidth().padding(vertical = 3.dp), contentAlignment = Alignment.Center) {
                                    BasicText(
                                        text = line.text,
                                        style = Dz.tiny.copy(color = Dz.Muted, textAlign = TextAlign.Center),
                                    )
                                }
                            }
                            is TranscriptLine.Im -> {
                                val ch = ui.channelByGuid[line.message.guid] ?: ui.channel ?: Channel.IMESSAGE
                                val isLastOutgoing = line.key == ui.lastOutgoingKey
                                MessageBubbleRow(
                                    line = line,
                                    channel = ch,
                                    isGroup = ui.isGroup,
                                    showReceipt = isLastOutgoing || (ch == Channel.SMS && line.key == ui.lastDeliveredSmsKey),
                                    showTimestamp = ui.showTimestamps,
                                    imageLoader = imageLoader,
                                    imageUrl = imageUrl,
                                    videoPosterUrl = videoPosterUrl,
                                    videoPosterDeferred = videoPosterDeferred,
                                    isUnmetered = isUnmetered,
                                    onAttachment = actions.onAttachment,
                                    onEnsureVideoPoster = actions.onEnsureVideoPoster,
                                    onRetry = actions.onRetry,
                                )
                            }
                        }
                    }
                    if (ui.typing) {
                        item(key = "typing-dots") {
                            TypingIndicatorBubble()
                        }
                    }
                }
            }
        }

        // 3. Compose bar (keyboard-first: Enter sends, Tab switches channel, Esc goes back)
        Box(Modifier.fillMaxWidth().height(1.dp).background(Dz.Hairline))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Dz.SurfaceAlt)
                // v2.0.2: breathing room above the bottom edge / rounded corners (keyboard handled by AppRoot).
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        ) {
            if (ui.channel == Channel.SMS && field.text.isNotEmpty()) {
                BasicText(
                    text = "SMS · " + SmsText.counter(field.text),
                    style = Dz.tiny.copy(color = Dz.SmsGreen, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(start = 6.dp, bottom = 4.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
            ) {
                if (actions.onPickImage != null) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Dz.Surface)
                            .border(1.dp, Dz.PaperEdge, CircleShape)
                            .clickable(onClick = actions.onPickImage),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("+", style = Dz.heading.copy(color = Dz.Muted, fontSize = 20.sp))
                    }
                    Spacer(Modifier.width(8.dp))
                }
                val activeCh = ui.channel
                val activeColor = if (activeCh != null) Dz.channelColor(activeCh) else Dz.Muted
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Dz.Surface)
                        .border(1.dp, Dz.PaperEdge, RoundedCornerShape(20.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (field.text.isEmpty()) {
                            BasicText(
                                text = when (activeCh) {
                                    Channel.IMESSAGE -> "iMessage"
                                    Channel.SMS -> "Text Message · SMS"
                                    null -> ui.unavailableReason ?: "Message"
                                },
                                style = Dz.body.copy(color = Dz.Muted),
                            )
                        }
                        BasicTextField(
                            value = field,
                            onValueChange = {
                                field = it
                                actions.onDraft(it.text)
                            },
                            textStyle = Dz.body,
                            cursorBrush = SolidColor(activeColor),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Send,
                            ),
                            keyboardActions = KeyboardActions(onSend = { submit() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onPreviewKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter) && !e.isShiftPressed) {
                                        submit()
                                        true
                                    } else false
                                },
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                val canSend = field.text.isNotBlank() && ui.channel != null
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (canSend) activeColor else Dz.PaperEdge)
                        .let { if (canSend) it.clickable(onClick = ::submit) else it },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("↑", style = Dz.bodyBold.copy(color = Color.White, fontSize = 17.sp))
                }
            }
        }
    }
}

@Composable
private fun MessageBubbleRow(
    line: TranscriptLine.Im,
    channel: Channel,
    isGroup: Boolean,
    showReceipt: Boolean,
    showTimestamp: Boolean,
    imageLoader: ImageLoader?,
    imageUrl: (Attachment) -> String?,
    videoPosterUrl: (Attachment) -> String?,
    videoPosterDeferred: (Attachment) -> Boolean,
    isUnmetered: Boolean,
    onAttachment: (Attachment) -> Unit,
    onEnsureVideoPoster: (Attachment) -> Unit,
    onRetry: (Message) -> Unit,
) {
    val fromMe = line.fromMe
    val bubbleBg = when {
        fromMe && channel == Channel.IMESSAGE -> Dz.IMessageBlue
        fromMe && channel == Channel.SMS -> Dz.SmsGreen
        else -> Dz.IncomingBubble
    }
    val bubbleFg = if (fromMe) Color.White else Dz.Ink
    val bubbleShape = if (fromMe) {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 5.dp)
    } else {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 5.dp, bottomEnd = 18.dp)
    }
    val hasTapbacks = line.tapbacks.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (hasTapbacks) 8.dp else 0.dp),
        horizontalAlignment = if (fromMe) Alignment.End else Alignment.Start,
    ) {
        if (!fromMe && isGroup) {
            BasicText(
                text = line.sender,
                style = Dz.tiny.copy(color = Dz.Muted, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(start = 10.dp, bottom = 2.dp),
            )
        }

        Box(contentAlignment = if (fromMe) Alignment.TopStart else Alignment.TopEnd) {
            Column(
                modifier = Modifier
                    .widthIn(max = 285.dp)
                    .clip(bubbleShape)
                    .background(bubbleBg)
                    .padding(horizontal = 13.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (line.text.isNotEmpty()) {
                    BasicText(
                        text = line.text,
                        style = Dz.body.copy(color = bubbleFg, fontSize = 15.sp, lineHeight = 20.sp),
                    )
                }
                line.attachments.forEach { a ->
                    val isVid = MediaPolicy.isVideo(a.mimeType, a.transferName)
                    val isImg = a.isImage || MediaPolicy.isHeicOrHeif(a.mimeType, a.transferName)
                    when {
                        isVid -> {
                            // Re-runs when the phone moves to an unmetered network (Wi-Fi), so a poster
                            // deferred on cellular loads automatically once Wi-Fi is back.
                            LaunchedEffect(a.guid, isUnmetered) { onEnsureVideoPoster(a) }
                            val posterPath = videoPosterUrl(a)
                            VideoAttachmentBubble(
                                attachment = a,
                                posterPath = posterPath,
                                deferred = posterPath == null && videoPosterDeferred(a),
                                imageLoader = imageLoader,
                                onClick = { onAttachment(a) },
                            )
                        }
                        isImg -> {
                            val url = imageUrl(a)
                            if (url != null && imageLoader != null) {
                                AsyncImage(
                                    model = url,
                                    imageLoader = imageLoader,
                                    contentDescription = a.displayName,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .sizeIn(maxWidth = 240.dp, maxHeight = 260.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onAttachment(a) },
                                )
                            } else {
                                BasicText(
                                    text = "🖼 " + a.displayName,
                                    style = Dz.small.copy(color = bubbleFg, fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.clickable { onAttachment(a) },
                                )
                            }
                        }
                        else -> {
                            BasicText(
                                text = "📎 " + a.displayName,
                                style = Dz.small.copy(color = bubbleFg, fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.clickable { onAttachment(a) },
                            )
                        }
                    }
                }
            }

            // Floating iMessage Tapbacks on the bubble corner
            if (hasTapbacks) {
                TapbackBadgeCluster(
                    tapbacks = line.tapbacks,
                    modifier = Modifier
                        .align(if (fromMe) Alignment.TopStart else Alignment.TopEnd)
                        .offset(x = if (fromMe) (-10).dp else 10.dp, y = (-12).dp),
                )
            }
        }

        // Delivery / Read receipt & channel subtitle
        val receiptText = when {
            line.message.localState == Message.LocalState.SENDING -> "Sending…"
            SendDiagnostics.isFailed(line.message) -> null
            fromMe && showReceipt && line.message.dateRead != null -> {
                val via = if (channel == Channel.IMESSAGE) "iMessage" else "SMS"
                "Read " + Transcript.shortTime(line.message.dateRead) + " · via " + via
            }
            fromMe && showReceipt && line.message.dateDelivered != null -> {
                val via = if (channel == Channel.IMESSAGE) "iMessage" else "SMS"
                "Delivered · via " + via
            }
            showTimestamp && line.message.dateCreated > 0 && line.edited -> {
                "Edited · " + Transcript.shortTime(line.message.dateCreated)
            }
            else -> null
        }

        if (SendDiagnostics.isFailed(line.message)) {
            BasicText(
                text = SendDiagnostics.failureLabel(line.message),
                style = Dz.tiny.copy(color = Dz.Burgundy, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(top = 3.dp, end = 4.dp).clickable { onRetry(line.message) },
            )
        } else if (receiptText != null) {
            BasicText(
                text = receiptText,
                style = Dz.tiny.copy(color = Dz.Muted, fontWeight = FontWeight.Medium),
                modifier = Modifier.padding(top = 3.dp, start = 4.dp, end = 4.dp),
            )
        }
    }
}

@Composable
private fun TapbackBadgeCluster(
    tapbacks: List<TapbackBadge>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White)
            .border(1.dp, Dz.Hairline, RoundedCornerShape(50))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        tapbacks.forEach { badge ->
            BasicText(
                text = if (badge.count > 1) badge.symbol + badge.count else badge.symbol,
                style = Dz.tiny.copy(
                    fontSize = 12.sp,
                    color = if (badge.fromMe) Dz.IMessageBlue else Dz.Ink,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
    }
}

@Composable
private fun VideoAttachmentBubble(
    attachment: Attachment,
    posterPath: String?,
    deferred: Boolean = false,
    imageLoader: ImageLoader?,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .widthIn(min = 180.dp, max = 230.dp)
            .height(132.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF141824))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (posterPath != null && imageLoader != null) {
            AsyncImage(
                model = File(posterPath),
                imageLoader = imageLoader,
                contentDescription = attachment.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Color(0x44000000)))
        }
        // Play circle overlay
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Color(0xCC000000))
                .border(1.5.dp, Color.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(16.dp).offset(x = 2.dp)) {
                val p = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width, size.height / 2f)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(p, Color.White)
            }
        }
        // Bottom label
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Color(0x99000000))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = attachment.displayName,
                style = Dz.tiny.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            val sizeLabel = MediaPolicy.formatBytes(attachment.totalBytes)
            BasicText(
                text = when {
                    deferred && sizeLabel.isNotEmpty() -> "$sizeLabel · TAP TO LOAD"
                    deferred -> "TAP TO LOAD"
                    sizeLabel.isNotEmpty() && posterPath == null -> sizeLabel
                    else -> "VIDEO"
                },
                style = Dz.tiny.copy(color = Color(0xFFE0E7FF), fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun TypingIndicatorBubble() {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.Start) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 5.dp, bottomEnd = 18.dp))
                .background(Dz.IncomingBubble)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFF8E8E93)))
            Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFA2A2A7)))
            Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFB8B8BD)))
        }
    }
}
