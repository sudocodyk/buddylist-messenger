package com.sudocodyk.buddylist.ui

import android.Manifest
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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.sudocodyk.buddylist.app.AimDialog
import com.sudocodyk.buddylist.app.BuddyViewModel
import com.sudocodyk.buddylist.app.ConnState
import com.sudocodyk.buddylist.app.Route
import com.sudocodyk.buddylist.domain.BuddyLogic
import com.sudocodyk.buddylist.domain.ParkStatus
import com.sudocodyk.buddylist.domain.SmsRole
import com.sudocodyk.buddylist.domain.Transcript
import com.sudocodyk.buddylist.domain.UnifiedTranscript
import com.sudocodyk.buddylist.platform.Sounds
import com.sudocodyk.buddylist.ui.disney.AddBuddySheet
import com.sudocodyk.buddylist.ui.disney.BuddyListHome
import com.sudocodyk.buddylist.ui.disney.ChatActions
import com.sudocodyk.buddylist.ui.disney.ChatUi
import com.sudocodyk.buddylist.ui.disney.ChatWindow
import com.sudocodyk.buddylist.ui.disney.Dz
import com.sudocodyk.buddylist.ui.disney.DzDialog
import com.sudocodyk.buddylist.ui.disney.HomeActions
import com.sudocodyk.buddylist.ui.disney.HomeUi
import com.sudocodyk.buddylist.ui.disney.ImessageStatus
import com.sudocodyk.buddylist.ui.disney.ParkStatusSheet
import com.sudocodyk.buddylist.ui.disney.SECTION_MINE
import com.sudocodyk.buddylist.ui.disney.SECTION_RECENT
import com.sudocodyk.buddylist.ui.disney.SetupActions
import com.sudocodyk.buddylist.ui.disney.SetupScreen
import com.sudocodyk.buddylist.ui.disney.SetupUi
import com.sudocodyk.buddylist.ui.disney.ShareBuddyTarget
import com.sudocodyk.buddylist.ui.disney.ShareImagePickerSheet
import com.sudocodyk.buddylist.ui.disney.SoundRow

/** Disney Edition root: Buddy List, chat window, Setup, and the Add Buddy / Park Status sheets. */
@Composable
fun AppRoot(vm: BuddyViewModel) {
    var notifPermitted by remember { mutableStateOf(vm.notifier.permitted()) }
    var askedNotif by rememberSaveable { mutableStateOf(false) }
    var soundTarget by rememberSaveable { mutableStateOf<String?>(null) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { vm.refreshSmsState() }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.refreshSmsState()
        if (!vm.smsPermissions || !vm.contactsPermission) vm.wantPermissions = true
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifPermitted = vm.notifier.permitted() }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        val guid = vm.conversation(vm.activeKey)?.imessageGuid
        if (u != null && guid != null) vm.sendImage(guid, u)
    }
    val soundPicker = rememberLauncherForActivityResult(AudioFilePicker()) { u ->
        val fx = Sounds.Fx.entries.firstOrNull { it.name == soundTarget }
        if (u != null && fx != null) vm.chooseSound(fx, u)
    }

    LaunchedEffect(vm.wantSmsRole) {
        if (vm.wantSmsRole) {
            vm.wantSmsRole = false
            val i = vm.sms.requestRoleIntent()
            if (i != null) runCatching { roleLauncher.launch(i) }.onFailure { vm.wantPermissions = true } else vm.wantPermissions = true
        }
    }
    LaunchedEffect(vm.wantPermissions) {
        if (vm.wantPermissions) {
            vm.wantPermissions = false
            permLauncher.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_CONTACTS))
        }
    }
    LaunchedEffect(Unit) {
        if (vm.local.settings.notifications && !notifPermitted && !askedNotif && Build.VERSION.SDK_INT >= 33) {
            askedNotif = true
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val imStatus = when {
        vm.signOnStage != null -> ImessageStatus.CONNECTING
        vm.connection == ConnState.LIVE -> ImessageStatus.LIVE
        vm.connection == ConnState.POLLING -> ImessageStatus.POLLING
        vm.connection == ConnState.LOST -> ImessageStatus.LOST
        else -> ImessageStatus.OFF
    }

    // v2.0.2: no top inset here. Each screen draws its own top (the Sorcerer Mickey night sky on the Buddy List,
    // the blue title bars elsewhere) edge to edge behind the transparent status bar / camera cutout.
    Box(
        Modifier
            .fillMaxSize()
            .background(Dz.NavyDeep)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
    ) {
        when (vm.route) {
            Route.HOME -> BuddyListHome(
                HomeUi(
                    myName = vm.myScreenName,
                    status = vm.local.activeAway,
                    home = vm.home,
                    myCollapsed = SECTION_MINE in vm.local.collapsed,
                    recentCollapsed = SECTION_RECENT in vm.local.collapsed,
                    showSmsBanner = SmsRole.showBanner(vm.smsRole),
                    imessage = imStatus,
                    now = vm.now,
                ),
                HomeActions(
                    onOpen = { vm.openConversation(it.rowKey) },
                    onPin = { vm.pin(it.rowKey) },
                    onUnpin = { vm.unpin(it.rowKey) },
                    onMove = { r, d -> vm.moveBuddy(r.rowKey, d) },
                    onToggleSection = vm::toggleCollapsed,
                    onAddBuddy = { vm.openAddBuddy(it) },
                    onStatus = { vm.showStatusPicker = true },
                    onSetup = vm::openSetup,
                    onSetDefaultSms = { vm.wantSmsRole = true },
                ),
            )
            Route.CHAT -> {
                val key = vm.activeKey
                if (key == null) {
                    LaunchedEffect(Unit) { vm.goHome() }
                } else {
                    val conv = vm.conversation(key)
                    val guid = conv?.imessageGuid
                    val msgs = vm.unifiedMessages(key)
                    val myName = vm.myScreenName
                    val title = vm.titleFor(key)
                    val lines = remember(msgs, myName, title) {
                        Transcript.build(msgs, myName) { addr ->
                            when {
                                conv?.isGroup == true && guid != null -> vm.screenNameFor(guid, addr)
                                // Group text (MMS): name each sender from contacts.
                                conv?.isGroup == true -> addr?.let { a -> vm.contactName(a) ?: com.sudocodyk.buddylist.domain.BuddyLogic.prettyAddress(a) } ?: "Unknown"
                                else -> title
                            }
                        }
                    }
                    val away = vm.local.activeAway
                    val unmeteredNetwork by vm.unmeteredNetwork.collectAsState()
                    ChatWindow(
                        ChatUi(
                            key = key,
                            title = title,
                            address = vm.addressFor(key),
                            isPinned = vm.isPinned(key),
                            isGroup = conv?.isGroup == true,
                            channels = vm.channelsFor(key),
                            channel = vm.channelFor(key),
                            lines = lines,
                            channelByGuid = msgs.associate { it.guid to UnifiedTranscript.channelOf(it) },
                            myName = myName,
                            draft = vm.drafts[key] ?: "",
                            statusNote = if (ParkStatus.isAvailable(away)) null else away?.label,
                            typing = guid != null && vm.typing.containsKey(guid),
                            showTimestamps = vm.local.settings.timestamps,
                            loading = vm.loadingOlder(key),
                            hasMore = vm.hasOlder(key),
                        ),
                        ChatActions(
                            onBack = vm::goHome,
                            onSend = { t -> vm.channelFor(key)?.let { ch -> vm.sendUnified(key, t, ch) } },
                            onDraft = { t -> vm.setDraft(key, t) },
                            onChannel = { ch -> vm.chooseChannel(key, ch) },
                            onTogglePin = { vm.togglePin(key) },
                            onRetry = { m -> vm.retryUnified(key, m) },
                            onLoadOlder = { vm.loadOlderUnified(key) },
                            onAttachment = vm::openAttachment,
                            onPickImage = if (guid != null) ({ imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) else null,
                            onEnsureVideoPoster = vm::ensureVideoPoster,
                        ),
                        imageLoader = vm.imageLoader ?: vm.localImageLoader,
                        imageUrl = { a -> if (a.guid.startsWith("content://")) a.guid else vm.client?.attachmentUrl(a.guid, width = 480) },
                        videoPosterUrl = { a -> vm.videoPosters[a.guid] },
                        videoPosterDeferred = { a -> vm.deferredVideoPosters[a.guid] == true },
                        isUnmetered = unmeteredNetwork,
                    )
                    BackHandler { vm.goHome() }
                }
            }
            Route.SETUP -> {
                val c = vm.creds
                SetupScreen(
                    SetupUi(
                        smsRole = vm.smsRole,
                        smsPermissions = vm.smsPermissions,
                        contactsPermission = vm.contactsPermission,
                        serverUrl = c.serverUrl,
                        password = c.password,
                        savePassword = c.savePassword,
                        autoLogin = c.autoLogin,
                        trustSelfSigned = c.trustSelfSigned,
                        imessage = imStatus,
                        serverSummary = vm.serverInfo?.let { "BlueBubbles ${it.serverVersion ?: "?"} · macOS ${it.osVersion ?: "?"}" }
                            ?: vm.client?.baseUrl?.host,
                        screenName = vm.myScreenName,
                        sounds = vm.local.settings.sounds,
                        notifications = vm.local.settings.notifications,
                        soundRows = Sounds.Fx.entries.map { SoundRow(it.name, it.label, it in vm.customSounds) },
                        buddyCount = vm.book.buddies.size,
                    ),
                    SetupActions(
                        onBack = vm::goHome,
                        onSetDefaultSms = { vm.wantSmsRole = true },
                        onGrantPermissions = { vm.wantPermissions = true },
                        onServerUrl = { u -> vm.updateCreds { it.copy(serverUrl = u) } },
                        onPassword = { p -> vm.updateCreds { it.copy(password = p) } },
                        onSavePassword = { vm.updateCreds { it.copy(savePassword = !it.savePassword) } },
                        onAutoLogin = { vm.updateCreds { it.copy(autoLogin = !it.autoLogin) } },
                        onTrustSelfSigned = { vm.updateCreds { it.copy(trustSelfSigned = !it.trustSelfSigned) } },
                        onSignOn = vm::signOn,
                        onSignOff = vm::signOff,
                        onTest = vm::testConnection,
                        onScreenName = { vm.setProfile(it, vm.local.profile.profileText) },
                        onSounds = { vm.updateSettings { it.copy(sounds = !it.sounds) } },
                        onNotifications = {
                            vm.updateSettings { it.copy(notifications = !it.notifications) }
                            if (!notifPermitted && Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                        onPlaySound = { k -> Sounds.Fx.entries.firstOrNull { it.name == k }?.let(vm::previewSound) },
                        onChooseSound = { k -> soundTarget = k; soundPicker.launch(AUDIO_MIME_TYPES) },
                        onResetSound = { k -> Sounds.Fx.entries.firstOrNull { it.name == k }?.let(vm::resetSound) },
                    ),
                )
                BackHandler { vm.goHome() }
            }
        }

        vm.pendingSharedImage?.let { shared ->
            val targets = remember(vm.home, vm.conversations, vm.book) {
                val pinned = vm.home.myBuddies.map { row ->
                    ShareBuddyTarget(
                        key = row.rowKey,
                        name = row.title,
                        subtitle = if (row.conversation?.imessageGuid != null) "Pinned · iMessage" else "Pinned",
                        pinned = true,
                    )
                }
                val pinnedKeys = pinned.map { it.key }.toSet()
                val recent = vm.conversations
                    .filter { it.key !in pinnedKeys && it.imessageGuid != null }
                    .map { conv ->
                        ShareBuddyTarget(
                            key = conv.key,
                            name = conv.title,
                            subtitle = if (conv.isGroup) "Group · iMessage" else "Recent · iMessage",
                            pinned = false,
                        )
                    }
                pinned + recent
            }
            ShareImagePickerSheet(
                filePath = shared.filePath,
                fileName = shared.name,
                targets = targets,
                imageLoader = vm.localImageLoader,
                onPick = vm::sendSharedImageTo,
                onClose = vm::cancelSharedImage,
            )
            BackHandler { vm.cancelSharedImage() }
        }
        vm.addBuddyQuery?.let { q ->
            val hits = remember(q, vm.conversations, vm.book, vm.contacts, vm.phoneContacts) { vm.searchHits(q) }
            AddBuddySheet(q, hits, vm::updateAddBuddyQuery, vm::messageHit, vm::pinHit, vm::closeAddBuddy)
            BackHandler { vm.closeAddBuddy() }
        }
        if (vm.showStatusPicker) {
            ParkStatusSheet(vm.local.activeAway, vm.local.awayMessages, { vm.setAway(it); vm.showStatusPicker = false }, { vm.showStatusPicker = false })
            BackHandler { vm.showStatusPicker = false }
        }
        vm.dialog?.let { d ->
            DzDialog(d.title, d.message, d.buttons.ifEmpty { listOf("OK" to { vm.dialog = null }) }) { vm.dialog = null }
            BackHandler { vm.dialog = null }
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
