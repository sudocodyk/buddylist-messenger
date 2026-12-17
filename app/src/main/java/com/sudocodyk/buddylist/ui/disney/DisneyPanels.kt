package com.sudocodyk.buddylist.ui.disney

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.domain.AwayMessage
import com.sudocodyk.buddylist.domain.BuddyLogic
import com.sudocodyk.buddylist.domain.ParkStatus
import com.sudocodyk.buddylist.domain.SearchHit
import com.sudocodyk.buddylist.domain.SmsRole
import com.sudocodyk.buddylist.domain.SmsRoleState

@Composable
fun DzField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    onKey: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null,
    focusRequester: FocusRequester? = null,
) {
    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (tfv.text != value) tfv = TextFieldValue(value, TextRange(value.length))
    val shape = RoundedCornerShape(7.dp)
    var m = modifier.fillMaxWidth().heightIn(min = 40.dp).clip(shape).background(Color.White).border(1.5.dp, Dz.Gold, shape).padding(horizontal = 10.dp, vertical = 9.dp)
    if (focusRequester != null) m = m.focusRequester(focusRequester)
    if (onKey != null) m = m.onPreviewKeyEvent { onKey(it) }
    BasicTextField(
        value = tfv,
        onValueChange = { tfv = it; onChange(it.text) },
        modifier = m,
        textStyle = Dz.body.copy(fontSize = 15.sp),
        singleLine = singleLine,
        cursorBrush = SolidColor(Dz.Navy),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType),
        decorationBox = { inner ->
            Box {
                if (tfv.text.isEmpty()) BasicText(placeholder, style = Dz.body.copy(color = Dz.Muted, fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            }
        },
    )
}

/** Add Buddy / New Message: the only place the phonebook is searchable. Nothing is added until Cody says so. */
@Composable
fun AddBuddySheet(
    query: String,
    hits: List<SearchHit>,
    onQuery: (String) -> Unit,
    onMessage: (SearchHit) -> Unit,
    onAdd: (SearchHit) -> Unit,
    onClose: () -> Unit,
) {
    var sel by remember { mutableIntStateOf(0) }
    if (sel > hits.lastIndex) sel = 0
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    DzSheet("Add Buddy · New Message", onClose) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            DzField(
                query, onQuery, "Type a name, number or email", focusRequester = focus,
                onKey = { e ->
                    if (e.type != KeyEventType.KeyDown) false else when (e.key) {
                        Key.Enter, Key.NumPadEnter -> { hits.getOrNull(sel)?.let(onMessage); true }
                        Key.DirectionDown -> { if (sel < hits.lastIndex) sel++; true }
                        Key.DirectionUp -> { if (sel > 0) sel--; true }
                        Key.Escape -> { onClose(); true }
                        else -> false
                    }
                },
            )
        }
        if (query.isBlank()) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
                BasicText(
                    "Start typing to find anyone in your contacts or chats. Choose Add to Buddy List to keep them pinned at the top, so you never type their name again.",
                    Modifier.weight(1f).padding(bottom = 10.dp, end = 8.dp), style = Dz.small,
                )
                StandingGoofy(70.dp)
            }
        } else if (hits.isEmpty()) {
            BasicText("No matches for \"$query\". Type a full phone number or email to message someone new.", Modifier.padding(horizontal = 14.dp, vertical = 12.dp), style = Dz.small)
        } else {
            val hitsState = rememberLazyListState()
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).snapBottomEdge(hitsState), state = hitsState) {
                itemsIndexed(hits, key = { _, h -> h.address }) { i, h ->
                    Row(
                        Modifier.fillMaxWidth().background(if (i == sel) Dz.Selected else Dz.Cream).clickable { sel = i; onMessage(h) }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BuddyBadge(h.name, 32.dp, pinned = h.isSaved)
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            BasicText(h.name, style = Dz.bodyBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            BasicText(BuddyLogic.prettyAddress(h.address) + " · " + h.source.label, style = Dz.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(6.dp))
                        if (h.isSaved) DzPill("On list", Dz.Gold, outlined = true) else DzButton("+ Add", { onAdd(h) }, primary = true, compact = true)
                    }
                }
            }
            Spacer(Modifier.size(4.dp))
        }
        KeyHints(listOf("ENTER" to "Message", "↑↓" to "Choose", "ESC" to "Close"))
    }
}

/** Park status picker. Statuses are display-only and never sent to anyone. */
@Composable
fun ParkStatusSheet(current: AwayMessage?, saved: List<AwayMessage>, onPick: (AwayMessage?) -> Unit, onClose: () -> Unit) {
    var custom by remember { mutableStateOf<String?>(null) }
    val options = (ParkStatus.PRESETS + saved.filter { s -> ParkStatus.PRESETS.none { it.label == s.label } })
    DzSheet("Park Status", onClose) {
        val parkState = rememberLazyListState()
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).snapBottomEdge(parkState), state = parkState) {
            item {
            Row(Modifier.fillMaxWidth().background(Dz.Paper).padding(start = 12.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // Note centred against Goofy (he keeps standing on the gold floor line).
                BasicText(
                    "Only you see this. It's never sent to your buddies.",
                    Modifier.weight(1f).padding(end = 8.dp), style = Dz.small.copy(color = Dz.Navy),
                )
                StandingGoofy(58.dp)
            }
            GoldRule(1.dp)
            }
            items(options) { o ->
                val on = if (ParkStatus.isAvailable(o)) ParkStatus.isAvailable(current) else current?.label == o.label
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(if (ParkStatus.isAvailable(o)) null else o) }.heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(18.dp).clip(CircleShape).border(1.5.dp, Dz.Gold, CircleShape).background(Dz.Paper), contentAlignment = Alignment.Center) {
                        if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(Dz.Navy))
                    }
                    Spacer(Modifier.width(10.dp))
                    BasicText(o.label, Modifier.weight(1f), style = if (on) Dz.bodyBold.copy(color = Dz.Navy) else Dz.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            item {
            val c = custom
            if (c == null) {
                Row(Modifier.fillMaxWidth().clickable { custom = "" }.heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) { BasicText("+", style = Dz.bodyBold.copy(color = Dz.Gold, fontSize = 18.sp)) }
                    Spacer(Modifier.width(2.dp))
                    BasicText("Custom...", style = Dz.body.copy(color = Dz.Navy))
                }
            } else {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    DzField(c, { custom = it.take(40) }, "e.g. Dole Whip break")
                    Spacer(Modifier.size(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DzButton("Use status", { val t = c.trim(); if (t.isNotEmpty()) onPick(AwayMessage(t, t)) }, primary = true, enabled = c.isNotBlank())
                        DzButton("Cancel", { custom = null })
                    }
                }
            }
            Spacer(Modifier.size(8.dp))
            }
        }
    }
}

data class SetupUi(
    val smsRole: SmsRoleState,
    val smsPermissions: Boolean,
    val contactsPermission: Boolean,
    val serverUrl: String,
    val password: String,
    val savePassword: Boolean,
    val autoLogin: Boolean,
    val trustSelfSigned: Boolean,
    val imessage: ImessageStatus,
    val serverSummary: String?,
    val screenName: String,
    val sounds: Boolean,
    val notifications: Boolean,
    val soundRows: List<SoundRow>,
    val buddyCount: Int,
)

data class SoundRow(val key: String, val label: String, val custom: Boolean)

class SetupActions(
    val onBack: () -> Unit = {},
    val onSetDefaultSms: () -> Unit = {},
    val onGrantPermissions: () -> Unit = {},
    val onServerUrl: (String) -> Unit = {},
    val onPassword: (String) -> Unit = {},
    val onSavePassword: () -> Unit = {},
    val onAutoLogin: () -> Unit = {},
    val onTrustSelfSigned: () -> Unit = {},
    val onSignOn: () -> Unit = {},
    val onSignOff: () -> Unit = {},
    val onTest: () -> Unit = {},
    val onScreenName: (String) -> Unit = {},
    val onSounds: () -> Unit = {},
    val onNotifications: () -> Unit = {},
    val onPlaySound: (String) -> Unit = {},
    val onChooseSound: (String) -> Unit = {},
    val onResetSound: (String) -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetupScreen(ui: SetupUi, actions: SetupActions) {
    var name by remember { mutableStateOf(ui.screenName) }
    Column(Modifier.fillMaxSize().background(Dz.Cream).onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { actions.onBack(); true } else false }) {
        DzTitleBar("Setup · Buddy List", onBack = actions.onBack)
        val setupState = rememberLazyListState()
        LazyColumn(Modifier.weight(1f).padding(10.dp).snapBottomEdge(setupState), state = setupState, verticalArrangement = Arrangement.spacedBy(0.dp)) {
            item { DzCard {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f).padding(bottom = 4.dp)) {
                        BasicText("Texting (SMS)", style = Dz.heading)
                        Spacer(Modifier.size(2.dp))
                        BasicText(SmsRole.label(ui.smsRole), style = Dz.body.copy(color = if (ui.smsRole == SmsRoleState.DEFAULT) Dz.SmsGreen else Dz.Navy))
                    }
                    StandingGoofy(56.dp)
                }
                GoldRule(1.dp)
                Spacer(Modifier.size(8.dp))
                when (ui.smsRole) {
                    SmsRoleState.NOT_DEFAULT -> {
                        BasicText("Make Buddy List your default SMS app to send and receive regular texts right here, even without iMessage.", style = Dz.small)
                        Spacer(Modifier.size(8.dp))
                        DzButton("Set as Default SMS App", actions.onSetDefaultSms, primary = true)
                    }
                    SmsRoleState.DEFAULT -> BasicText("New texts arrive in Buddy List and are saved to your phone's message storage.", style = Dz.small)
                    SmsRoleState.UNAVAILABLE -> BasicText("This device can't send SMS.", style = Dz.small)
                }
                if (ui.smsRole != SmsRoleState.UNAVAILABLE && (!ui.smsPermissions || !ui.contactsPermission)) {
                    Spacer(Modifier.size(8.dp))
                    BasicText(
                        if (!ui.smsPermissions) "SMS access isn't allowed yet." else "Allow Contacts so names show and Add Buddy can search your phonebook.",
                        style = Dz.small.copy(color = Dz.Burgundy),
                    )
                    Spacer(Modifier.size(6.dp))
                    DzButton("Allow SMS & Contacts", actions.onGrantPermissions)
                }
            } }
            item { SetupPart(Part.TOP) {
                BasicText("iMessage via BlueBubbles", style = Dz.heading)
                BasicText("Optional. Texting works without it.", style = Dz.small)
                Spacer(Modifier.size(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val on = ui.imessage == ImessageStatus.LIVE || ui.imessage == ImessageStatus.POLLING
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (on) Dz.SmsGreen else if (ui.imessage == ImessageStatus.LOST) Dz.Burgundy else Dz.Muted))
                    Spacer(Modifier.width(7.dp))
                    BasicText(ui.imessage.label + (ui.serverSummary?.let { " · $it" } ?: ""), Modifier.weight(1f), style = Dz.body.copy(fontSize = 13.5.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.size(8.dp))
            } }
            item { SetupPart(Part.MIDDLE) {
                BasicText("Server address", style = Dz.tiny.copy(color = Dz.Navy, fontWeight = FontWeight.SemiBold))
                DzField(ui.serverUrl, actions.onServerUrl, "https://your-server.ngrok.app", keyboardType = KeyboardType.Uri)
                val insecure = ui.serverUrl.isNotBlank() && com.sudocodyk.buddylist.data.BlueBubblesClient.validate(ui.serverUrl) == com.sudocodyk.buddylist.domain.ServerUrlPolicy.HTTPS_REQUIRED
                if (insecure) {
                    Spacer(Modifier.size(4.dp))
                    BasicText(
                        "Plain http:// only works for servers on your home network or Tailscale. Use this server's https:// address.",
                        style = Dz.small.copy(color = Dz.Burgundy, fontWeight = FontWeight.SemiBold),
                    )
                }
                Spacer(Modifier.size(6.dp))
            } }
            item { SetupPart(Part.MIDDLE) {
                BasicText("Server password", style = Dz.tiny.copy(color = Dz.Navy, fontWeight = FontWeight.SemiBold))
                DzField(ui.password, actions.onPassword, "Password", password = true)
                Spacer(Modifier.size(4.dp))
            } }
            item { SetupPart(Part.MIDDLE) {
                DzCheck(ui.savePassword, "Remember password (encrypted on this phone)", actions.onSavePassword)
            } }
            item { SetupPart(Part.MIDDLE) {
                DzCheck(ui.autoLogin, "Sign on automatically", actions.onAutoLogin)
            } }
            item { SetupPart(Part.MIDDLE) {
                DzCheck(ui.trustSelfSigned, "Trust a self-signed certificate", actions.onTrustSelfSigned)
            } }
            item { SetupPart(Part.BOTTOM) {
                Spacer(Modifier.size(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (ui.imessage == ImessageStatus.OFF) DzButton("Sign On", actions.onSignOn, primary = true)
                    else {
                        DzButton("Sign Off", actions.onSignOff)
                        DzButton("Test Connection", actions.onTest)
                    }
                }
            } }
            item { Spacer(Modifier.size(10.dp)) }
            item { DzCard {
                BasicText("Your Buddy List", style = Dz.heading)
                BasicText("${ui.buddyCount} saved " + (if (ui.buddyCount == 1) "buddy" else "buddies") + ", kept on this phone through sign-offs, reconnects and restarts.", style = Dz.small)
                Spacer(Modifier.size(8.dp))
                BasicText("Screen name", style = Dz.tiny.copy(color = Dz.Navy, fontWeight = FontWeight.SemiBold))
                DzField(name, { name = it.take(16) }, "CodyH")
                Spacer(Modifier.size(6.dp))
                DzButton("Save Screen Name", { actions.onScreenName(name) }, enabled = name.isNotBlank() && name != ui.screenName)
                Spacer(Modifier.size(4.dp))
                DzCheck(ui.notifications, "Notify me about new messages", actions.onNotifications)
            } }
            item { Spacer(Modifier.size(10.dp)) }
            item { DzCard {
                BasicText("Sounds", style = Dz.heading)
                DzCheck(ui.sounds, "Play Buddy List sounds", actions.onSounds)
                ui.soundRows.forEach { s ->
                    Spacer(Modifier.size(4.dp))
                    BasicText(s.label + if (s.custom) " (your file)" else "", style = Dz.bodyBold.copy(fontSize = 14.sp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        DzButton("Play", { actions.onPlaySound(s.key) }, compact = true)
                        DzButton("Choose...", { actions.onChooseSound(s.key) }, compact = true)
                        if (s.custom) DzButton("Reset", { actions.onResetSound(s.key) }, compact = true)
                    }
                }
            } }
            item { Spacer(Modifier.size(10.dp)) }
            item { BasicText(
                "Buddy List · Disney Edition. A fan-made messenger for Cody's phone. Not affiliated with Disney, AOL, Apple or BlueBubbles.",
                Modifier.padding(horizontal = 6.dp, vertical = 4.dp), style = Dz.tiny,
            ) }
        }
    }
}

/** Disney Edition message box. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DzDialog(title: String, message: String, buttons: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    DzSheet(title, onDismiss) {
        Column(Modifier.padding(14.dp)) {
            BasicText(message, style = Dz.body)
            Spacer(Modifier.size(12.dp))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                buttons.forEachIndexed { i, (label, act) -> DzButton(label, act, primary = i == 0) }
            }
        }
    }
}

private enum class Part { TOP, MIDDLE, BOTTOM }

/** One slice of a settings card. Splitting a card into slices lets the Setup list hide a whole slice instead of cutting it at the screen edge. */
@Composable
private fun SetupPart(part: Part, content: @Composable ColumnScope.() -> Unit) {
    val r = 9.dp
    val shape = when (part) {
        Part.TOP -> RoundedCornerShape(topStart = r, topEnd = r)
        Part.BOTTOM -> RoundedCornerShape(bottomStart = r, bottomEnd = r)
        Part.MIDDLE -> RoundedCornerShape(0.dp)
    }
    val edge = Dz.PaperEdge
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Dz.Paper)
            .drawBehind {
                val w = 1.dp.toPx()
                val rr = r.toPx()
                val h = size.height
                val wd = size.width
                drawLine(edge, Offset(w / 2, 0f), Offset(w / 2, h), w)
                drawLine(edge, Offset(wd - w / 2, 0f), Offset(wd - w / 2, h), w)
                if (part == Part.TOP) {
                    drawLine(edge, Offset(rr, w / 2), Offset(wd - rr, w / 2), w)
                    drawArc(edge, 180f, 90f, false, Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(2 * rr, 2 * rr), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                    drawArc(edge, 270f, 90f, false, Offset(wd - 2 * rr - w / 2, w / 2), androidx.compose.ui.geometry.Size(2 * rr, 2 * rr), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                }
                if (part == Part.BOTTOM) {
                    drawLine(edge, Offset(rr, h - w / 2), Offset(wd - rr, h - w / 2), w)
                    drawArc(edge, 90f, 90f, false, Offset(w / 2, h - 2 * rr - w / 2), androidx.compose.ui.geometry.Size(2 * rr, 2 * rr), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                    drawArc(edge, 0f, 90f, false, Offset(wd - 2 * rr - w / 2, h - 2 * rr - w / 2), androidx.compose.ui.geometry.Size(2 * rr, 2 * rr), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                }
            }
            .padding(
                start = 12.dp, end = 12.dp,
                top = if (part == Part.TOP) 9.dp else 0.dp,
                bottom = if (part == Part.BOTTOM) 9.dp else 0.dp,
            ),
        content = content,
    )
}
