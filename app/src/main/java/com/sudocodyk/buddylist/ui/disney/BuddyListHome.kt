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
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sudocodyk.buddylist.domain.AwayMessage
import com.sudocodyk.buddylist.domain.BuddyHome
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
const val SECTION_RECENT = "Offline"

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

private fun primaryChannel(row: HomeRow): Channel? = when {
    Channel.IMESSAGE in row.channels -> Channel.IMESSAGE
    Channel.SMS in row.channels -> Channel.SMS
    else -> null
}

private fun isRowOnline(row: HomeRow, now: Long): Boolean {
    if (row.lastActivity <= 0L) return false
    return (now - row.lastActivity) <= 60 * 60_000L
}

@Composable
fun BuddyListHome(ui: HomeUi, actions: HomeActions) {
    val bermActive = !ParkStatus.isAvailable(ui.status)
    val flatRows = remember(ui.home, ui.myCollapsed, ui.recentCollapsed) {
        buildList {
            if (!ui.myCollapsed) addAll(ui.home.myBuddies)
            if (!ui.recentCollapsed) addAll(ui.home.recent)
        }
    }
    var selected by remember { mutableIntStateOf(0) }
    if (flatRows.isNotEmpty() && selected >= flatRows.size) selected = flatRows.lastIndex
    val listState = rememberLazyListState()
    // Keep the arrow-key selection visible: map it to its LazyColumn index (headers included) and scroll to it.
    LaunchedEffect(selected, flatRows, ui.myCollapsed, ui.recentCollapsed) {
        if (flatRows.isEmpty()) return@LaunchedEffect
        val mineVisible = if (ui.myCollapsed) 0 else ui.home.myBuddies.size
        var target = if (selected < mineVisible) {
            1 + selected // after the MY BUDDIES header
        } else {
            1 + mineVisible + (if (ui.home.recent.isNotEmpty()) 1 else 0) + (selected - mineVisible)
        }
        if (selected == 0) target = 0
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == target }
        val fullyVisible = item != null && item.offset >= info.viewportStartOffset &&
            item.offset + item.size <= info.viewportEndOffset
        if (!fullyVisible) {
            listState.animateScrollToItem(target)
        }
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Dz.Surface)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> {
                        if (flatRows.isNotEmpty()) selected = (selected + 1).coerceAtMost(flatRows.lastIndex)
                        true
                    }
                    Key.DirectionUp -> {
                        if (flatRows.isNotEmpty()) selected = (selected - 1).coerceAtLeast(0)
                        true
                    }
                    Key.Enter, Key.NumPadEnter -> {
                        flatRows.getOrNull(selected)?.let { actions.onOpen(it) }
                        true
                    }
                    else -> {
                        val cp = e.utf16CodePoint
                        if (cp >= 32 && cp < 127 && Character.isLetterOrDigit(cp)) {
                            actions.onAddBuddy(cp.toChar().toString())
                            true
                        } else false
                    }
                }
            },
    ) {
        // 1. Disney signs the banner ONLY: full-body painted Sorcerer Mickey + Sidekick x Disney Edition
        DisneySorcererBanner(
            bermActive = bermActive,
            bermLabel = ui.status?.label,
            onBermClick = actions.onStatus,
        )

        // 2. Classic AIM blue menu bar (My AIM / People / Help)
        AimMenuBar(
            onMyAim = actions.onStatus,
            onPeople = { actions.onAddBuddy("") },
            onHelp = actions.onSetup,
            rightText = ui.imessage.label,
            online = ui.imessage == ImessageStatus.LIVE || ui.imessage == ImessageStatus.POLLING,
        )

        // Optional default SMS banner
        if (ui.showSmsBanner) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Dz.AimBlueLight)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "Set Buddy List as your default SMS app to unify texts here.",
                    Modifier.weight(1f),
                    style = Dz.small.copy(color = Dz.Ink),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                DzButton("Set Default", actions.onSetDefaultSms, primary = true)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Dz.Hairline))
        }

        // Optional sign-on alert toast
        if (!ui.alert.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Dz.SafeBg)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Dz.OnlineGreen))
                Spacer(Modifier.width(8.dp))
                BasicText(ui.alert, style = Dz.small.copy(color = Dz.SafeInk, fontWeight = FontWeight.SemiBold))
            }
        }

        // 3. Collapsible MY BUDDIES / OFFLINE groups with iMessage-style rows
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (ui.home.rowCount == 0) {
                CenteredNote("No buddies yet. Tap People above to add Dan or start a conversation.")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = listState,
                ) {
                    // MY BUDDIES group (pinned buddies)
                    item(key = "hdr-mine") {
                        AimGroupHeader(
                            title = "MY BUDDIES",
                            count = ui.home.myBuddies.size,
                            collapsed = ui.myCollapsed,
                            onClick = { actions.onToggleSection(SECTION_MINE) },
                        )
                    }
                    if (!ui.myCollapsed) {
                        items(ui.home.myBuddies, key = { "mine:" + it.rowKey }) { row ->
                            val isSel = flatRows.getOrNull(selected)?.rowKey == row.rowKey
                            BuddyRowItem(
                                row = row,
                                now = ui.now,
                                online = isRowOnline(row, ui.now) || row.isPinned && row.lastActivity > 0 && (ui.now - row.lastActivity) < 4 * 60 * 60_000L,
                                selected = isSel,
                                onClick = { actions.onOpen(row) },
                            )
                            Box(Modifier.fillMaxWidth().padding(start = 66.dp).height(0.75.dp).background(Dz.Hairline))
                        }
                    }

                    // OFFLINE / Recent Chats group
                    if (ui.home.recent.isNotEmpty()) {
                        item(key = "hdr-offline") {
                            AimGroupHeader(
                                title = "OFFLINE",
                                count = ui.home.recent.size,
                                collapsed = ui.recentCollapsed,
                                onClick = { actions.onToggleSection(SECTION_RECENT) },
                            )
                        }
                        if (!ui.recentCollapsed) {
                            items(ui.home.recent, key = { "recent:" + it.rowKey }) { row ->
                                val isSel = flatRows.getOrNull(selected)?.rowKey == row.rowKey
                                BuddyRowItem(
                                    row = row,
                                    now = ui.now,
                                    online = isRowOnline(row, ui.now),
                                    selected = isSel,
                                    onClick = { actions.onOpen(row) },
                                )
                                Box(Modifier.fillMaxWidth().padding(start = 66.dp).height(0.75.dp).background(Dz.Hairline))
                            }
                        }
                    }
                }
            }
        }

        // 4. Subtle keyboard-first footer bar
        Box(Modifier.fillMaxWidth().height(1.dp).background(Dz.Hairline))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Dz.SurfaceAlt)
                // v2.0.2: breathing room above the Titan 2 Elite's bottom edge and rounded corners.
                .padding(start = 16.dp, end = 16.dp, top = 7.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = if (bermActive) "Berm: " + (ui.status?.label ?: "On") + " (local)" else "Enter Open · Arrows Scroll · Type to Search",
                style = Dz.tiny.copy(color = if (bermActive) Dz.AimBlue else Dz.Muted, fontWeight = if (bermActive) FontWeight.SemiBold else FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            BasicText(
                text = if (bermActive) "Berm ON" else "Berm",
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (bermActive) Dz.AimBlue else Dz.Surface)
                    .border(1.dp, if (bermActive) Dz.AimBlue else Dz.PaperEdge, RoundedCornerShape(50))
                    .clickable(onClick = actions.onStatus)
                    .padding(horizontal = 9.dp, vertical = 2.dp),
                style = Dz.tiny.copy(color = if (bermActive) Color.White else Dz.Ink, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun AimGroupHeader(
    title: String,
    count: Int,
    collapsed: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Dz.SurfaceAlt)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = (if (collapsed) "▸ " else "▾ ") + title + " (" + count + ")",
            style = Dz.tiny.copy(
                color = Dz.AimBlueDeep,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                fontSize = 11.5.sp,
            ),
            maxLines = 1,
            softWrap = false,
        )
    }
    Box(Modifier.fillMaxWidth().height(0.75.dp).background(Dz.Hairline))
}

@Composable
private fun BuddyRowItem(
    row: HomeRow,
    now: Long,
    online: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) Dz.Selected else Dz.Surface)
            .clickable(onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 14.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BuddyAvatar(name = row.title, online = online, size = 32.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    text = row.title,
                    style = Dz.bodyBold.copy(fontSize = 15.5.sp, color = Dz.Ink),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (row.isPinned) {
                    Spacer(Modifier.width(6.dp))
                    BasicText(
                        text = "★",
                        style = Dz.tiny.copy(color = Dz.Gold, fontSize = 12.sp),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            val pv = row.preview.replace('\n', ' ').trim()
            if (pv.isNotEmpty()) {
                BasicText(
                    text = pv,
                    style = Dz.small.copy(
                        color = if (row.unread > 0) Dz.Ink else Dz.Muted,
                        fontWeight = if (row.unread > 0) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val t = rowTime(row.lastActivity, now)
            if (t.isNotEmpty()) {
                BasicText(t, style = Dz.tiny.copy(color = if (row.unread > 0) Dz.IMessageBlue else Dz.Muted), maxLines = 1, softWrap = false)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.unread > 0) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Dz.IMessageBlue)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        BasicText(
                            text = row.unread.toString(),
                            style = Dz.tiny.copy(color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Spacer(Modifier.width(5.dp))
                }
                primaryChannel(row)?.let { ChannelPill(it) }
            }
        }
    }
}
