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
 * WAP_PUSH_DELIVER (MMS notification). Required for the default-SMS role. Buddy List doesn't
 * download MMS picture messages yet, so it lets you know one arrived.
 */
class MmsWapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        SmsEvents.pulse()
        Notifier(context).postConversation("mms", "Picture message", "You received an MMS picture message. Buddy List can't show MMS pictures yet.")
    }
}

/** Updates a sent SMS row to SENT / FAILED once the radio reports back. */
class SmsStatusReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SENT = "com.sudocodyk.buddylist.SMS_SENT"
        const val EXTRA_URI = "uri"
        const val EXTRA_PART = "part"
        const val EXTRA_PARTS = "parts"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SENT) return
        val uri = intent.getStringExtra(EXTRA_URI)?.let(Uri::parse)
        val part = intent.getIntExtra(EXTRA_PART, 0)
        val parts = intent.getIntExtra(EXTRA_PARTS, 1)
        val repo = SmsRepository(context)
        if (uri != null) {
            if (resultCode != Activity.RESULT_OK) repo.markType(uri, Telephony.Sms.MESSAGE_TYPE_FAILED)
            else if (part >= parts - 1 && repo.currentType(uri) != Telephony.Sms.MESSAGE_TYPE_FAILED) repo.markType(uri, Telephony.Sms.MESSAGE_TYPE_SENT)
        }
        SmsEvents.pulse()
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
