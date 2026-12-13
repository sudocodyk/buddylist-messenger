package com.sudocodyk.buddylist.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import com.sudocodyk.buddylist.app.AimDialog
import com.sudocodyk.buddylist.app.BuddyViewModel
import com.sudocodyk.buddylist.app.Screen
import com.sudocodyk.buddylist.domain.BuddyLogic
import com.sudocodyk.buddylist.domain.Transcript
import com.sudocodyk.buddylist.ui.chrome.DialogIcon
import com.sudocodyk.buddylist.ui.chrome.WinMessageBox
import com.sudocodyk.buddylist.ui.chrome.WinTab
import com.sudocodyk.buddylist.ui.theme.AimTheme
import com.sudocodyk.buddylist.ui.theme.LocalWin

const val HELP_URL = "https://bluebubbles.app/install/"

sealed class Panel {
    data object Setup : Panel()
    data object AwayPicker : Panel()
    data class AwayEditor(val index: Int?) : Panel()
    data class BuddyInfo(val chatGuid: String) : Panel()
    data object Profile : Panel()
    data object SendIm : Panel()
    data object ChatRooms : Panel()
    data class BuddyMenu(val chatGuid: String) : Panel()
    data class GroupMenu(val name: String) : Panel()
    data object AddGroup : Panel()
    data class RenameGroup(val name: String) : Panel()
}

@Composable
fun AppRoot(vm: BuddyViewModel) {
    AimTheme(vm.local.settings.theme) {
        val p = LocalWin.current
        val uri = LocalUriHandler.current
        var panel by remember { mutableStateOf<Panel?>(null) }
        var notifPermitted by remember { mutableStateOf(vm.notifier.permitted()) }
        var askedNotif by rememberSaveable { mutableStateOf(false) }
        var pickTarget by remember { mutableStateOf<String?>(null) }

        val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifPermitted = vm.notifier.permitted() }
        val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
            val target = pickTarget
            if (u != null && target != null) vm.sendImage(target, u)
        }
        var soundTarget by rememberSaveable { mutableStateOf<com.sudocodyk.buddylist.platform.Sounds.Fx?>(null) }
        val soundPicker = rememberLauncherForActivityResult(AudioFilePicker()) { u ->
            val target = soundTarget
            if (u != null && target != null) vm.chooseSound(target, u)
        }
        fun requestNotifications() {
            if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        LaunchedEffect(vm.screen) {
            if (vm.screen == Screen.MAIN && vm.local.settings.notifications && !notifPermitted && !askedNotif && Build.VERSION.SDK_INT >= 33) {
                askedNotif = true
                requestNotifications()
            }
            if (vm.screen != Screen.MAIN) panel = null
        }

        Box(Modifier.fillMaxSize().background(p.desktop).windowInsetsPadding(WindowInsets.safeDrawing)) {
            when (vm.screen) {
                Screen.SIGN_ON -> SignOnScreen(
                    creds = vm.creds,
                    onCreds = vm::updateCreds,
                    stage = vm.signOnStage,
                    canSavePassword = vm.canSavePassword,
                    onSignOn = vm::signOn,
                    onCancel = vm::cancelSignOn,
                    onHelp = { runCatching { uri.openUri(HELP_URL) } },
                )
                Screen.MAIN -> {
                    val local = vm.local
                    val buddies = vm.buddies
                    val online = remember(buddies, local) { BuddyLogic.onlineSections(buddies, local) }
                    val setup = remember(buddies, local) { BuddyLogic.setupSections(buddies, local) }
                    BuddyListScreen(
                        myScreenName = vm.myScreenName,
                        away = local.activeAway,
                        onlineSections = online,
                        setupSections = setup,
                        collapsed = local.collapsed,
                        connection = vm.connection,
                        serverHost = vm.client?.baseUrl?.host ?: "",
                        alert = vm.alert,
                        actions = BuddyListActions(
                            onOpen = vm::openWindow,
                            onToggleGroup = vm::toggleCollapsed,
                            onSendIm = { panel = Panel.SendIm },
                            onChatRooms = { panel = Panel.ChatRooms },
                            onInfo = { b -> if (b != null) panel = Panel.BuddyInfo(b.chatGuid) else vm.dialog = AimDialog("Buddy Info", "Select a buddy first, then press Info.", AimDialog.Kind.INFO) },
                            onAway = { panel = Panel.AwayPicker },
                            onBack = { vm.setAway(null) },
                            onSetup = { panel = Panel.Setup },
                            onProfile = { panel = Panel.Profile },
                            onSignOff = vm::signOff,
                            onBuddyMenu = { b -> panel = Panel.BuddyMenu(b.chatGuid) },
                            onGroupMenu = { g -> panel = Panel.GroupMenu(g) },
                            onAddGroup = { panel = Panel.AddGroup },
                            onAbout = {
                                vm.dialog = AimDialog(
                                    "About Buddy List",
                                    "Buddy List 1.0\n\nAn unofficial, fan-made recreation of the classic early-2000s instant messenger look, for your iMessage conversations via a BlueBubbles server.\n\nNot affiliated with AOL, Yahoo, Apple or BlueBubbles. All artwork and sounds are original.",
                                    AimDialog.Kind.INFO,
                                )
                            },
                            onHelp = { runCatching { uri.openUri(HELP_URL) } },
                        ),
                    )

                    val active = vm.activeWindow
                    if (vm.imVisible && active != null) {
                        val buddy = vm.buddyFor(active)
                        val msgs = vm.messages[active].orEmpty()
                        val myName = vm.myScreenName
                        val lines = remember(msgs, myName, local.aliases, buddies) { Transcript.build(msgs, myName) { addr -> vm.screenNameFor(active, addr) } }
                        val model = ImWindowModel(
                            chatGuid = active,
                            buddyName = buddy?.screenName ?: "Buddy",
                            isGroup = buddy?.isGroupChat == true,
                            lines = lines,
                            typing = vm.typing.containsKey(active),
                            lastReceived = vm.lastIncoming[active],
                            hasMore = vm.hasMoreHistory[active] == true,
                            loading = vm.loadingHistory[active] == true,
                            tabs = vm.openWindows.map { g -> WinTab(g, vm.buddyFor(g)?.screenName ?: "IM", (vm.unread[g] ?: 0) > 0) },
                            awayNotice = local.activeAway?.let { Transcript.expandAway(it.text, buddy?.screenName ?: "Buddy", vm.now) },
                        )
                        ImWindow(
                            model = model,
                            myName = myName,
                            draft = vm.drafts[active] ?: "",
                            textStyle = local.textStyle,
                            showTimestamps = local.settings.timestamps,
                            imageLoader = vm.imageLoader,
                            imageUrl = { a -> vm.client?.attachmentUrl(a.guid, width = 480) },
                            actions = ImActions(
                                onSend = { t -> vm.send(active, t) },
                                onDraft = { t -> vm.drafts[active] = t },
                                onClose = { vm.closeWindow(active) },
                                onMinimize = vm::minimizeIm,
                                onSelectTab = vm::focusWindow,
                                onCloseTab = vm::closeWindow,
                                onCycle = vm::cycleWindow,
                                onLoadOlder = { vm.loadHistory(active, older = true) },
                                onInfo = { panel = Panel.BuddyInfo(active) },
                                onAttachment = vm::openAttachment,
                                onRetry = { m -> vm.retry(active, m) },
                                onPickImage = {
                                    pickTarget = active
                                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                onTextStyle = vm::setTextStyle,
                                onToggleTimestamps = { vm.updateSettings { it.copy(timestamps = !it.timestamps) } },
                            ),
                        )
                    }
                    BackHandler(enabled = vm.imVisible && active != null) { active?.let(vm::closeWindow) }

                    when (val pnl = panel) {
                        null -> {}
                        Panel.Setup -> SetupWindow(
                            settings = local.settings,
                            onSettings = vm::updateSettings,
                            groups = local.groups,
                            onAddGroup = { panel = Panel.AddGroup },
                            onGroupMenu = { panel = Panel.GroupMenu(it) },
                            serverUrl = vm.creds.serverUrl,
                            serverSummary = vm.serverInfo?.let { "BlueBubbles ${it.serverVersion ?: "?"} · macOS ${it.osVersion ?: "?"} · Private API ${if (it.privateApi) "on" else "off"}" } ?: "Server details unavailable",
                            notificationsPermitted = notifPermitted,
                            onRequestNotifications = { requestNotifications() },
                            onTestConnection = vm::testConnection,
                            onSignOff = { panel = null; vm.signOff() },
                            onClose = { panel = null },
                            customSounds = vm.customSounds,
                            onPreviewSound = vm::previewSound,
                            onChooseSound = { soundTarget = it; soundPicker.launch(AUDIO_MIME_TYPES) },
                            onResetSound = vm::resetSound,
                        )
                        Panel.AwayPicker -> AwayPicker(
                            messages = local.awayMessages,
                            active = local.activeAway,
                            onAway = { vm.setAway(it); panel = null },
                            onBack = { vm.setAway(null); panel = null },
                            onNew = { panel = Panel.AwayEditor(null) },
                            onEdit = { panel = Panel.AwayEditor(it) },
                            onDelete = { i -> vm.saveAwayMessages(local.awayMessages.filterIndexed { j, _ -> j != i }) },
                            onDismiss = { panel = null },
                        )
                        is Panel.AwayEditor -> AwayEditor(
                            initial = pnl.index?.let { local.awayMessages.getOrNull(it) },
                            myName = vm.myScreenName,
                            now = vm.now,
                            onSave = { msg, goAway, keep ->
                                val list = local.awayMessages.toMutableList()
                                if (keep) { if (pnl.index != null && pnl.index in list.indices) list[pnl.index] = msg else list.add(msg) }
                                vm.saveAwayMessages(list)
                                if (goAway) vm.setAway(msg)
                                panel = if (goAway) null else Panel.AwayPicker
                            },
                            onDismiss = { panel = Panel.AwayPicker },
                        )
                        is Panel.BuddyInfo -> {
                            val b = vm.buddyFor(pnl.chatGuid)
                            if (b == null) panel = null else BuddyInfoDialog(
                                buddy = b,
                                groups = local.groups,
                                currentAlias = local.aliases[b.chatGuid],
                                now = vm.now,
                                onSave = { alias, group -> vm.setAlias(b.chatGuid, alias); if (!b.isGroupChat) vm.assignGroup(b.chatGuid, group); panel = null },
                                onSendIm = { panel = null; vm.openWindow(b.chatGuid) },
                                onDismiss = { panel = null },
                            )
                        }
                        Panel.Profile -> ProfileDialog(local.profile.screenName, local.profile.profileText, { sn, t -> vm.setProfile(sn, t); panel = null }, { panel = null })
                        Panel.SendIm -> {
                            val targets = remember(buddies, vm.contacts) {
                                val known = buddies.filter { !it.isGroupChat }.flatMap { it.addresses }.map(BuddyLogic::normalizeAddress).toSet()
                                buddies.filter { !it.isGroupChat }.sortedByDescending { it.lastActivity }.map { ImTarget(it.screenName, it.realName, it.chatGuid, null) } +
                                    vm.contacts.flatMap { c -> (c.phoneNumbers + c.emails).map { a -> ImTarget(c.displayName, BuddyLogic.prettyAddress(a), null, a) } }
                                        .filter { BuddyLogic.normalizeAddress(it.address!!) !in known }
                                        .sortedBy { it.label.lowercase() }
                            }
                            SendImDialog(targets, { t -> panel = null; if (t.chatGuid != null) vm.openWindow(t.chatGuid) else t.address?.let(vm::openAddress) }, { panel = null })
                        }
                        Panel.ChatRooms -> ChatRoomsDialog(buddies.filter { it.isGroupChat }.sortedByDescending { it.lastActivity }, { panel = null; vm.openWindow(it.chatGuid) }, { panel = null })
                        is Panel.BuddyMenu -> {
                            val b = vm.buddyFor(pnl.chatGuid)
                            if (b == null) panel = null else ActionMenu(
                                b.screenName,
                                buildList {
                                    add("Send Instant Message" to { vm.openWindow(b.chatGuid) })
                                    add("Get Buddy Info / Rename..." to { panel = Panel.BuddyInfo(b.chatGuid) })
                                    if (!b.isGroupChat) {
                                        (local.groups + BuddyLogic.RECENT).filter { it != b.group }.forEach { g -> add("Move to $g" to { vm.assignGroup(b.chatGuid, g) }) }
                                    }
                                },
                                onDismiss = { if (panel is Panel.BuddyMenu) panel = null },
                            )
                        }
                        is Panel.GroupMenu -> ActionMenu(
                            pnl.name,
                            listOf(
                                "Rename Group..." to { panel = Panel.RenameGroup(pnl.name) },
                                "Move Up" to { vm.moveGroup(pnl.name, -1) },
                                "Move Down" to { vm.moveGroup(pnl.name, 1) },
                                "Delete Group (buddies go to Recent Buddies)" to { vm.deleteGroup(pnl.name) },
                            ),
                            onDismiss = { if (panel is Panel.GroupMenu) panel = null },
                        )
                        Panel.AddGroup -> PromptDialog("Add Group", "New group name:", "", { n ->
                            if (vm.addGroup(n)) panel = null else vm.dialog = AimDialog("Add Group", "Please choose a different group name.", AimDialog.Kind.INFO)
                        }, { panel = null })
                        is Panel.RenameGroup -> PromptDialog("Rename Group", "Rename \"${pnl.name}\" to:", pnl.name, { n ->
                            if (n.trim() == pnl.name || vm.renameGroup(pnl.name, n)) panel = null else vm.dialog = AimDialog("Rename Group", "Please choose a different group name.", AimDialog.Kind.INFO)
                        }, { panel = null })
                    }
                    BackHandler(enabled = panel != null) { panel = null }
                }
            }

            vm.dialog?.let { d ->
                WinMessageBox(
                    title = d.title,
                    message = d.message,
                    icon = when (d.kind) { AimDialog.Kind.ERROR -> DialogIcon.ERROR; AimDialog.Kind.INFO -> DialogIcon.INFO; AimDialog.Kind.QUESTION -> DialogIcon.QUESTION },
                    buttons = d.buttons.ifEmpty { listOf("OK" to { vm.dialog = null }) },
                    onDismiss = { vm.dialog = null },
                )
                BackHandler { vm.dialog = null }
            }
        }
    }
}

/**
 * System file picker (Storage Access Framework) for a sound clip. Opens in the Downloads folder when it can,
 * and lists mp3, wav, flac, ogg/opus and other audio, plus files whose type the provider reports as unknown.
 */
private val AUDIO_MIME_TYPES = arrayOf(
    "audio/*", "audio/mpeg", "audio/mp3", "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave",
    "audio/flac", "audio/x-flac", "audio/ogg", "application/ogg", "audio/opus", "audio/mp4", "audio/aac",
    "audio/x-m4a", "application/octet-stream",
)

private class AudioFilePicker : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: android.content.Context, input: Array<String>): android.content.Intent =
        super.createIntent(context, input).apply {
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (Build.VERSION.SDK_INT >= 26) {
                putExtra(
                    android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                    android.net.Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload"),
                )
            }
        }
}
