package com.sudocodyk.buddylist.ui.disney

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.domain.AwayMessage
import com.sudocodyk.buddylist.domain.BuddyHome
import com.sudocodyk.buddylist.domain.BuddyHomeBuilder
import com.sudocodyk.buddylist.domain.Channel
import com.sudocodyk.buddylist.domain.HomeRow
import com.sudocodyk.buddylist.domain.ParkStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class ImessageStatus(val label: String) {
    OFF("iMessage off"), CONNECTING("Signing on..."), LIVE("iMessage live"), POLLING("iMessage on"), LOST("iMessage reconnecting")
}

data class HomeUi(
    val myName: String,
    val status: AwayMessage?,
    val home: BuddyHome,
    val myCollapsed: Boolean,
    val recentCollapsed: Boolean,
    val showSmsBanner: Boolean,
    val imessage: ImessageStatus,
    val now: Long,
    val alert: String? = null,
)

class HomeActions(
    val onOpen: (HomeRow) -> Unit = {},
    val onPin: (HomeRow) -> Unit = {},
    val onUnpin: (HomeRow) -> Unit = {},
    val onMove: (HomeRow, Int) -> Unit = { _, _ -> },
    val onToggleSection: (String) -> Unit = {},
    val onAddBuddy: (String) -> Unit = {},
    val onStatus: () -> Unit = {},
    val onSetup: () -> Unit = {},
    val onSetDefaultSms: () -> Unit = {},
)

const val SECTION_MINE = "My Buddies"
const val SECTION_RECENT = "Recent Chats"

fun rowTime(ts: Long, now: Long): String {
    if (ts <= 0) return ""
    val a = Calendar.getInstance().apply { timeInMillis = ts }
    val b = Calendar.getInstance().apply { timeInMillis = now }
    val sameDay = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    if (sameDay) return SimpleDateFormat("h:mm a", Locale.US).format(Date(ts))
    b.add(Calendar.DAY_OF_YEAR, -1)
    if (a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)) return "Yesterday"
    return SimpleDateFormat("MMM d", Locale.US).format(Date(ts))
}

fun primaryChannel(row: HomeRow): Channel? =
    row.saved?.channel?.takeIf { it in row.channels } ?: row.channels.firstOrNull { it == Channel.IMESSAGE } ?: row.channels.firstOrNull()

@Composable
fun BuddyListHome(ui: HomeUi, actions: HomeActions) {
    val mine = if (ui.myCollapsed) emptyList() else ui.home.myBuddies
    val recent = if (ui.recentCollapsed) emptyList() else ui.home.recent
    val flat = mine + recent
    var sel by remember { mutableIntStateOf(0) }
    if (sel > flat.lastIndex) sel = flat.lastIndex.coerceAtLeast(0)
    val focus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(
        Modifier.fillMaxSize().background(Dz.Cream)
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> { if (sel < flat.lastIndex) sel++; true }
                    Key.DirectionUp -> { if (sel > 0) sel--; true }
                    Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> { flat.getOrNull(sel)?.let(actions.onOpen); true }
                    Key.N, Key.Slash, Key.Plus -> { actions.onAddBuddy(""); true }
                    Key.P -> { flat.getOrNull(sel)?.let { if (it.isPinned) actions.onUnpin(it) else actions.onPin(it) }; true }
                    Key.S -> { actions.onStatus(); true }
                    Key.Comma -> { actions.onSetup(); true }
                    else -> {
                        val ch = e.utf16CodePoint.toChar()
                        if (ch.isLetterOrDigit()) { actions.onAddBuddy(ch.toString()); true } else false
                    }
                }
            },
    ) {
        DzTitleBar("Buddy List · Walt Disney World")
        ProfileHeader(ui, actions)
        if (ui.showSmsBanner) SmsBanner(actions.onSetDefaultSms)
        if (ui.imessage == ImessageStatus.OFF || ui.imessage == ImessageStatus.LOST) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = actions.onSetup).padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (ui.imessage == ImessageStatus.LOST) Dz.Burgundy else Dz.Muted))
                Spacer(Modifier.width(8.dp))
                BasicText(
                    if (ui.imessage == ImessageStatus.LOST) "iMessage is reconnecting. SMS still works." else "iMessage is off. Texting works now; sign on in Setup for iMessage.",
                    Modifier.weight(1f), style = Dz.small, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().snapBottomEdge(listState), state = listState) {
            item(key = "h-mine") {
                SectionHeader(SECTION_MINE, "${ui.home.myBuddies.size}", ui.myCollapsed) { actions.onToggleSection(SECTION_MINE) }
            }
            if (!ui.myCollapsed && ui.home.myBuddies.isEmpty()) {
                item(key = "mine-empty") {
                    BasicText(
                        "Nobody pinned yet. Press N or + Add Buddy, or pin someone from Recent Chats, and they'll stay right here.",
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = Dz.small,
                    )
                }
            }
            items(mine, key = { "m-" + it.rowKey }) { row ->
                val i = flat.indexOf(row)
                BuddyRow(row, ui.now, selected = i == sel, onClick = { sel = i; actions.onOpen(row) }, trailing = null)
            }
            item(key = "h-recent") {
                SectionHeader(SECTION_RECENT, "${ui.home.recent.size}", ui.recentCollapsed) { actions.onToggleSection(SECTION_RECENT) }
            }
            if (!ui.recentCollapsed && ui.home.recent.isEmpty()) {
                item(key = "recent-empty") { BasicText("No recent chats yet.", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = Dz.small) }
            }
            items(recent, key = { "r-" + it.rowKey }) { row ->
                val i = flat.indexOf(row)
                BuddyRow(row, ui.now, selected = i == sel, onClick = { sel = i; actions.onOpen(row) }, trailing = {
                    if (row.conversation?.isGroup != true) DzButton("Pin", { actions.onPin(row) }, compact = true)
                })
            }
            if (!ui.recentCollapsed && ui.home.moreRecent > 0) {
                item(key = "more") {
                    BasicText(
                        "Showing your ${BuddyHomeBuilder.RECENT_CAP} latest chats. Find anyone else with + Add Buddy.",
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = Dz.tiny,
                    )
                }
            }
        }
        GoldRule(1.5.dp)
        Row(Modifier.fillMaxWidth().background(Dz.Cream).padding(horizontal = 8.dp, vertical = if (LocalDensity.current.fontScale > 1.2f) 2.dp else 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DzButton("+ Add Buddy", { actions.onAddBuddy("") }, Modifier.weight(1.3f), primary = true)
            DzButton("Status", actions.onStatus, Modifier.weight(1f))
            DzButton("Setup", actions.onSetup, Modifier.weight(1f))
        }
        KeyHints(listOf("N" to "Add buddy", "P" to "Pin", "S" to "Status", "ENTER" to "Open"))
    }
}

@Composable
private fun ProfileHeader(ui: HomeUi, actions: HomeActions) {
    Box(Modifier.fillMaxWidth().background(Dz.Paper)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 3.dp), verticalAlignment = Alignment.Bottom) {
            Row(Modifier.weight(1f).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(ui.myName, style = Dz.title.copy(color = Dz.Navy, fontSize = 19.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(10.dp))
                val shape = RoundedCornerShape(50)
                val avail = ParkStatus.isAvailable(ui.status)
                Row(
                    Modifier.weight(1f, fill = false).clip(shape).background(Dz.Cream).border(1.5.dp, Dz.Gold, shape).clickable(onClick = actions.onStatus).padding(horizontal = 10.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (avail) Dz.SmsGreen else Dz.Gold))
                    Spacer(Modifier.width(6.dp))
                    BasicText(ParkStatus.shown(ui.status), Modifier.weight(1f, fill = false), style = Dz.bodyBold.copy(fontSize = 13.sp, color = Dz.Navy), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(6.dp))
                    Disclosure(open = true, size = 8.dp)
                }
            }
            StandingGoofy(44.dp)
        }
        GoldRule(1.5.dp, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun SmsBanner(onSet: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Dz.GoldSoft).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(if (LocalDensity.current.fontScale > 1.2f) "Not your SMS app" else "Make Buddy List your SMS app", Modifier.weight(1f).padding(end = 8.dp), style = Dz.body.copy(fontSize = 13.5.sp, color = Dz.Navy), maxLines = 1, overflow = TextOverflow.Ellipsis)
        DzButton("Set as Default", onSet, primary = true, compact = true)
    }
}

@Composable
fun SectionHeader(title: String, count: String, collapsed: Boolean, onToggle: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onToggle)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Disclosure(open = !collapsed)
            Spacer(Modifier.width(8.dp))
            BasicText(title, Modifier.weight(1f, fill = false), style = Dz.heading, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(6.dp))
            BasicText("($count)", style = Dz.heading.copy(color = Dz.Gold), maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.padding(horizontal = 12.dp).fillMaxWidth().heightIn(min = 1.dp).background(Dz.PaperEdge))
    }
}

@Composable
fun BuddyRow(row: HomeRow, now: Long, selected: Boolean, onClick: () -> Unit, trailing: (@Composable () -> Unit)?) {
    val big = LocalDensity.current.fontScale > 1.2f
    Row(
        Modifier.fillMaxWidth().background(if (selected) Dz.Selected else Dz.Cream).clickable(onClick = onClick)
            .heightIn(min = if (big) 38.dp else 44.dp).padding(start = 12.dp, end = 10.dp, top = if (big) 1.dp else 3.dp, bottom = if (big) 1.dp else 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BuddyBadge(row.title, if (big) 32.dp else 34.dp, pinned = row.isPinned, group = row.conversation?.isGroup == true)
        Spacer(Modifier.width(10.dp))
        val pv = row.preview.replace('\n', ' ').ifBlank { if (row.conversation == null) "Tap to say hi" else "" }
        if (big) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                BasicText(row.title, style = Dz.bodyBold.copy(fontSize = 15.5.sp, color = if (row.unread > 0) Dz.Navy else Dz.Ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (pv.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    BasicText(pv, Modifier.weight(1f), style = Dz.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Column(Modifier.weight(1f)) {
                BasicText(row.title, style = Dz.bodyBold.copy(fontSize = 15.5.sp, color = if (row.unread > 0) Dz.Navy else Dz.Ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (pv.isNotEmpty()) BasicText(pv, style = Dz.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        val t = rowTime(row.lastActivity, now)
        if (big) {
            // 1.5x: time and channel share one line and the row is a little shorter, so the first
            // Recent Chats row fits fully under its heading instead of being hidden as a cut-off row.
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.unread > 0) {
                    Box(Modifier.clip(RoundedCornerShape(50)).background(Dz.Burgundy).padding(horizontal = 6.dp)) {
                        BasicText("${row.unread}", style = Dz.bodyBold.copy(fontSize = 11.sp, color = Dz.Cream), maxLines = 1, softWrap = false)
                    }
                    Spacer(Modifier.width(4.dp))
                }
                if (t.isNotEmpty()) BasicText(t, style = Dz.tiny, maxLines = 1, softWrap = false)
                primaryChannel(row)?.let { Spacer(Modifier.width(5.dp)); ChannelPill(it) }
            }
        } else Column(horizontalAlignment = Alignment.End) {
            if (t.isNotEmpty()) BasicText(t, style = Dz.tiny, maxLines = 1, softWrap = false)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.unread > 0) {
                    Box(Modifier.clip(RoundedCornerShape(50)).background(Dz.Burgundy).padding(horizontal = 6.dp)) {
                        BasicText("${row.unread}", style = Dz.bodyBold.copy(fontSize = 11.sp, color = Dz.Cream), maxLines = 1, softWrap = false)
                    }
                    Spacer(Modifier.width(4.dp))
                }
                primaryChannel(row)?.let { ChannelPill(it) }
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}
