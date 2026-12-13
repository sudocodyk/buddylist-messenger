package com.sudocodyk.buddylist.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.sudocodyk.buddylist.BuddyApp
import com.sudocodyk.buddylist.data.BbError
import com.sudocodyk.buddylist.data.BbJson
import com.sudocodyk.buddylist.data.BlueBubblesClient
import com.sudocodyk.buddylist.data.Chat
import com.sudocodyk.buddylist.data.Contact
import com.sudocodyk.buddylist.data.Credentials
import com.sudocodyk.buddylist.data.LocalStore
import com.sudocodyk.buddylist.data.Message
import com.sudocodyk.buddylist.data.RealtimeClient
import com.sudocodyk.buddylist.data.SecureStore
import com.sudocodyk.buddylist.data.ServerInfo
import com.sudocodyk.buddylist.data.Attachment
import com.sudocodyk.buddylist.domain.AwayMessage
import com.sudocodyk.buddylist.domain.Buddy
import com.sudocodyk.buddylist.domain.BuddyLogic
import com.sudocodyk.buddylist.domain.LocalData
import com.sudocodyk.buddylist.domain.Presence
import com.sudocodyk.buddylist.domain.SendMethod
import com.sudocodyk.buddylist.domain.Settings
import com.sudocodyk.buddylist.platform.Notifier
import com.sudocodyk.buddylist.platform.Sounds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

enum class Screen { SIGN_ON, MAIN }
enum class SignOnStage(val label: String) { CONNECTING("Connecting..."), VERIFYING("Verifying password..."), STARTING("Starting services...") }
enum class ConnState { OFFLINE, LIVE, POLLING, LOST }

data class AimDialog(
    val title: String,
    val message: String,
    val kind: Kind = Kind.ERROR,
    val buttons: List<Pair<String, () -> Unit>> = emptyList(),
) {
    enum class Kind { ERROR, INFO, QUESTION }
}

data class BuddyAlert(val id: Long, val screenName: String, val signedOn: Boolean)

class BuddyViewModel(app: Application) : AndroidViewModel(app), RealtimeClient.Listener {
    companion object {
        const val NEW_CHAT_PREFIX = "new:"
        private const val HISTORY_PAGE = 60
    }

    private val buddyApp = app as BuddyApp
    private val secure = SecureStore(app)
    private val store = LocalStore(app)
    private val sounds = Sounds(app)
    val notifier = Notifier(app)

    // ---- UI state -------------------------------------------------------------------------
    var screen by mutableStateOf(Screen.SIGN_ON); private set
    var creds by mutableStateOf(secure.load())
    val canSavePassword: Boolean get() = secure.available
    var signOnStage by mutableStateOf<SignOnStage?>(null); private set
    var dialog by mutableStateOf<AimDialog?>(null)
    var local by mutableStateOf(store.load()); private set
    var serverInfo by mutableStateOf<ServerInfo?>(null); private set
    var connection by mutableStateOf(ConnState.OFFLINE); private set
    var alert by mutableStateOf<BuddyAlert?>(null); private set
    var now by mutableLongStateOf(System.currentTimeMillis()); private set
    var imageLoader by mutableStateOf<ImageLoader?>(null); private set
    var contacts by mutableStateOf<List<Contact>>(emptyList()); private set
    private var contactIndex: Map<String, String> = emptyMap()

    val chats = mutableStateMapOf<String, Chat>()
    val messages = mutableStateMapOf<String, List<Message>>()
    val lastIncoming = mutableStateMapOf<String, Long>()
    val unread = mutableStateMapOf<String, Int>()
    val typing = mutableStateMapOf<String, Long>()
    val hasMoreHistory = mutableStateMapOf<String, Boolean>()
    val loadingHistory = mutableStateMapOf<String, Boolean>()
    val drafts = mutableStateMapOf<String, String>()
    val openWindows = mutableStateListOf<String>()
    var activeWindow by mutableStateOf<String?>(null); private set
    /** Whether the IM window is showing (false = minimized back to the Buddy List). */
    var imVisible by mutableStateOf(false); private set
    private var pendingOpen: String? = null
    /** Pseudo-chats for contacts we haven't talked to yet: "new:<address>" -> address. */
    val newChatTargets = mutableStateMapOf<String, String>()

    var client: BlueBubblesClient? = null; private set
    private var realtime: RealtimeClient? = null
    private var signOnJob: Job? = null
    private var loops: Job? = null
    private var presenceReady = false
    private val lastPresence = HashMap<String, Presence>()
    private val seen = LinkedHashSet<String>()
    private var pollFailures = 0
    private var everConnectedLive = false

    val buddies: List<Buddy> by derivedStateOf {
        val list = BuddyLogic.buildBuddies(chats.values, ::contactName, lastIncoming, unread, local, now) { previewOf(it) }
        list + newChatTargets.map { (key, addr) ->
            val name = contactName(addr)
            Buddy(key, local.aliases[key] ?: BuddyLogic.defaultScreenName(addr, name), name ?: BuddyLogic.prettyAddress(addr),
                listOf(addr), false, null, 0L, Presence.OFFLINE, null, 0, BuddyLogic.RECENT, "")
        }
    }

    val myScreenName: String
        get() = local.profile.screenName.ifBlank { "Me" }

    init {
        buddyApp.onForeground = { viewModelScope.launch { onAppForeground() } }
        if (creds.autoLogin && creds.password.isNotBlank() && creds.serverUrl.isNotBlank()) signOn()
    }

    // ---- helpers ----------------------------------------------------------------------------
    fun contactName(address: String?): String? =
        address?.let { contactIndex[BuddyLogic.normalizeAddress(it)] }

    fun buddyFor(chatGuid: String): Buddy? = buddies.firstOrNull { it.chatGuid == chatGuid }

    fun screenNameFor(chatGuid: String, address: String?): String {
        val chat = chats[chatGuid]
        if (chat != null && !chat.isGroup) return buddyFor(chatGuid)?.screenName ?: BuddyLogic.defaultScreenName(address ?: "", contactName(address))
        if (address == null) return "Unknown"
        // In group chats use the 1:1 alias for that person if one exists.
        val dm = chats.values.firstOrNull { !it.isGroup && it.participants.any { p -> BuddyLogic.normalizeAddress(p.address) == BuddyLogic.normalizeAddress(address) } }
        dm?.let { d -> local.aliases[d.guid]?.let { return it } }
        return BuddyLogic.defaultScreenName(address, contactName(address))
    }

    private fun previewOf(chat: Chat): String {
        val m = chat.lastMessage ?: return ""
        val t = m.cleanText
        return when {
            m.isReaction -> "(reaction)"
            t.isNotEmpty() -> t
            m.attachments.isNotEmpty() -> "[Picture/File]"
            else -> ""
        }
    }

    private fun updateLocal(f: (LocalData) -> LocalData) {
        val n = f(local)
        local = n
        store.save(n)
    }

    fun updateSettings(f: (Settings) -> Settings) = updateLocal { it.copy(settings = f(it.settings)) }

    /** Events whose sound is a user-chosen file rather than the built-in one. */
    var customSounds by mutableStateOf(sounds.customSet()); private set

    fun previewSound(fx: Sounds.Fx) = sounds.play(fx)

    fun chooseSound(fx: Sounds.Fx, uri: android.net.Uri) {
        viewModelScope.launch {
            val problem = withContext(Dispatchers.IO) { sounds.importCustom(fx, uri) }
            customSounds = sounds.customSet()
            if (problem != null) dialog = AimDialog("Sounds", problem)
            else sounds.play(fx)
        }
    }

    fun resetSound(fx: Sounds.Fx) {
        sounds.reset(fx)
        customSounds = sounds.customSet()
    }

    private fun play(fx: Sounds.Fx) {
        if (local.settings.sounds) sounds.play(fx)
    }

    private fun sendMethod(): String = when (local.settings.sendMethod) {
        SendMethod.APPLE_SCRIPT -> "apple-script"
        SendMethod.PRIVATE_API -> "private-api"
        SendMethod.AUTO -> if (serverInfo?.privateApi == true && serverInfo?.helperConnected == true) "private-api" else "apple-script"
    }

    // ---- sign on / off -----------------------------------------------------------------------
    fun updateCreds(f: (Credentials) -> Credentials) { creds = f(creds) }

    fun signOn() {
        if (signOnJob?.isActive == true) return
        val url = BlueBubblesClient.normalizeUrl(creds.serverUrl)
        if (url == null) {
            dialog = AimDialog("Sign On Error", "Please enter your BlueBubbles server address (for example https://example.ngrok.app or http://192.168.1.20:1234).")
            return
        }
        if (creds.password.isBlank()) {
            dialog = AimDialog("Sign On Error", "Please enter your server password.")
            return
        }
        signOnJob = viewModelScope.launch {
            try {
                signOnStage = SignOnStage.CONNECTING
                val c = BlueBubblesClient(url, creds.password, creds.trustSelfSigned)
                c.ping()
                signOnStage = SignOnStage.VERIFYING
                delay(250)
                val info = runCatching { c.serverInfo() }.getOrNull()
                signOnStage = SignOnStage.STARTING
                val contactList = runCatching { c.contacts() }.getOrDefault(emptyList())
                val chatList = c.chats()

                // Commit
                client = c
                serverInfo = info
                contacts = contactList
                contactIndex = buildContactIndex(contactList)
                imageLoader = ImageLoader.Builder(getApplication()).okHttpClient(c.http).crossfade(true).build()
                resetSession()
                chatList.forEach { ch ->
                    chats[ch.guid] = ch
                    ch.lastMessage?.let { m ->
                        seen += m.guid
                        if (!m.isFromMe && m.dateCreated > 0) lastIncoming[ch.guid] = m.dateCreated
                    }
                }
                creds = creds.copy(serverUrl = url.toString().trimEnd('/'))
                secure.save(creds)
                if (local.profile.screenName.isBlank()) {
                    val sn = info?.detectedImessage?.let { BuddyLogic.squash(it.substringBefore('@')) } ?: "Me"
                    updateLocal { it.copy(profile = it.profile.copy(screenName = sn)) }
                }
                now = System.currentTimeMillis()
                screen = Screen.MAIN
                signOnStage = null
                startRealtime()
                startLoops()
                launch { refineRecentIncoming(c, chatList) }
                pendingOpen?.let { pendingOpen = null; if (chats.containsKey(it)) openWindow(it) }
            } catch (e: CancellationException) {
                signOnStage = null
                throw e
            } catch (e: BbError) {
                signOnStage = null
                dialog = AimDialog(if (e is BbError.BadPassword) "Incorrect Password" else "Sign On Error", e.message ?: "Unable to sign on.")
            } catch (e: Exception) {
                signOnStage = null
                dialog = AimDialog("Sign On Error", "Unable to sign on: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun cancelSignOn() {
        signOnJob?.cancel()
        signOnStage = null
    }

    private fun resetSession() {
        chats.clear(); messages.clear(); lastIncoming.clear(); unread.clear(); typing.clear()
        hasMoreHistory.clear(); loadingHistory.clear(); openWindows.clear(); newChatTargets.clear()
        activeWindow = null
        imVisible = false
        lastPresence.clear(); seen.clear(); presenceReady = false; pollFailures = 0; everConnectedLive = false
    }

    fun signOff() {
        loops?.cancel(); loops = null
        realtime?.disconnect(); realtime = null
        client = null
        resetSession()
        connection = ConnState.OFFLINE
        screen = Screen.SIGN_ON
        if (!creds.savePassword) creds = creds.copy(password = "")
        // Don't auto-login straight back in after an explicit sign off in this session.
    }

    private fun buildContactIndex(list: List<Contact>): Map<String, String> {
        val m = HashMap<String, String>()
        for (c in list) (c.phoneNumbers + c.emails).forEach { a ->
            val k = BuddyLogic.normalizeAddress(a)
            if (k.isNotEmpty()) m.putIfAbsent(k, c.displayName)
        }
        return m
    }

    /** For recent chats whose last message is ours, look back to find when *they* last wrote. */
    private suspend fun refineRecentIncoming(c: BlueBubblesClient, chatList: List<Chat>) {
        val cutoff = System.currentTimeMillis() - local.settings.awayHours * 3_600_000L
        val todo = chatList.filter { ch -> ch.lastMessage?.let { it.isFromMe && it.dateCreated > cutoff } == true }.take(40)
        val sem = Semaphore(4)
        coroutineScopeIgnoring {
            todo.map { ch ->
                viewModelScope.async {
                    sem.withPermit {
                        runCatching { c.messages(ch.guid, limit = 25, after = cutoff) }.getOrNull()
                            ?.firstOrNull { !it.isFromMe && it.dateCreated > 0 }
                            ?.let { m -> if (m.dateCreated > (lastIncoming[ch.guid] ?: 0L)) lastIncoming[ch.guid] = m.dateCreated }
                    }
                }
            }.awaitAll()
        }
        now = System.currentTimeMillis()
        buddies.forEach { lastPresence[it.chatGuid] = it.presence }
        presenceReady = true
    }

    private suspend fun coroutineScopeIgnoring(block: suspend () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    // ---- realtime + polling ---------------------------------------------------------------------
    private fun startRealtime() {
        val c = client ?: return
        realtime?.disconnect()
        realtime = RealtimeClient(c.baseUrl, creds.password, c.http, this).also { it.connect() }
        connection = ConnState.POLLING
    }

    private fun startLoops() {
        loops?.cancel()
        loops = viewModelScope.launch {
            launch {
                while (isActive) {
                    delay(20_000)
                    tickPresence()
                }
            }
            launch {
                while (isActive) {
                    delay(if (connection == ConnState.LIVE) 120_000 else 15_000)
                    sync(live = true)
                }
            }
        }
    }

    private fun tickPresence() {
        now = System.currentTimeMillis()
        // Expire stale typing indicators (servers sometimes miss the "stopped" event).
        typing.filterValues { now - it > 60_000 }.keys.forEach { typing.remove(it) }
        if (!presenceReady) return
        for (b in buddies) {
            val before = lastPresence[b.chatGuid]
            if (before == Presence.ONLINE && b.presence != Presence.ONLINE && !b.isGroupChat) {
                if (local.settings.buddyAlerts) {
                    play(Sounds.Fx.DOOR_CLOSE)
                    showAlert(b.screenName, signedOn = false)
                }
            }
            lastPresence[b.chatGuid] = b.presence
        }
    }

    private fun showAlert(sn: String, signedOn: Boolean) {
        val a = BuddyAlert(System.nanoTime(), sn, signedOn)
        alert = a
        viewModelScope.launch {
            delay(3_500)
            if (alert?.id == a.id) alert = null
        }
    }

    /** Re-reads the chat list and pulls in anything we missed (used by polling and after reconnects). */
    fun sync(live: Boolean) {
        val c = client ?: return
        viewModelScope.launch {
            try {
                val fresh = c.chats()
                pollFailures = 0
                if (connection == ConnState.LOST) connection = if (realtime?.isConnected == true) ConnState.LIVE else ConnState.POLLING
                for (ch in fresh) {
                    val old = chats[ch.guid]
                    val newLast = ch.lastMessage
                    val oldLast = old?.lastMessage
                    chats[ch.guid] = if (old != null && oldLast != null && (newLast == null || newLast.dateCreated < oldLast.dateCreated)) ch.copy(lastMessage = oldLast) else ch
                    if (newLast != null && newLast.guid != oldLast?.guid && newLast.dateCreated >= (oldLast?.dateCreated ?: 0L)) {
                        val loaded = messages[ch.guid]
                        if (loaded != null && oldLast != null) {
                            val missed = runCatching { c.messages(ch.guid, limit = 100, after = oldLast.dateCreated, sort = "ASC") }.getOrDefault(listOf(newLast))
                            missed.forEach { ingest(it, live) }
                        } else {
                            ingest(newLast, live)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BbError.BadPassword) {
                lostConnection("The server no longer accepts your password. Please sign on again.")
            } catch (e: Exception) {
                pollFailures++
                if (pollFailures >= 4 && realtime?.isConnected != true) lostConnection("Connection to the server was lost. (${e.message ?: "no response"})")
            }
        }
    }

    private fun lostConnection(msg: String) {
        if (connection == ConnState.LOST) return
        connection = ConnState.LOST
        dialog = AimDialog(
            "Disconnected", msg, AimDialog.Kind.ERROR,
            listOf("Reconnect" to { dialog = null; realtime?.disconnect(); startRealtime(); sync(true) }, "Sign Off" to { dialog = null; signOff() }),
        )
    }

    private fun onAppForeground() {
        if (screen != Screen.MAIN) return
        activeWindow?.let { unread[it] = 0; notifier.clear(it) }
        if (realtime?.isConnected != true) {
            realtime?.disconnect(); startRealtime()
        }
        sync(live = true)
    }

    override fun onConnected() {
        viewModelScope.launch {
            val reconnect = everConnectedLive
            everConnectedLive = true
            connection = ConnState.LIVE
            pollFailures = 0
            if (reconnect) sync(live = true)
        }
    }

    override fun onDisconnected(reason: String) {
        viewModelScope.launch { if (connection == ConnState.LIVE) connection = ConnState.POLLING }
    }

    override fun onNewMessage(json: JSONObject) {
        val m = BbJson.message(json) ?: return
        viewModelScope.launch { ingest(m, live = true) }
    }

    override fun onUpdatedMessage(json: JSONObject) {
        val m = BbJson.message(json) ?: return
        viewModelScope.launch {
            val cg = m.chatGuid ?: messages.entries.firstOrNull { e -> e.value.any { it.guid == m.guid } }?.key ?: return@launch
            messages[cg]?.let { list -> if (list.any { it.guid == m.guid }) messages[cg] = merge(list, m.copy(chatGuid = cg)) }
            chats[cg]?.let { ch -> if (ch.lastMessage?.guid == m.guid) chats[cg] = ch.copy(lastMessage = m.copy(chatGuid = cg)) }
        }
    }

    override fun onTyping(chatGuid: String, display: Boolean) {
        viewModelScope.launch { if (display) typing[chatGuid] = System.currentTimeMillis() else typing.remove(chatGuid) }
    }

    override fun onChatsChanged() {
        viewModelScope.launch { sync(live = false) }
    }

    // ---- message store ------------------------------------------------------------------------
    private fun merge(list: List<Message>, m: Message): List<Message> {
        var idx = list.indexOfFirst { it.guid == m.guid }
        if (idx < 0 && m.tempGuid != null) idx = list.indexOfFirst { it.guid == m.tempGuid }
        if (idx < 0 && m.isFromMe) idx = list.indexOfFirst { it.localState == Message.LocalState.SENDING && it.cleanText == m.cleanText && m.cleanText.isNotEmpty() }
        if (idx >= 0) {
            val out = list.toMutableList()
            out[idx] = m.copy(localState = Message.LocalState.CONFIRMED)
            return out.sortedBy { if (it.dateCreated > 0) it.dateCreated else Long.MAX_VALUE }
        }
        val out = list.toMutableList()
        var pos = out.size
        while (pos > 0 && out[pos - 1].dateCreated > m.dateCreated && out[pos - 1].localState == Message.LocalState.CONFIRMED) pos--
        out.add(pos, m)
        return out
    }

    private fun ingest(m: Message, live: Boolean) {
        val cg = m.chatGuid ?: return
        messages[cg]?.let { messages[cg] = merge(it, m) }
        val chat = chats[cg]
        if (chat == null) {
            sync(live = false)
        } else if (m.dateCreated >= chat.lastActivity) {
            chats[cg] = chat.copy(lastMessage = m)
        }
        if (m.isFromMe) return
        if (!seen.add(m.guid)) return
        if (seen.size > 5000) seen.remove(seen.first())
        val prev = lastIncoming[cg]
        if (m.dateCreated > (prev ?: 0L)) lastIncoming[cg] = m.dateCreated
        typing.remove(cg)
        if (!live) return
        now = System.currentTimeMillis()

        val focused = buddyApp.isForeground && activeWindow == cg && screen == Screen.MAIN
        if (!focused) unread[cg] = (unread[cg] ?: 0) + 1
        val isDm = chat?.isGroup == false
        val signedOn = isDm && presenceReady && BuddyLogic.isSignOn(prev, m.dateCreated, local.settings.onlineMinutes)
        val sn = screenNameFor(cg, m.handleAddress)
        if (signedOn) lastPresence[cg] = Presence.ONLINE
        if (buddyApp.isForeground) {
            if (signedOn && local.settings.buddyAlerts) {
                play(Sounds.Fx.DOOR_OPEN)
                showAlert(sn, signedOn = true)
                viewModelScope.launch { delay(900); play(Sounds.Fx.IM_RECEIVE) }
            } else if (!m.isReaction) {
                play(Sounds.Fx.IM_RECEIVE)
            }
        } else if (local.settings.notifications) {
            val body = when {
                m.isReaction -> "reacted to a message"
                m.cleanText.isNotEmpty() -> m.cleanText
                m.attachments.isNotEmpty() -> "sent you a file"
                else -> "sent you an IM"
            }
            val title = if (chat?.isGroup == true) "$sn in ${buddyFor(cg)?.screenName ?: "Chat Room"}" else sn
            notifier.postIm(cg, title, body)
        }
    }

    // ---- IM windows ---------------------------------------------------------------------------
    fun openWindow(chatGuid: String) {
        if (chatGuid !in openWindows) openWindows.add(chatGuid)
        activeWindow = chatGuid
        imVisible = true
        unread[chatGuid] = 0
        notifier.clear(chatGuid)
        if (messages[chatGuid] == null && !chatGuid.startsWith(NEW_CHAT_PREFIX)) loadHistory(chatGuid, older = false)
        if (chatGuid.startsWith(NEW_CHAT_PREFIX) && messages[chatGuid] == null) messages[chatGuid] = emptyList()
    }

    fun openAddress(address: String) {
        val norm = BuddyLogic.normalizeAddress(address)
        val existing = chats.values.firstOrNull { !it.isGroup && it.participants.any { p -> BuddyLogic.normalizeAddress(p.address) == norm } }
        if (existing != null) { openWindow(existing.guid); return }
        val key = NEW_CHAT_PREFIX + address.trim()
        newChatTargets[key] = address.trim()
        openWindow(key)
    }

    fun minimizeIm() { imVisible = false }

    fun focusWindow(chatGuid: String) {
        activeWindow = chatGuid
        imVisible = true
        unread[chatGuid] = 0
        notifier.clear(chatGuid)
    }

    fun closeWindow(chatGuid: String) {
        val i = openWindows.indexOf(chatGuid)
        openWindows.remove(chatGuid)
        if (activeWindow == chatGuid) activeWindow = openWindows.getOrNull((i - 1).coerceAtLeast(0)) ?: openWindows.lastOrNull()
        if (openWindows.isEmpty()) imVisible = false
        if (chatGuid.startsWith(NEW_CHAT_PREFIX) && messages[chatGuid].isNullOrEmpty()) {
            newChatTargets.remove(chatGuid); messages.remove(chatGuid)
        }
    }

    fun closeAllWindows() {
        openWindows.toList().forEach { closeWindow(it) }
    }

    fun cycleWindow(delta: Int) {
        if (openWindows.size < 2) return
        val i = openWindows.indexOf(activeWindow).coerceAtLeast(0)
        focusWindow(openWindows[(i + delta + openWindows.size) % openWindows.size])
    }

    fun loadHistory(chatGuid: String, older: Boolean) {
        val c = client ?: return
        if (loadingHistory[chatGuid] == true) return
        loadingHistory[chatGuid] = true
        viewModelScope.launch {
            try {
                val current = messages[chatGuid].orEmpty()
                val before = if (older) current.firstOrNull { it.dateCreated > 0 }?.dateCreated else null
                val page = c.messages(chatGuid, limit = HISTORY_PAGE, before = before).sortedBy { it.dateCreated }
                var list = messages[chatGuid].orEmpty()
                for (m in page) list = merge(list, m)
                messages[chatGuid] = list
                hasMoreHistory[chatGuid] = page.size >= HISTORY_PAGE
                page.lastOrNull { !it.isFromMe }?.let { m -> if (m.dateCreated > (lastIncoming[chatGuid] ?: 0L)) lastIncoming[chatGuid] = m.dateCreated }
                page.forEach { seen += it.guid }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (messages[chatGuid] == null) messages[chatGuid] = emptyList()
                dialog = AimDialog("Instant Message", "Couldn't load the conversation history: ${e.message}")
            } finally {
                loadingHistory[chatGuid] = false
            }
        }
    }

    fun send(chatGuid: String, raw: String) {
        val c = client ?: return
        val text = raw.trimEnd()
        if (text.isBlank()) return
        val temp = BlueBubblesClient.newTempGuid()
        val pending = Message(temp, text, true, System.currentTimeMillis(), chatGuid = chatGuid, tempGuid = temp, localState = Message.LocalState.SENDING)
        messages[chatGuid] = messages[chatGuid].orEmpty() + pending
        drafts.remove(chatGuid)
        play(Sounds.Fx.IM_SEND)
        viewModelScope.launch {
            try {
                if (chatGuid.startsWith(NEW_CHAT_PREFIX)) {
                    val address = newChatTargets[chatGuid] ?: chatGuid.removePrefix(NEW_CHAT_PREFIX)
                    val chat = c.createChat(address, text, temp, sendMethod()) ?: throw BbError.Server(500, "The server couldn't start the conversation.")
                    adoptNewChat(chatGuid, chat)
                } else {
                    val sent = c.sendText(chatGuid, text, temp, sendMethod())
                    val list = messages[chatGuid].orEmpty()
                    messages[chatGuid] = if (sent != null) merge(list, sent.copy(tempGuid = temp)) else list.map {
                        if (it.guid == temp) it.copy(localState = Message.LocalState.CONFIRMED) else it
                    }
                    sent?.let { m -> chats[chatGuid]?.let { ch -> if (m.dateCreated >= ch.lastActivity) chats[chatGuid] = ch.copy(lastMessage = m) } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages[chatGuid] = messages[chatGuid].orEmpty().map { if (it.guid == temp) it.copy(localState = Message.LocalState.FAILED) else it }
                val who = buddyFor(chatGuid)?.screenName ?: "your buddy"
                dialog = AimDialog("Message Not Sent", "Your message to $who could not be sent.\n\n${e.message ?: ""}".trim())
            }
        }
    }

    private fun adoptNewChat(tempKey: String, chat: Chat) {
        chats[chat.guid] = chat
        val moved = messages.remove(tempKey).orEmpty().map { it.copy(chatGuid = chat.guid, localState = Message.LocalState.CONFIRMED) }
        messages[chat.guid] = moved
        newChatTargets.remove(tempKey)
        val i = openWindows.indexOf(tempKey)
        if (i >= 0) openWindows[i] = chat.guid
        if (activeWindow == tempKey) activeWindow = chat.guid
        loadHistory(chat.guid, older = false)
    }

    fun retry(chatGuid: String, failed: Message) {
        messages[chatGuid] = messages[chatGuid].orEmpty().filterNot { it.guid == failed.guid }
        send(chatGuid, failed.text ?: return)
    }

    fun sendImage(chatGuid: String, uri: Uri) {
        val c = client ?: return
        if (chatGuid.startsWith(NEW_CHAT_PREFIX)) {
            dialog = AimDialog("Send Picture", "Send a text first to start this conversation, then you can send pictures.", AimDialog.Kind.INFO)
            return
        }
        val ctx = getApplication<Application>()
        val temp = BlueBubblesClient.newTempGuid()
        viewModelScope.launch {
            try {
                val resolver = ctx.contentResolver
                val mime = resolver.getType(uri) ?: "image/jpeg"
                var name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                    if (cur.moveToFirst()) cur.getString(0) else null
                } ?: "picture"
                name = name.replace(Regex("[/\\\\]"), "_")
                if (!name.contains('.')) name += "." + (MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg")
                val file = withContext(Dispatchers.IO) {
                    val f = File(ctx.cacheDir, "outgoing/$temp/$name")
                    f.parentFile?.mkdirs()
                    resolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
                    f
                }
                val pending = Message(temp, null, true, System.currentTimeMillis(), chatGuid = chatGuid, tempGuid = temp,
                    attachments = listOf(Attachment(temp, mime, name, file.length())), localState = Message.LocalState.SENDING)
                messages[chatGuid] = messages[chatGuid].orEmpty() + pending
                play(Sounds.Fx.IM_SEND)
                val sent = c.sendAttachment(chatGuid, file, name, mime, temp, sendMethod())
                val list = messages[chatGuid].orEmpty()
                messages[chatGuid] = if (sent != null) merge(list, sent.copy(tempGuid = temp)) else list.map {
                    if (it.guid == temp) it.copy(localState = Message.LocalState.CONFIRMED) else it
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                messages[chatGuid] = messages[chatGuid].orEmpty().map { if (it.guid == temp) it.copy(localState = Message.LocalState.FAILED) else it }
                dialog = AimDialog("Picture Not Sent", "The picture could not be sent.\n\n${e.message ?: ""}".trim())
            }
        }
    }

    fun openAttachment(att: Attachment) {
        val c = client ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                val safe = att.displayName.replace(Regex("[/\\\\]"), "_")
                val f = File(ctx.cacheDir, "attachments/${att.guid.hashCode()}/$safe")
                if (!f.exists() || f.length() == 0L) c.downloadAttachment(att.guid, f)
                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, att.mimeType ?: "*/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(Intent.createChooser(intent, "Open ${att.displayName}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dialog = AimDialog("File Transfer", "Couldn't open ${att.displayName}: ${e.message}")
            }
        }
    }

    // ---- local customisation ---------------------------------------------------------------------
    fun setAlias(chatGuid: String, alias: String) = updateLocal {
        val a = alias.trim()
        it.copy(aliases = if (a.isEmpty()) it.aliases - chatGuid else it.aliases + (chatGuid to a.take(32)))
    }

    fun assignGroup(chatGuid: String, group: String?) = updateLocal {
        it.copy(assignments = if (group == null || group == BuddyLogic.RECENT) it.assignments - chatGuid else it.assignments + (chatGuid to group))
    }

    fun addGroup(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty() || n in local.groups || n == BuddyLogic.RECENT || n == BuddyLogic.OFFLINE || n == BuddyLogic.CHAT_ROOMS) return false
        updateLocal { it.copy(groups = it.groups + n) }
        return true
    }

    fun renameGroup(old: String, new: String): Boolean {
        val n = new.trim()
        if (n.isEmpty() || n == old || n in local.groups || n == BuddyLogic.RECENT || n == BuddyLogic.OFFLINE || n == BuddyLogic.CHAT_ROOMS) return false
        updateLocal { d ->
            d.copy(
                groups = d.groups.map { if (it == old) n else it },
                assignments = d.assignments.mapValues { (_, g) -> if (g == old) n else g },
                collapsed = d.collapsed.map { if (it == old) n else it }.toSet(),
            )
        }
        return true
    }

    fun deleteGroup(name: String) = updateLocal { d ->
        d.copy(groups = d.groups - name, assignments = d.assignments.filterValues { it != name }, collapsed = d.collapsed - name)
    }

    fun moveGroup(name: String, delta: Int) = updateLocal { d ->
        val i = d.groups.indexOf(name)
        val j = i + delta
        if (i < 0 || j !in d.groups.indices) d else d.copy(groups = d.groups.toMutableList().apply { add(j, removeAt(i)) })
    }

    fun toggleCollapsed(key: String) = updateLocal {
        it.copy(collapsed = if (key in it.collapsed) it.collapsed - key else it.collapsed + key)
    }

    fun setAway(msg: AwayMessage?) = updateLocal { it.copy(activeAway = msg) }

    fun saveAwayMessages(list: List<AwayMessage>) = updateLocal { it.copy(awayMessages = list) }

    fun setProfile(screenName: String, text: String) = updateLocal {
        it.copy(profile = it.profile.copy(screenName = BuddyLogic.squash(screenName).take(16), profileText = text))
    }

    fun setTextStyle(f: (com.sudocodyk.buddylist.domain.TextStyleSpec) -> com.sudocodyk.buddylist.domain.TextStyleSpec) =
        updateLocal { it.copy(textStyle = f(it.textStyle)) }

    fun testConnection() {
        val c = client ?: return
        viewModelScope.launch {
            dialog = try {
                c.ping()
                val info = c.serverInfo()
                serverInfo = info
                AimDialog("Connection OK", "Connected to BlueBubbles server ${info.serverVersion ?: ""} on macOS ${info.osVersion ?: "?"}.\nPrivate API: ${if (info.privateApi) "on" else "off"} · Live updates: ${if (realtime?.isConnected == true) "socket" else "polling"}", AimDialog.Kind.INFO)
            } catch (e: Exception) {
                AimDialog("Connection Problem", e.message ?: "The server didn't answer.")
            }
        }
    }

    fun handleIntent(intent: Intent?) {
        val guid = intent?.getStringExtra(Notifier.EXTRA_CHAT) ?: return
        if (screen == Screen.MAIN) openWindow(guid) else pendingOpen = guid
    }

    override fun onCleared() {
        realtime?.disconnect()
        sounds.release()
        buddyApp.onForeground = null
        super.onCleared()
    }
}
