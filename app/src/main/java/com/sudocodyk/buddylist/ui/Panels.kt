package com.sudocodyk.buddylist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.platform.Sounds
import com.sudocodyk.buddylist.domain.AwayMessage
import com.sudocodyk.buddylist.domain.Buddy
import com.sudocodyk.buddylist.domain.BuddyLogic
import com.sudocodyk.buddylist.domain.Presence
import com.sudocodyk.buddylist.domain.SendMethod
import com.sudocodyk.buddylist.domain.Settings
import com.sudocodyk.buddylist.domain.ThemeId
import com.sudocodyk.buddylist.domain.Transcript
import com.sudocodyk.buddylist.ui.art.AppMark
import com.sudocodyk.buddylist.ui.art.AwayBuddyIcon
import com.sudocodyk.buddylist.ui.art.BuddyIcon
import com.sudocodyk.buddylist.ui.art.GroupChatIcon
import com.sudocodyk.buddylist.ui.chrome.SunkenWell
import com.sudocodyk.buddylist.ui.chrome.WinButton
import com.sudocodyk.buddylist.ui.chrome.WinCheckbox
import com.sudocodyk.buddylist.ui.chrome.WinGroupBox
import com.sudocodyk.buddylist.ui.chrome.WinLabel
import com.sudocodyk.buddylist.ui.chrome.WinModal
import com.sudocodyk.buddylist.ui.chrome.WinRadio
import com.sudocodyk.buddylist.ui.chrome.WinTextField
import com.sudocodyk.buddylist.ui.chrome.WinWindow
import com.sudocodyk.buddylist.ui.theme.LocalWin
import com.sudocodyk.buddylist.ui.theme.WinText

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ButtonRow(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
private fun SelectRow(selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalWin.current
    Box(
        Modifier.fillMaxWidth().heightIn(min = 40.dp)
            .background(if (selected) p.selection else Color.Transparent)
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) { content() }
}

// ---- Away messages ----------------------------------------------------------------------------

@Composable
fun AwayPicker(
    messages: List<AwayMessage>,
    active: AwayMessage?,
    onAway: (AwayMessage) -> Unit,
    onBack: () -> Unit,
    onNew: () -> Unit,
    onEdit: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalWin.current
    var sel by remember { mutableStateOf(messages.indexOfFirst { it == active }.coerceAtLeast(0)) }
    WinModal("Away Message", onDismiss) {
        WinLabel("Choose an away message:", style = WinText.uiBold)
        Spacer(Modifier.height(4.dp))
        SunkenWell(Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
            LazyColumn {
                items(messages.size) { i ->
                    val m = messages[i]
                    val s = i == sel
                    SelectRow(s, { sel = i }) {
                        Column {
                            BasicText(m.label + if (m == active) "  (current)" else "", style = WinText.uiBold.copy(color = if (s) p.selectionText else Color.Black))
                            BasicText(m.text, style = WinText.small.copy(color = if (s) p.selectionText else Color(0xFF666666)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        BasicText("Away messages show only on your screen — nothing is sent to your buddies.", Modifier.padding(top = 6.dp), style = WinText.small.copy(color = Color(0xFF666666), fontStyle = FontStyle.Italic))
        ButtonRow {
            if (active != null) WinButton("I'm Back", onBack)
            WinButton("New...", onNew, minWidth = 64.dp)
            WinButton("Edit...", { if (messages.isNotEmpty()) onEdit(sel) }, minWidth = 64.dp, enabled = messages.isNotEmpty())
            WinButton("Delete", { if (messages.isNotEmpty()) { onDelete(sel); sel = 0 } }, minWidth = 64.dp, enabled = messages.isNotEmpty())
            WinButton("I'm Away", { messages.getOrNull(sel)?.let(onAway) }, isDefault = true, enabled = messages.isNotEmpty())
        }
    }
}

@Composable
fun AwayEditor(
    initial: AwayMessage?,
    myName: String,
    now: Long,
    onSave: (AwayMessage, goAway: Boolean, keep: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var text by remember { mutableStateOf(initial?.text ?: "") }
    var keep by remember { mutableStateOf(true) }
    WinModal(if (initial == null) "New Away Message" else "Edit Away Message", onDismiss, maxWidth = 420.dp) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            WinLabel("Enter label:", style = WinText.uiBold)
            WinTextField(label, { label = it.take(40) }, Modifier.fillMaxWidth(), placeholder = "e.g. Be right back")
            Spacer(Modifier.height(8.dp))
            WinLabel("Enter new Away message:", style = WinText.uiBold)
            WinTextField(text, { text = it.take(1024) }, Modifier.fillMaxWidth(), singleLine = false, minLines = 3, maxLines = 6)
            BasicText(
                "Special Characters:  %n = Screen Name of Buddy   %d = Current date   %t = Current time",
                Modifier.padding(top = 4.dp),
                style = WinText.small.copy(color = Color(0xFF444444)),
            )
            if (text.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                SunkenWell(Modifier.fillMaxWidth(), background = Color(0xFFFFFFE1)) {
                    BasicText("Preview: " + Transcript.expandAway(text, "Buddy", now), Modifier.padding(6.dp), style = WinText.ui.copy(fontStyle = FontStyle.Italic))
                }
            }
            WinCheckbox(keep, { keep = it }, "Save for later use")
            ButtonRow {
                WinButton("Cancel", onDismiss)
                WinButton("Save", { if (text.isNotBlank()) onSave(AwayMessage(label.ifBlank { text.take(20) }, text), false, true) }, enabled = text.isNotBlank())
                WinButton("I'm Away", { if (text.isNotBlank()) onSave(AwayMessage(label.ifBlank { text.take(20) }, text), true, keep) }, isDefault = true, enabled = text.isNotBlank())
            }
        }
    }
}

// ---- Buddy info / profile ---------------------------------------------------------------------

@Composable
fun BuddyInfoDialog(
    buddy: Buddy,
    groups: List<String>,
    currentAlias: String?,
    now: Long,
    onSave: (alias: String, group: String?) -> Unit,
    onSendIm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var alias by remember { mutableStateOf(currentAlias ?: "") }
    var group by remember { mutableStateOf(buddy.group) }
    WinModal("Buddy Info: ${buddy.screenName}", onDismiss, maxWidth = 420.dp) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    buddy.isGroupChat -> GroupChatIcon(size = 40.dp)
                    buddy.presence == Presence.AWAY -> AwayBuddyIcon(size = 40.dp)
                    else -> BuddyIcon(size = 40.dp, dim = buddy.presence == Presence.OFFLINE)
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    BasicText(buddy.screenName, style = WinText.uiBold.copy(fontSize = 17.sp))
                    BasicText(buddy.realName, style = WinText.ui.copy(color = Color(0xFF555555)))
                    val status = when (buddy.presence) {
                        Presence.ONLINE -> "Online"
                        Presence.AWAY -> "Away · idle ${BuddyLogic.idleLabel(buddy.idleMinutes ?: 0)}"
                        Presence.OFFLINE -> "Offline"
                    }
                    BasicText(status, style = WinText.small.copy(fontStyle = FontStyle.Italic, color = Color(0xFF555555)))
                }
            }
            WinGroupBox("Screen name", Modifier.fillMaxWidth()) {
                WinTextField(alias, { alias = it.take(32) }, Modifier.fillMaxWidth(), placeholder = if (buddy.isGroupChat) buddy.realName else "e.g. xXSk8rGrlXx")
                BasicText("Only you see this name. Leave blank for the default.", style = WinText.small.copy(color = Color(0xFF666666)))
            }
            if (!buddy.isGroupChat) {
                WinGroupBox("Group", Modifier.fillMaxWidth()) {
                    (groups + BuddyLogic.RECENT).forEach { g -> WinRadio(group == g, { group = g }, g) }
                }
            }
            WinGroupBox("Details", Modifier.fillMaxWidth()) {
                buddy.addresses.forEach { a -> BasicText(BuddyLogic.prettyAddress(a), style = WinText.ui) }
                buddy.lastIncoming?.let { BasicText("Last IM from them: ${Transcript.dayLabel(it)} ${Transcript.shortTime(it)}", style = WinText.small) }
                if (buddy.lastActivity > 0) BasicText("Last activity: ${Transcript.shortTime(buddy.lastActivity)} (${BuddyLogic.idleLabel(((now - buddy.lastActivity) / 60_000).coerceAtLeast(0))} ago)", style = WinText.small)
            }
            ButtonRow {
                WinButton("Cancel", onDismiss)
                WinButton("Send IM", onSendIm)
                WinButton("Save", { onSave(alias, if (buddy.isGroupChat) null else group) }, isDefault = true)
            }
        }
    }
}

@Composable
fun ProfileDialog(screenName: String, profile: String, onSave: (String, String) -> Unit, onDismiss: () -> Unit) {
    var sn by remember { mutableStateOf(screenName) }
    var text by remember { mutableStateOf(profile) }
    WinModal("Edit Profile", onDismiss, maxWidth = 420.dp) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            WinLabel("My screen name:", style = WinText.uiBold)
            WinTextField(sn, { sn = it.take(16) }, Modifier.fillMaxWidth())
            BasicText("Letters and numbers, up to 16 — shown in red in your IM windows.", style = WinText.small.copy(color = Color(0xFF666666)))
            Spacer(Modifier.height(8.dp))
            WinLabel("My profile:", style = WinText.uiBold)
            WinTextField(text, { text = it.take(2000) }, Modifier.fillMaxWidth(), singleLine = false, minLines = 4, maxLines = 8, placeholder = "Song lyrics, inside jokes, your favorite quote...")
            BasicText("Your profile is stored on this phone only.", style = WinText.small.copy(color = Color(0xFF666666), fontStyle = FontStyle.Italic))
            ButtonRow {
                WinButton("Cancel", onDismiss)
                WinButton("Save", { onSave(sn.ifBlank { screenName }, text) }, isDefault = true)
            }
        }
    }
}

// ---- Pickers ------------------------------------------------------------------------------------

data class ImTarget(val label: String, val detail: String, val chatGuid: String?, val address: String?)

@Composable
fun SendImDialog(targets: List<ImTarget>, onPick: (ImTarget) -> Unit, onDismiss: () -> Unit) {
    val p = LocalWin.current
    var q by remember { mutableStateOf("") }
    val filtered = remember(q, targets) {
        val t = q.trim().lowercase()
        if (t.isEmpty()) targets.take(200) else targets.filter { it.label.lowercase().contains(t) || it.detail.lowercase().contains(t) }.take(200)
    }
    val looksAddress = q.trim().let { it.contains('@') || it.count { c -> c.isDigit() } >= 7 }
    WinModal("Send Instant Message", onDismiss, maxWidth = 420.dp) {
        WinLabel("To:", style = WinText.uiBold)
        WinTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = "Screen name, contact, phone or email")
        Spacer(Modifier.height(6.dp))
        SunkenWell(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 300.dp)) {
            LazyColumn {
                if (looksAddress && filtered.none { it.address?.let { a -> BuddyLogic.normalizeAddress(a) == BuddyLogic.normalizeAddress(q) } == true }) {
                    item {
                        SelectRow(false, { onPick(ImTarget(q.trim(), q.trim(), null, q.trim())) }) {
                            BasicText("New IM to \"${q.trim()}\"", style = WinText.uiBold.copy(color = p.link))
                        }
                    }
                }
                items(filtered) { t ->
                    SelectRow(false, { onPick(t) }) {
                        Column {
                            BasicText(t.label, style = WinText.ui.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            BasicText(t.detail, style = WinText.small.copy(color = Color(0xFF777777)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        ButtonRow { WinButton("Cancel", onDismiss) }
    }
}

@Composable
fun ChatRoomsDialog(rooms: List<Buddy>, onPick: (Buddy) -> Unit, onDismiss: () -> Unit) {
    WinModal("Join Chat Room", onDismiss, maxWidth = 420.dp) {
        WinLabel("Your iMessage group chats:", style = WinText.uiBold)
        Spacer(Modifier.height(4.dp))
        SunkenWell(Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 320.dp)) {
            if (rooms.isEmpty()) BasicText("No group chats yet.", Modifier.padding(10.dp), style = WinText.ui.copy(color = Color.Gray))
            LazyColumn {
                items(rooms) { r ->
                    SelectRow(false, { onPick(r) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GroupChatIcon(size = 20.dp)
                            Spacer(Modifier.width(8.dp))
                            BasicText(r.screenName, style = WinText.ui.copy(fontSize = 14.sp, fontWeight = if (r.unread > 0) FontWeight.Bold else FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        ButtonRow { WinButton("Cancel", onDismiss) }
    }
}

/** A list of actions shown as a little menu window (long-press menus). */
@Composable
fun ActionMenu(title: String, items: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit) {
    val p = LocalWin.current
    WinModal(title, onDismiss, maxWidth = 320.dp) {
        SunkenWell(Modifier.fillMaxWidth(), background = p.face) {
            Column {
                items.forEach { (label, action) ->
                    SelectRow(false, { onDismiss(); action() }) { BasicText(label, style = WinText.ui.copy(fontSize = 14.sp)) }
                }
            }
        }
    }
}

@Composable
fun PromptDialog(title: String, label: String, initial: String, onOk: (String) -> Unit, onDismiss: () -> Unit) {
    var v by remember { mutableStateOf(initial) }
    WinModal(title, onDismiss) {
        WinLabel(label, style = WinText.uiBold)
        WinTextField(v, { v = it.take(32) }, Modifier.fillMaxWidth())
        ButtonRow {
            WinButton("Cancel", onDismiss)
            WinButton("OK", { onOk(v) }, isDefault = true)
        }
    }
}

// ---- Setup ----------------------------------------------------------------------------------------

@Composable
fun SetupWindow(
    settings: Settings,
    onSettings: ((Settings) -> Settings) -> Unit,
    groups: List<String>,
    onAddGroup: () -> Unit,
    onGroupMenu: (String) -> Unit,
    serverUrl: String,
    serverSummary: String,
    notificationsPermitted: Boolean,
    onRequestNotifications: () -> Unit,
    onTestConnection: () -> Unit,
    onSignOff: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    customSounds: Set<Sounds.Fx> = emptySet(),
    onPreviewSound: (Sounds.Fx) -> Unit = {},
    onChooseSound: (Sounds.Fx) -> Unit = {},
    onResetSound: (Sounds.Fx) -> Unit = {},
) {
    val p = LocalWin.current
    WinWindow("Buddy List Setup", modifier.fillMaxSize(), icon = { AppMark() }, onClose = onClose) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
            WinGroupBox("Sounds & Alerts", Modifier.fillMaxWidth()) {
                WinCheckbox(settings.sounds, { v -> onSettings { it.copy(sounds = v) } }, "Play sounds (IM received / sent)")
                WinCheckbox(settings.buddyAlerts, { v -> onSettings { it.copy(buddyAlerts = v) } }, "Buddy sign on / off alerts (door sounds)")
                WinCheckbox(settings.notifications, { v -> onSettings { it.copy(notifications = v) }; if (v && !notificationsPermitted) onRequestNotifications() }, "Notify me of new IMs in the background")
                if (settings.notifications && !notificationsPermitted) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText("Notifications are blocked.", Modifier.weight(1f), style = WinText.small.copy(color = Color(0xFFAA0000)))
                        WinButton("Allow", onRequestNotifications, minWidth = 64.dp)
                    }
                }
            }
            WinGroupBox("Sounds", Modifier.fillMaxWidth()) {
                BasicText(
                    if (settings.sounds) "Pick your own clip for any event, or keep the built-in sound." else "Sounds are turned off above. You can still preview them here.",
                    style = WinText.small.copy(color = Color(0xFF555555)),
                )
                Sounds.Fx.entries.forEach { fx ->
                    val custom = fx in customSounds
                    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(fx.label, Modifier.weight(1f), style = WinText.uiBold)
                            BasicText(if (custom) "Custom file" else "Built-in", style = WinText.small.copy(color = if (custom) p.link else Color(0xFF555555)))
                        }
                        Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WinButton("Play", { onPreviewSound(fx) }, minWidth = 56.dp)
                            WinButton("Choose file...", { onChooseSound(fx) }, minWidth = 100.dp)
                            WinButton("Reset", { onResetSound(fx) }, enabled = custom, minWidth = 56.dp)
                        }
                    }
                }
            }
            WinGroupBox("Buddy presence", Modifier.fillMaxWidth()) {
                BasicText("iMessage has no online status, so buddies appear Online when they've messaged you recently.", style = WinText.small.copy(color = Color(0xFF555555)))
                Stepper("Online for", "${settings.onlineMinutes} min", { onSettings { it.copy(onlineMinutes = (it.onlineMinutes - 5).coerceAtLeast(5)) } }, { onSettings { it.copy(onlineMinutes = (it.onlineMinutes + 5).coerceAtMost(240)) } })
                Stepper("Away (idle) for", "${settings.awayHours} hr", { onSettings { it.copy(awayHours = (it.awayHours - 1).coerceAtLeast(1)) } }, { onSettings { it.copy(awayHours = (it.awayHours + 1).coerceAtMost(72)) } })
            }
            WinGroupBox("Appearance", Modifier.fillMaxWidth()) {
                ThemeId.entries.forEach { t -> WinRadio(settings.theme == t, { onSettings { it.copy(theme = t) } }, t.label + when (t) { ThemeId.CLASSIC -> " (Windows 2000 gray)"; ThemeId.LUNA -> " (blue)"; ThemeId.SIDEKICK -> " (Danger OS blue)" }) }
                WinCheckbox(settings.timestamps, { v -> onSettings { it.copy(timestamps = v) } }, "Show timestamps in IM windows")
            }
            WinGroupBox("Sending", Modifier.fillMaxWidth()) {
                SendMethod.entries.forEach { m -> WinRadio(settings.sendMethod == m, { onSettings { it.copy(sendMethod = m) } }, m.label + if (m == SendMethod.AUTO) " (Private API when available)" else "") }
                BasicText("Fonts, colors and smileys are shown on your screen. Your buddies receive plain iMessage text (smileys arrive as :-) etc).", style = WinText.small.copy(color = Color(0xFF555555)))
            }
            WinGroupBox("Groups", Modifier.fillMaxWidth()) {
                groups.forEach { g ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).clickable { onGroupMenu(g) }, verticalAlignment = Alignment.CenterVertically) {
                        BasicText(g, Modifier.weight(1f), style = WinText.ui.copy(fontSize = 14.sp))
                        BasicText("Edit ›", style = WinText.small.copy(color = p.link))
                    }
                }
                Row { WinButton("Add Group...", onAddGroup) }
            }
            WinGroupBox("Server", Modifier.fillMaxWidth()) {
                BasicText(serverUrl, style = WinText.uiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                BasicText(serverSummary, style = WinText.small.copy(color = Color(0xFF555555)))
                Row(Modifier.padding(top = 6.dp)) {
                    WinButton("Test Connection", onTestConnection)
                    Spacer(Modifier.width(6.dp))
                    WinButton("Sign Off", onSignOff)
                }
            }
            BasicText(
                "Buddy List 1.0 — an unofficial, fan-made recreation of a classic 2000s instant messenger for BlueBubbles. Not affiliated with AOL, Yahoo, Apple or the BlueBubbles project. All art and sounds are original.",
                Modifier.padding(vertical = 10.dp),
                style = WinText.small.copy(color = Color(0xFF666666)),
            )
        }
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.End) { WinButton("Close", onClose, isDefault = true) }
    }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, Modifier.weight(1f), style = WinText.ui)
        WinButton("–", onMinus, minWidth = 40.dp)
        BasicText(value, Modifier.width(64.dp), style = WinText.uiBold.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center))
        WinButton("+", onPlus, minWidth = 40.dp)
    }
}

@Suppress("unused")
private fun ColumnScope.unusedFill() = Modifier.fillMaxSize()
