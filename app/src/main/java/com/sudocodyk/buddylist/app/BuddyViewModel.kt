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
import androidx.core.content.IntentCompat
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
import com.sudocodyk.buddylist.data.OutboxItem
import com.sudocodyk.buddylist.data.OutboxPolicy
import com.sudocodyk.buddylist.data.OutboxStore
import com.sudocodyk.buddylist.data.OutboxTransport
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
import com.sudocodyk.buddylist.platform.BlueBubblesKeepAliveService
import com.sudocodyk.buddylist.platform.Notifier
import com.sudocodyk.buddylist.platform.OutgoingImagePrep
import com.sudocodyk.buddylist.platform.Sounds
import com.sudocodyk.buddylist.data.BuddyBookStore
import com.sudocodyk.buddylist.domain.AddressKey
import com.sudocodyk.buddylist.domain.AwayPolicy
import com.sudocodyk.buddylist.domain.BuddyBook
import com.sudocodyk.buddylist.domain.BuddyBookOps
import com.sudocodyk.buddylist.domain.BuddyHome
import com.sudocodyk.buddylist.domain.BuddyHomeBuilder
import com.sudocodyk.buddylist.domain.BuddySearch
import com.sudocodyk.buddylist.domain.Channel
import com.sudocodyk.buddylist.domain.ChannelPolicy
import com.sudocodyk.buddylist.domain.Conversation
import com.sudocodyk.buddylist.domain.ConversationMerge
import com.sudocodyk.buddylist.domain.SearchHit
import com.sudocodyk.buddylist.domain.SmsMessage
import com.sudocodyk.buddylist.domain.SmsRoleState
import com.sudocodyk.buddylist.domain.SmsThread
import com.sudocodyk.buddylist.domain.MediaPolicy
import com.sudocodyk.buddylist.domain.MessageDeduplicator
import com.sudocodyk.buddylist.domain.UnifiedTranscript
import com.sudocodyk.buddylist.domain.SendDiagnostics
import com.sudocodyk.buddylist.platform.MediaAttachmentHelper
import com.sudocodyk.buddylist.platform.sms.SmsEvents
import com.sudocodyk.buddylist.platform.sms.SmsRepository
import com.sudocodyk.buddylist.platform.sms.MmsDownloader
import com.sudocodyk.buddylist.domain.SmsPaging
import com.sudocodyk.buddylist.domain.MmsPdu
import android.database.ContentObserver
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

enum class Screen { SIGN_ON, MAIN }
/** Disney Edition navigation: the Buddy List, one conversation, or Setup. */
enum class Route { HOME, CHAT, SETUP }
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

data class PendingSharedImage(
    val filePath: String,
    val name: String,
    val mime: String,
    val caption: String? = null,
)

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
    private val outboxFilesDir = File(app.filesDir, "outbox")
    private val outboxStore = OutboxStore(File(app.filesDir, OutboxStore.FILE_NAME), outboxFilesDir)
    private val outboxInFlight = HashSet<String>()
    /** Local file paths for pending/failed outbox image attachments (tempGuid -> absolutePath). */
    val outboxImagePaths = mutableStateMapOf<String, String>()
    private val historyLoaded = HashSet<String>()
    private var syncJob: Job? = null
    private var outboxRetryJob: Job? = null
    private var outboxRetryScheduledAt: Long = 0L
    private var activeNetworkHandle: Long? = null
    /** Set when the default network is lost, so the next onAvailable forces a zombie-socket replacement. */
    private var networkLost = false
    private var explicitlySignedOff = false
    var pendingSharedImage by mutableStateOf<PendingSharedImage?>(null); private set

    // ---- UI state -------------------------------------------------------------------------
    // The Buddy List is always available (SMS works without BlueBubbles); signing on to iMessage is optional.
    var screen by mutableStateOf(Screen.MAIN); private set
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

    // ---- Disney Edition: saved Buddy List, Android SMS and the unified conversation list ---------
    var route by mutableStateOf(Route.HOME); private set
    /** The open conversation's key (address key, or "bb:<guid>" for iMessage groups). */
    var activeKey by mutableStateOf<String?>(null); private set
    var addBuddyQuery by mutableStateOf<String?>(null); private set
    var showStatusPicker by mutableStateOf(false)
    /** Set when a flow needs the system "default SMS app" prompt; the UI launches it and clears this. */
    var wantSmsRole by mutableStateOf(false)
    var wantPermissions by mutableStateOf(false)

    private val bookStore = BuddyBookStore(File(app.filesDir, BuddyBookStore.FILE_NAME))
    /** Cody's saved buddies. Only Pin / Unpin / Rename / Reorder change it; sign-on and refreshes never do. */
    var book by mutableStateOf(bookStore.load()); private set

    val sms = SmsRepository(app)
    var smsRole by mutableStateOf(sms.roleState()); private set
    var smsPermissions by mutableStateOf(sms.canRead() && sms.canSend()); private set
    var contactsPermission by mutableStateOf(sms.canReadContacts()); private set
    var smsThreads by mutableStateOf<List<SmsThread>>(emptyList()); private set
    val smsMessages = mutableStateMapOf<Long, List<SmsMessage>>()
    /** How many of the newest messages are loaded per SMS thread (grows with "Load earlier messages"). */
    private val smsLimit = HashMap<Long, Int>()
    val smsHasMore = mutableStateMapOf<Long, Boolean>()
    val smsLoadingOlder = mutableStateMapOf<Long, Boolean>()
    private var lastSmsMaintenance = 0L
    /** Shows MMS pictures (content://mms/part/...) even when iMessage isn't signed on. */
    val localImageLoader: ImageLoader by lazy { ImageLoader.Builder(getApplication()).crossfade(true).build() }
    /** Optimistic outgoing SMS per conversation key until the provider row shows up. */
    val smsPending = mutableStateMapOf<String, List<SmsMessage>>()
    var phoneContacts by mutableStateOf<List<Contact>>(emptyList()); private set
    private var phoneIndex: Map<String, String> = emptyMap()
    private var smsObserver: ContentObserver? = null
    private var smsRefreshJob: Job? = null
    /** People opened from search / share intents that don't have a conversation yet: key -> (address, name). */
    val adhoc = mutableStateMapOf<String, Pair<String, String?>>()
    /** Channel Cody picked in a conversation this session. */
    val channelChoice = mutableStateMapOf<String, Channel>()
    /** BlueBubbles "new:<address>" window key for a conversation that has no iMessage chat yet. */
    private val bbPending = HashMap<String, String>()

    val imessageReady: Boolean get() = connection != ConnState.OFFLINE
    val smsReady: Boolean get() = smsRole != SmsRoleState.UNAVAILABLE

    val conversations: List<Conversation> by derivedStateOf {
        ConversationMerge.merge(chats.values, smsThreads, ::contactName, unread) { previewOf(it) }
    }

    val home: BuddyHome by derivedStateOf { BuddyHomeBuilder.build(book, conversations) }

    fun conversation(key: String?): Conversation? = key?.let { k -> conversations.firstOrNull { it.key == k } }

    fun addressFor(key: String): String? = conversation(key)?.address ?: book.buddies.firstOrNull { it.key == key }?.address ?: adhoc[key]?.first

    fun titleFor(key: String): String {
        book.buddies.firstOrNull { it.key == key }?.displayName?.takeIf { it.isNotBlank() }?.let { return it }
        conversation(key)?.let { return it.title }
        adhoc[key]?.let { (a, n) -> return n?.takeIf { it.isNotBlank() } ?: contactName(a) ?: BuddyLogic.prettyAddress(a) }
        return BuddyLogic.prettyAddress(key)
    }

    private fun updateBook(f: (BuddyBook) -> BuddyBook) {
        val n = f(book)
        if (n == book) return
        book = n
        try { bookStore.save(n) } catch (e: Exception) {
            dialog = AimDialog("Buddy List", "Couldn't save your Buddy List: ${e.message ?: "storage error"}")
        }
    }

    fun channelsFor(key: String): List<Channel> = ChannelPolicy.available(conversation(key), addressFor(key), imessageReady, smsReady)

    fun channelFor(key: String): Channel? {
        val options = channelsFor(key)
        channelChoice[key]?.let { if (it in options) return it }
        return ChannelPolicy.preferred(conversation(key), book.buddies.firstOrNull { it.key == key }, addressFor(key), imessageReady, smsReady)
    }

    fun chooseChannel(key: String, channel: Channel) {
        channelChoice[key] = channel
        if (book.buddies.any { it.key == key }) addressFor(key)?.let { a -> updateBook { BuddyBookOps.setChannel(it, a, channel) } }
    }

    // Pin / unpin ----------------------------------------------------------------------------------
    fun isPinned(key: String) = book.buddies.any { it.key == key }

    fun pin(key: String) {
        val conv = conversation(key)
        if (conv?.isGroup == true) { dialog = AimDialog("Pin Buddy", "Group chats stay in Recent Chats for now.", AimDialog.Kind.INFO); return }
        val address = addressFor(key) ?: return
        val name = adhoc[key]?.second?.takeIf { it.isNotBlank() } ?: conv?.title ?: contactName(address) ?: BuddyLogic.prettyAddress(address)
        val ch = channelFor(key) ?: if (AddressKey.isPhone(address)) Channel.SMS else Channel.IMESSAGE
        updateBook { BuddyBookOps.pin(it, address, name, ch, System.currentTimeMillis()) }
    }

    fun pinHit(hit: SearchHit) {
        val ch = when {
            !AddressKey.isPhone(hit.address) -> Channel.IMESSAGE
            hit.conversationKey?.let { conversation(it)?.imessageGuid } != null && imessageReady -> Channel.IMESSAGE
            smsReady -> Channel.SMS
            else -> Channel.IMESSAGE
        }
        updateBook { BuddyBookOps.pin(it, hit.address, hit.name, ch, System.currentTimeMillis()) }
    }

    fun unpin(key: String) { addressFor(key)?.let { a -> updateBook { BuddyBookOps.unpin(it, a) } } }
    fun togglePin(key: String) = if (isPinned(key)) unpin(key) else pin(key)
    fun moveBuddy(key: String, delta: Int) { addressFor(key)?.let { a -> updateBook { BuddyBookOps.move(it, a, delta) } } }
    fun renameBuddy(key: String, name: String) { addressFor(key)?.let { a -> updateBook { BuddyBookOps.rename(it, a, name) } } }

    // Navigation -----------------------------------------------------------------------------------
    fun openAddBuddy(prefill: String = "") { addBuddyQuery = prefill }
    fun updateAddBuddyQuery(q: String) { addBuddyQuery = q }
    fun closeAddBuddy() { addBuddyQuery = null }
    fun openSetup() { addBuddyQuery = null; route = Route.SETUP; refreshSmsState() }
    fun goHome() {
        closeAllWindows()
        activeKey = null
        route = Route.HOME
    }

    fun searchHits(query: String): List<SearchHit> = BuddySearch.search(query, contacts + phoneContacts, conversations, book)

    fun openConversation(key: String) {
        addBuddyQuery = null
        showStatusPicker = false
        activeKey = key
        route = Route.CHAT
        val conv = conversation(key)
        conv?.imessageGuid?.let { g -> if (client != null) openWindow(g) }
        // Also load the person's other BlueBubbles chats (e.g. an SMS;-; chat on the Mac) so history is complete.
        if (client != null) conv?.bbGuids.orEmpty().filter { it != conv?.imessageGuid }.forEach { g -> if (g !in historyLoaded) loadHistory(g, older = false) }
        conv?.smsThreadId?.let { t -> loadSms(t); viewModelScope.launch(Dispatchers.IO) { sms.markRead(t) } }
        notifier.clearConversation(key)
        pendingShare?.let { setDraft(key, it); pendingShare = null }
    }

    fun setDraft(key: String, text: String) {
        if (text.isEmpty()) drafts.remove(key) else drafts[key] = text
        viewModelScope.launch(Dispatchers.IO) { outboxStore.setDraft(key, text) }
    }

    fun clearDraft(key: String) {
        drafts.remove(key)
        viewModelScope.launch(Dispatchers.IO) { outboxStore.clearDraft(key) }
    }

    fun openAddress(address: String, name: String?) {
        val k = AddressKey.of(address)
        if (k.isEmpty()) return
        if (conversation(k) == null && book.buddies.none { it.key == k }) adhoc[k] = address.trim() to name
        openConversation(k)
    }

    fun messageHit(hit: SearchHit) = openAddress(hit.address, hit.name)

    /** Every BlueBubbles chat that belongs to this conversation (all services), send chat first. */
    private fun bbGuidsFor(key: String): List<String> {
        val conv = conversation(key)
        val primary = conv?.imessageGuid ?: bbPending[key]
        val all = conv?.bbGuids.orEmpty()
        return (listOfNotNull(primary) + all).distinct()
    }

    /** The merged iMessage + SMS transcript for a conversation. */
    fun unifiedMessages(key: String): List<Message> {
        val conv = conversation(key)
        val bb = bbGuidsFor(key).flatMap { messages[it].orEmpty() }.sortedBy { if (it.dateCreated > 0) it.dateCreated else Long.MAX_VALUE }
        val smsList = conv?.smsThreadId?.let { smsMessages[it] }.orEmpty()
        return UnifiedTranscript.merge(bb, smsList, smsPending[key].orEmpty(), key)
    }

    // Sending --------------------------------------------------------------------------------------
    fun sendUnified(key: String, raw: String, channel: Channel) {
        val text = AwayPolicy.outgoingText(raw, local.activeAway)
        if (text.isBlank()) return
        clearDraft(key)
        when (channel) {
            Channel.IMESSAGE -> {
                if (client == null) { dialog = AimDialog("iMessage", "iMessage is off. Sign on in Setup, or switch this message to SMS.", AimDialog.Kind.INFO); return }
                val conv = conversation(key)
                val guid = conv?.imessageGuid ?: run {
                    val address = addressFor(key)
                    if (address == null) {
                        dialog = AimDialog("Message Not Sent", "Buddy List couldn't find an address for this conversation, so your message was not sent.")
                        return
                    }
                    super_openAddress(address)
                    activeWindow?.also { bbPending[key] = it }
                }
                if (guid == null) {
                    dialog = AimDialog("Message Not Sent", "Buddy List couldn't find the iMessage chat for this conversation, so your message was not sent.")
                    return
                }
                send(guid, text)
            }
            Channel.SMS -> sendSms(key, text)
        }
    }

    private fun super_openAddress(address: String) = openBbAddress(address)

    private fun sendSms(key: String, text: String) {
        val address = addressFor(key)
        if (address == null || !AddressKey.isPhone(address)) {
            dialog = AimDialog("SMS", "SMS needs a phone number.", AimDialog.Kind.INFO); return
        }
        if (!sms.canSend()) {
            dialog = AimDialog(
                "Texting Setup", "To send texts, make Buddy List your default SMS app (or allow SMS access).", AimDialog.Kind.QUESTION,
                listOf("Set as Default SMS App" to { dialog = null; wantSmsRole = true }, "Not now" to { dialog = null }),
            )
            return
        }
        val temp = SmsMessage(-System.nanoTime(), -1, address, text, System.currentTimeMillis(), 4)
        smsPending[key] = smsPending[key].orEmpty() + temp
        play(Sounds.Fx.IM_SEND)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { sms.send(address, text) }
                delay(500)
                refreshSms()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                smsPending[key] = smsPending[key].orEmpty().map { if (it.id == temp.id) it.copy(type = 5) else it }
                dialog = AimDialog("Message Not Sent", "Your text to ${titleFor(key)} could not be sent.\n\n${e.message ?: ""}".trim())
            }
        }
    }

    fun retryUnified(key: String, failed: Message) {
        val detail = SendDiagnostics.failureDetail(failed)
        if (detail != null) {
            dialog = AimDialog(
                "Message Not Delivered",
                detail,
                AimDialog.Kind.ERROR,
                listOf(
                    "Retry" to { dialog = null; performRetryUnified(key, failed) },
                    "Dismiss" to { dialog = null; dismissFailedMessage(key, failed) },
                    "Cancel" to { dialog = null },
                ),
            )
            return
        }
        performRetryUnified(key, failed)
    }

    fun dismissFailedMessage(key: String, failed: Message) {
        val outboxKey = failed.tempGuid ?: failed.guid
        if (failed.guid.startsWith(UnifiedTranscript.SMS_PREFIX)) {
            val id = failed.guid.removePrefix(UnifiedTranscript.SMS_PREFIX).toLongOrNull()
            smsPending[key] = smsPending[key].orEmpty().filterNot { it.id == id }
        } else {
            val guids = (bbGuidsFor(key) + listOfNotNull(failed.chatGuid)).distinct()
            guids.forEach { cg ->
                messages[cg] = messages[cg].orEmpty().filterNot { it.guid == failed.guid || it.tempGuid == outboxKey }
            }
        }
        outboxImagePaths.remove(outboxKey)
        viewModelScope.launch(Dispatchers.IO) { outboxStore.remove(outboxKey, deleteAttachmentFile = true) }
    }

    private fun performRetryUnified(key: String, failed: Message) {
        if (failed.guid.startsWith(UnifiedTranscript.SMS_PREFIX)) {
            val body = failed.text?.takeIf { it.isNotBlank() }
            if (body == null) {
                dialog = AimDialog("Message Not Sent", "This message has no text to retry.")
                return
            }
            val id = failed.guid.removePrefix(UnifiedTranscript.SMS_PREFIX).toLongOrNull()
            smsPending[key] = smsPending[key].orEmpty().filterNot { it.id == id }
            sendSms(key, body)
        } else {
            val targetGuid = conversation(key)?.imessageGuid ?: failed.chatGuid
            if (targetGuid == null) {
                dialog = AimDialog("Message Not Sent", "Buddy List couldn't find the chat to retry this message in.")
                return
            }
            failed.chatGuid?.takeIf { it != targetGuid }?.let { oldGuid ->
                messages[oldGuid] = messages[oldGuid].orEmpty().filterNot { it.guid == failed.guid }
            }
            retry(targetGuid, failed)
        }
    }

    // Android SMS sync -----------------------------------------------------------------------------
    fun refreshSmsState() {
        smsRole = sms.roleState()
        smsPermissions = sms.canRead() && sms.canSend()
        contactsPermission = sms.canReadContacts()
        if (sms.canRead() && smsObserver == null) smsObserver = sms.observe { refreshSms() }
        refreshSms()
        if (contactsPermission && phoneContacts.isEmpty()) {
            viewModelScope.launch {
                val list = withContext(Dispatchers.IO) { sms.phoneContacts() }
                phoneContacts = list
                phoneIndex = buildContactIndex(list)
            }
        }
    }

    fun refreshSms() {
        smsRefreshJob?.cancel()
        smsRefreshJob = viewModelScope.launch {
            delay(120)
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastSmsMaintenance > 30_000) {
                lastSmsMaintenance = nowMs
                withContext(Dispatchers.IO) {
                    // Texts stuck "Sending..." with no sent report become retryable failures, and picture
                    // messages that couldn't download earlier are tried again.
                    runCatching { sms.recoverStaleOutbox() }
                    runCatching { MmsDownloader.retryPending(getApplication()) }
                }
            }
            val threads = withContext(Dispatchers.IO) { sms.threads() }
            smsThreads = threads
            activeKey?.let { k -> conversation(k)?.smsThreadId?.let { loadSms(it) } }
            // Drop optimistic rows that now exist in the provider.
            for (k in smsPending.keys.toList()) {
                val tid = conversation(k)?.smsThreadId ?: continue
                val stored = smsMessages[tid] ?: withContext(Dispatchers.IO) { sms.messages(tid, smsLimit[tid] ?: SmsPaging.FIRST_PAGE) }.also { smsMessages[tid] = it.messages; smsHasMore[tid] = it.hasMore }.messages
                smsPending[k] = UnifiedTranscript.stillPending(smsPending[k].orEmpty(), stored)
            }
        }
    }

    private fun loadSms(threadId: Long) {
        viewModelScope.launch {
            val page = withContext(Dispatchers.IO) { sms.messages(threadId, smsLimit[threadId] ?: SmsPaging.FIRST_PAGE) }
            smsMessages[threadId] = page.messages
            smsHasMore[threadId] = page.hasMore
        }
    }

    /** "Load earlier messages" for a long SMS/MMS thread (no 300-message ceiling). */
    fun loadOlderSms(threadId: Long) {
        if (smsLoadingOlder[threadId] == true || smsHasMore[threadId] != true) return
        smsLoadingOlder[threadId] = true
        val next = SmsPaging.nextLimit(smsLimit[threadId] ?: SmsPaging.FIRST_PAGE)
        smsLimit[threadId] = next
        viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) { sms.messages(threadId, next) }
                smsMessages[threadId] = page.messages
                smsHasMore[threadId] = page.hasMore
            } finally {
                smsLoadingOlder[threadId] = false
            }
        }
    }

    /** Older history for a conversation on both channels. */
    fun loadOlderUnified(key: String) {
        val conv = conversation(key)
        bbGuidsFor(key).forEach { g -> if (hasMoreHistory[g] == true) loadHistory(g, older = true) }
        conv?.smsThreadId?.let { loadOlderSms(it) }
    }

    fun hasOlder(key: String): Boolean {
        val conv = conversation(key) ?: return false
        return bbGuidsFor(key).any { hasMoreHistory[it] == true } || (conv.smsThreadId?.let { smsHasMore[it] } == true)
    }

    fun loadingOlder(key: String): Boolean {
        val conv = conversation(key) ?: return false
        return bbGuidsFor(key).any { loadingHistory[it] == true } || (conv.smsThreadId?.let { smsLoadingOlder[it] } == true)
    }

    private val _unmeteredNetwork = MutableStateFlow(false)
    /** True while the active network is unmetered (Wi-Fi/ethernet). Drives deferred video poster retries. */
    val unmeteredNetwork: StateFlow<Boolean> = _unmeteredNetwork.asStateFlow()
    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null

    private fun connectivityManager(): android.net.ConnectivityManager? =
        getApplication<Application>().getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager

    private fun refreshUnmetered() {
        _unmeteredNetwork.value = isNetworkUnmetered(getApplication())
    }

    private fun observeNetwork() {
        refreshUnmetered()
        val cm = connectivityManager() ?: return
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                refreshUnmetered()
                val handle = network.networkHandle
                // If onLost ran first it kept activeNetworkHandle, but also flag the loss so a
                // same-handle or cleared-handle return still counts as a transition.
                val switched = networkLost || (activeNetworkHandle != null && activeNetworkHandle != handle)
                networkLost = false
                activeNetworkHandle = handle
                viewModelScope.launch { onNetworkAvailable(networkSwitched = switched) }
            }
            override fun onLost(network: android.net.Network) {
                refreshUnmetered()
                // Keep activeNetworkHandle so the following onAvailable can compare handles,
                // and remember the loss in case the handle is later cleared or reused.
                if (activeNetworkHandle == null || activeNetworkHandle == network.networkHandle) {
                    networkLost = true
                }
            }
            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) = refreshUnmetered()
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        } catch (_: Throwable) {
            networkCallback = null
        }
    }


    init {
        outboxStore.loadDrafts().forEach { (k, v) -> drafts[k] = v }
        viewModelScope.launch(Dispatchers.IO) {
            OutgoingImagePrep.cleanupStaleTempDirs(getApplication<Application>().filesDir, getApplication<Application>().cacheDir)
        }
        observeNetwork()
        buddyApp.onForeground = { viewModelScope.launch { onAppForeground() } }
        if (!book.migratedLegacy) updateBook { BuddyBookOps.migrateLegacy(it, local.assignments, local.aliases, System.currentTimeMillis()) }
        refreshSmsState()
        viewModelScope.launch { SmsEvents.changed.collect { refreshSms() } }
        viewModelScope.launch {
            SmsEvents.incoming.collect { inc ->
                check(AwayPolicy.autoReply(inc.body, local.activeAway) == null)
                if (buddyApp.isForeground) play(Sounds.Fx.IM_RECEIVE)
            }
        }
        if (creds.autoLogin && creds.password.isNotBlank() && creds.serverUrl.isNotBlank()) signOn()
    }

    // ---- helpers ----------------------------------------------------------------------------
    fun contactName(address: String?): String? =
        address?.let { val k = BuddyLogic.normalizeAddress(it); contactIndex[k] ?: phoneIndex[k] }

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
        BlueBubblesClient.validate(url)?.let { msg ->
            // http:// to a public host would send the password in the clear: refuse before any request.
            dialog = AimDialog("Use https://", msg)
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
                explicitlySignedOff = false
                BlueBubblesKeepAliveService.startForUi(getApplication(), BlueBubblesKeepAliveService.STATUS_RECONNECTING)
                startRealtime()
                startLoops()
                restoreOutboxMessages()
                flushOutbox()
                launch { refineRecentIncoming(c, chatList) }
                pendingOpen?.let { pendingOpen = null; if (chats.containsKey(it)) handleIntent(Intent().putExtra(Notifier.EXTRA_CHAT, it)) }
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
        historyLoaded.clear(); outboxImagePaths.clear(); syncJob?.cancel(); syncJob = null; outboxRetryJob?.cancel(); outboxRetryJob = null
        lastPresence.clear(); seen.clear(); presenceReady = false; pollFailures = 0; everConnectedLive = false
    }

    fun signOff() {
        explicitlySignedOff = true
        BlueBubblesKeepAliveService.stop(getApplication())
        loops?.cancel(); loops = null
        realtime?.disconnect(); realtime = null
        client = null
        resetSession()
        connection = ConnState.OFFLINE
        bbPending.clear()
        // Stay on the Buddy List: saved buddies and SMS keep working without iMessage.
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
        realtime = RealtimeClient(c.baseUrl, creds.password, c.http, this, c.realtimeHttp).also { it.connect() }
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
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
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
        BlueBubblesKeepAliveService.updateStatus(getApplication(), BlueBubblesKeepAliveService.STATUS_RECONNECTING)
        dialog = AimDialog(
            "Disconnected", msg, AimDialog.Kind.ERROR,
            listOf("Reconnect" to { dialog = null; realtime?.disconnect(); startRealtime(); sync(true) }, "Sign Off" to { dialog = null; signOff() }),
        )
    }

    private fun onNetworkAvailable(networkSwitched: Boolean = false) {
        if (client != null) {
            if (networkSwitched || realtime?.isConnected != true) {
                realtime?.disconnect()
                startRealtime()
            }
            sync(live = true)
            flushOutbox()
        } else if (!explicitlySignedOff && creds.autoLogin && creds.password.isNotBlank() && creds.serverUrl.isNotBlank() && signOnJob?.isActive != true) {
            signOn()
        }
    }

    private fun onAppForeground() {
        refreshSmsState()
        if (client == null) {
            if (!explicitlySignedOff && creds.autoLogin && creds.password.isNotBlank() && creds.serverUrl.isNotBlank() && signOnJob?.isActive != true) {
                signOn()
            }
            return
        }
        BlueBubblesKeepAliveService.startForUi(
            getApplication(),
            if (connection == ConnState.LIVE) BlueBubblesKeepAliveService.STATUS_LIVE else BlueBubblesKeepAliveService.STATUS_RECONNECTING,
        )
        activeWindow?.let { unread[it] = 0; notifier.clear(it) }
        if (realtime?.isConnected != true) {
            realtime?.disconnect(); startRealtime()
        }
        sync(live = true)
        flushOutbox()
    }

    override fun onConnected() {
        viewModelScope.launch {
            val reconnect = everConnectedLive
            everConnectedLive = true
            connection = ConnState.LIVE
            pollFailures = 0
            BlueBubblesKeepAliveService.updateStatus(getApplication(), BlueBubblesKeepAliveService.STATUS_LIVE)
            if (reconnect) sync(live = true)
            flushOutbox()
        }
    }

    override fun onDisconnected(reason: String) {
        viewModelScope.launch {
            if (connection == ConnState.LIVE) connection = ConnState.POLLING
            if (client != null) BlueBubblesKeepAliveService.updateStatus(getApplication(), BlueBubblesKeepAliveService.STATUS_RECONNECTING)
        }
    }

    override fun onNewMessage(json: JSONObject) {
        val m = BbJson.message(json) ?: return
        viewModelScope.launch { ingest(m, live = true) }
    }

    /** Socket.IO "message-send-error": Messages on the Mac failed to deliver one of our messages. */
    override fun onMessageSendError(json: JSONObject) {
        val m = BbJson.message(json) ?: return
        viewModelScope.launch {
            val temp = m.tempGuid ?: json.optString("tempGuid").takeIf { it.isNotBlank() && it != "null" }
            var hit: String? = null
            for (cg in messages.keys.toList()) {
                val list = messages[cg] ?: continue
                if (list.any { it.guid == m.guid || (temp != null && (it.guid == temp || it.tempGuid == temp)) }) { hit = cg; break }
            }
            val cg = hit ?: m.chatGuid ?: return@launch
            val why = "Messages on the Mac could not deliver this message.\n\n" + SendDiagnostics.appleErrorText(m.error) +
                "\n\n" + SendDiagnostics.describeTarget(cg, null)
            val list = messages[cg].orEmpty()
            val known = list.any { it.guid == m.guid || (temp != null && (it.guid == temp || it.tempGuid == temp)) }
            messages[cg] = if (known) list.map {
                if (it.guid == m.guid || (temp != null && (it.guid == temp || it.tempGuid == temp)))
                    it.copy(localState = Message.LocalState.FAILED, error = if (m.error != 0) m.error else it.error, localError = why)
                else it
            } else list + m.copy(chatGuid = cg, isFromMe = true, localState = Message.LocalState.FAILED, localError = why)
            chats[cg]?.let { ch -> if (ch.lastMessage?.guid == m.guid) chats[cg] = ch.copy(lastMessage = m.copy(chatGuid = cg)) }
            if (m.isFromMe || !known) dialog = AimDialog("Message Not Sent", "Your message to ${titleForChat(cg)} was not delivered.\n\n$why")
        }
    }

    override fun onUpdatedMessage(json: JSONObject) {
        val m = BbJson.message(json) ?: return
        viewModelScope.launch {
            val temp = m.tempGuid
            val cg = m.chatGuid ?: messages.entries.firstOrNull { e ->
                e.value.any { it.guid == m.guid || (temp != null && (it.guid == temp || it.tempGuid == temp)) }
            }?.key ?: return@launch
            messages[cg]?.let { list ->
                val prev = list.firstOrNull { it.guid == m.guid || (temp != null && (it.guid == temp || it.tempGuid == temp)) }
                if (prev != null) {
                    val merged = merge(list, m.copy(chatGuid = cg))
                    if (SendDiagnostics.failedOnServer(m)) {
                        val why = SendDiagnostics.appleErrorText(m.error) + "\n\n" + SendDiagnostics.describeTarget(cg, null)
                        messages[cg] = merged.map {
                            if (it.guid == m.guid || (temp != null && (it.guid == temp || it.tempGuid == temp)))
                                it.copy(localState = Message.LocalState.FAILED, error = m.error, localError = it.localError ?: why)
                            else it
                        }
                        if (!SendDiagnostics.isFailed(prev)) {
                            dialog = AimDialog("Message Not Sent", "Your message to ${titleForChat(cg)} was not delivered.\n\n$why")
                        }
                    } else {
                        messages[cg] = merged
                        if (m.isFromMe && m.error == 0) {
                            val confirmedTemp = m.tempGuid ?: m.guid
                            outboxImagePaths.remove(confirmedTemp)
                            viewModelScope.launch(Dispatchers.IO) { outboxStore.remove(confirmedTemp, deleteAttachmentFile = true) }
                        }
                    }
                }
            }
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
    private fun merge(list: List<Message>, m: Message): List<Message> =
        MessageDeduplicator.mergeSingle(list, m)

    private fun ingest(m: Message, live: Boolean) {
        val cg = m.chatGuid ?: return
        messages[cg]?.let { messages[cg] = merge(it, m) }
        if (m.isFromMe && m.error == 0 && !m.tempGuid.isNullOrBlank()) {
            val t = m.tempGuid
            outboxImagePaths.remove(t)
            viewModelScope.launch(Dispatchers.IO) { outboxStore.remove(t, deleteAttachmentFile = true) }
        }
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
                play(if (Sounds.isSpecialChimeBuddy(sn)) Sounds.Fx.DISNEY_CHIME else Sounds.Fx.DOOR_OPEN)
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
        if (chatGuid !in historyLoaded && !chatGuid.startsWith(NEW_CHAT_PREFIX)) loadHistory(chatGuid, older = false)
        if (chatGuid.startsWith(NEW_CHAT_PREFIX) && messages[chatGuid] == null) messages[chatGuid] = emptyList()
    }

    /** BlueBubbles: open (or start) the iMessage chat for an address. */
    fun openBbAddress(address: String) {
        val norm = BuddyLogic.normalizeAddress(address)
        // Prefer the iMessage (or "any;-;") chat over an SMS chat on the Mac for the same person.
        val matches = chats.values.filter { !it.isGroup && (it.participants.any { p -> BuddyLogic.normalizeAddress(p.address) == norm } || BuddyLogic.normalizeAddress(it.chatIdentifier ?: it.guid.substringAfterLast(';')) == norm) }
        val existing = SendDiagnostics.preferredChat(matches)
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
                historyLoaded += chatGuid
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

    private fun titleForChat(chatGuid: String): String {
        activeKey?.let { k -> if (chatGuid in bbGuidsFor(k) || chatGuid == bbPending[k]) return titleFor(k) }
        buddyFor(chatGuid)?.screenName?.let { return it }
        val chat = chats[chatGuid]
        val addr = chat?.participants?.firstOrNull()?.address ?: chatGuid.substringAfterLast(';')
        return if (chatGuid.startsWith(NEW_CHAT_PREFIX)) BuddyLogic.prettyAddress(chatGuid.removePrefix(NEW_CHAT_PREFIX)) else contactName(addr) ?: BuddyLogic.prettyAddress(addr)
    }

    /** The server answered OK but Messages recorded an Apple error on the message: it was not delivered. */
    private fun markServerRejected(chatGuid: String, temp: String, sent: Message?, method: String) {
        val code = sent?.error ?: 0
        val why = "BlueBubbles accepted the request, but Messages on the Mac marked it as not delivered.\n\n" +
            SendDiagnostics.appleErrorText(code) + "\n\n" + SendDiagnostics.describeTarget(chatGuid, method)
        val list = messages[chatGuid].orEmpty()
        val merged = if (sent != null) merge(list, sent.copy(tempGuid = temp)) else list
        messages[chatGuid] = merged.map {
            if (it.guid == temp || it.tempGuid == temp || (sent != null && it.guid == sent.guid))
                it.copy(localState = Message.LocalState.FAILED, error = if (it.error != 0) it.error else code, localError = why)
            else it
        }
        dialog = AimDialog("Message Not Sent", "Your message to ${titleForChat(chatGuid)} could not be sent.\n\n$why")
    }

    /** Explains a failed BlueBubbles send, including the Apple error code and the chat it was sent to. */
    private fun sendFailureText(e: Exception, chatGuid: String, method: String): String {
        val lines = ArrayList<String>()
        if (e is BbError.Server) {
            lines += "[${e.code}] ${e.message ?: "The server returned an error."}"
            e.detail?.let { lines += it }
            e.appleError?.let { lines += SendDiagnostics.appleErrorText(it) }
        } else {
            lines += e.message ?: e.javaClass.simpleName
        }
        lines += SendDiagnostics.describeTarget(chatGuid, method)
        return lines.joinToString("\n\n")
    }

    private fun conversationKeyForChat(chatGuid: String): String =
        conversations.firstOrNull { chatGuid in it.bbGuids || it.imessageGuid == chatGuid }?.key
            ?: activeKey
            ?: chatGuid

    private fun restoreOutboxMessages() {
        val items = outboxStore.loadItems()
        for (item in items) {
            if (item.transport != OutboxTransport.IMESSAGE) continue
            val cg = item.chatGuid ?: conversation(item.conversationKey)?.imessageGuid ?: continue
            val existing = messages[cg].orEmpty()
            if (existing.any { it.guid == item.tempGuid || it.tempGuid == item.tempGuid }) continue
            val atts = if (item.isAttachment) {
                val f = File(item.attachmentPath!!)
                if (f.exists()) outboxImagePaths[item.tempGuid] = f.absolutePath
                listOf(Attachment(item.tempGuid, item.attachmentMime ?: "image/jpeg", item.attachmentName ?: f.name, if (f.exists()) f.length() else 0L))
            } else emptyList()
            val msg = Message(
                guid = item.tempGuid,
                text = item.text,
                isFromMe = true,
                dateCreated = item.createdAt,
                chatGuid = cg,
                attachments = atts,
                tempGuid = item.tempGuid,
                localState = Message.LocalState.FAILED,
                localError = item.lastError ?: "Waiting for signal — Buddy List will retry automatically.",
            )
            messages[cg] = existing + msg
        }
    }

    /**
     * Arms [outboxRetryJob] so a transient outbox failure is retried after [delayMs],
     * even when Android never fires onLost/onAvailable (congested park 5G that stays "connected").
     * A sooner already-scheduled retry is kept rather than postponed.
     */
    private fun scheduleOutboxRetry(delayMs: Long) {
        if (client == null) return
        val wait = delayMs.coerceAtLeast(1_000L)
        val existing = outboxRetryJob
        if (existing != null && existing.isActive) {
            val scheduledAt = outboxRetryScheduledAt
            val remaining = if (scheduledAt > 0L) scheduledAt - System.currentTimeMillis() else Long.MAX_VALUE
            if (remaining in 1..wait) return
        }
        existing?.cancel()
        outboxRetryScheduledAt = System.currentTimeMillis() + wait
        outboxRetryJob = viewModelScope.launch {
            delay(wait)
            outboxRetryScheduledAt = 0L
            flushOutbox()
        }
    }

    /** After a transient send failure, schedule the backoff retry for that outbox item. */
    private fun scheduleRetryAfterTransientFailure(tempGuid: String) {
        viewModelScope.launch {
            val item = withContext(Dispatchers.IO) { outboxStore.find(tempGuid) } ?: return@launch
            val delayMs = OutboxPolicy.nextRetryDelayMs(listOf(item)) ?: return@launch
            scheduleOutboxRetry(delayMs)
        }
    }

    /** Auto-retries transient outbox items with exponential backoff and server-echo dedup. */
    fun flushOutbox() {
        if (client == null) return
        viewModelScope.launch {
            val nowMs = System.currentTimeMillis()
            val eligible = withContext(Dispatchers.IO) { outboxStore.eligibleForAutoRetry() }
            val waitingForBackoff = ArrayList<OutboxItem>()
            for (item in eligible) {
                if (item.transport != OutboxTransport.IMESSAGE) continue
                if (item.tempGuid in outboxInFlight) continue
                val targetGuid = item.chatGuid ?: conversation(item.conversationKey)?.imessageGuid ?: continue
                val recent = buildList {
                    addAll(messages[targetGuid].orEmpty())
                    chats[targetGuid]?.lastMessage?.let { add(it) }
                }
                if (OutboxPolicy.alreadyDeliveredInChat(item, recent)) {
                    outboxImagePaths.remove(item.tempGuid)
                    withContext(Dispatchers.IO) { outboxStore.remove(item.tempGuid, deleteAttachmentFile = true) }
                    continue
                }
                if (!OutboxPolicy.isReadyForRetry(item, nowMs)) {
                    waitingForBackoff += item
                    continue
                }
                if (item.isAttachment) {
                    val f = File(item.attachmentPath!!)
                    if (!f.exists()) {
                        outboxImagePaths.remove(item.tempGuid)
                        withContext(Dispatchers.IO) { outboxStore.remove(item.tempGuid, deleteAttachmentFile = false) }
                        continue
                    }
                    sendPreparedImageInternal(
                        chatGuid = targetGuid,
                        prepared = OutgoingImagePrep.PreparedImage(f, item.attachmentName ?: f.name, item.attachmentMime ?: "image/jpeg"),
                        temp = item.tempGuid,
                        silentOnTransient = true,
                    )
                } else if (!item.text.isNullOrBlank()) {
                    send(targetGuid, item.text, existingTempGuid = item.tempGuid, silentOnTransient = true)
                }
            }
            val nextDelay = OutboxPolicy.nextRetryDelayMs(waitingForBackoff, System.currentTimeMillis())
            if (nextDelay != null) scheduleOutboxRetry(nextDelay)
        }
    }

    fun send(chatGuid: String, raw: String, existingTempGuid: String? = null, silentOnTransient: Boolean = false) {
        val c = client
        if (c == null) {
            if (!silentOnTransient) {
                dialog = AimDialog("Message Not Sent", "iMessage is off. Sign on to BlueBubbles in Setup, then try again.")
            }
            return
        }
        val text = raw.trimEnd()
        if (text.isBlank()) return
        val temp = existingTempGuid ?: BlueBubblesClient.newTempGuid()
        if (!outboxInFlight.add(temp)) return
        val existingList = messages[chatGuid].orEmpty()
        val pending = Message(temp, text, true, System.currentTimeMillis(), chatGuid = chatGuid, tempGuid = temp, localState = Message.LocalState.SENDING)
        messages[chatGuid] = if (existingList.any { it.guid == temp || it.tempGuid == temp }) {
            existingList.map { if (it.guid == temp || it.tempGuid == temp) it.copy(localState = Message.LocalState.SENDING, localError = null) else it }
        } else {
            existingList + pending
        }
        clearDraft(chatGuid)
        if (!silentOnTransient) play(Sounds.Fx.IM_SEND)
        val convoKey = conversationKeyForChat(chatGuid)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val prev = outboxStore.find(temp)
                    outboxStore.upsert(
                        OutboxItem(
                            tempGuid = temp,
                            conversationKey = convoKey,
                            chatGuid = chatGuid,
                            transport = OutboxTransport.IMESSAGE,
                            text = text,
                            createdAt = prev?.createdAt ?: System.currentTimeMillis(),
                            attempts = prev?.attempts ?: 0,
                            lastAttemptAt = prev?.lastAttemptAt ?: 0L,
                            lastError = prev?.lastError,
                            autoRetryable = true,
                        )
                    )
                }
                if (chatGuid.startsWith(NEW_CHAT_PREFIX)) {
                    val address = newChatTargets[chatGuid] ?: chatGuid.removePrefix(NEW_CHAT_PREFIX)
                    val chat = c.createChat(address, text, temp, sendMethod()) ?: throw BbError.Server(500, "The server couldn't start the conversation.")
                    val first = chat.lastMessage
                    adoptNewChat(chatGuid, chat)
                    if (first != null && first.error != 0) {
                        markServerRejected(chat.guid, temp, first, sendMethod())
                        withContext(Dispatchers.IO) { outboxStore.markAttempt(temp, SendDiagnostics.appleErrorText(first.error), autoRetryable = false) }
                    } else {
                        withContext(Dispatchers.IO) { outboxStore.remove(temp, deleteAttachmentFile = true) }
                    }
                } else {
                    val sent = c.sendText(chatGuid, text, temp, sendMethod())
                    if (sent != null && sent.error != 0) {
                        markServerRejected(chatGuid, temp, sent, sendMethod())
                        withContext(Dispatchers.IO) { outboxStore.markAttempt(temp, SendDiagnostics.appleErrorText(sent.error), autoRetryable = false) }
                        return@launch
                    }
                    withContext(Dispatchers.IO) { outboxStore.remove(temp, deleteAttachmentFile = true) }
                    val list = messages[chatGuid].orEmpty()
                    messages[chatGuid] = if (sent != null) merge(list, sent.copy(tempGuid = temp)) else list.map {
                        if (it.guid == temp) it.copy(localState = Message.LocalState.CONFIRMED) else it
                    }
                    sent?.let { m -> chats[chatGuid]?.let { ch -> if (m.dateCreated >= ch.lastActivity) chats[chatGuid] = ch.copy(lastMessage = m) } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val transient = OutboxPolicy.isTransientError(e)
                val baseWhy = sendFailureText(e, chatGuid, sendMethod())
                val why = if (transient) "$baseWhy\n\nQueued in outbox — Buddy List will retry automatically when signal returns." else baseWhy
                withContext(Dispatchers.IO) { outboxStore.markAttempt(temp, why, autoRetryable = transient) }
                if (transient) scheduleRetryAfterTransientFailure(temp)
                messages[chatGuid] = messages[chatGuid].orEmpty().map {
                    if (it.guid == temp || it.tempGuid == temp) it.copy(localState = Message.LocalState.FAILED, localError = why) else it
                }
                if (!silentOnTransient) {
                    val who = titleForChat(chatGuid)
                    dialog = AimDialog("Message Not Sent", "Your message to $who could not be sent.\n\n$why".trim())
                }
            } finally {
                outboxInFlight.remove(temp)
            }
        }
    }

    private fun adoptNewChat(tempKey: String, chat: Chat) {
        chats[chat.guid] = chat
        val moved = messages.remove(tempKey).orEmpty().map { it.copy(chatGuid = chat.guid, localState = Message.LocalState.CONFIRMED) }
        messages[chat.guid] = moved
        newChatTargets.remove(tempKey)
        bbPending.entries.removeAll { it.value == tempKey }
        val i = openWindows.indexOf(tempKey)
        if (i >= 0) openWindows[i] = chat.guid
        if (activeWindow == tempKey) activeWindow = chat.guid
        loadHistory(chat.guid, older = false)
    }

    fun retry(chatGuid: String, failed: Message) {
        val outboxKey = failed.tempGuid ?: failed.guid
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                val found = outboxStore.find(outboxKey)
                if (found != null) outboxStore.resetForManualRetry(found.tempGuid)
                found
            }
            retryAfterLookup(chatGuid, failed, outboxKey, saved)
        }
    }

    private fun retryAfterLookup(chatGuid: String, failed: Message, outboxKey: String, saved: OutboxItem?) {
        if (saved != null && saved.isAttachment) {
            val file = File(saved.attachmentPath!!)
            if (!file.exists()) {
                outboxImagePaths.remove(outboxKey)
                viewModelScope.launch(Dispatchers.IO) { outboxStore.remove(outboxKey, deleteAttachmentFile = false) }
                dialog = AimDialog("Picture Not Sent", "The saved picture file is no longer available. Tap + to pick and send it again.")
                return
            }
            sendPreparedImageInternal(
                chatGuid = chatGuid,
                prepared = OutgoingImagePrep.PreparedImage(file, saved.attachmentName ?: file.name, saved.attachmentMime ?: "image/jpeg"),
                temp = saved.tempGuid,
                silentOnTransient = false,
            )
            return
        }
        val body = failed.text?.takeIf { it.isNotBlank() } ?: saved?.text?.takeIf { it.isNotBlank() }
        if (body == null) {
            dialog = AimDialog("Picture Not Sent", "This picture has no saved outbox copy to retry. Tap + to pick and send it again.")
            return
        }
        if (saved == null) {
            messages[chatGuid] = messages[chatGuid].orEmpty().filterNot { it.guid == failed.guid }
        }
        send(chatGuid, body, existingTempGuid = saved?.tempGuid)
    }

    fun sendImage(chatGuid: String, uri: Uri) {
        val c = client
        if (c == null) {
            dialog = AimDialog("Picture Not Sent", "iMessage is off. Sign on to BlueBubbles in Setup, then try again.")
            return
        }
        if (chatGuid.startsWith(NEW_CHAT_PREFIX)) {
            dialog = AimDialog("Send Picture", "Send a text first to start this conversation, then you can send pictures.", AimDialog.Kind.INFO)
            return
        }
        val ctx = getApplication<Application>()
        val temp = BlueBubblesClient.newTempGuid()
        viewModelScope.launch {
            try {
                val prepared = withContext(Dispatchers.IO) {
                    OutgoingImagePrep.prepare(ctx, uri, outboxFilesDir, temp)
                }
                sendPreparedImageInternal(chatGuid, prepared, temp, silentOnTransient = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dialog = AimDialog("Picture Not Sent", "Couldn't prepare the picture: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    private fun sendPreparedImageInternal(
        chatGuid: String,
        prepared: OutgoingImagePrep.PreparedImage,
        temp: String,
        silentOnTransient: Boolean,
    ) {
        val c = client
        if (c == null) {
            if (!silentOnTransient) {
                dialog = AimDialog("Picture Not Sent", "iMessage is off. Sign on to BlueBubbles in Setup, then try again.")
            }
            return
        }
        if (!outboxInFlight.add(temp)) return
        outboxImagePaths[temp] = prepared.file.absolutePath
        val convoKey = conversationKeyForChat(chatGuid)
        val existingList = messages[chatGuid].orEmpty()
        val pending = Message(
            guid = temp,
            text = null,
            isFromMe = true,
            dateCreated = System.currentTimeMillis(),
            chatGuid = chatGuid,
            tempGuid = temp,
            attachments = listOf(Attachment(temp, prepared.mime, prepared.name, prepared.file.length())),
            localState = Message.LocalState.SENDING,
        )
        messages[chatGuid] = if (existingList.any { it.guid == temp || it.tempGuid == temp }) {
            existingList.map { if (it.guid == temp || it.tempGuid == temp) it.copy(localState = Message.LocalState.SENDING, localError = null) else it }
        } else {
            existingList + pending
        }
        if (!silentOnTransient) play(Sounds.Fx.IM_SEND)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val prev = outboxStore.find(temp)
                    outboxStore.upsert(
                        OutboxItem(
                            tempGuid = temp,
                            conversationKey = convoKey,
                            chatGuid = chatGuid,
                            transport = OutboxTransport.IMESSAGE,
                            attachmentPath = prepared.file.absolutePath,
                            attachmentName = prepared.name,
                            attachmentMime = prepared.mime,
                            createdAt = prev?.createdAt ?: System.currentTimeMillis(),
                            attempts = prev?.attempts ?: 0,
                            lastAttemptAt = prev?.lastAttemptAt ?: 0L,
                            lastError = prev?.lastError,
                            autoRetryable = true,
                        )
                    )
                }
                val sent = c.sendAttachment(chatGuid, prepared.file, prepared.name, prepared.mime, temp, sendMethod())
                if (sent != null && sent.error != 0) {
                    markServerRejected(chatGuid, temp, sent, sendMethod())
                    withContext(Dispatchers.IO) { outboxStore.markAttempt(temp, SendDiagnostics.appleErrorText(sent.error), autoRetryable = false) }
                    return@launch
                }
                outboxImagePaths.remove(temp)
                withContext(Dispatchers.IO) { outboxStore.remove(temp, deleteAttachmentFile = true) }
                val list = messages[chatGuid].orEmpty()
                messages[chatGuid] = if (sent != null) merge(list, sent.copy(tempGuid = temp)) else list.map {
                    if (it.guid == temp) it.copy(localState = Message.LocalState.CONFIRMED) else it
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val transient = OutboxPolicy.isTransientError(e)
                val baseWhy = sendFailureText(e, chatGuid, sendMethod())
                val why = if (transient) "$baseWhy\n\nSaved in outbox — Buddy List will retry automatically when signal returns, or tap to retry." else baseWhy
                withContext(Dispatchers.IO) { outboxStore.markAttempt(temp, why, autoRetryable = transient) }
                if (transient) scheduleRetryAfterTransientFailure(temp)
                messages[chatGuid] = messages[chatGuid].orEmpty().map {
                    if (it.guid == temp || it.tempGuid == temp) it.copy(localState = Message.LocalState.FAILED, localError = why) else it
                }
                if (!silentOnTransient) {
                    dialog = AimDialog("Picture Not Sent", "The picture could not be sent.\n\n$why".trim())
                }
            } finally {
                outboxInFlight.remove(temp)
            }
        }
    }

    fun sendSharedImageTo(key: String) {
        val shared = pendingSharedImage ?: return
        pendingSharedImage = null
        openConversation(key)
        shared.caption?.takeIf { it.isNotBlank() }?.let { setDraft(key, it) }
        val rawFile = File(shared.filePath)
        if (!rawFile.exists()) {
            dialog = AimDialog("Picture Not Sent", "The shared picture is no longer available.")
            return
        }
        val conv = conversation(key)
        val guid = conv?.imessageGuid
        if (client == null) {
            if (signOnJob?.isActive == true || (!explicitlySignedOff && creds.autoLogin && creds.password.isNotBlank() && creds.serverUrl.isNotBlank())) {
                val temp = BlueBubblesClient.newTempGuid()
                viewModelScope.launch {
                    try {
                        val prepared = withContext(Dispatchers.IO) {
                            try {
                                OutgoingImagePrep.prepareFile(rawFile, shared.name, shared.mime, outboxFilesDir, temp)
                            } finally {
                                rawFile.parentFile?.deleteRecursively()
                            }
                        }
                        outboxImagePaths[temp] = prepared.file.absolutePath
                        withContext(Dispatchers.IO) {
                            outboxStore.upsert(
                                OutboxItem(
                                    tempGuid = temp,
                                    conversationKey = key,
                                    chatGuid = guid,
                                    transport = OutboxTransport.IMESSAGE,
                                    attachmentPath = prepared.file.absolutePath,
                                    attachmentName = prepared.name,
                                    attachmentMime = prepared.mime,
                                    autoRetryable = true,
                                )
                            )
                        }
                        when {
                            client != null -> flushOutbox()
                            signOnJob?.isActive != true -> signOn()
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        dialog = AimDialog("Picture Not Sent", "Couldn't prepare the shared picture: ${e.message ?: e.javaClass.simpleName}")
                    }
                }
            } else {
                rawFile.parentFile?.deleteRecursively()
                dialog = AimDialog("Picture Not Sent", "iMessage is off. Sign on to BlueBubbles in Setup to send photos.")
            }
            return
        }
        if (guid == null) {
            rawFile.parentFile?.deleteRecursively()
            dialog = AimDialog("Send Picture", "Send a text to ${titleFor(key)} first to start an iMessage conversation, then share photos.", AimDialog.Kind.INFO)
            return
        }
        val temp = BlueBubblesClient.newTempGuid()
        viewModelScope.launch {
            try {
                val prepared = withContext(Dispatchers.IO) {
                    try {
                        OutgoingImagePrep.prepareFile(rawFile, shared.name, shared.mime, outboxFilesDir, temp)
                    } finally {
                        rawFile.parentFile?.deleteRecursively()
                    }
                }
                sendPreparedImageInternal(guid, prepared, temp, silentOnTransient = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dialog = AimDialog("Picture Not Sent", "Couldn't prepare the shared picture: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun cancelSharedImage() {
        val shared = pendingSharedImage ?: return
        pendingSharedImage = null
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { File(shared.filePath).parentFile?.deleteRecursively() }
        }
    }

    /** Cached local JPEG poster-frame paths for video attachments (attachmentGuid -> absolutePath). */
    val videoPosters = mutableStateMapOf<String, String>()
    private val posterInFlight = HashSet<String>()

    /** Video attachments whose poster was deliberately NOT auto-fetched (large + uncached on cellular). */
    val deferredVideoPosters = mutableStateMapOf<String, Boolean>()

    /** Local cache file an attachment would be stored in once downloaded. */
    private fun localAttachmentFile(att: Attachment, ctx: Application): File = if (att.guid.startsWith("content://")) {
        val partId = att.guid.substringAfterLast('/')
        val ext = MmsPdu.extensionFor(att.mimeType ?: "video/mp4")
        val name = att.transferName?.substringAfterLast('/')?.replace(Regex("[^A-Za-z0-9._ -]"), "_")?.takeIf { it.isNotBlank() } ?: ("mms-" + partId + ext)
        File(ctx.cacheDir, "attachments/mms/" + partId + "/" + name)
    } else {
        val safe = att.displayName.replace(Regex("[/\\\\]"), "_")
        File(ctx.cacheDir, "attachments/" + att.guid.hashCode() + "/" + safe)
    }

    /** True when the network in use is unmetered (Wi-Fi, ethernet). Unknown/offline counts as metered. */
    private fun isNetworkUnmetered(ctx: Application): Boolean = try {
        val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: Throwable) {
        false
    }

    private suspend fun publishPoster(guid: String, path: String) = withContext(Dispatchers.Main) {
        videoPosters[guid] = path
        deferredVideoPosters.remove(guid)
    }

    /**
     * Extracts a poster frame thumbnail for an inline video bubble.
     * Auto-downloads the video only if it is already on this phone, is <= 12 MB, or the phone is on
     * unmetered Wi-Fi. A large uncached video on cellular shows a "tap to download" card instead.
     */
    fun ensureVideoPoster(att: Attachment) {
        if (!MediaPolicy.isVideo(att.mimeType, att.transferName)) return
        if (videoPosters.containsKey(att.guid) || !posterInFlight.add(att.guid)) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                val target = localAttachmentFile(att, ctx)
                val isMms = att.guid.startsWith("content://")
                val alreadyLocal = withContext(Dispatchers.IO) { target.exists() && target.length() > 0L } || isMms
                val allowed = MediaPolicy.shouldAutoFetchVideoPoster(alreadyLocal, att.totalBytes, isNetworkUnmetered(ctx))
                if (!allowed) {
                    withContext(Dispatchers.Main) { deferredVideoPosters[att.guid] = true }
                    return@launch
                }
                val localFile = withContext(Dispatchers.IO) {
                    if (isMms) {
                        if (!target.exists() || target.length() == 0L) {
                            target.parentFile?.mkdirs()
                            ctx.contentResolver.openInputStream(android.net.Uri.parse(att.guid))?.use { input -> target.outputStream().use { input.copyTo(it) } }
                        }
                        target
                    } else {
                        if (target.exists() && target.length() > 0L) return@withContext target
                        val c = client ?: return@withContext null
                        c.downloadAttachment(att.guid, target)
                        target
                    }
                } ?: return@launch
                val poster = withContext(Dispatchers.IO) { MediaAttachmentHelper.generateVideoPoster(localFile, ctx.cacheDir) }
                if (poster != null) publishPoster(att.guid, poster.absolutePath)
            } catch (_: Throwable) {
                // Best-effort thumbnail; tapping the bubble will still download & play.
            } finally {
                posterInFlight.remove(att.guid)
            }
        }
    }

    fun openAttachment(att: Attachment) {
        if (att.guid.startsWith("content://")) { openMmsPart(att); return }
        val c = client ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                val safe = att.displayName.replace(Regex("[/\\\\]"), "_")
                val rawFile = File(ctx.cacheDir, "attachments/" + att.guid.hashCode() + "/" + safe)
                if (!rawFile.exists() || rawFile.length() == 0L) c.downloadAttachment(att.guid, rawFile)
                val prepared = withContext(Dispatchers.IO) { prepareMediaFile(rawFile, att.mimeType, ctx.cacheDir) }
                prepared.posterPath?.let { publishPoster(att.guid, it) }
                val (openFile, openMime) = prepared.file to prepared.mime
                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", openFile)
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, openMime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(Intent.createChooser(intent, "Open " + att.displayName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dialog = AimDialog("File Transfer", "Couldn't open " + att.displayName + ": " + e.message)
            }
        }
    }

    /** Opens a picture/video/file from an MMS: copied into cache, HEIC/EXIF or MOV/HEVC normalized, shared via FileProvider. */
    private fun openMmsPart(att: Attachment) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                val partId = att.guid.substringAfterLast('/')
                val ext = MmsPdu.extensionFor(att.mimeType ?: "")
                val name = (att.transferName?.substringAfterLast('/')?.replace(Regex("[^A-Za-z0-9._ -]"), "_")?.takeIf { it.isNotBlank() } ?: ("mms-" + partId + ext))
                val rawFile = File(ctx.cacheDir, "attachments/mms/" + partId + "/" + name)
                withContext(Dispatchers.IO) {
                    if (!rawFile.exists() || rawFile.length() == 0L) {
                        rawFile.parentFile?.mkdirs()
                        ctx.contentResolver.openInputStream(android.net.Uri.parse(att.guid))?.use { input -> rawFile.outputStream().use { input.copyTo(it) } }
                            ?: throw IllegalStateException("The attachment isn't on this phone anymore.")
                    }
                }
                val prepared = withContext(Dispatchers.IO) { prepareMediaFile(rawFile, att.mimeType, ctx.cacheDir) }
                prepared.posterPath?.let { publishPoster(att.guid, it) }
                val (openFile, openMime) = prepared.file to prepared.mime
                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", openFile)
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, openMime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(Intent.createChooser(intent, "Open " + att.displayName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dialog = AimDialog("Picture Message", "Couldn't open this attachment: " + (e.message ?: ""))
            }
        }
    }

    private data class PreparedMedia(val file: File, val mime: String, val posterPath: String? = null)

    private fun prepareMediaFile(rawFile: File, mimeType: String?, cacheDir: File): PreparedMedia = when {
        MediaPolicy.isVideo(mimeType, rawFile.name) -> {
            val prepared = MediaAttachmentHelper.prepareVideoForPlayback(rawFile, mimeType, cacheDir)
            PreparedMedia(prepared.videoFile, prepared.mimeType, prepared.posterFile?.absolutePath)
        }
        MediaPolicy.isHeicOrHeif(mimeType, rawFile.name) || (mimeType?.startsWith("image/") == true) -> {
            val normalized = MediaAttachmentHelper.prepareImageForDisplay(rawFile, mimeType, cacheDir)
            val finalMime = if (normalized.extension.equals("jpg", ignoreCase = true) || normalized.extension.equals("jpeg", ignoreCase = true)) {
                "image/jpeg"
            } else {
                mimeType ?: "image/*"
            }
            PreparedMedia(normalized, finalMime)
        }
        else -> PreparedMedia(rawFile, mimeType ?: "*/*")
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
        if (n.isEmpty() || n in local.groups || n == BuddyLogic.RECENT || n == BuddyLogic.CHAT_ROOMS) return false
        updateLocal { it.copy(groups = it.groups + n) }
        return true
    }

    fun renameGroup(old: String, new: String): Boolean {
        val n = new.trim()
        if (n.isEmpty() || n == old || n in local.groups || n == BuddyLogic.RECENT || n == BuddyLogic.CHAT_ROOMS) return false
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
        if (intent == null) return
        intent.getStringExtra(Notifier.EXTRA_CONVO)?.let { key -> openConversation(key); return }
        intent.getStringExtra(Notifier.EXTRA_CHAT)?.let { guid ->
            val chat = chats[guid]
            if (chat == null) { pendingOpen = guid; return }
            val key = if (chat.isGroup) ConversationMerge.groupKey(guid) else AddressKey.of(chat.participants.firstOrNull()?.address ?: chat.chatIdentifier ?: guid.substringAfterLast(';'))
            openConversation(key)
            return
        }
        // sms:, smsto:, mms:, mmsto: from other apps (SEND / SENDTO / VIEW).
        val data = intent.data
        val scheme = data?.scheme?.lowercase()
        if (scheme in setOf("sms", "smsto", "mms", "mmsto")) {
            val raw = data.toString()
            val recipients = AddressKey.stripScheme(raw).split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
            val body = intent.getStringExtra("sms_body") ?: intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: raw.substringAfter("?body=", "").takeIf { it.isNotEmpty() }?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            val first = recipients.firstOrNull()
            if (first != null) {
                openAddress(first, null)
                if (!body.isNullOrBlank()) setDraft(AddressKey.of(first), body)
            } else {
                openAddBuddy("")
            }
            return
        }
        if (intent.action == Intent.ACTION_SEND) {
            val streamUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            val isImage = intent.type?.startsWith("image/", ignoreCase = true) == true
            if (isImage && streamUri != null) {
                val ctx = getApplication<Application>()
                val caption = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
                viewModelScope.launch {
                    try {
                        val copied = withContext(Dispatchers.IO) {
                            val dir = File(ctx.filesDir, "shared_incoming/${System.currentTimeMillis()}")
                            OutgoingImagePrep.copyUriToFile(ctx, streamUri, dir)
                        }
                        pendingSharedImage = PendingSharedImage(
                            filePath = copied.file.absolutePath,
                            name = copied.name,
                            mime = copied.mime,
                            caption = caption,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        dialog = AimDialog("Share Picture", "Couldn't read the shared image: ${e.message ?: e.javaClass.simpleName}")
                    }
                }
                return
            }
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { shared -> openAddBuddy(""); pendingShare = shared }
        }
    }

    /** Text shared into Buddy List; becomes the draft of whichever conversation Cody picks next. */
    var pendingShare: String? = null

    override fun onCleared() {
        networkCallback?.let { cb -> runCatching { connectivityManager()?.unregisterNetworkCallback(cb) } }
        networkCallback = null
        sms.unobserve(smsObserver)
        val shouldKeepAlive = client != null && !explicitlySignedOff && creds.autoLogin
        realtime?.disconnect()
        if (shouldKeepAlive) {
            BlueBubblesKeepAliveService.handoffToBackground(getApplication())
        }
        sounds.release()
        buddyApp.onForeground = null
        super.onCleared()
    }
}
