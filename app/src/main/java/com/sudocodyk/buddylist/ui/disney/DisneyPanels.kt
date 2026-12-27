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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import coil.ImageLoader
import coil.compose.AsyncImage
import java.io.File
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.domain.AwayMessage
import com.sudocodyk.buddylist.domain.ParkStatus
import com.sudocodyk.buddylist.domain.SearchHit
import com.sudocodyk.buddylist.domain.ServerUrlPolicy
import com.sudocodyk.buddylist.domain.SmsRole
import com.sudocodyk.buddylist.domain.SmsRoleState

@Composable
internal fun DzSheet(
    title: String,
    onClose: () -> Unit,
    fitScreen: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Dz.Scrim)
            .then(if (fitScreen) Modifier.systemBarsPadding() else Modifier)
            .clickable(onClick = onClose)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { onClose(); true } else false
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .then(if (fitScreen) Modifier.fillMaxHeight(0.88f) else Modifier)
                .clip(RoundedCornerShape(14.dp))
                .background(Dz.Surface)
                .border(1.dp, Dz.Hairline, RoundedCornerShape(14.dp))
                .clickable(enabled = false) {},
        ) {
            DzTitleBar(title = title, trailing = {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onClose)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    BasicText("Done", style = Dz.small.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
                }
            })
            content()
        }
    }
}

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
    DzSheet("People · Add Buddy", onClose) {
        Column(Modifier.padding(12.dp)) {
            DzField(
                value = query,
                onValueChange = onQuery,
                placeholder = "Name, phone number, or Apple ID",
                modifier = Modifier
                    .focusRequester(focus)
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionDown -> { if (hits.isNotEmpty()) sel = (sel + 1).coerceAtMost(hits.lastIndex); true }
                            Key.DirectionUp -> { if (hits.isNotEmpty()) sel = (sel - 1).coerceAtLeast(0); true }
                            Key.Enter, Key.NumPadEnter -> { hits.getOrNull(sel)?.let(onMessage); true }
                            else -> false
                        }
                    },
            )
            Spacer(Modifier.height(10.dp))
            if (query.isBlank()) {
                BasicText("Type a name or phone number to message or pin to My Buddies.", style = Dz.small)
            } else if (hits.isEmpty()) {
                BasicText("No matches found.", style = Dz.small)
            } else {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    itemsIndexed(hits, key = { _, h -> h.address }) { idx, hit ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (idx == sel) Dz.Selected else Dz.Surface)
                                .clickable { onMessage(hit) }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BuddyAvatar(name = hit.name, online = true, size = 34.dp, showDot = false)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                BasicText(hit.name, style = Dz.bodyBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                BasicText(hit.address + " · " + hit.source.label, style = Dz.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (!hit.isSaved) {
                                Spacer(Modifier.width(8.dp))
                                DzButton("Pin", { onAdd(hit) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Berm Away Switch sheet (local only — never sent to buddies, never an auto-reply).
 */
@Composable
fun ParkStatusSheet(
    current: AwayMessage?,
    saved: List<AwayMessage>,
    onPick: (AwayMessage?) -> Unit,
    onClose: () -> Unit,
) {
    val bermOn = !ParkStatus.isAvailable(current)
    val bermPreset = AwayMessage("Behind the Berm", "Behind the Berm")
    val presets = remember(saved) {
        val base = listOf(bermPreset) + ParkStatus.PRESETS.filterNot { ParkStatus.isAvailable(it) }
        val extra = saved.filter { s -> base.none { it.label == s.label } && !ParkStatus.isAvailable(s) }
        base + extra
    }

    DzSheet("Berm · Away Status", onClose) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Primary Berm ON/OFF Switch Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (bermOn) Dz.AimBlueLight else Dz.SurfaceAlt)
                    .border(1.5.dp, if (bermOn) Dz.IMessageBlue else Dz.Hairline, RoundedCornerShape(12.dp))
                    .clickable {
                        if (bermOn) onPick(null) else onPick(bermPreset)
                    }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    BasicText(
                        text = if (bermOn) "Behind the Berm" else "Berm Switch",
                        style = Dz.bodyBold.copy(fontSize = 16.sp, color = Dz.Ink),
                    )
                    BasicText(
                        text = if (bermOn) "Away status active on your screen only." else "Flip on when you step inside the parks.",
                        style = Dz.small.copy(color = Dz.Muted),
                    )
                }
                Spacer(Modifier.width(12.dp))
                // Clean pill toggle switch
                Box(
                    modifier = Modifier
                        .width(52.dp)
                        .height(30.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (bermOn) Dz.IMessageBlue else Dz.PaperEdge)
                        .padding(3.dp),
                    contentAlignment = if (bermOn) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                }
            }

            // Clear non-auto-reply guarantee
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Dz.SurfaceAlt)
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = "Local only — never sent to buddies and never sends an auto-reply.",
                    style = Dz.tiny.copy(color = Dz.Muted, fontWeight = FontWeight.Medium),
                )
            }

            // Optional Berm location presets
            BasicText(
                text = "QUICK STATUS",
                style = Dz.tiny.copy(color = Dz.AimBlueDeep, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Available (Berm Off)
                BermOptionRow(
                    label = "Available (Berm Off)",
                    selected = !bermOn,
                    onClick = { onPick(null) },
                )
                presets.forEach { preset ->
                    BermOptionRow(
                        label = preset.label,
                        selected = bermOn && current?.label == preset.label,
                        onClick = { onPick(preset) },
                    )
                }
            }
        }
    }
}

@Composable
private fun BermOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) Dz.Selected else Dz.Surface)
            .border(1.dp, if (selected) Dz.IMessageBlue else Dz.Hairline, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(if (selected) Dz.IMessageBlue else Dz.Surface)
                .border(1.5.dp, if (selected) Dz.IMessageBlue else Dz.PaperEdge, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(6.dp).clip(CircleShape).background(Color.White))
        }
        Spacer(Modifier.width(10.dp))
        BasicText(
            text = label,
            style = Dz.body.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) Dz.AimBlueDeep else Dz.Ink,
            ),
        )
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
    val offLanWarning = remember(ui.serverUrl) { ServerUrlPolicy.offLanHttpWarning(ui.serverUrl) }
    val transportLabel = remember(ui.serverUrl) { ServerUrlPolicy.transportLabel(ui.serverUrl) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Dz.SurfaceAlt)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { actions.onBack(); true } else false
            },
    ) {
        DzTitleBar(
            title = "Server & Settings",
            subtitle = "Buddy List v2.0.2",
            onBack = actions.onBack,
            extendBehindStatusBar = true,
        )
        val setupState = rememberLazyListState()
        LazyColumn(
            modifier = Modifier.weight(1f).padding(10.dp).snapBottomEdge(setupState),
            state = setupState,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. BlueBubbles Server & Pre-EPCOT Encryption Check
            item {
                DzCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText("BlueBubbles (iMessage)", style = Dz.heading, modifier = Modifier.weight(1f))
                        val on = ui.imessage == ImessageStatus.LIVE || ui.imessage == ImessageStatus.POLLING
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (on) Dz.OnlineGreen else if (ui.imessage == ImessageStatus.LOST) Dz.Burgundy else Dz.Muted)
                        )
                        Spacer(Modifier.width(6.dp))
                        BasicText(ui.imessage.label, style = Dz.tiny.copy(fontWeight = FontWeight.SemiBold))
                    }
                    Spacer(Modifier.height(7.dp))

                    BasicText("Server URL (HTTPS or Tailscale recommended)", style = Dz.small.copy(fontWeight = FontWeight.SemiBold, color = Dz.Ink))
                    Spacer(Modifier.height(4.dp))
                    DzField(
                        value = ui.serverUrl,
                        onValueChange = actions.onServerUrl,
                        placeholder = "https://your-mac.ts.net or https://your-server.ngrok.app",
                        keyboardType = KeyboardType.Uri,
                    )

                    // Transport security pill
                    // The amber Off-LAN Encryption Warning card carries the warning alone; only show the pill for safe transports.
                    if (transportLabel != null && offLanWarning == null) {
                        Spacer(Modifier.height(8.dp))
                        val isSafe = offLanWarning == null
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isSafe) Dz.SafeBg else Dz.WarningBg)
                                .border(1.dp, if (isSafe) Dz.OnlineGreen.copy(alpha = 0.4f) else Dz.WarningBorder, RoundedCornerShape(6.dp))
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                text = (if (isSafe) "🔒 " else "⚠ ") + transportLabel,
                                style = Dz.tiny.copy(
                                    color = if (isSafe) Dz.SafeInk else Dz.WarningInk,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                    }

                    // Clear non-blocking off-LAN plain HTTP warning
                    if (offLanWarning != null) {
                        Spacer(Modifier.height(8.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Dz.WarningBg)
                                .border(1.5.dp, Dz.WarningBorder, RoundedCornerShape(8.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            BasicText(
                                text = "Off-LAN Encryption Warning",
                                style = Dz.small.copy(color = Dz.WarningInk, fontWeight = FontWeight.SemiBold),
                            )
                            BasicText(
                                text = offLanWarning,
                                style = Dz.tiny.copy(color = Dz.WarningInk, lineHeight = 16.sp),
                            )
                        }
                    }

                    Spacer(Modifier.height(7.dp))
                    BasicText("Server Password", style = Dz.small.copy(fontWeight = FontWeight.SemiBold, color = Dz.Ink))
                    Spacer(Modifier.height(4.dp))
                    DzField(ui.password, actions.onPassword, "BlueBubbles password", password = true)

                    Spacer(Modifier.height(8.dp))
                    DzCheck("Remember password (encrypted)", ui.savePassword, actions.onSavePassword)
                    DzCheck("Sign on automatically", ui.autoLogin, actions.onAutoLogin)

                    if (!ui.serverSummary.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        BasicText(ui.serverSummary, style = Dz.tiny)
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (ui.imessage == ImessageStatus.OFF) DzButton("Sign On", actions.onSignOn, primary = true)
                        else DzButton("Sign Off", actions.onSignOff)
                        DzButton("Test Connection", actions.onTest)
                    }
                }
            }

            // 2. Default SMS & Permissions
            item {
                DzCard {
                    BasicText("SMS & MMS", style = Dz.heading)
                    Spacer(Modifier.height(4.dp))
                    BasicText(SmsRole.label(ui.smsRole), style = Dz.small)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (ui.smsRole == SmsRoleState.NOT_DEFAULT) {
                            DzButton("Set as Default SMS App", actions.onSetDefaultSms, primary = true)
                        }
                        if (!ui.smsPermissions || !ui.contactsPermission) {
                            DzButton("Grant Permissions", actions.onGrantPermissions)
                        }
                    }
                }
            }

            // 3. Sounds (Classic AIM door sounds + Dan's Disney Chime)
            item {
                DzCard {
                    BasicText("Sounds & Alerts", style = Dz.heading)
                    Spacer(Modifier.height(6.dp))
                    DzCheck("Play sounds (AIM doors + Dan's Disney chime)", ui.sounds, actions.onSounds)
                    DzCheck("Notifications when in background", ui.notifications, actions.onNotifications)
                    Spacer(Modifier.height(6.dp))
                    ui.soundRows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(row.label, style = Dz.small.copy(color = Dz.Ink), modifier = Modifier.weight(1f))
                            DzButton("Play", { actions.onPlaySound(row.key) })
                            Spacer(Modifier.width(6.dp))
                            DzButton(if (row.custom) "Change" else "Custom", { actions.onChooseSound(row.key) })
                            if (row.custom) {
                                Spacer(Modifier.width(6.dp))
                                DzButton("Reset", { actions.onResetSound(row.key) })
                            }
                        }
                    }
                }
            }

            // 4. Profile & Durable Buddy List
            item {
                DzCard {
                    BasicText("Profile & Saved Buddies", style = Dz.heading)
                    Spacer(Modifier.height(6.dp))
                    BasicText("Your Name", style = Dz.small.copy(color = Dz.Ink, fontWeight = FontWeight.SemiBold))
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DzField(name, { name = it }, "Cody", modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        DzButton("Save", { actions.onScreenName(name) }, primary = true)
                    }
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        text = ui.buddyCount.toString() + " pinned buddies backed up automatically.",
                        style = Dz.tiny,
                    )
                }
            }
        }
    }
}

@Composable
fun DzDialog(
    title: String,
    message: String,
    buttons: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit,
) {
    DzSheet(title, onDismiss) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BasicText(message, style = Dz.body)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                buttons.forEachIndexed { idx, (label, action) ->
                    if (idx > 0) Spacer(Modifier.width(8.dp))
                    DzButton(label, action, primary = idx == buttons.lastIndex)
                }
            }
        }
    }
}

data class ShareBuddyTarget(
    val key: String,
    val name: String,
    val subtitle: String,
    val pinned: Boolean,
)

/**
 * Two-tap Share-to-Buddy-List picker: shows a preview of the shared photo at the top and lists
 * Cody's pinned buddies (like Dan) first, followed by recent chats. Tapping a buddy sends immediately.
 */
@Composable
fun ShareImagePickerSheet(
    filePath: String,
    fileName: String,
    targets: List<ShareBuddyTarget>,
    imageLoader: ImageLoader,
    onPick: (String) -> Unit,
    onClose: () -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    val visible = remember(targets, filter) {
        val q = filter.trim().lowercase()
        if (q.isEmpty()) targets
        else targets.filter { it.name.lowercase().contains(q) || it.subtitle.lowercase().contains(q) }
    }

    DzSheet("Send Photo To…", onClose) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Dz.SurfaceAlt)
                    .border(1.dp, Dz.Hairline, RoundedCornerShape(10.dp))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = File(filePath),
                    contentDescription = fileName,
                    imageLoader = imageLoader,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Dz.Hairline),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(
                        text = fileName,
                        style = Dz.bodyBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    BasicText(
                        text = "Tap a buddy to resize & send via iMessage",
                        style = Dz.tiny,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            DzField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = "Filter buddies…",
                modifier = Modifier.fillMaxWidth(),
            )

            if (visible.isEmpty()) {
                BasicText(
                    text = "No buddies match that search.",
                    style = Dz.small,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(visible) { _, t ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Dz.Surface)
                                .clickable { onPick(t.key) }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BuddyAvatar(name = t.name, online = t.pinned, size = 34.dp, showDot = t.pinned)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                BasicText(t.name, style = Dz.bodyBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                BasicText(t.subtitle, style = Dz.tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            DzButton("Send", { onPick(t.key) }, primary = t.pinned)
                        }
                    }
                }
            }
        }
    }
}
