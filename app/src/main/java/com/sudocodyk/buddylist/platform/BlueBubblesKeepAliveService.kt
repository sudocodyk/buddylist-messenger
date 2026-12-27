package com.sudocodyk.buddylist.platform

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.sudocodyk.buddylist.BuddyApp
import com.sudocodyk.buddylist.MainActivity
import com.sudocodyk.buddylist.R
import com.sudocodyk.buddylist.data.BbJson
import com.sudocodyk.buddylist.data.BlueBubblesClient
import com.sudocodyk.buddylist.data.Chat
import com.sudocodyk.buddylist.data.LocalStore
import com.sudocodyk.buddylist.data.Message
import com.sudocodyk.buddylist.data.RealtimeClient
import com.sudocodyk.buddylist.data.SecureStore
import com.sudocodyk.buddylist.domain.BuddyLogic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight, silent remoteMessaging foreground service that keeps BlueBubbles iMessage
 * notifications alive while Buddy List sits in the pocket, after the activity is swiped away,
 * or after a phone reboot.
 *
 * - Uses foregroundServiceType="remoteMessaging" (no 6-hour Android 15/16 timeout).
 * - While MainActivity/BuddyViewModel is attached, the ViewModel owns the Socket.IO connection
 *   and this service acts as the foreground anchor + status notification.
 * - When the Activity is destroyed (or on boot), this service runs a lightweight standalone
 *   RealtimeClient + fallback poll + network reconnect so incoming iMessages still notify.
 * - Stops cleanly when Cody taps Sign Off.
 */
class BlueBubblesKeepAliveService : Service(), RealtimeClient.Listener {

    companion object {
        const val CHANNEL_ID = "background_connection"
        const val CHANNEL_NAME = "Buddy List · Background Connection"
        const val NOTIFICATION_ID = 2101

        const val ACTION_ATTACH_UI = "com.sudocodyk.buddylist.action.KEEP_ALIVE_ATTACH_UI"
        const val ACTION_DETACH_UI = "com.sudocodyk.buddylist.action.KEEP_ALIVE_DETACH_UI"
        const val ACTION_UPDATE_STATUS = "com.sudocodyk.buddylist.action.KEEP_ALIVE_STATUS"
        const val ACTION_START_STANDALONE = "com.sudocodyk.buddylist.action.KEEP_ALIVE_STANDALONE"
        const val ACTION_STOP = "com.sudocodyk.buddylist.action.KEEP_ALIVE_STOP"

        const val EXTRA_STATUS_TEXT = "statusText"
        const val STATUS_LIVE = "iMessage live"
        const val STATUS_RECONNECTING = "Reconnecting to Mac…"

        @Volatile
        var uiAttached: Boolean = false
            private set

        @Volatile
        var pendingBootStart: Boolean = false
            private set

        fun startForUi(context: Context, statusText: String = STATUS_RECONNECTING) {
            uiAttached = true
            pendingBootStart = false
            val intent = Intent(context, BlueBubblesKeepAliveService::class.java)
                .setAction(ACTION_ATTACH_UI)
                .putExtra(EXTRA_STATUS_TEXT, statusText)
            safeStartForeground(context, intent, fromBoot = false)
        }

        fun updateStatus(context: Context, statusText: String) {
            val intent = Intent(context, BlueBubblesKeepAliveService::class.java)
                .setAction(ACTION_UPDATE_STATUS)
                .putExtra(EXTRA_STATUS_TEXT, statusText)
            try {
                context.startService(intent)
            } catch (_: Throwable) {
                safeStartForeground(context, intent, fromBoot = false)
            }
        }

        /** Called when MainActivity/BuddyViewModel is cleared while still signed on. */
        fun handoffToBackground(context: Context) {
            uiAttached = false
            val intent = Intent(context, BlueBubblesKeepAliveService::class.java)
                .setAction(ACTION_DETACH_UI)
            try {
                context.startService(intent)
            } catch (_: Throwable) {
                safeStartForeground(context, intent, fromBoot = false)
            }
        }

        /** Called from BootReceiver when auto-login credentials exist. Safe on Android 15/16. */
        fun startFromBoot(context: Context): Boolean {
            if (uiAttached) return true
            val intent = Intent(context, BlueBubblesKeepAliveService::class.java)
                .setAction(ACTION_START_STANDALONE)
            val started = safeStartForeground(context, intent, fromBoot = true)
            if (!started) pendingBootStart = true
            return started
        }

        /** Stops the foreground service cleanly (e.g., on explicit Sign Off). */
        fun stop(context: Context) {
            uiAttached = false
            pendingBootStart = false
            runCatching { context.stopService(Intent(context, BlueBubblesKeepAliveService::class.java)) }
        }

        private fun safeStartForeground(context: Context, intent: Intent, fromBoot: Boolean): Boolean {
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Throwable) {
                // On Android 12–16, background/boot foreground service starts can throw
                // ForegroundServiceStartNotAllowedException under strict battery/standby rules.
                // Never crash; fall back gracefully and start when the app opens.
                if (Build.VERSION.SDK_INT >= 31 && e is ForegroundServiceStartNotAllowedException) {
                    if (fromBoot) pendingBootStart = true
                    false
                } else {
                    if (fromBoot) pendingBootStart = true
                    false
                }
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var notifier: Notifier
    private var currentStatus: String = STATUS_RECONNECTING

    // Standalone background connection state (used only when uiAttached == false)
    private val standaloneLock = Any()
    @Volatile
    private var standaloneClient: BlueBubblesClient? = null
    @Volatile
    private var standalonePassword: String? = null
    @Volatile
    private var standaloneRealtime: RealtimeClient? = null
    private var standalonePollJob: Job? = null
    private var standaloneNetworkCb: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var activeNetworkHandle: Long? = null
    /** Set when the default network is lost, so the next onAvailable forces a zombie-socket replacement. */
    @Volatile
    private var networkLost = false
    @Volatile
    private var initialSnapshotLoaded: Boolean = false
    /** Insertion-ordered so eviction drops the oldest GUIDs first (FIFO). Guarded by [seenLock]. */
    private val seenGuids = LinkedHashSet<String>()
    private val seenLock = Any()
    private val chatsByGuid = ConcurrentHashMap<String, Chat>()
    private val contactNames = ConcurrentHashMap<String, String>()

    override fun onCreate() {
        super.onCreate()
        notifier = Notifier(this)
        ensureChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            stopStandalone()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val requestedStatus = intent?.getStringExtra(EXTRA_STATUS_TEXT)
        if (!requestedStatus.isNullOrBlank()) currentStatus = requestedStatus
        promoteToForeground(currentStatus)

        when (action) {
            ACTION_ATTACH_UI -> {
                uiAttached = true
                stopStandalone()
            }
            ACTION_UPDATE_STATUS -> {
                updateNotification(currentStatus)
            }
            ACTION_DETACH_UI, ACTION_START_STANDALONE, null -> {
                if (!uiAttached) startStandaloneIfConfigured()
            }
        }
        return START_STICKY
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW).apply {
            description = "Keeps your Mac iMessage connection active in the background"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_buddy)
            .setContentTitle("Buddy List")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pi)
            .build()
    }

    private fun promoteToForeground(statusText: String) {
        val notification = buildNotification(statusText)
        val serviceType = if (Build.VERSION.SDK_INT >= 34) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
        } else {
            0
        }
        runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType) }
    }

    private fun updateNotification(statusText: String) {
        currentStatus = statusText
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    private fun connectStandaloneRealtime(force: Boolean) {
        val next: RealtimeClient = synchronized(standaloneLock) {
            if (uiAttached) return
            val c = standaloneClient ?: return
            val pw = standalonePassword ?: return
            val existing = standaloneRealtime
            if (!force && existing != null && existing.isConnected) return
            existing?.disconnect()
            RealtimeClient(c.baseUrl, pw, c.http, this@BlueBubblesKeepAliveService, c.realtimeHttp).also {
                standaloneRealtime = it
            }
        }
        next.connect()
    }

    private fun startStandaloneIfConfigured() {
        if (standaloneClient != null) return
        val creds = SecureStore(this).load()
        val url = BlueBubblesClient.normalizeUrl(creds.serverUrl)
        if (!creds.autoLogin || url == null || creds.password.isBlank() || BlueBubblesClient.validate(url) != null) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        val client = BlueBubblesClient(url, creds.password, creds.trustSelfSigned)
        standaloneClient = client
        standalonePassword = creds.password
        initialSnapshotLoaded = false
        updateNotification(STATUS_RECONNECTING)
        observeNetworkStandalone()

        serviceScope.launch {
            try {
                val contacts = runCatching { client.contacts() }.getOrDefault(emptyList())
                contacts.forEach { c ->
                    (c.phoneNumbers + c.emails).forEach { addr ->
                        val k = BuddyLogic.normalizeAddress(addr)
                        if (k.isNotEmpty()) contactNames.putIfAbsent(k, c.displayName)
                    }
                }
                val initialChats = runCatching { client.chats() }.getOrNull()
                if (initialChats != null) {
                    initialChats.forEach { ch ->
                        chatsByGuid[ch.guid] = ch
                        ch.lastMessage?.guid?.let { rememberSeen(it) }
                    }
                    initialSnapshotLoaded = true
                }
                if (uiAttached) return@launch
                connectStandaloneRealtime(force = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Fallback poll loop below will retry when signal returns.
            }
        }

        standalonePollJob?.cancel()
        standalonePollJob = serviceScope.launch {
            while (isActive && !uiAttached) {
                delay(if (standaloneRealtime?.isConnected == true) 120_000 else 30_000)
                if (uiAttached) break
                pollStandaloneOnce()
            }
        }
    }

    private fun rememberSeen(guid: String): Boolean = synchronized(seenLock) {
        val added = seenGuids.add(guid)
        if (seenGuids.size > 1000) {
            val iter = seenGuids.iterator()
            var removed = 0
            while (iter.hasNext() && removed < 200) {
                iter.next()
                iter.remove()
                removed++
            }
        }
        added
    }

    private suspend fun pollStandaloneOnce() {
        val c = standaloneClient ?: return
        try {
            val fresh = c.chats()
            val firstSnapshot = !initialSnapshotLoaded
            for (ch in fresh) {
                val prev = chatsByGuid[ch.guid]
                chatsByGuid[ch.guid] = ch
                val m = ch.lastMessage ?: continue
                if (firstSnapshot) {
                    rememberSeen(m.guid)
                } else if (prev == null || m.guid != prev.lastMessage?.guid) {
                    handleStandaloneMessage(m.copy(chatGuid = ch.guid))
                }
            }
            if (firstSnapshot) initialSnapshotLoaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    private fun observeNetworkStandalone() {
        if (standaloneNetworkCb != null) return
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (uiAttached) return
                val handle = network.networkHandle
                val switched = networkLost || (activeNetworkHandle != null && activeNetworkHandle != handle)
                networkLost = false
                activeNetworkHandle = handle
                serviceScope.launch {
                    if (standaloneClient == null) return@launch
                    // Force a clean reconnect on Wi-Fi <-> 5G switch so a zombie socket on the old
                    // interface doesn't stay stuck reporting isConnected == true.
                    connectStandaloneRealtime(force = switched)
                    pollStandaloneOnce()
                }
            }

            override fun onLost(network: Network) {
                // Retain activeNetworkHandle across the loss so the next onAvailable can still
                // detect a handle change, and flag the loss so even the same handle reconnects.
                if (activeNetworkHandle == null || activeNetworkHandle == network.networkHandle) {
                    networkLost = true
                }
                if (!uiAttached) updateNotification(STATUS_RECONNECTING)
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(cb)
            standaloneNetworkCb = cb
        }
    }

    private fun stopStandalone() {
        standalonePollJob?.cancel()
        standalonePollJob = null
        synchronized(standaloneLock) {
            standaloneRealtime?.disconnect()
            standaloneRealtime = null
            standaloneClient = null
            standalonePassword = null
        }
        activeNetworkHandle = null
        networkLost = false
        initialSnapshotLoaded = false
        standaloneNetworkCb?.let { cb ->
            runCatching {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            }
        }
        standaloneNetworkCb = null
    }

    private fun handleStandaloneMessage(m: Message) {
        if (uiAttached) return
        if (m.isFromMe || m.isGroupEvent) return
        if (!rememberSeen(m.guid)) return
        val app = application as? BuddyApp
        if (app?.isForeground == true) return
        val local = runCatching { LocalStore(this).load() }.getOrNull()
        if (local?.settings?.notifications == false) return
        val cg = m.chatGuid ?: return
        val chat = chatsByGuid[cg]
        val addr = m.handleAddress ?: chat?.participants?.firstOrNull()?.address ?: cg.substringAfterLast(';')
        val norm = BuddyLogic.normalizeAddress(addr)
        val sender = local?.aliases?.get(cg)
            ?: contactNames[norm]
            ?: BuddyLogic.defaultScreenName(addr, null)
        val title = if (chat?.isGroup == true) "$sender in ${chat.displayName?.takeIf { it.isNotBlank() } ?: "Chat Room"}" else sender
        val body = when {
            m.isReaction -> "reacted to a message"
            m.cleanText.isNotEmpty() -> m.cleanText
            m.attachments.isNotEmpty() -> "sent you a file"
            else -> "sent you an IM"
        }
        notifier.postIm(cg, title, body)
    }

    override fun onConnected() {
        if (!uiAttached) updateNotification(STATUS_LIVE)
    }

    override fun onDisconnected(reason: String) {
        if (!uiAttached) updateNotification(STATUS_RECONNECTING)
    }

    override fun onNewMessage(json: JSONObject) {
        if (uiAttached) return
        val m = BbJson.message(json) ?: return
        handleStandaloneMessage(m)
    }

    override fun onUpdatedMessage(json: JSONObject) {}
    override fun onTyping(chatGuid: String, display: Boolean) {}
    override fun onChatsChanged() {
        if (!uiAttached) serviceScope.launch { pollStandaloneOnce() }
    }

    override fun onDestroy() {
        stopStandalone()
        serviceScope.cancel()
        super.onDestroy()
    }
}
