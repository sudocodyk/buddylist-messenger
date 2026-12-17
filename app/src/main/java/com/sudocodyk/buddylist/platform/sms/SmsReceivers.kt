package com.sudocodyk.buddylist.platform.sms

import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.provider.Telephony
import com.sudocodyk.buddylist.BuddyApp
import com.sudocodyk.buddylist.domain.AddressKey
import com.sudocodyk.buddylist.domain.AwayPolicy
import com.sudocodyk.buddylist.domain.BuddyLogic
import com.sudocodyk.buddylist.domain.MmsPdu
import com.sudocodyk.buddylist.domain.PendingMms
import com.sudocodyk.buddylist.domain.SmsDelivery
import com.sudocodyk.buddylist.platform.Notifier

/**
 * SMS_DELIVER: only the default SMS app gets this. Stores the message in the inbox (our job as
 * default app), tells an open Buddy List, and notifies when Buddy List isn't on screen.
 * Never sends anything back: away statuses are display-only (see AwayPolicy).
 */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull() ?: return
        val repo = SmsRepository(context)
        val subId = intent.getIntExtra("subscription", -1)
        parts.filterNotNull().groupBy { it.displayOriginatingAddress ?: it.originatingAddress ?: "" }.forEach { (addr, msgs) ->
            if (addr.isBlank()) return@forEach
            val body = msgs.joinToString("") { it.displayMessageBody ?: it.messageBody ?: "" }
            val date = msgs.firstOrNull()?.timestampMillis?.takeIf { it > 0 } ?: System.currentTimeMillis()
            repo.insertIncoming(addr, body, date, subId)
            check(AwayPolicy.autoReply(body, null) == null)
            SmsEvents.received(addr, body)
            val app = context.applicationContext as? BuddyApp
            if (app?.isForeground != true) {
                val name = repo.contactName(addr) ?: BuddyLogic.prettyAddress(addr)
                Notifier(context).postConversation(AddressKey.of(addr), name, body)
            }
        }
    }
}

/**
 * WAP_PUSH_DELIVER (MMS notification, M-Notification.ind). Required for the default-SMS role.
 * Reads where the picture / group message is waiting and downloads it (see MmsDownloader), which
 * then stores it in Android's MMS provider so it shows in the conversation.
 */
class MmsWapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val data = intent.getByteArrayExtra("data") ?: return
        val subId = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", intent.getIntExtra("subscription", -1))
        if (MmsPdu.messageType(data) != MmsPdu.TYPE_NOTIFICATION_IND) {
            // Delivery / read reports for MMS we sent: nothing to download.
            SmsEvents.pulse()
            return
        }
        val n = runCatching { MmsPdu.parseNotification(data) }.getOrNull() ?: return
        val app = context.applicationContext
        val result = goAsync()
        Thread {
            try {
                val store = PendingMmsStore(app)
                val now = System.currentTimeMillis()
                val existing = store.find(n.contentLocation)
                when {
                    MmsStore(app).exists(n.transactionId, n.contentLocation) -> {} // duplicate push for a stored message
                    existing != null && now - existing.lastAttemptAt < 5 * 60_000L -> {} // already downloading
                    else -> MmsDownloader.start(app, existing ?: PendingMms.from(n, subId, now))
                }
            } finally {
                result.finish()
            }
        }.start()
    }
}

/** Result of SmsManager.downloadMultimediaMessage: parse the PDU and store it. */
class MmsDownloadedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MmsDownloader.ACTION_DOWNLOADED) return
        val code = resultCode
        val app = context.applicationContext
        val result = goAsync()
        Thread {
            try { MmsDownloader.onDownloaded(app, intent, code) } finally { result.finish() }
        }.start()
    }
}

/**
 * Sent and delivered reports for outgoing SMS. A multipart text becomes SENT only once every part
 * reported OK (any failed part fails it); delivery reports set Telephony.Sms.STATUS.
 */
class SmsStatusReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SENT = "com.sudocodyk.buddylist.SMS_SENT"
        const val ACTION_DELIVERED = "com.sudocodyk.buddylist.SMS_DELIVERED"
        const val EXTRA_URI = "uri"
        const val EXTRA_PART = "part"
        const val EXTRA_PARTS = "parts"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val uri = intent.getStringExtra(EXTRA_URI)?.let(Uri::parse)
        val part = intent.getIntExtra(EXTRA_PART, 0)
        val parts = intent.getIntExtra(EXTRA_PARTS, 1)
        val repo = SmsRepository(context)
        when (intent.action) {
            ACTION_SENT -> if (uri != null) {
                val type = SmsPartTracker(context).onSent(uri.toString(), part, parts, ok = resultCode == Activity.RESULT_OK)
                if (type != null && !(type == Telephony.Sms.MESSAGE_TYPE_SENT && repo.currentType(uri) == Telephony.Sms.MESSAGE_TYPE_FAILED)) repo.markType(uri, type)
            }
            ACTION_DELIVERED -> if (uri != null) {
                val pdu = intent.getByteArrayExtra("pdu")
                val format = intent.getStringExtra("format")
                val report = pdu?.let { runCatching { android.telephony.SmsMessage.createFromPdu(it, format) }.getOrNull() }
                val status = report?.let { SmsDelivery.fromReport(it.status, format == "3gpp2") }
                    ?: if (resultCode == Activity.RESULT_OK) SmsDelivery.STATUS_COMPLETE else SmsDelivery.STATUS_FAILED
                // Failed parts mark the text failed; it's delivered once the last part is.
                if (status == SmsDelivery.STATUS_FAILED || (status == SmsDelivery.STATUS_COMPLETE && part >= parts - 1)) repo.markStatus(uri, status)
            }
            else -> return
        }
        SmsEvents.pulse()
    }
}

/** Remembers which parts of a multipart text reported sent (receivers don't share memory between broadcasts). */
class SmsPartTracker(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("sms_parts", Context.MODE_PRIVATE)

    @Synchronized
    fun onSent(uri: String, part: Int, parts: Int, ok: Boolean): Int? {
        if (parts <= 1) return if (ok) Telephony.Sms.MESSAGE_TYPE_SENT else Telephony.Sms.MESSAGE_TYPE_FAILED
        val seen = prefs.getString(uri, "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }.toMutableSet()
        if (ok) seen += part
        val type = SmsDelivery.multipartType(seen, failed = !ok, partCount = parts)
        if (type == null) prefs.edit().putString(uri, seen.joinToString(",")).apply() else prefs.edit().remove(uri).apply()
        return type
    }
}

/** "Respond via message" (quick text replies to an incoming call). Required for the default-SMS role. */
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "android.intent.action.RESPOND_VIA_MESSAGE") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            val recipients = intent.data?.let { AddressKey.stripScheme(it.toString()) }.orEmpty()
                .split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
            if (text.isNotEmpty()) {
                val repo = SmsRepository(this)
                recipients.forEach { r -> runCatching { repo.send(r, text) } }
            }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
