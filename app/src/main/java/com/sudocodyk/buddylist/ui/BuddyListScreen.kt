package com.sudocodyk.buddylist.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.app.BuddyAlert
import com.sudocodyk.buddylist.app.ConnState
import com.sudocodyk.buddylist.domain.AwayMessage
import com.sudocodyk.buddylist.domain.Buddy
import com.sudocodyk.buddylist.domain.BuddyLogic
import com.sudocodyk.buddylist.domain.BuddySection
import com.sudocodyk.buddylist.domain.Presence
import com.sudocodyk.buddylist.domain.SectionKind
import com.sudocodyk.buddylist.ui.art.AppMark
import com.sudocodyk.buddylist.ui.art.AwayBuddyIcon
import com.sudocodyk.buddylist.ui.art.AwayIcon
import com.sudocodyk.buddylist.ui.art.BuddyIcon
import com.sudocodyk.buddylist.ui.art.ChatIcon
import com.sudocodyk.buddylist.ui.art.DoorIcon
import com.sudocodyk.buddylist.ui.art.GroupChatIcon
import com.sudocodyk.buddylist.ui.art.ImIcon
import com.sudocodyk.buddylist.ui.art.InfoIcon
import com.sudocodyk.buddylist.ui.art.SetupIcon
import com.sudocodyk.buddylist.ui.art.SignOnArt
import com.sudocodyk.buddylist.ui.chrome.BevelKind
import com.sudocodyk.buddylist.ui.chrome.Disclosure
import com.sudocodyk.buddylist.ui.chrome.SunkenWell
import com.sudocodyk.buddylist.ui.chrome.ToolbarButton
import com.sudocodyk.buddylist.ui.chrome.WinMenu
import com.sudocodyk.buddylist.ui.chrome.WinMenuBar
import com.sudocodyk.buddylist.ui.chrome.WinMenuItem
import com.sudocodyk.buddylist.ui.chrome.WinScrollbar
import com.sudocodyk.buddylist.ui.chrome.WinStatusBar
import com.sudocodyk.buddylist.ui.chrome.WinTab
import com.sudocodyk.buddylist.ui.chrome.WinTabs
import com.sudocodyk.buddylist.ui.chrome.WinWindow
import com.sudocodyk.buddylist.ui.chrome.bevel
import com.sudocodyk.buddylist.ui.theme.ChromeStyle
import com.sudocodyk.buddylist.ui.theme.LocalWin
import com.sudocodyk.buddylist.ui.theme.WinText
import kotlinx.coroutines.launch

data class BuddyListActions(
    val onOpen: (String) -> Unit = {},
    val onToggleGroup: (String) -> Unit = {},
    val onSendIm: () -> Unit = {},
    val onChatRooms: () -> Unit = {},
    val onInfo: (Buddy?) -> Unit = {},
    val onAway: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onSetup: () -> Unit = {},
    val onProfile: () -> Unit = {},
    val onSignOff: () -> Unit = {},
    val onBuddyMenu: (Buddy) -> Unit = {},
    val onGroupMenu: (String) -> Unit = {},
    val onAddGroup: () -> Unit = {},
    val onAbout: () -> Unit = {},
    val onHelp: () -> Unit = {},
    val onMinimize: (() -> Unit)? = null,
)

private sealed class Row_ {
    abstract val key: String
    data class Header(val section: BuddySection, val expanded: Boolean) : Row_() { override val key = "h:" + section.key }
    data class Item(val buddy: Buddy, val sectionKey: String, val setup: Boolean) : Row_() { override val key = "b:" + sectionKey + ":" + buddy.chatGuid }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BuddyListScreen(
    myScreenName: String,
    away: AwayMessage?,
    onlineSections: List<BuddySection>,
    setupSections: List<BuddySection>,
    collapsed: Set<String>,
    connection: ConnState,
    serverHost: String,
    alert: BuddyAlert?,
    actions: BuddyListActions,
    modifier: Modifier = Modifier,
    initialTab: Int = 0,
) {
    val p = LocalWin.current
    var tab by remember { mutableStateOf(initialTab) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }

    val sections = if (tab == 0) onlineSections else setupSections
    val rows: List<Row_> = remember(sections, collapsed, tab) {
        buildList {
            for (s in sections) {
                val expanded = s.key !in collapsed
                add(Row_.Header(s, expanded))
                if (expanded) s.members.forEach { add(Row_.Item(it, s.key, tab == 1)) }
            }
        }
    }
    val selectedBuddy = (rows.firstOrNull { it.key == selectedKey } as? Row_.Item)?.buddy

    fun select(i: Int) {
        if (rows.isEmpty()) return
        val idx = i.coerceIn(0, rows.lastIndex)
        selectedKey = rows[idx].key
        scope.launch {
            val vis = listState.layoutInfo.visibleItemsInfo
            if (vis.none { it.index == idx } || vis.firstOrNull()?.index == idx || vis.lastOrNull()?.index == idx) {
                listState.animateScrollToItem((idx - 2).coerceAtLeast(0))
            }
        }
    }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val tall = maxHeight >= 640.dp
        WinWindow(
            title = "$myScreenName's Buddy List",
            icon = { AppMark() },
            modifier = Modifier.fillMaxSize(),
            onMinimize = actions.onMinimize,
        ) {
            WinMenuBar(
                listOf(
                    WinMenu("My Status", listOfNotNull(
                        WinMenuItem("Set Away Message...") { actions.onAway() },
                        if (away != null) WinMenuItem("I'm Back") { actions.onBack() } else null,
                        WinMenuItem("Edit Profile...") { actions.onProfile() },
                        WinMenuItem("Sign Off", separatorBefore = true) { actions.onSignOff() },
                    )),
                    WinMenu("People", listOf(
                        WinMenuItem("Send Instant Message...") { actions.onSendIm() },
                        WinMenuItem("Join Chat Room...") { actions.onChatRooms() },
                        WinMenuItem("Get Buddy Info", enabled = selectedBuddy != null) { actions.onInfo(selectedBuddy) },
                        WinMenuItem("Add Group...", separatorBefore = true) { actions.onAddGroup() },
                    )),
                    WinMenu("Setup", listOf(WinMenuItem("Preferences...") { actions.onSetup() })),
                    WinMenu("Help", listOf(
                        WinMenuItem("BlueBubbles Setup Help") { actions.onHelp() },
                        WinMenuItem("About Buddy List...") { actions.onAbout() },
                    )),
                )
            )
            if (tall) MiniBanner(myScreenName)
            MyStatusRow(myScreenName, away)
            WinTabs(
                listOf(WinTab("0", "Online"), WinTab("1", "List Setup")),
                selected = tab.toString(),
                onSelect = { tab = it.toInt(); selectedKey = null },
                modifier = Modifier.padding(top = 2.dp),
            )
            SunkenWell(
                Modifier.fillMaxWidth().weight(1f).padding(horizontal = 4.dp)
                    .focusRequester(focus)
                    .focusable()
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val idx = rows.indexOfFirst { it.key == selectedKey }
                        when (e.key) {
                            Key.DirectionDown, Key.J -> { select(if (idx < 0) 0 else idx + 1); true }
                            Key.DirectionUp, Key.K -> { select(if (idx < 0) 0 else idx - 1); true }
                            Key.PageDown -> { select(idx + 8); true }
                            Key.PageUp -> { select(idx - 8); true }
                            Key.MoveHome -> { select(0); true }
                            Key.MoveEnd -> { select(rows.lastIndex); true }
                            Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar -> {
                                when (val r = rows.getOrNull(idx)) {
                                    is Row_.Header -> actions.onToggleGroup(r.section.key)
                                    is Row_.Item -> actions.onOpen(r.buddy.chatGuid)
                                    null -> select(0)
                                }
                                true
                            }
                            Key.DirectionLeft -> {
                                when (val r = rows.getOrNull(idx)) {
                                    is Row_.Header -> if (r.expanded) actions.onToggleGroup(r.section.key)
                                    is Row_.Item -> rows.indexOfFirst { it is Row_.Header && it.section.key == r.sectionKey }.takeIf { it >= 0 }?.let(::select)
                                    null -> {}
                                }
                                true
                            }
                            Key.DirectionRight -> {
                                (rows.getOrNull(idx) as? Row_.Header)?.let { if (!it.expanded) actions.onToggleGroup(it.section.key) }
                                true
                            }
                            Key.I -> { actions.onInfo(selectedBuddy); true }
                            else -> false
                        }
                    },
            ) {
                Row(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.weight(1f).fillMaxHeight(), state = listState) {
                        itemsIndexed(rows, key = { _, r -> r.key }) { _, r ->
                            val sel = r.key == selectedKey
                            when (r) {
                                is Row_.Header -> GroupHeader(r.section, r.expanded, sel,
                                    onClick = { selectedKey = r.key; actions.onToggleGroup(r.section.key) },
                                    onLong = { if (r.section.kind == SectionKind.GROUP && r.section.key != BuddyLogic.RECENT) actions.onGroupMenu(r.section.key) })
                                is Row_.Item -> BuddyRow(r.buddy, sel, r.setup,
                                    onClick = { selectedKey = r.key; actions.onOpen(r.buddy.chatGuid) },
                                    onLong = { selectedKey = r.key; actions.onBuddyMenu(r.buddy) })
                            }
                        }
                    }
                    WinScrollbar(listState)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp)) {
                ToolbarButton("IM", { if (selectedBuddy != null) actions.onOpen(selectedBuddy.chatGuid) else actions.onSendIm() }, Modifier.weight(1f)) { ImIcon() }
                ToolbarButton("Chat", actions.onChatRooms, Modifier.weight(1f)) { ChatIcon() }
                ToolbarButton("Info", { actions.onInfo(selectedBuddy) }, Modifier.weight(1f)) { InfoIcon() }
                ToolbarButton("Away", actions.onAway, Modifier.weight(1f), active = away != null) { AwayIcon(active = away != null) }
                ToolbarButton("Setup", actions.onSetup, Modifier.weight(1f)) { SetupIcon() }
            }
            WinStatusBar {
                val (color, text) = when (connection) {
                    ConnState.LIVE -> Color(0xFF1FA21F) to "Connected to $serverHost"
                    ConnState.POLLING -> Color(0xFFE0B000) to "Connected (checking every 15s) · $serverHost"
                    ConnState.LOST -> Color(0xFFD01010) to "Disconnected — trying again..."
                    ConnState.OFFLINE -> Color(0xFF808080) to "Signed off"
                }
                Canvas(Modifier.size(9.dp)) { drawCircle(color); drawCircle(Color(0x66000000), style = androidx.compose.ui.graphics.drawscope.Stroke(1f)) }
                Spacer(Modifier.width(6.dp))
                BasicText(text, style = WinText.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (alert != null) {
            BuddyAlertToast(alert, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))
        }
    }
}

@Composable
private fun MiniBanner(sn: String) {
    val p = LocalWin.current
    Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp).bevel(BevelKind.THIN_SUNKEN, p).padding(1.dp).height(58.dp)) {
        SignOnArt(Modifier.fillMaxSize(), p.bannerTop, p.bannerBottom)
        Column(Modifier.align(Alignment.CenterEnd).padding(end = 10.dp), horizontalAlignment = Alignment.End) {
            BasicText("Welcome back, $sn!", style = WinText.uiBold.copy(color = Color.White, fontSize = 15.sp, shadow = androidx.compose.ui.graphics.Shadow(Color(0xFF0B2A66), androidx.compose.ui.geometry.Offset(1.5f, 1.5f), 1f)))
            BasicText("Your iMessage buddies, 2002 style", style = WinText.small.copy(color = Color(0xFFFFF3A0), shadow = androidx.compose.ui.graphics.Shadow(Color(0xFF0B2A66), androidx.compose.ui.geometry.Offset(1f, 1f), 1f)))
        }
    }
}

@Composable
private fun MyStatusRow(sn: String, away: AwayMessage?) {
    val p = LocalWin.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (away != null) AwayBuddyIcon(size = 30.dp) else BuddyIcon(size = 30.dp)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            BasicText(sn, style = WinText.uiBold.copy(fontSize = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(
                if (away != null) "Away: ${away.label}" else "Available",
                style = WinText.small.copy(color = if (away != null) Color(0xFF9A6A00) else Color(0xFF1C7A1C), fontStyle = if (away != null) FontStyle.Italic else FontStyle.Normal),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupHeader(s: BuddySection, expanded: Boolean, selected: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val p = LocalWin.current
    val fg = if (selected) p.selectionText else if (p.style == ChromeStyle.SIDEKICK) p.accent else Color.Black
    Row(
        Modifier.fillMaxWidth().heightIn(min = 34.dp)
            .background(if (selected) p.selection else Color.Transparent)
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick, onLongClick = onLong)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Disclosure(expanded, fg)
        Spacer(Modifier.width(6.dp))
        BasicText(s.header, style = WinText.uiBold.copy(fontSize = 14.sp, color = fg), maxLines = 1)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BuddyRow(b: Buddy, selected: Boolean, setup: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val p = LocalWin.current
    val baseColor = when (b.presence) {
        Presence.ONLINE -> Color.Black
        Presence.AWAY -> Color(0xFF7A7A7A)
        Presence.OFFLINE -> if (setup) Color.Black else Color(0xFF6E6E6E)
    }
    val fg = if (selected) p.selectionText else baseColor
    Row(
        Modifier.fillMaxWidth().heightIn(min = 34.dp)
            .background(if (selected) p.selection else Color.Transparent)
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick, onLongClick = onLong)
            .padding(start = 24.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            b.isGroupChat -> GroupChatIcon(size = 18.dp)
            b.presence == Presence.AWAY -> AwayBuddyIcon(size = 18.dp)
            b.presence == Presence.OFFLINE -> BuddyIcon(size = 18.dp, dim = true)
            else -> BuddyIcon(size = 18.dp)
        }
        Spacer(Modifier.width(7.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                b.screenName,
                Modifier.weight(1f, fill = false),
                style = WinText.ui.copy(fontSize = 14.sp, color = fg, fontWeight = if (b.unread > 0) FontWeight.Bold else FontWeight.Normal),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (b.unread > 0) {
                Spacer(Modifier.width(5.dp))
                BasicText("(${b.unread})", style = WinText.uiBold.copy(fontSize = 13.sp, color = if (selected) Color(0xFFFFD0D0) else Color(0xFFCC0000)))
            }
            if (setup && !b.isGroupChat && b.realName != b.screenName) {
                Spacer(Modifier.width(5.dp))
                BasicText("(${b.realName})", Modifier.weight(1f, fill = false), style = WinText.small.copy(color = if (selected) p.selectionText else Color(0xFF808080)), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!setup && b.presence == Presence.AWAY && b.idleMinutes != null) {
            BasicText("idle ${BuddyLogic.idleLabel(b.idleMinutes)}", style = WinText.small.copy(color = if (selected) p.selectionText else Color(0xFF8A8A8A), fontStyle = FontStyle.Italic))
        }
    }
}

@Composable
fun BuddyAlertToast(alert: BuddyAlert, modifier: Modifier = Modifier) {
    val p = LocalWin.current
    Row(
        modifier
            .background(Brush.verticalGradient(listOf(Color(0xFFFFFFE1), Color(0xFFFFF4B8))))
            .bevel(BevelKind.RAISED, p)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DoorIcon(open = alert.signedOn, size = 26.dp)
        Spacer(Modifier.width(8.dp))
        BasicText(
            if (alert.signedOn) "${alert.screenName} has signed on." else "${alert.screenName} has signed off.",
            style = WinText.uiBold.copy(fontSize = 14.sp),
        )
    }
}

@Suppress("unused")
private val unusedHeight = Modifier.height(0.dp)
